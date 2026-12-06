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
    val geminiTtsEnabled: Boolean = true,
    val voiceLanguageMode: String = SecurePrefsManager.LANG_AUTO,
    val geminiVoiceEn: String = SecurePrefsManager.DEFAULT_GEMINI_VOICE_EN,
    val geminiVoiceHi: String = SecurePrefsManager.DEFAULT_GEMINI_VOICE_HI,
    val geminiVoiceGu: String = SecurePrefsManager.DEFAULT_GEMINI_VOICE_GU,
    val digiGoldGrams: Double = 0.0,
    val famPayBalanceInr: Double? = null,
    val famPayLastUpdated: Long = 0L,
    val famPayLastSource: String = "",
    val preferredUpiApp: String = "",
    val lastPaymentAlert: String = "",
    val lastPaymentAlertTime: Long = 0L,
    val voiceRepliesEnabled: Boolean = true,
    val voicePitch: Float = 0.78f,
    val voiceSpeed: Float = 0.96f,
    val selectedVoiceName: String = ""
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
            geminiTtsEnabled = isGeminiTtsEnabled(),
            voiceLanguageMode = getVoiceLanguageMode(),
            geminiVoiceEn = getGeminiVoiceEn(),
            geminiVoiceHi = getGeminiVoiceHi(),
            geminiVoiceGu = getGeminiVoiceGu(),
            digiGoldGrams = prefs.getString(KEY_DIGIGOLD_GRAMS, "0.0")?.toDoubleOrNull() ?: 0.0,
            famPayBalanceInr = balanceStr?.toDoubleOrNull(),
            famPayLastUpdated = prefs.getLong(KEY_FAMPAY_UPDATED, 0L),
            famPayLastSource = prefs.getString(KEY_FAMPAY_SOURCE, "") ?: "",
            preferredUpiApp = prefs.getString(KEY_PREFERRED_UPI_APP, "") ?: "",
            lastPaymentAlert = prefs.getString(KEY_LAST_PAYMENT_ALERT, "") ?: "",
            lastPaymentAlertTime = prefs.getLong(KEY_LAST_PAYMENT_ALERT_TIME, 0L),
            voiceRepliesEnabled = prefs.getBoolean(KEY_VOICE_REPLIES, true),
            voicePitch = getVoicePitch(),
            voiceSpeed = getVoiceSpeed(),
            selectedVoiceName = getSelectedVoiceName()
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

    fun isGeminiTtsEnabled(): Boolean = prefs.getBoolean(KEY_GEMINI_TTS_ENABLED, true)

    fun setGeminiTtsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GEMINI_TTS_ENABLED, enabled).apply()
        _snapshot.value = readSnapshot()
    }

    fun getVoiceLanguageMode(): String {
        val raw = prefs.getString(KEY_VOICE_LANG_MODE, LANG_AUTO) ?: LANG_AUTO
        return when (raw) {
            LANG_EN, LANG_HI, LANG_GU -> raw
            else -> LANG_AUTO
        }
    }

    fun saveVoiceLanguageMode(mode: String) {
        val normalized = when (mode) {
            LANG_EN, LANG_HI, LANG_GU -> mode
            else -> LANG_AUTO
        }
        prefs.edit().putString(KEY_VOICE_LANG_MODE, normalized).apply()
        _snapshot.value = readSnapshot()
    }

    fun getGeminiVoiceEn(): String =
        prefs.getString(KEY_GEMINI_VOICE_EN, DEFAULT_GEMINI_VOICE_EN)?.trim().orEmpty()
            .ifBlank { DEFAULT_GEMINI_VOICE_EN }

    fun getGeminiVoiceHi(): String =
        prefs.getString(KEY_GEMINI_VOICE_HI, DEFAULT_GEMINI_VOICE_HI)?.trim().orEmpty()
            .ifBlank { DEFAULT_GEMINI_VOICE_HI }

    fun getGeminiVoiceGu(): String =
        prefs.getString(KEY_GEMINI_VOICE_GU, DEFAULT_GEMINI_VOICE_GU)?.trim().orEmpty()
            .ifBlank { DEFAULT_GEMINI_VOICE_GU }

    fun saveGeminiVoiceForLanguage(langCode: String, voiceName: String) {
        val clean = voiceName.trim()
        if (clean.isBlank()) return
        val editor = prefs.edit()
        when (langCode) {
            LANG_EN -> editor.putString(KEY_GEMINI_VOICE_EN, clean)
            LANG_HI -> editor.putString(KEY_GEMINI_VOICE_HI, clean)
            LANG_GU -> editor.putString(KEY_GEMINI_VOICE_GU, clean)
            else -> {
                editor.putString(KEY_GEMINI_VOICE_EN, clean)
                editor.putString(KEY_GEMINI_VOICE_HI, clean)
                editor.putString(KEY_GEMINI_VOICE_GU, clean)
            }
        }
        editor.apply()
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

    fun getPreferredUpiApp(): String =
        prefs.getString(KEY_PREFERRED_UPI_APP, "")?.trim() ?: ""

    fun savePreferredUpiApp(appPackageOrName: String) {
        prefs.edit().putString(KEY_PREFERRED_UPI_APP, appPackageOrName.trim()).apply()
        _snapshot.value = readSnapshot()
    }

    fun getLastPaymentAlert(): String =
        prefs.getString(KEY_LAST_PAYMENT_ALERT, "")?.trim() ?: ""

    fun getLastPaymentAlertTime(): Long =
        prefs.getLong(KEY_LAST_PAYMENT_ALERT_TIME, 0L)

    fun saveLastPaymentAlert(summary: String) {
        prefs.edit()
            .putString(KEY_LAST_PAYMENT_ALERT, summary.trim().take(220))
            .putLong(KEY_LAST_PAYMENT_ALERT_TIME, System.currentTimeMillis())
            .apply()
        _snapshot.value = readSnapshot()
    }

    fun isVoiceRepliesEnabled(): Boolean = prefs.getBoolean(KEY_VOICE_REPLIES, true)

    fun setVoiceRepliesEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VOICE_REPLIES, enabled).apply()
        _snapshot.value = readSnapshot()
    }

    fun getVoicePitch(): Float = prefs.getFloat(KEY_VOICE_PITCH, 0.78f).coerceIn(0.55f, 1.40f)

    fun saveVoicePitch(pitch: Float) {
        prefs.edit().putFloat(KEY_VOICE_PITCH, pitch.coerceIn(0.55f, 1.40f)).apply()
        _snapshot.value = readSnapshot()
    }

    fun getVoiceSpeed(): Float = prefs.getFloat(KEY_VOICE_SPEED, 0.96f).coerceIn(0.65f, 1.40f)

    fun saveVoiceSpeed(speed: Float) {
        prefs.edit().putFloat(KEY_VOICE_SPEED, speed.coerceIn(0.65f, 1.40f)).apply()
        _snapshot.value = readSnapshot()
    }

    fun getSelectedVoiceName(): String = prefs.getString(KEY_SELECTED_VOICE, "")?.trim() ?: ""

    fun saveSelectedVoiceName(voiceName: String) {
        prefs.edit().putString(KEY_SELECTED_VOICE, voiceName.trim()).apply()
        _snapshot.value = readSnapshot()
    }

    companion object {
        const val LANG_AUTO = "auto"
        const val LANG_EN = "en"
        const val LANG_HI = "hi"
        const val LANG_GU = "gu"

        const val DEFAULT_GEMINI_VOICE_EN = "Charon"
        const val DEFAULT_GEMINI_VOICE_HI = "Orus"
        const val DEFAULT_GEMINI_VOICE_GU = "Sadaltager"

        private const val PREFS_FILE = "ultron_encrypted_vault"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GOLD_API_KEY = "gold_api_key"
        private const val KEY_GEMINI_TTS_ENABLED = "gemini_tts_enabled"
        private const val KEY_VOICE_LANG_MODE = "voice_language_mode"
        private const val KEY_GEMINI_VOICE_EN = "gemini_voice_en"
        private const val KEY_GEMINI_VOICE_HI = "gemini_voice_hi"
        private const val KEY_GEMINI_VOICE_GU = "gemini_voice_gu"
        private const val KEY_DIGIGOLD_GRAMS = "digigold_grams"
        private const val KEY_FAMPAY_BALANCE = "fampay_balance_inr"
        private const val KEY_FAMPAY_UPDATED = "fampay_last_updated"
        private const val KEY_FAMPAY_SOURCE = "fampay_last_source"
        private const val KEY_PREFERRED_UPI_APP = "preferred_upi_app"
        private const val KEY_LAST_PAYMENT_ALERT = "last_payment_alert"
        private const val KEY_LAST_PAYMENT_ALERT_TIME = "last_payment_alert_time"
        private const val KEY_VOICE_REPLIES = "voice_replies_enabled"
        private const val KEY_VOICE_PITCH = "voice_pitch"
        private const val KEY_VOICE_SPEED = "voice_speed"
        private const val KEY_SELECTED_VOICE = "selected_voice_name"
    }
}
