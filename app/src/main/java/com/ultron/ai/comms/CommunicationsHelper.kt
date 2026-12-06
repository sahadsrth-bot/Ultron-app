package com.ultron.ai.comms

import android.Manifest
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.ultron.ai.service.MessagingReplyCache
import com.ultron.ai.service.UltronAccessibilityService

data class ContactMatch(
    val displayName: String,
    val rawPhone: String,
    val waDigits: String
)

data class CommsOutcome(
    val success: Boolean,
    val summary: String,
    val needsTouchUiAutomation: Boolean = false
)

object CommunicationsHelper {

    private val MESSAGING_APP_PACKAGES = mapOf(
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "wa" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "whatsapp business" to listOf("com.whatsapp.w4b"),
        "instagram" to listOf("com.instagram.android"),
        "insta" to listOf("com.instagram.android"),
        "ig" to listOf("com.instagram.android"),
        "telegram" to listOf("org.telegram.messenger", "org.telegram.messenger.web"),
        "tg" to listOf("org.telegram.messenger", "org.telegram.messenger.web"),
        "snapchat" to listOf("com.snapchat.android"),
        "snap" to listOf("com.snapchat.android"),
        "messenger" to listOf("com.facebook.orca"),
        "facebook messenger" to listOf("com.facebook.orca"),
        "discord" to listOf("com.discord"),
        "signal" to listOf("org.thoughtcrime.securesms"),
        "messages" to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms"),
        "sms" to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms")
    )

    fun lookupContactPhone(context: Context, contactName: String): ContactMatch? {
        val hasContacts = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasContacts) return null

        val query = contactName.trim()
        if (query.isEmpty()) return null

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )

        val exactMatches = mutableListOf<ContactMatch>()
        val partialMatches = mutableListOf<ContactMatch>()

        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$query%"),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
        )?.use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIdx)?.trim().orEmpty()
                val rawPhone = cursor.getString(numIdx)?.trim().orEmpty()
                val waDigits = normalizeForWhatsApp(rawPhone)
                if (name.isNotEmpty() && waDigits.isNotEmpty()) {
                    val item = ContactMatch(name, rawPhone, waDigits)
                    if (name.equals(query, ignoreCase = true)) {
                        exactMatches.add(item)
                    } else {
                        partialMatches.add(item)
                    }
                }
            }
        }

        return exactMatches.firstOrNull() ?: partialMatches.firstOrNull()
    }

    suspend fun sendMessageAlways(
        context: Context,
        contactName: String,
        messageText: String,
        appName: String = ""
    ): CommsOutcome {
        val cleanContact = contactName.trim()
        val cleanMessage = messageText.trim()
        val cleanApp = appName.trim()
        if (cleanContact.isEmpty() || cleanMessage.isEmpty()) {
            return CommsOutcome(
                success = false,
                summary = "Both contact_name and message_text are required."
            )
        }

        // 1. Silent background reply via active notification from ANY messaging app (always zero interruption)
        val cachedReply = MessagingReplyCache.findMatch(cleanContact, cleanApp)
        if (cachedReply != null && MessagingReplyCache.sendSilentReply(context, cachedReply, cleanMessage)) {
            val targetLabel = cachedReply.conversationTitle.ifBlank { cachedReply.senderTitle }
            return CommsOutcome(
                success = true,
                summary = "Sent ${cachedReply.appLabel} reply silently to $targetLabel without leaving your screen."
            )
        }

        val normalizedApp = cleanApp.lowercase()
        val accessibility = UltronAccessibilityService.getInstance()
        val previousApp = accessibility?.getCurrentOrLastAppPackage()

        // 2. SMS / Messages app small window route
        if (normalizedApp == "sms" || normalizedApp == "messages" || normalizedApp == "text") {
            val match = lookupContactPhone(context, cleanContact)
                ?: return CommsOutcome(false, "No phone contact or recent Messages notification found for \"$cleanContact\".")

            val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(match.rawPhone)}")).apply {
                putExtra("sms_body", cleanMessage)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or
                        Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                )
            }
            val opened = runCatching {
                context.startActivity(smsIntent, buildSmallWindowBundle(context))
                true
            }.getOrDefault(false)

            if (!opened) {
                return CommsOutcome(false, "Could not open SMS/Messages small window.")
            }
            if (accessibility != null) {
                val sent = accessibility.clickMessagingSendAndReturn(returnToPackage = previousApp)
                return CommsOutcome(
                    success = true,
                    summary = if (sent) "Sent SMS to ${match.displayName} via small window."
                    else "Opened Messages small window for ${match.displayName} with your SMS pre-filled."
                )
            }
            return CommsOutcome(
                success = true,
                summary = "Opened Messages small window for ${match.displayName} with your SMS pre-filled."
            )
        }

        // 3. WhatsApp / default phone contact small window route
        if (normalizedApp.isEmpty() || normalizedApp == "auto" || normalizedApp.contains("whatsapp") || normalizedApp == "wa") {
            val match = lookupContactPhone(context, cleanContact)
            if (match != null) {
                val waUrl = "https://wa.me/${match.waDigits}?text=${Uri.encode(cleanMessage)}"
                val opened = launchWhatsAppUriInSmallWindow(context, waUrl)
                if (opened) {
                    if (accessibility != null) {
                        val sent = accessibility.clickMessagingSendAndReturn(returnToPackage = previousApp)
                        return if (sent) {
                            CommsOutcome(
                                success = true,
                                summary = "Sent WhatsApp message to ${match.displayName} via small window."
                            )
                        } else {
                            CommsOutcome(
                                success = true,
                                summary = "Opened WhatsApp small window for ${match.displayName} with your message pre-filled."
                            )
                        }
                    }
                    return CommsOutcome(
                        success = true,
                        summary = "Opened WhatsApp small window for ${match.displayName} with your message pre-filled."
                    )
                }
            } else if (normalizedApp.contains("whatsapp") || normalizedApp == "wa") {
                return CommsOutcome(
                    success = false,
                    summary = "No phone contact or recent WhatsApp notification found for \"$cleanContact\"."
                )
            }
        }

        // 4. Other messaging apps (Instagram, Telegram, Snapchat, Messenger, Discord, Signal, etc.)
        // Open the target messaging app in a small pop-up window so Ultron/user can complete the message there.
        val resolvedPkg = resolveMessagingPackage(context, cleanApp.ifBlank { "whatsapp" })
        if (resolvedPkg != null) {
            val launched = launchPackageInSmallWindow(context, resolvedPkg)
            if (launched) {
                val (label, _) = MessagingReplyCache.resolveAppMeta(context, resolvedPkg)
                return CommsOutcome(
                    success = true,
                    summary = "Opened $label in a small window. Navigate to $cleanContact to send '$cleanMessage'.",
                    needsTouchUiAutomation = true
                )
            }
        }

        return CommsOutcome(
            success = false,
            summary = "No recent notification or supported messaging app match found for \"$cleanContact\"."
        )
    }

    fun openMessagingSmallWindow(
        context: Context,
        appName: String = "",
        contactName: String = "",
        messageText: String = ""
    ): CommsOutcome {
        val cleanApp = appName.trim()
        val cleanContact = contactName.trim()
        val cleanMsg = messageText.trim()
        val lowerApp = cleanApp.lowercase()

        if ((lowerApp.isEmpty() || lowerApp.contains("whatsapp") || lowerApp == "wa") && cleanContact.isNotEmpty()) {
            val match = lookupContactPhone(context, cleanContact)
            if (match != null) {
                val url = if (cleanMsg.isNotEmpty()) {
                    "https://wa.me/${match.waDigits}?text=${Uri.encode(cleanMsg)}"
                } else {
                    "https://wa.me/${match.waDigits}"
                }
                val ok = launchWhatsAppUriInSmallWindow(context, url)
                return CommsOutcome(
                    success = ok,
                    summary = if (ok) "Opened WhatsApp small window for ${match.displayName}."
                    else "Could not open WhatsApp small window."
                )
            }
        }

        if ((lowerApp == "sms" || lowerApp == "messages") && cleanContact.isNotEmpty()) {
            val match = lookupContactPhone(context, cleanContact)
            if (match != null) {
                val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(match.rawPhone)}")).apply {
                    if (cleanMsg.isNotEmpty()) putExtra("sms_body", cleanMsg)
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or
                            Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                    )
                }
                val ok = runCatching {
                    context.startActivity(smsIntent, buildSmallWindowBundle(context))
                    true
                }.getOrDefault(false)
                return CommsOutcome(
                    success = ok,
                    summary = if (ok) "Opened Messages small window for ${match.displayName}."
                    else "Could not open Messages small window."
                )
            }
        }

        val targetPkg = resolveMessagingPackage(context, cleanApp.ifBlank { "whatsapp" })
            ?: return CommsOutcome(
                success = false,
                summary = if (cleanApp.isNotBlank()) "$cleanApp is not installed on this device."
                else "No supported messaging app found installed."
            )

        val (label, _) = MessagingReplyCache.resolveAppMeta(context, targetPkg)
        val ok = launchPackageInSmallWindow(context, targetPkg)
        return CommsOutcome(
            success = ok,
            summary = if (ok) "Opened $label in a small pop-up window." else "Unable to open $label small window."
        )
    }

    fun resolveMessagingPackage(context: Context, appQuery: String): String? {
        val lower = appQuery.trim().lowercase()
        val candidates = MESSAGING_APP_PACKAGES[lower]
        if (candidates != null) {
            return candidates.firstOrNull { isInstalled(context, it) }
        }
        // Check installed packages by partial label match if user named another chat app
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val installed = runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
        return installed.firstOrNull { ri ->
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault("")
            label.equals(appQuery, ignoreCase = true) ||
                label.contains(appQuery, ignoreCase = true) ||
                ri.activityInfo.packageName.contains(lower, ignoreCase = true)
        }?.activityInfo?.packageName
    }

    fun launchPackageInSmallWindow(context: Context, packageName: String): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK
            )
        } ?: return false
        return runCatching {
            context.startActivity(launchIntent, buildSmallWindowBundle(context))
            true
        }.getOrDefault(false)
    }

    private fun launchWhatsAppUriInSmallWindow(context: Context, waUrl: String): Boolean {
        val waIntent = Intent(Intent.ACTION_VIEW, Uri.parse(waUrl)).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK
            )
        }
        val whatsappPkg = when {
            isInstalled(context, "com.whatsapp") -> "com.whatsapp"
            isInstalled(context, "com.whatsapp.w4b") -> "com.whatsapp.w4b"
            else -> null
        }
        if (whatsappPkg != null) {
            waIntent.setPackage(whatsappPkg)
        }
        val options = buildSmallWindowBundle(context)

        return runCatching {
            context.startActivity(waIntent, options)
            true
        }.getOrElse {
            val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(waUrl)).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or
                        Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                )
            }
            runCatching {
                context.startActivity(fallback, options)
                true
            }.getOrDefault(false)
        }
    }

    fun launchIntentInSmallWindow(context: Context, intent: Intent): Boolean {
        val smallIntent = Intent(intent).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK
            )
        }
        val options = buildSmallWindowBundle(context)
        val startedAdjacent = runCatching {
            context.startActivity(smallIntent, options)
            true
        }.getOrDefault(false)
        if (startedAdjacent) return true

        val boundedIntent = Intent(intent).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val startedBounded = runCatching {
            context.startActivity(boundedIntent, options)
            true
        }.getOrDefault(false)
        if (startedBounded) return true

        return runCatching {
            context.startActivity(boundedIntent)
            true
        }.getOrDefault(false)
    }

    fun buildSmallWindowBundle(context: Context): Bundle? = runCatching {
        val dm = context.resources.displayMetrics
        val isLandscape = dm.widthPixels > dm.heightPixels
        val width = if (isLandscape) (dm.widthPixels * 0.46f).toInt() else (dm.widthPixels * 0.84f).toInt()
        val height = if (isLandscape) (dm.heightPixels * 0.82f).toInt() else (dm.heightPixels * 0.54f).toInt()
        val left = (dm.widthPixels - width) / 2
        val top = (dm.heightPixels - height) / 2
        val options = ActivityOptions.makeBasic()
            .setLaunchBounds(Rect(left, top, left + width, top + height))
        // Hint freeform windowing mode (5) on ROMs that support it without failing on others.
        runCatching {
            val method = ActivityOptions::class.java.getMethod(
                "setLaunchWindowingMode",
                Int::class.javaPrimitiveType
            )
            method.invoke(options, 5)
        }
        options.toBundle()
    }.getOrNull()

    fun messageAndOptionallyCall(
        context: Context,
        contactName: String,
        messageText: String,
        placeCall: Boolean = false,
        smallWindow: Boolean = true
    ): CommsOutcome {
        val hasContacts = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasContacts) {
            return CommsOutcome(
                success = false,
                summary = "Contacts permission is required. Grant READ_CONTACTS in Android Settings or Ultron app permissions."
            )
        }

        val match = lookupContactPhone(context, contactName)
            ?: return CommsOutcome(
                success = false,
                summary = "No phone contact found matching \"$contactName\"."
            )

        val cleanMessage = messageText.trim()
        var whatsAppOpened = false
        if (cleanMessage.isNotEmpty()) {
            val waUrl = "https://wa.me/${match.waDigits}?text=${Uri.encode(cleanMessage)}"
            whatsAppOpened = if (smallWindow) {
                launchWhatsAppUriInSmallWindow(context, waUrl)
            } else {
                val waIntent = Intent(Intent.ACTION_VIEW, Uri.parse(waUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val whatsappPkg = when {
                    isInstalled(context, "com.whatsapp") -> "com.whatsapp"
                    isInstalled(context, "com.whatsapp.w4b") -> "com.whatsapp.w4b"
                    else -> null
                }
                if (whatsappPkg != null) {
                    waIntent.setPackage(whatsappPkg)
                }
                runCatching {
                    context.startActivity(waIntent)
                    true
                }.getOrElse {
                    val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(waUrl)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching {
                        context.startActivity(fallback)
                        true
                    }.getOrDefault(false)
                }
            }
        }

        var callPlaced = false
        var callActionLabel = ""
        if (placeCall) {
            val triggerCall = {
                val hasCallPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CALL_PHONE
                ) == PackageManager.PERMISSION_GRANTED
                val action = if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
                val telUri = Uri.parse("tel:${Uri.encode(match.rawPhone)}")
                val callIntent = Intent(action, telUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (smallWindow) {
                    launchIntentInSmallWindow(context, callIntent)
                } else {
                    runCatching {
                        context.startActivity(callIntent)
                        true
                    }.getOrDefault(false)
                }
            }

            if (whatsAppOpened) {
                // Sequential launch after chat intent resolves
                Handler(Looper.getMainLooper()).postDelayed({ triggerCall() }, 1600L)
                callPlaced = true
                callActionLabel = "queued phone call"
            } else {
                callPlaced = triggerCall()
                callActionLabel = "initiated phone call"
            }
        }

        val summary = buildString {
            if (whatsAppOpened) {
                append("Opened chat for ${match.displayName}${if (smallWindow) " in small window" else ""}")
            } else if (cleanMessage.isNotEmpty()) {
                append("Could not open chat for ${match.displayName}")
            }
            if (placeCall && callPlaced) {
                if (isNotEmpty()) append(" and ")
                append("$callActionLabel to ${match.rawPhone}")
            }
        }.ifBlank { "Contact ${match.displayName} resolved (${match.rawPhone})." }

        return CommsOutcome(
            success = whatsAppOpened || callPlaced,
            summary = summary
        )
    }

    private fun normalizeForWhatsApp(raw: String): String {
        val trimmed = raw.trim()
        val hasPlus = trimmed.startsWith("+")
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        return when {
            hasPlus -> digits
            digits.length == 10 -> "91$digits"
            digits.startsWith("0") && digits.length == 11 -> "91${digits.drop(1)}"
            else -> digits
        }
    }

    private fun isInstalled(context: Context, packageName: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    }.getOrDefault(false)
}
