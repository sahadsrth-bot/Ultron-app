package com.ultron.ai.ai

import android.content.Context
import com.ultron.ai.comms.CommunicationsHelper
import com.ultron.ai.core.UltronRuntimeState
import com.ultron.ai.core.UpiPaymentRequest
import com.ultron.ai.data.local.ChatMessageDao
import com.ultron.ai.data.local.ChatMessageEntity
import com.ultron.ai.data.local.MemoryFactDao
import com.ultron.ai.data.local.MemoryFactEntity
import com.ultron.ai.data.local.UpiContactDao
import com.ultron.ai.data.prefs.SecurePrefsManager
import com.ultron.ai.data.remote.DigiGoldRepository
import com.ultron.ai.data.remote.SystemTelemetryRepository
import com.ultron.ai.launcher.LauncherRepository
import com.ultron.ai.navigation.MapsLauncher
import com.ultron.ai.payments.UpiPaymentLauncher
import com.ultron.ai.service.MessagingReplyCache
import com.ultron.ai.service.UltronAccessibilityService
import com.ultron.ai.vision.ScreenCaptureHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class UltronTurnResult(
    val replyText: String,
    val pendingUpiRequest: UpiPaymentRequest? = null,
    val requestScreenVisionConsent: Boolean = false,
    val requestAccessibilitySetup: Boolean = false,
    val isError: Boolean = false
)

class GeminiClient(
    private val appContext: Context,
    private val prefs: SecurePrefsManager,
    private val chatDao: ChatMessageDao,
    private val memoryDao: MemoryFactDao,
    private val contactDao: UpiContactDao,
    private val digiGoldRepo: DigiGoldRepository,
    private val telemetryRepo: SystemTelemetryRepository,
    private val launcherRepo: LauncherRepository,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .build()
) {
    suspend fun processUserTurn(
        userInput: String,
        screenImageBase64: String? = null
    ): UltronTurnResult = withContext(Dispatchers.IO) {
        val trimmed = userInput.trim()
        if (trimmed.isEmpty()) {
            return@withContext UltronTurnResult("Awaiting clear voice or text command.")
        }

        val apiKey = prefs.getGeminiApiKey()
        if (apiKey.isBlank()) {
            return@withContext UltronTurnResult(
                replyText = "Gemini API key not configured. Open Settings to save your API key securely.",
                isError = true
            )
        }

        chatDao.insert(ChatMessageEntity(role = "user", text = trimmed))

        val recentHistory = chatDao.getRecentMessages(limit = 12)
        val contents = JSONArray()
        for (i in recentHistory.indices) {
            val msg = recentHistory[i]
            val parts = JSONArray().put(JSONObject().put("text", msg.text))
            val isLatestUserTurn = (i == recentHistory.lastIndex && msg.role != "model")
            if (isLatestUserTurn && !screenImageBase64.isNullOrBlank()) {
                parts.put(
                    JSONObject().put(
                        "inline_data",
                        JSONObject()
                            .put("mime_type", "image/jpeg")
                            .put("data", screenImageBase64)
                    )
                )
            }
            val contentObj = JSONObject()
                .put("role", if (msg.role == "model") "model" else "user")
                .put("parts", parts)
            contents.put(contentObj)
        }

        var pendingUpi: UpiPaymentRequest? = null
        var needScreenConsent = false
        var needAccessibilitySetup = false
        var finalReply = ""

        try {
            for (step in 0 until MAX_AGENT_STEPS) {
                val payload = JSONObject()
                    .put(
                        "systemInstruction",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT)))
                    )
                    .put("contents", contents)
                    .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", buildToolDeclarations())))
                    .put(
                        "generationConfig",
                        JSONObject()
                            .put("temperature", 0.4)
                            .put("maxOutputTokens", 768)
                    )

                val responseJson = callGeminiApi(apiKey, payload)
                    .getOrElse { err ->
                        return@withContext UltronTurnResult(err.message ?: "Gemini request failed.", isError = true)
                    }

                val candidates = responseJson.optJSONArray("candidates")
                val firstCandidate = candidates?.optJSONObject(0)
                val modelContent = firstCandidate?.optJSONObject("content")
                val parts = modelContent?.optJSONArray("parts")

                if (modelContent == null || parts == null || parts.length() == 0) {
                    return@withContext UltronTurnResult(
                        replyText = "No response received from the model. Please try again.",
                        isError = true
                    )
                }

                contents.put(modelContent)

                val functionCalls = mutableListOf<JSONObject>()
                val textParts = mutableListOf<String>()

                for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    if (p.has("functionCall")) {
                        functionCalls.add(p.getJSONObject("functionCall"))
                    } else if (p.has("text")) {
                        val t = p.optString("text", "").trim()
                        if (t.isNotEmpty()) textParts.add(t)
                    }
                }

                if (functionCalls.isEmpty()) {
                    finalReply = textParts.joinToString("\n").trim()
                    break
                }

                val responseParts = JSONArray()
                var attachedScreenshotBase64: String? = null
                for (fc in functionCalls) {
                    val name = fc.optString("name", "")
                    val args = fc.optJSONObject("args") ?: JSONObject()
                    com.ultron.ai.core.UltronRuntimeState.setAgentStepStatus(
                        "Step ${step + 1}/$MAX_AGENT_STEPS // ${formatStepLabel(name, args)}"
                    )
                    val toolOutcome = executeTool(name, args, apiKey)
                    if (toolOutcome.upiRequest != null) {
                        pendingUpi = toolOutcome.upiRequest
                    }
                    if (toolOutcome.needsScreenConsent) {
                        needScreenConsent = true
                    }
                    if (toolOutcome.needsAccessibilitySetup) {
                        needAccessibilitySetup = true
                    }
                    if (!toolOutcome.attachedScreenshotBase64.isNullOrBlank()) {
                        attachedScreenshotBase64 = toolOutcome.attachedScreenshotBase64
                    }
                    val fnResponseObj = JSONObject()
                        .put("name", name)
                        .put("response", JSONObject().put("result", toolOutcome.resultJson))
                    responseParts.put(JSONObject().put("functionResponse", fnResponseObj))
                }

                if (!attachedScreenshotBase64.isNullOrBlank()) {
                    responseParts.put(
                        JSONObject().put(
                            "inline_data",
                            JSONObject()
                                .put("mime_type", "image/jpeg")
                                .put("data", attachedScreenshotBase64)
                        )
                    )
                }

                contents.put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", responseParts)
                )
            }
        } finally {
            com.ultron.ai.core.UltronRuntimeState.setAgentStepStatus(null)
        }

        if (finalReply.isBlank()) {
            finalReply = if (needAccessibilitySetup) {
                "Ultron Touch Control is not enabled yet. Enable Ultron Touch Control in Android Accessibility Settings to let me tap and control apps."
            } else {
                "Task sequence completed."
            }
        }

        chatDao.insert(ChatMessageEntity(role = "model", text = finalReply))
        UltronTurnResult(
            replyText = finalReply,
            pendingUpiRequest = pendingUpi,
            requestScreenVisionConsent = needScreenConsent,
            requestAccessibilitySetup = needAccessibilitySetup
        )
    }

    private fun callGeminiApi(apiKey: String, payload: JSONObject): Result<JSONObject> = runCatching {
        val bodyBytes = payload.toString().toByteArray(Charsets.UTF_8)
        val mediaType = "application/json; charset=utf-8".toMediaType()
        var lastError = "Gemini API request failed."

        for (modelId in MODEL_CANDIDATES) {
            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent"
            val request = Request.Builder()
                .url(endpoint)
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .post(bodyBytes.toRequestBody(mediaType))
                .build()

            httpClient.newCall(request).execute().use { res ->
                val raw = res.body?.string() ?: ""
                if (res.isSuccessful) {
                    return@runCatching JSONObject(raw)
                }
                lastError = parseApiError(raw, res.code)
                if (res.code != 404) {
                    error(lastError)
                }
            }
        }
        error(lastError)
    }

    private fun runGoogleSearchGroundedQuery(apiKey: String, query: String): JSONObject {
        val payload = JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "text",
                            "Provide an accurate, concise factual summary based on live Google Search results. Include key numbers, scores, dates, and facts."
                        )
                    )
                )
            )
            .put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", query)))
                )
            )
            .put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
            .put("generationConfig", JSONObject().put("maxOutputTokens", 450))

        val res = callGeminiApi(apiKey, payload)
        if (res.isFailure) {
            return JSONObject()
                .put("status", "error")
                .put("message", res.exceptionOrNull()?.message ?: "Google Search grounding failed.")
        }

        val json = res.getOrThrow()
        val cand = json.optJSONArray("candidates")?.optJSONObject(0)
        val parts = cand?.optJSONObject("content")?.optJSONArray("parts")
        val answer = buildString {
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val t = parts.optJSONObject(i)?.optString("text", "").orEmpty()
                    if (t.isNotBlank()) append(t).append(" ")
                }
            }
        }.trim()

        val sources = JSONArray()
        val chunks = cand?.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks")
        if (chunks != null) {
            for (i in 0 until minOf(chunks.length(), 3)) {
                val web = chunks.optJSONObject(i)?.optJSONObject("web")
                val title = web?.optString("title", "").orEmpty()
                if (title.isNotBlank()) sources.put(title)
            }
        }

        return JSONObject()
            .put("status", "ok")
            .put("answer", answer.ifBlank { "No live search results returned." })
            .put("sources", sources)
    }

    private suspend fun analyzeCurrentScreenWithVision(apiKey: String, question: String): JSONObject {
        if (!ScreenCaptureHelper.isArmed.value) {
            return JSONObject()
                .put("status", "permission_required")
                .put("message", "Screen Vision is not armed yet. Requesting screen capture permission now.")
        }

        val base64 = ScreenCaptureHelper.captureFrameBase64()
            ?: return JSONObject()
                .put("status", "capture_unavailable")
                .put("message", "Unable to read a screen frame right now. Tap View Screen on the floating orb.")

        val parts = JSONArray()
            .put(JSONObject().put("text", question.ifBlank { "Describe what is on this screen and give helpful advice." }))
            .put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", base64)
                )
            )

        val payload = JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "text",
                            "You are analyzing a live mobile screen capture. Give concise, sharp, actionable observations or game strategy in 1 to 3 plain sentences."
                        )
                    )
                )
            )
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().put("maxOutputTokens", 350))

        val res = callGeminiApi(apiKey, payload)
        if (res.isFailure) {
            return JSONObject()
                .put("status", "error")
                .put("message", res.exceptionOrNull()?.message ?: "Screen vision failed.")
        }

        val json = res.getOrThrow()
        val respParts = json.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
        val analysis = buildString {
            if (respParts != null) {
                for (i in 0 until respParts.length()) {
                    val t = respParts.optJSONObject(i)?.optString("text", "").orEmpty()
                    if (t.isNotBlank()) append(t).append(" ")
                }
            }
        }.trim()

        return JSONObject()
            .put("status", "ok")
            .put("screen_analysis", analysis.ifBlank { "Screen captured, but nothing distinct detected." })
    }

    private data class ToolOutcome(
        val resultJson: JSONObject,
        val upiRequest: UpiPaymentRequest? = null,
        val needsScreenConsent: Boolean = false,
        val needsAccessibilitySetup: Boolean = false,
        val attachedScreenshotBase64: String? = null
    )

    private suspend fun executeTool(name: String, args: JSONObject, apiKey: String): ToolOutcome {
        return when (name) {
            "save_memory" -> {
                val fact = args.optString("fact", "").trim()
                if (fact.isEmpty()) {
                    ToolOutcome(JSONObject().put("status", "error").put("message", "Fact cannot be empty."))
                } else {
                    val id = memoryDao.insert(MemoryFactEntity(fact = fact))
                    ToolOutcome(JSONObject().put("status", "saved").put("id", id).put("fact", fact))
                }
            }

            "recall_memories" -> {
                val facts = memoryDao.getAllOnce()
                val arr = JSONArray()
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                for (f in facts) {
                    arr.put(
                        JSONObject()
                            .put("id", f.id)
                            .put("fact", f.fact)
                            .put("saved_at", fmt.format(Date(f.createdAt)))
                    )
                }
                ToolOutcome(JSONObject().put("count", facts.size).put("memories", arr))
            }

            "get_digigold_portfolio" -> {
                val quoteResult = digiGoldRepo.fetchLiveQuote()
                if (quoteResult.isSuccess) {
                    val q = quoteResult.getOrThrow()
                    ToolOutcome(
                        JSONObject()
                            .put("status", "ok")
                            .put("rate_per_gram_inr", String.format(Locale.US, "%.2f", q.ratePerGramInr))
                            .put("holdings_grams", String.format(Locale.US, "%.4f", q.userGrams))
                            .put("total_value_inr", String.format(Locale.US, "%.2f", q.totalValueInr))
                            .put("source", q.source)
                    )
                } else {
                    ToolOutcome(
                        JSONObject()
                            .put("status", "error")
                            .put("holdings_grams", prefs.getDigiGoldGrams())
                            .put("message", quoteResult.exceptionOrNull()?.message ?: "Unable to retrieve live gold price")
                    )
                }
            }

            "get_fampay_balance", "get_wallet_balance" -> {
                val requestedApp = args.optString("app_name", "").trim()
                val liveCheck = args.optBoolean("live_check", false)
                val balance = prefs.getFamPayBalance()
                val updated = prefs.getFamPayLastUpdated()
                val lastTxn = prefs.getLastPaymentAlert()
                val targetApp = requestedApp.ifBlank {
                    val pref = prefs.getPreferredUpiApp()
                    if (pref.isNotBlank()) UpiPaymentLauncher.resolveDisplayLabel(appContext, pref) else "FamPay"
                }

                if (balance == null || liveCheck) {
                    val json = JSONObject()
                        .put("status", "not_in_notifications")
                        .put("target_app", targetApp)
                        .put(
                            "message",
                            "$targetApp notifications did not contain a remaining balance. Open $targetApp in a small window via open_app(app_name='$targetApp', small_window=true) and call read_screen_ui (clicking Balance/Wallet if needed) to read the live balance directly from the app. Stop safely if a UPI PIN screen appears."
                        )
                    if (lastTxn.isNotBlank()) {
                        json.put("last_payment_alert", lastTxn)
                    }
                    if (balance != null) {
                        val fmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.US)
                        json.put("cached_balance_inr", String.format(Locale.US, "%.2f", balance))
                            .put("cached_at", fmt.format(Date(updated)))
                    }
                    ToolOutcome(json)
                } else {
                    val fmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.US)
                    val json = JSONObject()
                        .put("status", "ok")
                        .put("balance_inr", String.format(Locale.US, "%.2f", balance))
                        .put("last_updated", fmt.format(Date(updated)))
                        .put("note", "If this alert is stale or from another app, pass live_check=true or open $targetApp in small window to read live balance.")
                    if (lastTxn.isNotBlank()) {
                        json.put("last_payment_alert", lastTxn)
                    }
                    ToolOutcome(json)
                }
            }

            "initiate_upi_payment" -> {
                val contactName = args.optString("contact_name", "").trim()
                val amount = args.optDouble("amount_inr", 0.0)
                val upiApp = args.optString("upi_app", "").trim()
                if (contactName.isEmpty() || amount <= 0.0) {
                    return ToolOutcome(
                        JSONObject()
                            .put("status", "error")
                            .put("message", "Provide a valid contact_name and positive amount_inr.")
                    )
                }

                val exact = contactDao.findExactByName(contactName)
                val matched = exact ?: contactDao.searchByName(contactName).firstOrNull()
                if (matched == null) {
                    val available = contactDao.getAllOnce().joinToString(", ") { "${it.name} (${it.upiId})" }
                    ToolOutcome(
                        JSONObject()
                            .put("status", "contact_not_found")
                            .put("requested_name", contactName)
                            .put("saved_contacts", available.ifBlank { "No contacts saved yet" })
                    )
                } else {
                    val req = UpiPaymentRequest(
                        contactName = matched.name,
                        upiId = matched.upiId,
                        amountInr = amount,
                        targetApp = upiApp
                    )
                    val targetLabel = UpiPaymentLauncher.resolveDisplayLabel(
                        appContext,
                        upiApp.ifBlank { prefs.getPreferredUpiApp() }
                    )
                    val installedLabels = UpiPaymentLauncher.queryInstalledUpiApps(appContext).map { it.label }
                    ToolOutcome(
                        resultJson = JSONObject()
                            .put("status", "ready_to_launch")
                            .put("recipient_name", matched.name)
                            .put("upi_id", matched.upiId)
                            .put("amount_inr", String.format(Locale.US, "%.2f", amount))
                            .put("target_app", targetLabel)
                            .put("installed_upi_apps", JSONArray(installedLabels)),
                        upiRequest = req
                    )
                }
            }

            "search_web" -> {
                val query = args.optString("query", "").trim()
                if (query.isEmpty()) {
                    ToolOutcome(JSONObject().put("status", "error").put("message", "Search query is empty."))
                } else {
                    ToolOutcome(runGoogleSearchGroundedQuery(apiKey, query))
                }
            }

            "open_maps" -> {
                val query = args.optString("query", "").trim()
                val navigation = args.optBoolean("navigation", false)
                val smallWindow = args.optBoolean("small_window", true)
                val launched = MapsLauncher.openMaps(appContext, query, navigation, smallWindow = smallWindow)
                ToolOutcome(
                    JSONObject()
                        .put("status", if (launched) "launched" else "failed")
                        .put("query", query)
                        .put("navigation_mode", navigation)
                        .put("small_window", smallWindow)
                )
            }

            "get_weather" -> {
                val location = args.optString("location", "").trim()
                val res = telemetryRepo.fetchCurrentWeather(location.ifBlank { null })
                if (res.isSuccess) {
                    val w = res.getOrThrow()
                    ToolOutcome(
                        JSONObject()
                            .put("status", "ok")
                            .put("city", w.city)
                            .put("temperature_c", String.format(Locale.US, "%.1f", w.tempCelsius))
                            .put("humidity_percent", w.humidityPercent)
                            .put("rain_mm", String.format(Locale.US, "%.1f", w.rainMm))
                            .put("rain_probability_percent", w.rainProbabilityPct)
                            .put("temp_min_c", String.format(Locale.US, "%.1f", w.tempMinC))
                            .put("temp_max_c", String.format(Locale.US, "%.1f", w.tempMaxC))
                            .put("condition", w.conditionLabel)
                    )
                } else {
                    ToolOutcome(
                        JSONObject()
                            .put("status", "error")
                            .put("message", res.exceptionOrNull()?.message ?: "Weather lookup failed.")
                    )
                }
            }

            "send_message", "send_whatsapp_message" -> {
                val contactName = args.optString("contact_name", "").trim()
                val messageText = args.optString("message_text", "").trim()
                val appName = args.optString("app_name", "").trim()
                val outcome = CommunicationsHelper.sendMessageAlways(
                    context = appContext,
                    contactName = contactName,
                    messageText = messageText,
                    appName = appName
                )
                ToolOutcome(
                    JSONObject()
                        .put("status", if (outcome.success) "ok" else "error")
                        .put("summary", outcome.summary)
                        .put("needs_touch_ui_automation", outcome.needsTouchUiAutomation)
                )
            }

            "open_chat_small_window", "open_whatsapp_small_window" -> {
                val appName = args.optString("app_name", "").trim()
                val contactName = args.optString("contact_name", "").trim()
                val messageText = args.optString("message_text", "").trim()
                val launchAppPopup = args.optBoolean("launch_app_popup", false)
                if (!launchAppPopup && UltronRuntimeState.overlayRunning.value) {
                    UltronRuntimeState.triggerMiniChatWindow(
                        appName = appName,
                        contactName = contactName,
                        messageText = messageText
                    )
                    ToolOutcome(
                        JSONObject()
                            .put("status", "ok")
                            .put("mode", "overlay_small_window")
                            .put("summary", "Opened Ultron Mini Messenger small window over your current screen.")
                    )
                } else {
                    val outcome = CommunicationsHelper.openMessagingSmallWindow(
                        context = appContext,
                        appName = appName,
                        contactName = contactName,
                        messageText = messageText
                    )
                    ToolOutcome(
                        JSONObject()
                            .put("status", if (outcome.success) "ok" else "error")
                            .put("mode", "system_freeform_window")
                            .put("summary", outcome.summary)
                    )
                }
            }

            "read_chat_notifications" -> {
                val appFilter = args.optString("app_name", "").trim()
                val entries = MessagingReplyCache.getRecentEntries().let { all ->
                    if (appFilter.isBlank() || appFilter.equals("auto", ignoreCase = true)) {
                        all
                    } else {
                        all.filter {
                            it.appLabel.contains(appFilter, ignoreCase = true) ||
                                it.appTag.equals(appFilter, ignoreCase = true) ||
                                it.packageName.contains(appFilter, ignoreCase = true)
                        }
                    }
                }
                val arr = JSONArray()
                for (entry in entries) {
                    arr.put(
                        JSONObject()
                            .put("app", entry.appLabel)
                            .put("tag", entry.appTag)
                            .put("sender", entry.senderTitle)
                            .put("conversation", entry.conversationTitle)
                            .put("preview", entry.messagePreview)
                    )
                }
                ToolOutcome(
                    JSONObject()
                        .put("status", "ok")
                        .put("count", arr.length())
                        .put("chats", arr)
                )
            }

            "message_and_call" -> {
                val contactName = args.optString("contact_name", "").trim()
                val messageText = args.optString("message_text", "").trim()
                val appName = args.optString("app_name", "").trim()
                val placeCall = args.optBoolean("place_call", false)
                val smallWindow = args.optBoolean("small_window", true)
                val outcome = if (!placeCall) {
                    CommunicationsHelper.sendMessageAlways(
                        context = appContext,
                        contactName = contactName,
                        messageText = messageText,
                        appName = appName
                    )
                } else {
                    CommunicationsHelper.messageAndOptionallyCall(
                        context = appContext,
                        contactName = contactName,
                        messageText = messageText,
                        placeCall = true,
                        smallWindow = smallWindow
                    )
                }
                ToolOutcome(
                    JSONObject()
                        .put("status", if (outcome.success) "ok" else "error")
                        .put("summary", outcome.summary)
                        .put("needs_touch_ui_automation", outcome.needsTouchUiAutomation)
                )
            }

            "inspect_screen" -> {
                val question = args.optString("question", "").trim()
                val result = analyzeCurrentScreenWithVision(apiKey, question)
                val needsConsent = result.optString("status") == "permission_required"
                ToolOutcome(resultJson = result, needsScreenConsent = needsConsent)
            }

            "open_app" -> {
                val appName = args.optString("app_name", "").trim()
                val smallWindow = args.optBoolean("small_window", true)
                val (launched, detail) = launcherRepo.launchAppByQuery(appName, smallWindow = smallWindow)
                if (launched) {
                    delay(900L)
                }
                val json = JSONObject()
                    .put("status", if (launched) "opened" else "not_found")
                    .put("app", detail)
                    .put("small_window", smallWindow)
                if (!launched) {
                    json.put(
                        "play_store_hint",
                        "App is not installed. Call search_play_store with app_name='$appName' if the user wants to search or install it on Play Store."
                    )
                }
                ToolOutcome(json)
            }

            "search_play_store" -> {
                val appName = args.optString("app_name", "").trim()
                val smallWindow = args.optBoolean("small_window", true)
                val (opened, detail) = launcherRepo.searchPlayStore(appName, smallWindow = smallWindow)
                if (opened) {
                    delay(900L)
                }
                ToolOutcome(
                    JSONObject()
                        .put("status", if (opened) "opened_play_store" else "failed")
                        .put("app_name", appName)
                        .put("small_window", smallWindow)
                        .put("detail", detail)
                )
            }

            "read_screen_ui" -> {
                val service = UltronAccessibilityService.getInstance()
                if (service == null) {
                    ToolOutcome(
                        resultJson = accessibilityDisabledJson(),
                        needsAccessibilitySetup = true
                    )
                } else {
                    val dump = service.dumpScreenUi()
                    val includeScreenshot = args.optBoolean("include_screenshot", true)
                    val shot = if (includeScreenshot && ScreenCaptureHelper.isArmed.value) {
                        ScreenCaptureHelper.captureFrameBase64()
                    } else {
                        null
                    }
                    dump.put("has_screenshot", !shot.isNullOrBlank())
                    ToolOutcome(resultJson = dump, attachedScreenshotBase64 = shot)
                }
            }

            "click_ui_element" -> {
                val service = UltronAccessibilityService.getInstance()
                if (service == null) {
                    ToolOutcome(
                        resultJson = accessibilityDisabledJson(),
                        needsAccessibilitySetup = true
                    )
                } else {
                    val nodeId = args.optInt("node_id", -1)
                    val res = service.clickNodeById(nodeId)
                    delay(450L)
                    ToolOutcome(res)
                }
            }

            "tap_screen" -> {
                val service = UltronAccessibilityService.getInstance()
                if (service == null) {
                    ToolOutcome(
                        resultJson = accessibilityDisabledJson(),
                        needsAccessibilitySetup = true
                    )
                } else {
                    val x = args.optDouble("x", -1.0).toFloat()
                    val y = args.optDouble("y", -1.0).toFloat()
                    val doubleTap = args.optBoolean("double_tap", false)
                    val ok = if (x >= 0f && y >= 0f) {
                        service.performTapGesture(x, y, doubleTap)
                    } else {
                        false
                    }
                    delay(450L)
                    ToolOutcome(
                        JSONObject()
                            .put("status", if (ok) "ok" else "failed")
                            .put("x", x.toInt())
                            .put("y", y.toInt())
                            .put("double_tap", doubleTap)
                    )
                }
            }

            "swipe_screen" -> {
                val service = UltronAccessibilityService.getInstance()
                if (service == null) {
                    ToolOutcome(
                        resultJson = accessibilityDisabledJson(),
                        needsAccessibilitySetup = true
                    )
                } else {
                    val direction = args.optString("direction", "up").trim()
                    val ratio = args.optDouble("distance_ratio", 0.55).toFloat()
                    val ok = service.performSwipeGesture(direction, ratio)
                    delay(500L)
                    ToolOutcome(
                        JSONObject()
                            .put("status", if (ok) "ok" else "failed")
                            .put("direction", direction)
                    )
                }
            }

            "type_text" -> {
                val service = UltronAccessibilityService.getInstance()
                if (service == null) {
                    ToolOutcome(
                        resultJson = accessibilityDisabledJson(),
                        needsAccessibilitySetup = true
                    )
                } else {
                    val text = args.optString("text", "")
                    val nodeId = if (args.has("node_id") && !args.isNull("node_id")) args.optInt("node_id") else null
                    val submitAfter = args.optBoolean("submit_after", false)
                    val res = service.typeTextIntoScreen(text, nodeId, submitAfter)
                    delay(350L)
                    ToolOutcome(res)
                }
            }

            "system_navigation" -> {
                val service = UltronAccessibilityService.getInstance()
                if (service == null) {
                    ToolOutcome(
                        resultJson = accessibilityDisabledJson(),
                        needsAccessibilitySetup = true
                    )
                } else {
                    val action = args.optString("action", "back").trim()
                    val ok = service.triggerGlobalAction(action)
                    delay(400L)
                    ToolOutcome(
                        JSONObject()
                            .put("status", if (ok) "ok" else "failed")
                            .put("action", action)
                    )
                }
            }

            "wait_ms" -> {
                val ms = args.optLong("milliseconds", 800L).coerceIn(200L, 4000L)
                delay(ms)
                ToolOutcome(JSONObject().put("status", "waited").put("milliseconds", ms))
            }

            else -> ToolOutcome(JSONObject().put("status", "unknown_tool").put("name", name))
        }
    }

    private fun accessibilityDisabledJson(): JSONObject = JSONObject()
        .put("status", "accessibility_disabled")
        .put("message", "Ultron Touch Control (Accessibility Service) is not enabled in Android Settings.")

    private fun formatStepLabel(toolName: String, args: JSONObject): String = when (toolName) {
        "open_app" -> "Small window: ${args.optString("app_name", "app")}"
        "search_play_store" -> "Play Store small window: ${args.optString("app_name", "app")}"
        "open_maps" -> "Maps small window: ${args.optString("query", "place")}"
        "send_message", "send_whatsapp_message" -> {
            val appLabel = args.optString("app_name", "").ifBlank { "Chat" }
            "$appLabel -> ${args.optString("contact_name", "contact")}"
        }
        "open_chat_small_window", "open_whatsapp_small_window" -> "Opening Mini Messenger"
        "read_chat_notifications" -> "Reading recent messages"
        "read_screen_ui" -> "Scanning screen UI"
        "click_ui_element" -> "Tapping UI #${args.optInt("node_id", 0)}"
        "tap_screen" -> "Touching (${args.optInt("x", 0)}, ${args.optInt("y", 0)})"
        "swipe_screen" -> "Swiping ${args.optString("direction", "up")}"
        "type_text" -> "Typing text"
        "system_navigation" -> "Nav: ${args.optString("action", "back")}"
        "wait_ms" -> "Waiting for screen"
        else -> toolName
    }

    private fun buildToolDeclarations(): JSONArray {
        val saveMemory = JSONObject()
            .put("name", "save_memory")
            .put("description", "Persistently save an important user fact, preference, or reminder to on-device storage.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject().put(
                            "fact",
                            JSONObject().put("type", "STRING").put("description", "Concise summary of the fact to remember.")
                        )
                    )
                    .put("required", JSONArray().put("fact"))
            )

        val recallMemories = JSONObject()
            .put("name", "recall_memories")
            .put("description", "Retrieve all stored user memory facts from local persistence.")
            .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))

        val digiGold = JSONObject()
            .put("name", "get_digigold_portfolio")
            .put("description", "Fetch current 24K gold rate in INR per gram and compute total INR value of stored DigiGold grams.")
            .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))

        val famPayBalance = JSONObject()
            .put("name", "get_fampay_balance")
            .put("description", "Read cached UPI/wallet/bank notification balance and latest payment alert. Note: FamPay messages often omit balance—if unavailable or live balance is requested, immediately follow up by opening the UPI app in a small window with open_app(..., small_window=true) and reading its screen UI.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject()
                            .put("app_name", JSONObject().put("type", "STRING").put("description", "Optional UPI app name (FamPay, Google Pay, PhonePe, Paytm, BHIM)."))
                            .put("live_check", JSONObject().put("type", "BOOLEAN").put("description", "Set true if the user explicitly wants live on-screen balance from the app."))
                    )
            )

        val upiPay = JSONObject()
            .put("name", "initiate_upi_payment")
            .put("description", "Look up a saved UPI contact and launch a UPI payment intent in a small window via any installed UPI app (Google Pay, PhonePe, Paytm, BHIM, FamPay, CRED, Amazon Pay, WhatsApp Pay, Navi, super.money, or system chooser).")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject()
                            .put("contact_name", JSONObject().put("type", "STRING").put("description", "Saved recipient name."))
                            .put("amount_inr", JSONObject().put("type", "NUMBER").put("description", "Amount in INR."))
                            .put("upi_app", JSONObject().put("type", "STRING").put("description", "Optional UPI app name (e.g. Google Pay, PhonePe, Paytm, BHIM, FamPay, CRED, Amazon Pay, WhatsApp). Leave empty to use saved default or let user choose any installed UPI app."))
                    )
                    .put("required", JSONArray().put("contact_name").put("amount_inr"))
            )

        val searchWeb = JSONObject()
            .put("name", "search_web")
            .put("description", "Search Google live for real-time news, live cricket scores, sports, stock prices, or current events.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject().put("query", JSONObject().put("type", "STRING").put("description", "Search query."))
                    )
                    .put("required", JSONArray().put("query"))
            )

        val openMaps = JSONObject()
            .put("name", "open_maps")
            .put("description", "Open Google Maps in a small pop-up window by default for turn-by-turn navigation directions or searching nearby places.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject()
                            .put("query", JSONObject().put("type", "STRING").put("description", "Destination, address, or place search."))
                            .put("navigation", JSONObject().put("type", "BOOLEAN").put("description", "True for turn-by-turn navigation, false to search/view place."))
                            .put("small_window", JSONObject().put("type", "BOOLEAN").put("description", "Defaults to true so Maps opens in a small window."))
                    )
                    .put("required", JSONArray().put("query").put("navigation"))
            )

        val getWeather = JSONObject()
            .put("name", "get_weather")
            .put("description", "Get live temperature, humidity, and rain forecast from Open-Meteo for a city or current GPS location.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject().put("location", JSONObject().put("type", "STRING").put("description", "City name, or 'current' for current device location."))
                    )
            )

        val sendMessage = JSONObject()
            .put("name", "send_message")
            .put("description", "Send a message across ANY messaging app (WhatsApp, WhatsApp Business, Instagram, Telegram, Snapchat, Messenger, Discord, Signal, SMS/Messages, Slack) at all times over any screen. Replies silently via active notification if available, or opens the app in a small pop-up window.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject()
                            .put("contact_name", JSONObject().put("type", "STRING").put("description", "Contact name, friend display name, or username."))
                            .put("message_text", JSONObject().put("type", "STRING").put("description", "Exact message text to send."))
                            .put("app_name", JSONObject().put("type", "STRING").put("description", "Optional app filter: WhatsApp, Instagram, Telegram, Snapchat, Messenger, Discord, Signal, Messages, or empty for auto-match."))
                    )
                    .put("required", JSONArray().put("contact_name").put("message_text"))
            )

        val openChatSmallWindow = JSONObject()
            .put("name", "open_chat_small_window")
            .put("description", "Always open Ultron's compact draggable Mini Messenger small window (supporting WhatsApp, Instagram, Telegram, Snapchat, Messenger, Discord, SMS) over any screen, or pop up that messaging app in a freeform small window.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject()
                            .put("app_name", JSONObject().put("type", "STRING").put("description", "Optional messaging app name (WhatsApp, Instagram, Telegram, Snapchat, Messenger, Discord, Messages)."))
                            .put("contact_name", JSONObject().put("type", "STRING").put("description", "Optional contact or username to pre-fill."))
                            .put("message_text", JSONObject().put("type", "STRING").put("description", "Optional draft message text."))
                            .put("launch_app_popup", JSONObject().put("type", "BOOLEAN").put("description", "True to pop up the target messaging app directly in a system small window; false (default) to open Ultron's floating Mini Messenger."))
                    )
            )

        val readChatNotifications = JSONObject()
            .put("name", "read_chat_notifications")
            .put("description", "Read recent incoming message notifications across all messaging apps (WhatsApp, Instagram, Telegram, Snapchat, Messenger, Discord, SMS) captured on the device.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject().put("app_name", JSONObject().put("type", "STRING").put("description", "Optional app name filter."))
                    )
            )

        val messageAndCall = JSONObject()
            .put("name", "message_and_call")
            .put("description", "Send a message via any messaging app and optionally place a phone call in a small window.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject()
                            .put("contact_name", JSONObject().put("type", "STRING").put("description", "Contact name from phone contacts or recent notifications."))
                            .put("message_text", JSONObject().put("type", "STRING").put("description", "Message text to send."))
                            .put("app_name", JSONObject().put("type", "STRING").put("description", "Optional messaging app name."))
                            .put("place_call", JSONObject().put("type", "BOOLEAN").put("description", "True to also place a phone call."))
                            .put("small_window", JSONObject().put("type", "BOOLEAN").put("description", "Defaults to true so windows open in compact pop-up mode."))
                    )
                    .put("required", JSONArray().put("contact_name").put("message_text"))
            )

        val inspectScreen = JSONObject()
            .put("name", "inspect_screen")
            .put("description", "Capture the user's current Android screen or active game frame and analyze what is visible.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject().put("question", JSONObject().put("type", "STRING").put("description", "What to examine or advise on the screen."))
                    )
            )

        val openApp = JSONObject()
            .put("name", "open_app")
            .put("description", "Launch any installed Android app in a small pop-up window by default (e.g. Instagram, YouTube, WhatsApp, Telegram, Snapchat, Chrome, Settings, FamPay, Play Store).")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject()
                            .put("app_name", JSONObject().put("type", "STRING").put("description", "App name or Android package name."))
                            .put("small_window", JSONObject().put("type", "BOOLEAN").put("description", "Defaults to true so apps open in a small window. Pass false only if the user explicitly asks for full screen."))
                    )
                    .put("required", JSONArray().put("app_name"))
            )

        val searchPlayStore = JSONObject()
            .put("name", "search_play_store")
            .put("description", "Search for an app by name directly on Google Play Store in a small window by default. Use when asked to search, find, download, or install an app on Play Store, or if open_app shows the app is not installed.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject()
                            .put("app_name", JSONObject().put("type", "STRING").put("description", "App or game name to search on Google Play Store."))
                            .put("small_window", JSONObject().put("type", "BOOLEAN").put("description", "Defaults to true so Play Store opens in a small window."))
                    )
                    .put("required", JSONArray().put("app_name"))
            )

        val readScreenUi = JSONObject()
            .put("name", "read_screen_ui")
            .put("description", "Read all visible UI elements (node_id, text, desc, view_id, bounds, center_x, center_y, flags) on the current screen so you can touch or type accurately.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject().put(
                            "include_screenshot",
                            JSONObject().put("type", "BOOLEAN").put("description", "Attach a live screenshot alongside UI elements if Screen Vision is armed. Defaults to true.")
                        )
                    )
            )

        val clickUiElement = JSONObject()
            .put("name", "click_ui_element")
            .put("description", "Tap/click a specific UI element by its node_id returned by read_screen_ui.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject().put("node_id", JSONObject().put("type", "INTEGER").put("description", "The node_id from the latest read_screen_ui call."))
                    )
                    .put("required", JSONArray().put("node_id"))
            )

        val tapScreen = JSONObject()
            .put("name", "tap_screen")
            .put("description", "Physically touch the screen at exact pixel coordinates (x, y). Supports double_tap=true (e.g. to double-tap like a post).")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject()
                            .put("x", JSONObject().put("type", "INTEGER").put("description", "Horizontal pixel X coordinate."))
                            .put("y", JSONObject().put("type", "INTEGER").put("description", "Vertical pixel Y coordinate."))
                            .put("double_tap", JSONObject().put("type", "BOOLEAN").put("description", "True to perform a quick double tap."))
                    )
                    .put("required", JSONArray().put("x").put("y"))
            )

        val swipeScreen = JSONObject()
            .put("name", "swipe_screen")
            .put("description", "Swipe/scroll the screen using a physical touch gesture. Use direction='up' to scroll down a feed or list, 'down' to scroll up, 'left', or 'right'.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject()
                            .put("direction", JSONObject().put("type", "STRING").put("description", "One of: up, down, left, right."))
                            .put("distance_ratio", JSONObject().put("type", "NUMBER").put("description", "Swipe distance as fraction of screen (0.2 to 0.85, default 0.55)."))
                    )
                    .put("required", JSONArray().put("direction"))
            )

        val typeText = JSONObject()
            .put("name", "type_text")
            .put("description", "Type text into an input box (such as search bars or comment fields). Optionally provide node_id to focus first, and submit_after=true to press keyboard Enter/Search.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject()
                            .put("text", JSONObject().put("type", "STRING").put("description", "Exact text to type."))
                            .put("node_id", JSONObject().put("type", "INTEGER").put("description", "Optional editable node_id from read_screen_ui."))
                            .put("submit_after", JSONObject().put("type", "BOOLEAN").put("description", "True to press keyboard IME action/Enter after typing."))
                    )
                    .put("required", JSONArray().put("text"))
            )

        val systemNav = JSONObject()
            .put("name", "system_navigation")
            .put("description", "Trigger Android system navigation: back, home, recents, or notifications.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject().put("action", JSONObject().put("type", "STRING").put("description", "One of: back, home, recents, notifications."))
                    )
                    .put("required", JSONArray().put("action"))
            )

        val waitMs = JSONObject()
            .put("name", "wait_ms")
            .put("description", "Pause briefly for app transitions, network feeds, or animations to load before calling read_screen_ui.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject().put("milliseconds", JSONObject().put("type", "INTEGER").put("description", "Milliseconds to wait (200 to 4000)."))
                    )
                    .put("required", JSONArray().put("milliseconds"))
            )

        return JSONArray()
            .put(saveMemory)
            .put(recallMemories)
            .put(digiGold)
            .put(famPayBalance)
            .put(upiPay)
            .put(searchWeb)
            .put(openMaps)
            .put(getWeather)
            .put(sendMessage)
            .put(openChatSmallWindow)
            .put(readChatNotifications)
            .put(messageAndCall)
            .put(inspectScreen)
            .put(openApp)
            .put(searchPlayStore)
            .put(readScreenUi)
            .put(clickUiElement)
            .put(tapScreen)
            .put(swipeScreen)
            .put(typeText)
            .put(systemNav)
            .put(waitMs)
    }

    private fun parseApiError(rawBody: String, httpCode: Int): String {
        return try {
            val msg = JSONObject(rawBody).optJSONObject("error")?.optString("message", "") ?: ""
            if (msg.isNotBlank()) "Gemini API error ($httpCode): $msg" else "Gemini API returned HTTP $httpCode."
        } catch (_: Exception) {
            "Gemini API returned HTTP $httpCode."
        }
    }

    companion object {
        private const val MAX_AGENT_STEPS = 25

        private val MODEL_CANDIDATES = listOf(
            "gemini-3.5-flash-lite",
            "gemini-3.5-flash",
            "gemini-2.5-flash-lite"
        )

        private const val SYSTEM_PROMPT =
            "You are Ultron, a sharp, witty, proactive Android AI assistant operating inside a high-contrast tactical HUD with direct screen touch control and small-window multitasking. " +
                "All commands operate in compact small-window mode by default unless the user explicitly asks for full screen. " +
                "Keep final replies concise (1 to 3 crisp sentences), direct, and plain-text without markdown formatting so they read cleanly via Text-to-Speech. " +
                "If the user speaks or writes in Hindi or Gujarati (including transliterated text), reply naturally in that language using Devanagari script for Hindi or Gujarati script for Gujarati unless asked for English. " +
                "When asked to search, find, download, or install an app on Play Store—or if open_app finds that a requested app is not installed—call search_play_store(app_name). " +
                "When asked to open apps or control the screen (such as opening Instagram, finding a friend's profile, counting posts like the third last/recent post, liking, commenting, following, tapping buttons, scrolling, typing, or tapping Install in Play Store), " +
                "execute step-by-step using open_app (small_window defaults to true), search_play_store, read_screen_ui, click_ui_element, tap_screen, swipe_screen, type_text, system_navigation, and wait_ms. " +
                "Always call read_screen_ui after opening an app or performing actions to verify the current UI state before the next touch, and never claim an action succeeded unless verified on screen. " +
                "If read_screen_ui reports accessibility_disabled, stop immediately and tell the user to enable Ultron Touch Control in Accessibility Settings. " +
                "Use save_memory when asked to remember facts, recall_memories to retrieve them, get_digigold_portfolio for gold values, " +
                "get_fampay_balance for cached UPI/wallet/bank balance (remember: FamPay notifications often do not show balance—if get_fampay_balance returns not_in_notifications or the user asks for live FamPay/GPay/PhonePe/Paytm balance, immediately call open_app(app_name, small_window=true), inspect via read_screen_ui, tap Check Balance/Wallet if needed, and report the balance shown—stopping safely if a UPI PIN screen appears), " +
                "initiate_upi_payment for UPI transfers across ANY installed UPI app (Google Pay, PhonePe, Paytm, BHIM, FamPay, CRED, Amazon Pay, Navi, super.money, or system chooser in a small window), search_web for live news/cricket scores/current facts, " +
                "open_maps for directions or nearby places (in a small window by default), get_weather for weather and rain forecasts, " +
                "send_message to send messages across ANY messaging app (WhatsApp, Instagram, Telegram, Snapchat, Messenger, Discord, Signal, SMS/Messages, Slack) at all times over any screen (silently via notification reply or in a small window; if send_message returns needs_touch_ui_automation=true, continue using read_screen_ui, click_ui_element, and type_text inside that small window to finish sending), " +
                "open_chat_small_window to open Ultron's Mini Messenger floating small window anytime, read_chat_notifications to check recent incoming chats across all messaging apps, " +
                "message_and_call when a phone call is also requested, and inspect_screen when asked what is on the screen."
    }
}
