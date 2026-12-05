package com.ultron.ai.comms

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

data class ContactMatch(
    val displayName: String,
    val rawPhone: String,
    val waDigits: String
)

data class CommsOutcome(
    val success: Boolean,
    val summary: String
)

object CommunicationsHelper {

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

    fun messageAndOptionallyCall(
        context: Context,
        contactName: String,
        messageText: String,
        placeCall: Boolean = false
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
            whatsAppOpened = runCatching {
                context.startActivity(waIntent)
                true
            }.getOrElse {
                // Fallback without package constraint
                val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(waUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching {
                    context.startActivity(fallback)
                    true
                }.getOrDefault(false)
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
                runCatching {
                    context.startActivity(callIntent)
                    true
                }.getOrDefault(false)
            }

            if (whatsAppOpened) {
                // Sequential launch after WhatsApp intent resolves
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
                append("Opened WhatsApp chat for ${match.displayName}")
            } else if (cleanMessage.isNotEmpty()) {
                append("Could not open WhatsApp for ${match.displayName}")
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
