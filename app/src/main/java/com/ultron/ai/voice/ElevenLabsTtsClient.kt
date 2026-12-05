package com.ultron.ai.voice

import com.ultron.ai.data.prefs.SecurePrefsManager
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class UltronVoiceLanguage(
    val code: String,
    val displayName: String,
    val androidLocale: Locale
) {
    ENGLISH("en", "English", Locale.US),
    HINDI("hi", "Hindi", Locale("hi", "IN")),
    GUJARATI("gu", "Gujarati", Locale("gu", "IN"))
}

class ElevenLabsTtsClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {

    fun detectLanguage(text: String, preferredMode: String): UltronVoiceLanguage {
        return when (preferredMode) {
            SecurePrefsManager.LANG_EN -> UltronVoiceLanguage.ENGLISH
            SecurePrefsManager.LANG_HI -> UltronVoiceLanguage.HINDI
            SecurePrefsManager.LANG_GU -> UltronVoiceLanguage.GUJARATI
            else -> detectFromText(text)
        }
    }

    private fun detectFromText(text: String): UltronVoiceLanguage {
        var gujaratiChars = 0
        var hindiChars = 0

        for (ch in text) {
            when (ch.code) {
                in 0x0A80..0x0AFF -> gujaratiChars++
                in 0x0900..0x097F -> hindiChars++
            }
        }

        if (gujaratiChars > 0 && gujaratiChars >= hindiChars) {
            return UltronVoiceLanguage.GUJARATI
        }
        if (hindiChars > 0) {
            return UltronVoiceLanguage.HINDI
        }

        val tokens = text.lowercase(Locale.US)
            .split(Regex("[^a-z]+"))
            .filter { it.isNotBlank() }
            .toSet()

        if (tokens.any { it in GUJARATI_ROMAN_HINTS }) {
            return UltronVoiceLanguage.GUJARATI
        }
        if (tokens.any { it in HINDI_ROMAN_HINTS }) {
            return UltronVoiceLanguage.HINDI
        }
        return UltronVoiceLanguage.ENGLISH
    }

    fun resolveVoiceId(language: UltronVoiceLanguage, prefs: SecurePrefsManager): String {
        val raw = when (language) {
            UltronVoiceLanguage.ENGLISH -> prefs.getElevenVoiceEn()
            UltronVoiceLanguage.HINDI -> prefs.getElevenVoiceHi()
            UltronVoiceLanguage.GUJARATI -> prefs.getElevenVoiceGu()
        }
        return if (VOICE_ID_PATTERN.matches(raw)) {
            raw
        } else {
            when (language) {
                UltronVoiceLanguage.ENGLISH -> SecurePrefsManager.DEFAULT_ELEVEN_VOICE_EN
                UltronVoiceLanguage.HINDI -> SecurePrefsManager.DEFAULT_ELEVEN_VOICE_HI
                UltronVoiceLanguage.GUJARATI -> SecurePrefsManager.DEFAULT_ELEVEN_VOICE_GU
            }
        }
    }

    fun synthesizeToFile(
        apiKey: String,
        text: String,
        voiceId: String,
        language: UltronVoiceLanguage,
        outputFile: File
    ): Result<File> = runCatching {
        require(apiKey.isNotBlank()) { "ElevenLabs API key not configured." }
        require(VOICE_ID_PATTERN.matches(voiceId)) { "Invalid ElevenLabs Voice ID." }

        val modelsToTry = if (language == UltronVoiceLanguage.GUJARATI) {
            listOf(MODEL_ELEVEN_V3)
        } else {
            listOf(MODEL_ELEVEN_V3, MODEL_MULTILINGUAL_V2)
        }

        var lastError = "ElevenLabs synthesis failed."
        for (modelId in modelsToTry) {
            val attempt = requestAudio(
                apiKey = apiKey,
                voiceId = voiceId,
                modelId = modelId,
                language = language,
                text = text,
                outputFile = outputFile
            )
            if (attempt.isSuccess) {
                return@runCatching attempt.getOrThrow()
            }
            val code = attempt.exceptionOrNull()?.message.orEmpty()
            lastError = code
            val retryableModelError = code.contains("(400)") || code.contains("(404)") || code.contains("(422)")
            if (!retryableModelError) {
                error(lastError)
            }
        }
        error(lastError)
    }

    private fun requestAudio(
        apiKey: String,
        voiceId: String,
        modelId: String,
        language: UltronVoiceLanguage,
        text: String,
        outputFile: File
    ): Result<File> = runCatching {
        val voiceSettings = JSONObject()
            .put("stability", 0.5)
            .put("similarity_boost", 0.78)
            .put("style", 0.15)
            .put("use_speaker_boost", true)

        val payload = JSONObject()
            .put("text", text)
            .put("model_id", modelId)
            .put("voice_settings", voiceSettings)

        if (modelId == MODEL_ELEVEN_V3) {
            payload.put("language_code", language.code)
        }

        val request = Request.Builder()
            .url("https://api.elevenlabs.io/v1/text-to-speech/$voiceId")
            .header("xi-api-key", apiKey)
            .header("Accept", "audio/mpeg")
            .header("Content-Type", "application/json")
            .post(payload.toString().toByteArray(Charsets.UTF_8).toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val errBody = response.body?.string().orEmpty()
                val detail = extractErrorMessage(errBody)
                error("ElevenLabs (${response.code}): ${detail.ifBlank { "TTS request rejected." }}")
            }
            val bytes = response.body?.bytes() ?: error("ElevenLabs returned empty audio stream.")
            if (bytes.isEmpty()) error("ElevenLabs returned empty audio stream.")
            outputFile.parentFile?.mkdirs()
            outputFile.writeBytes(bytes)
            outputFile
        }
    }

    private fun extractErrorMessage(raw: String): String {
        return try {
            val json = JSONObject(raw)
            val detail = json.opt("detail")
            when (detail) {
                is JSONObject -> detail.optString("message", detail.optString("status", ""))
                is String -> detail
                else -> json.optString("message", "")
            }
        } catch (_: Exception) {
            ""
        }
    }

    companion object {
        private const val MODEL_ELEVEN_V3 = "eleven_v3"
        private const val MODEL_MULTILINGUAL_V2 = "eleven_multilingual_v2"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val VOICE_ID_PATTERN = Regex("^[a-zA-Z0-9_-]{6,64}$")

        private val GUJARATI_ROMAN_HINTS = setOf(
            "kem", "chho", "majama", "tamaro", "maru", "tamne", "mane", "gujarati", "aavjo", "su", "shu"
        )
        private val HINDI_ROMAN_HINTS = setOf(
            "namaste", "kaise", "kya", "mera", "tumhara", "bhai", "accha", "theek", "karo", "batao", "hindi"
        )
    }
}
