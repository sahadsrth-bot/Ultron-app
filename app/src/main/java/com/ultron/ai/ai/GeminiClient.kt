package com.ultron.ai.ai

import android.content.Context
import com.ultron.ai.comms.CommunicationsHelper
import com.ultron.ai.core.UpiPaymentRequest
import com.ultron.ai.data.local.ChatMessageDao
import com.ultron.ai.data.local.ChatMessageEntity
import com.ultron.ai.data.local.MemoryFactDao
import com.ultron.ai.data.local.MemoryFactEntity
import com.ultron.ai.data.local.UpiContactDao
import com.ultron.ai.data.prefs.SecurePrefsManager
import com.ultron.ai.data.remote.DigiGoldRepository
import com.ultron.ai.data.remote.SystemTelemetryRepository
import com.ultron.ai.navigation.MapsLauncher
import com.ultron.ai.vision.ScreenCaptureHelper
import kotlinx.coroutines.Dispatchers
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
        var finalReply = ""

        for (step in 0 until 5) {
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
                        .put("temperature", 0.7)
                        .put("maxOutputTokens", 512)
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
            for (fc in functionCalls) {
                val name = fc.optString("name", "")
                val args = fc.optJSONObject("args") ?: JSONObject()
                val toolOutcome = executeTool(name, args, apiKey)
                if (toolOutcome.upiRequest != null) {
                    pendingUpi = toolOutcome.upiRequest
                }
                if (toolOutcome.needsScreenConsent) {
                    needScreenConsent = true
                }
                val fnResponseObj = JSONObject()
                    .put("name", name)
                    .put("response", JSONObject().put("result", toolOutcome.resultJson))
                responseParts.put(JSONObject().put("functionResponse", fnResponseObj))
            }

            contents.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", responseParts)
            )
        }

        if (finalReply.isBlank()) {
            finalReply = "Task completed."
        }

        chatDao.insert(ChatMessageEntity(role = "model", text = finalReply))
        UltronTurnResult(
            replyText = finalReply,
            pendingUpiRequest = pendingUpi,
            requestScreenVisionConsent = needScreenConsent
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
        val needsScreenConsent: Boolean = false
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

            "get_fampay_balance" -> {
                val balance = prefs.getFamPayBalance()
                val updated = prefs.getFamPayLastUpdated()
                if (balance == null) {
                    ToolOutcome(
                        JSONObject()
                            .put("status", "unavailable")
                            .put("message", "No FamPay or bank notification balance cached yet. Enable Notification Access in Settings.")
                    )
                } else {
                    val fmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.US)
                    ToolOutcome(
                        JSONObject()
                            .put("status", "ok")
                            .put("balance_inr", String.format(Locale.US, "%.2f", balance))
                            .put("last_updated", fmt.format(Date(updated)))
                    )
                }
            }

            "initiate_upi_payment" -> {
                val contactName = args.optString("contact_name", "").trim()
                val amount = args.optDouble("amount_inr", 0.0)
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
                        amountInr = amount
                    )
                    ToolOutcome(
                        resultJson = JSONObject()
                            .put("status", "ready_to_launch")
                            .put("recipient_name", matched.name)
                            .put("upi_id", matched.upiId)
                            .put("amount_inr", String.format(Locale.US, "%.2f", amount))
                            .put("target_app", "FamPay"),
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
                val launched = MapsLauncher.openMaps(appContext, query, navigation)
                ToolOutcome(
                    JSONObject()
                        .put("status", if (launched) "launched" else "failed")
                        .put("query", query)
                        .put("navigation_mode", navigation)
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

            "message_and_call" -> {
                val contactName = args.optString("contact_name", "").trim()
                val messageText = args.optString("message_text", "").trim()
                val placeCall = args.optBoolean("place_call", false)
                val outcome = CommunicationsHelper.messageAndOptionallyCall(
                    context = appContext,
                    contactName = contactName,
                    messageText = messageText,
                    placeCall = placeCall
                )
                ToolOutcome(
                    JSONObject()
                        .put("status", if (outcome.success) "ok" else "error")
                        .put("summary", outcome.summary)
                )
            }

            "inspect_screen" -> {
                val question = args.optString("question", "").trim()
                val result = analyzeCurrentScreenWithVision(apiKey, question)
                val needsConsent = result.optString("status") == "permission_required"
                ToolOutcome(resultJson = result, needsScreenConsent = needsConsent)
            }

            else -> ToolOutcome(JSONObject().put("status", "unknown_tool").put("name", name))
        }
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
            .put("description", "Read the latest cached FamPay wallet or bank balance in INR captured from system notifications.")
            .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))

        val upiPay = JSONObject()
            .put("name", "initiate_upi_payment")
            .put("description", "Look up a saved UPI contact and prepare a FamPay UPI payment intent.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject()
                            .put("contact_name", JSONObject().put("type", "STRING").put("description", "Saved recipient name."))
                            .put("amount_inr", JSONObject().put("type", "NUMBER").put("description", "Amount in INR."))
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
            .put("description", "Open Google Maps for turn-by-turn navigation directions or searching nearby places.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject()
                            .put("query", JSONObject().put("type", "STRING").put("description", "Destination, address, or place search."))
                            .put("navigation", JSONObject().put("type", "BOOLEAN").put("description", "True for turn-by-turn navigation, false to search/view place."))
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

        val messageAndCall = JSONObject()
            .put("name", "message_and_call")
            .put("description", "Look up a phone contact, open a pre-filled WhatsApp chat, and optionally place a phone call in sequence.")
            .put(
                "parameters",
                JSONObject()
                    .put("type", "OBJECT")
                    .put(
                        "properties",
                        JSONObject()
                            .put("contact_name", JSONObject().put("type", "STRING").put("description", "Contact name from phone contacts."))
                            .put("message_text", JSONObject().put("type", "STRING").put("description", "Message text to pre-fill in WhatsApp."))
                            .put("place_call", JSONObject().put("type", "BOOLEAN").put("description", "True to also place a phone call after opening WhatsApp."))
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

        return JSONArray()
            .put(saveMemory)
            .put(recallMemories)
            .put(digiGold)
            .put(famPayBalance)
            .put(upiPay)
            .put(searchWeb)
            .put(openMaps)
            .put(getWeather)
            .put(messageAndCall)
            .put(inspectScreen)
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
        private val MODEL_CANDIDATES = listOf(
            "gemini-3.5-flash-lite",
            "gemini-3.5-flash",
            "gemini-2.5-flash-lite"
        )

        private const val SYSTEM_PROMPT =
            "You are Ultron, a sharp, witty, proactive Android AI assistant operating inside a high-contrast tactical HUD. " +
                "Keep replies concise (1 to 3 crisp sentences), direct, and plain-text without markdown formatting so they read cleanly via Text-to-Speech. " +
                "If the user speaks or writes in Hindi or Gujarati (including transliterated text), reply naturally in that language using Devanagari script for Hindi or Gujarati script for Gujarati unless asked for English. " +
                "Use save_memory when asked to remember facts, recall_memories to retrieve them, get_digigold_portfolio for gold values, " +
                "get_fampay_balance for wallet balance, initiate_upi_payment for UPI transfers, search_web for live news/cricket scores/current facts, " +
                "open_maps for directions or nearby places, get_weather for weather and rain forecasts, " +
                "message_and_call to WhatsApp message and optionally call a phone contact, and inspect_screen when asked what is on the screen or game."
    }
}
