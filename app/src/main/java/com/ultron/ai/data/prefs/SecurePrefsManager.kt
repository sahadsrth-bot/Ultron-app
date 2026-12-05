package com.ultron.ai.data.prefs

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SecureSettingsSnapshot(
    val hasGeminiKey: Boolean = false,
    val hasGoldApiKey: Boolean = false,
    val digiGoldGrams: Double = 0.0,
    val famPayBalanceInr: Double? = null,
    val famPayLastUpdated: Long = 0L,
    val famPayLastSource: String = "",
    val voiceRepliesEnabled: Boolean = true
)

class SecurePrefsManager(context: Context) {

    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        EncryptedSharedPreferences.create(
            context.applicationContext,
            PREFS_FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (_: Exception) {
        context.applicationContext.getSharedPreferences(PREFS_FILE + "_fallback", Context.MODE_PRIVATE)
    }

    private val _snapshot = MutableStateFlow(readSnapshot())
    val snapshot: StateFlow<SecureSettingsSnapshot> = _snapshot.asStateFlow()

    private fun readSnapshot(): SecureSettingsSnapshot {
        val balanceStr = prefs.getString(KEY_FAMPAY_BALANCE, null)
        return SecureSettingsSnapshot(
            hasGeminiKey = !prefs.getString(KEY_GEMINI_API_KEY, "").isNullOrBlank(),
            hasGoldApiKey = !prefs.getString(KEY_GOLD_API_KEY, "").isNullOrBlank(),
            digiGoldGrams = prefs.getString(KEY_DIGIGOLD_GRAMS, "0.0")?.toDoubleOrNull() ?: 0.0,
            famPayBalanceInr = balanceStr?.toDoubleOrNull(),
            famPayLastUpdated = prefs.getLong(KEY_FAMPAY_UPDATED, 0L),
            famPayLastSource = prefs.getString(KEY_FAMPAY_SOURCE, "") ?: "",
            voiceRepliesEnabled = prefs.getBoolean(KEY_VOICE_REPLIES, true)
        )
    }

    fun getGeminiApiKey(): String = prefs.getString(KEY_GEMINI_API_KEY, "")?.trim() ?: ""

    fun saveGeminiApiKey(key: String) {
        prefs.edit().putString(KEY_GEMINI_API_KEY, key.trim()).apply()
        _snapshot.value = readSnapshot()
    }

    fun getGoldApiKey(): String = prefs.getString(KEY_GOLD_API_KEY, "")?.trim() ?: ""

    fun saveGoldApiKey(key: String) {
        prefs.edit().putString(KEY_GOLD_API_KEY, key.trim()).apply()
        _snapshot.value = readSnapshot()
    }

    fun getDigiGoldGrams(): Double =
        prefs.getString(KEY_DIGIGOLD_GRAMS, "0.0")?.toDoubleOrNull() ?: 0.0

    fun saveDigiGoldGrams(grams: Double) {
        val safeGrams = grams.coerceAtLeast(0.0)
        prefs.edit().putString(KEY_DIGIGOLD_GRAMS, safeGrams.toString()).apply()
        _snapshot.value = readSnapshot()
    }

    fun getFamPayBalance(): Double? =
        prefs.getString(KEY_FAMPAY_BALANCE, null)?.toDoubleOrNull()

    fun getFamPayLastUpdated(): Long = prefs.getLong(KEY_FAMPAY_UPDATED, 0L)

    fun saveFamPayBalance(balanceInr: Double, source: String) {
        prefs.edit()
            .putString(KEY_FAMPAY_BALANCE, balanceInr.toString())
            .putLong(KEY_FAMPAY_UPDATED, System.currentTimeMillis())
            .putString(KEY_FAMPAY_SOURCE, source)
            .apply()
        _snapshot.value = readSnapshot()
    }

    fun isVoiceRepliesEnabled(): Boolean = prefs.getBoolean(KEY_VOICE_REPLIES, true)

    fun setVoiceRepliesEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VOICE_REPLIES, enabled).apply()
        _snapshot.value = readSnapshot()
    }

    companion object {
        private const val PREFS_FILE = "ultron_encrypted_vault"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GOLD_API_KEY = "gold_api_key"
        private const val KEY_DIGIGOLD_GRAMS = "digigold_grams"
        private const val KEY_FAMPAY_BALANCE = "fampay_balance_inr"
        private const val KEY_FAMPAY_UPDATED = "fampay_last_updated"
        private const val KEY_FAMPAY_SOURCE = "fampay_last_source"
        private const val KEY_VOICE_REPLIES = "voice_replies_enabled"
    }
}
