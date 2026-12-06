package com.ultron.ai.service

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.ultron.ai.UltronApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

data class MessagingReplyEntry(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val appTag: String,
    val senderTitle: String,
    val conversationTitle: String,
    val messagePreview: String,
    val actionIntent: PendingIntent,
    val remoteInput: RemoteInput,
    val postedAtMs: Long
)

object MessagingReplyCache {
    private const val MAX_AGE_MS = 60 * 60 * 1000L
    private val entries = ConcurrentHashMap<String, MessagingReplyEntry>()
    private val _recentEntries = MutableStateFlow<List<MessagingReplyEntry>>(emptyList())
    val recentEntries: StateFlow<List<MessagingReplyEntry>> = _recentEntries.asStateFlow()

    fun put(entry: MessagingReplyEntry) {
        pruneExpired()
        entries[entry.key] = entry
        publishSnapshot()
    }

    fun remove(key: String?) {
        if (key != null) {
            entries.remove(key)
            publishSnapshot()
        }
    }

    fun getRecentEntries(): List<MessagingReplyEntry> {
        pruneExpired()
        publishSnapshot()
        return _recentEntries.value
    }

    fun findMatch(contactQuery: String, appQuery: String = ""): MessagingReplyEntry? {
        pruneExpired()
        val q = contactQuery.trim()
        if (q.isEmpty()) return null
        val appFilter = appQuery.trim().lowercase()
        val list = entries.values
            .sortedByDescending { it.postedAtMs }
            .let { all ->
                if (appFilter.isEmpty() || appFilter == "auto" || appFilter == "any") {
                    all
                } else {
                    all.filter {
                        it.appLabel.contains(appFilter, ignoreCase = true) ||
                            it.appTag.equals(appFilter, ignoreCase = true) ||
                            it.packageName.contains(appFilter, ignoreCase = true)
                    }
                }
            }

        return list.firstOrNull {
            it.senderTitle.equals(q, ignoreCase = true) ||
                it.conversationTitle.equals(q, ignoreCase = true)
        } ?: list.firstOrNull {
            it.senderTitle.startsWith(q, ignoreCase = true) ||
                it.conversationTitle.startsWith(q, ignoreCase = true)
        } ?: list.firstOrNull {
            it.senderTitle.contains(q, ignoreCase = true) ||
                it.conversationTitle.contains(q, ignoreCase = true)
        }
    }

    fun sendSilentReply(context: Context, entry: MessagingReplyEntry, messageText: String): Boolean {
        return runCatching {
            val replyIntent = Intent()
            val results = Bundle().apply {
                putCharSequence(entry.remoteInput.resultKey, messageText)
            }
            RemoteInput.addResultsToIntent(arrayOf(entry.remoteInput), replyIntent, results)
            entry.actionIntent.send(context, 0, replyIntent)
            true
        }.getOrDefault(false)
    }

    fun resolveAppMeta(context: Context, packageName: String): Pair<String, String> {
        return when {
            packageName == "com.whatsapp" -> "WhatsApp" to "WA"
            packageName == "com.whatsapp.w4b" -> "WA Business" to "WAB"
            packageName == "com.instagram.android" -> "Instagram" to "IG"
            packageName.startsWith("org.telegram") -> "Telegram" to "TG"
            packageName == "com.snapchat.android" -> "Snapchat" to "SNAP"
            packageName == "com.facebook.orca" -> "Messenger" to "MSG"
            packageName == "com.discord" -> "Discord" to "DC"
            packageName == "org.thoughtcrime.securesms" -> "Signal" to "SIG"
            packageName.contains("messaging") || packageName.contains("mms") -> "Messages" to "SMS"
            packageName.equals("com.Slack", ignoreCase = true) -> "Slack" to "SLK"
            else -> {
                val label = runCatching {
                    val pm = context.packageManager
                    val ai = pm.getApplicationInfo(packageName, 0)
                    pm.getApplicationLabel(ai).toString()
                }.getOrDefault(packageName.substringAfterLast('.'))
                val tag = label.filter { it.isLetterOrDigit() }.take(4).uppercase().ifBlank { "CHAT" }
                label to tag
            }
        }
    }

    private fun pruneExpired() {
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        entries.entries.removeIf { it.value.postedAtMs < cutoff }
    }

    private fun publishSnapshot() {
        _recentEntries.value = entries.values.sortedByDescending { it.postedAtMs }
    }
}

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

        val isPaymentApp = packageName in UPI_APP_PACKAGES
        val hasBalanceKeyword = normalized.contains("balance", ignoreCase = true) ||
            normalized.contains("remaining", ignoreCase = true) ||
            normalized.contains("wallet", ignoreCase = true) ||
            normalized.contains("left", ignoreCase = true)

        if (isPaymentApp && hasBalanceKeyword) {
            val matches = CURRENCY_FALLBACK_REGEX.findAll(normalized).toList()
            val last = matches.lastOrNull()
            if (last != null) {
                return last.groupValues[1].replace(",", "").toDoubleOrNull()
            }
        }
        return null
    }

    val UPI_APP_PACKAGES = setOf(
        "com.fampay.in",
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.dreamplug.androidapp",
        "in.amazon.mShop.android.shopping",
        "com.naviapp",
        "money.super.payments"
    )
}

class UltronNotificationListenerService : NotificationListenerService() {

    private val relevantPackages = BalanceRegexParser.UPI_APP_PACKAGES + setOf(
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.samsung.android.messaging",
        "com.oneplus.mms",
        "com.truecaller"
    )

    override fun onListenerConnected() {
        super.onListenerConnected()
        runCatching {
            activeNotifications?.forEach { cacheMessagingReplyIfPresent(it) }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        cacheMessagingReplyIfPresent(sbn)

        val notification = sbn.notification ?: return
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
            combined.contains("upi", ignoreCase = true) ||
            combined.contains("fampay", ignoreCase = true) ||
            combined.contains("famapp", ignoreCase = true) ||
            combined.contains("famx", ignoreCase = true) ||
            combined.contains("avl bal", ignoreCase = true) ||
            combined.contains("available balance", ignoreCase = true) ||
            combined.contains("wallet balance", ignoreCase = true)

        if (pkg !in relevantPackages && !looksLikeBankAlert) return

        val app = application as? UltronApp ?: return
        val looksLikePayment = pkg in BalanceRegexParser.UPI_APP_PACKAGES ||
            combined.contains("paid", ignoreCase = true) ||
            combined.contains("received", ignoreCase = true) ||
            combined.contains("sent", ignoreCase = true) ||
            combined.contains("debited", ignoreCase = true) ||
            combined.contains("credited", ignoreCase = true) ||
            combined.contains("₹") ||
            combined.contains("rs.", ignoreCase = true)
        if (looksLikePayment) {
            app.securePrefs.saveLastPaymentAlert(combined)
        }

        val extractedBalance = BalanceRegexParser.extractBalance(pkg, combined) ?: return
        app.securePrefs.saveFamPayBalance(extractedBalance, pkg)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        MessagingReplyCache.remove(sbn?.key)
    }

    private fun cacheMessagingReplyIfPresent(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return
        val notification = sbn.notification ?: return
        val actions = notification.actions ?: return

        for (action in actions) {
            val remoteInputs = action.remoteInputs ?: continue
            val input = remoteInputs.firstOrNull { it.allowFreeFormInput } ?: continue
            val actionIntent = action.actionIntent ?: continue
            val extras = notification.extras ?: Bundle.EMPTY
            val senderTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val convoTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
            val preview = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()

            if (senderTitle.isNotEmpty() || convoTitle.isNotEmpty()) {
                val (appLabel, appTag) = MessagingReplyCache.resolveAppMeta(this, pkg)
                MessagingReplyCache.put(
                    MessagingReplyEntry(
                        key = sbn.key,
                        packageName = pkg,
                        appLabel = appLabel,
                        appTag = appTag,
                        senderTitle = senderTitle,
                        conversationTitle = convoTitle,
                        messagePreview = preview,
                        actionIntent = actionIntent,
                        remoteInput = input,
                        postedAtMs = sbn.postTime
                    )
                )
            }
            break
        }
    }
}
