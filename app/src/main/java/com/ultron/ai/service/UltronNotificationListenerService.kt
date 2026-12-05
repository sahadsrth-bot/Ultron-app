package com.ultron.ai.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.ultron.ai.UltronApp

object BalanceRegexParser {

    private val PRIMARY_BALANCE_REGEX = Regex(
        pattern = """(?i)(?:avl\.?\s*bal(?:ance)?|available\s*balance|wallet\s*balance|remaining\s*balance|updated\s*balance|fampay\s*balance|bal(?:ance)?\s*(?:is|:)?)\s*(?:is|:|-)?\s*(?:rs\.?|inr|₹)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
    )

    private val CURRENCY_FALLBACK_REGEX = Regex(
        pattern = """(?i)(?:₹|rs\.?|inr)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
    )

    fun extractBalance(packageName: String, content: String): Double? {
        if (content.isBlank()) return null
        val normalized = content.replace('\n', ' ')

        val primaryMatch = PRIMARY_BALANCE_REGEX.find(normalized)
        if (primaryMatch != null) {
            return primaryMatch.groupValues[1].replace(",", "").toDoubleOrNull()
        }

        val isFamPay = packageName.equals("com.fampay.in", ignoreCase = true)
        val hasBalanceKeyword = normalized.contains("balance", ignoreCase = true) ||
            normalized.contains("remaining", ignoreCase = true) ||
            normalized.contains("wallet", ignoreCase = true) ||
            normalized.contains("left", ignoreCase = true)

        if (isFamPay && hasBalanceKeyword) {
            val matches = CURRENCY_FALLBACK_REGEX.findAll(normalized).toList()
            val last = matches.lastOrNull()
            if (last != null) {
                return last.groupValues[1].replace(",", "").toDoubleOrNull()
            }
        }
        return null
    }
}

class UltronNotificationListenerService : NotificationListenerService() {

    private val relevantPackages = setOf(
        "com.fampay.in",
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.samsung.android.messaging",
        "com.oneplus.mms",
        "com.truecaller"
    )

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val pkg = sbn.packageName ?: return
        val extras = notification.extras ?: return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()

        val combined = listOf(title, text, bigText)
            .filter { it.isNotBlank() }
            .joinToString(" ")

        if (combined.isBlank()) return

        val looksLikeBankAlert = combined.contains("a/c", ignoreCase = true) ||
            combined.contains("acct", ignoreCase = true) ||
            combined.contains("fampay", ignoreCase = true) ||
            combined.contains("avl bal", ignoreCase = true) ||
            combined.contains("available balance", ignoreCase = true) ||
            combined.contains("wallet balance", ignoreCase = true)

        if (pkg !in relevantPackages && !looksLikeBankAlert) return

        val extractedBalance = BalanceRegexParser.extractBalance(pkg, combined) ?: return
        val app = application as? UltronApp ?: return
        app.securePrefs.saveFamPayBalance(extractedBalance, pkg)
    }
}
