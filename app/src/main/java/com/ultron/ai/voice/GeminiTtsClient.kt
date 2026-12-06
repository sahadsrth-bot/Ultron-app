package com.ultron.ai.voice

import android.util.Base64
import com.ultron.ai.data.prefs.SecurePrefsManager
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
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

data class GeminiPrebuiltVoice(
    val name: String,
    val tone: String
)

data class GeminiVoiceRecommendation(
    val voiceName: String,
    val badge: String,
    val reason: String
)

class GeminiTtsClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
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

    fun resolveVoiceName(language: UltronVoiceLanguage, prefs: SecurePrefsManager): String {
        val raw = when (language) {
            UltronVoiceLanguage.ENGLISH -> prefs.getGeminiVoiceEn()
            UltronVoiceLanguage.HINDI -> prefs.getGeminiVoiceHi()
            UltronVoiceLanguage.GUJARATI -> prefs.getGeminiVoiceGu()
        }
        return VALID_VOICE_NAMES[raw.lowercase(Locale.US)] ?: when (language) {
            UltronVoiceLanguage.ENGLISH -> SecurePrefsManager.DEFAULT_GEMINI_VOICE_EN
            UltronVoiceLanguage.HINDI -> SecurePrefsManager.DEFAULT_GEMINI_VOICE_HI
            UltronVoiceLanguage.GUJARATI -> SecurePrefsManager.DEFAULT_GEMINI_VOICE_GU
        }
    }

    fun synthesizeToFile(
        apiKey: String,
        text: String,
        voiceName: String,
        outputFile: File
    ): Result<File> = runCatching {
        require(apiKey.isNotBlank()) { "Gemini API key not configured." }
        val safeVoice = VALID_VOICE_NAMES[voiceName.trim().lowercase(Locale.US)]
            ?: error("Unsupported Gemini voice: $voiceName")

        var lastError = "Gemini TTS synthesis failed."
        for (modelId in MODEL_CANDIDATES) {
            val attempt = requestAudio(
                apiKey = apiKey,
                modelId = modelId,
                voiceName = safeVoice,
                text = text,
                outputFile = outputFile
            )
            if (attempt.isSuccess) {
                return@runCatching attempt.getOrThrow()
            }
            val msg = attempt.exceptionOrNull()?.message.orEmpty()
            lastError = msg
            val retryableModelError = msg.contains("(400)") || msg.contains("(404)")
            if (!retryableModelError) {
                error(lastError)
            }
        }
        error(lastError)
    }

    private fun requestAudio(
        apiKey: String,
        modelId: String,
        voiceName: String,
        text: String,
        outputFile: File
    ): Result<File> = runCatching {
        val speechConfig = JSONObject().put(
            "voiceConfig",
            JSONObject().put(
                "prebuiltVoiceConfig",
                JSONObject().put("voiceName", voiceName)
            )
        )

        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", text)))
                )
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put("speechConfig", speechConfig)
            )

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent")
            .header("Content-Type", "application/json")
            .header("x-goog-api-key", apiKey)
            .post(payload.toString().toByteArray(Charsets.UTF_8).toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = extractErrorMessage(rawBody)
                error("Gemini TTS (${response.code}): ${detail.ifBlank { "TTS request rejected." }}")
            }

            val json = JSONObject(rawBody)
            val parts = json.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?: error("Gemini TTS returned no audio content.")

            var base64Audio: String? = null
            var mimeType = ""
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val inlineData = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data")
                if (inlineData != null) {
                    val data = inlineData.optString("data", "")
                    if (data.isNotBlank()) {
                        base64Audio = data
                        mimeType = inlineData.optString("mimeType", inlineData.optString("mime_type", ""))
                        break
                    }
                }
            }

            val encoded = base64Audio ?: error("Gemini TTS returned empty audio stream.")
            val rawBytes = Base64.decode(encoded, Base64.DEFAULT)
            if (rawBytes.isEmpty()) error("Gemini TTS returned empty audio stream.")

            val wavBytes = ensureWavContainer(rawBytes, mimeType)
            outputFile.parentFile?.mkdirs()
            outputFile.writeBytes(wavBytes)
            outputFile
        }
    }

    private fun ensureWavContainer(bytes: ByteArray, mimeType: String): ByteArray {
        val hasRiffHeader = bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        if (hasRiffHeader || mimeType.contains("wav", ignoreCase = true)) {
            return bytes
        }

        val sampleRate = Regex("rate=(\\d+)").find(mimeType)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 24000
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val dataSize = bytes.size
        val chunkSize = 36 + dataSize

        val out = ByteArrayOutputStream(44 + dataSize)
        out.write(byteArrayOf('R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte()))
        out.write(intToLittleEndian(chunkSize))
        out.write(byteArrayOf('W'.code.toByte(), 'A'.code.toByte(), 'V'.code.toByte(), 'E'.code.toByte()))
        out.write(byteArrayOf('f'.code.toByte(), 'm'.code.toByte(), 't'.code.toByte(), ' '.code.toByte()))
        out.write(intToLittleEndian(16))
        out.write(shortToLittleEndian(1))
        out.write(shortToLittleEndian(channels))
        out.write(intToLittleEndian(sampleRate))
        out.write(intToLittleEndian(byteRate))
        out.write(shortToLittleEndian(blockAlign))
        out.write(shortToLittleEndian(bitsPerSample))
        out.write(byteArrayOf('d'.code.toByte(), 'a'.code.toByte(), 't'.code.toByte(), 'a'.code.toByte()))
        out.write(intToLittleEndian(dataSize))
        out.write(bytes)
        return out.toByteArray()
    }

    private fun intToLittleEndian(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 24) and 0xFF).toByte()
    )

    private fun shortToLittleEndian(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte()
    )

    private fun extractErrorMessage(raw: String): String {
        return try {
            JSONObject(raw).optJSONObject("error")?.optString("message", "").orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    companion object {
        private val MODEL_CANDIDATES = listOf(
            "gemini-3.8-flash-lite-tts",
            "gemini-3.8-flash-tts",
            "gemini-2.5-flash-preview-tts"
        )
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        val ALL_GEMINI_VOICES: List<GeminiPrebuiltVoice> = listOf(
            GeminiPrebuiltVoice("Zephyr", "Bright"),
            GeminiPrebuiltVoice("Puck", "Upbeat"),
            GeminiPrebuiltVoice("Charon", "Informative"),
            GeminiPrebuiltVoice("Kore", "Firm"),
            GeminiPrebuiltVoice("Fenrir", "Excitable"),
            GeminiPrebuiltVoice("Leda", "Youthful"),
            GeminiPrebuiltVoice("Orus", "Firm"),
            GeminiPrebuiltVoice("Aoede", "Breezy"),
            GeminiPrebuiltVoice("Callirrhoe", "Easy-going"),
            GeminiPrebuiltVoice("Autonoe", "Bright"),
            GeminiPrebuiltVoice("Enceladus", "Breathy"),
            GeminiPrebuiltVoice("Iapetus", "Clear"),
            GeminiPrebuiltVoice("Umbriel", "Easy-going"),
            GeminiPrebuiltVoice("Algieba", "Smooth"),
            GeminiPrebuiltVoice("Despina", "Smooth"),
            GeminiPrebuiltVoice("Erinome", "Clear"),
            GeminiPrebuiltVoice("Algenib", "Gravelly"),
            GeminiPrebuiltVoice("Rasalgethi", "Informative"),
            GeminiPrebuiltVoice("Laomedeia", "Upbeat"),
            GeminiPrebuiltVoice("Achernar", "Soft"),
            GeminiPrebuiltVoice("Alnilam", "Firm"),
            GeminiPrebuiltVoice("Schedar", "Even"),
            GeminiPrebuiltVoice("Gacrux", "Mature"),
            GeminiPrebuiltVoice("Pulcherrima", "Forward"),
            GeminiPrebuiltVoice("Achird", "Friendly"),
            GeminiPrebuiltVoice("Zubenelgenubi", "Casual"),
            GeminiPrebuiltVoice("Vindemiatrix", "Gentle"),
            GeminiPrebuiltVoice("Sadachbia", "Lively"),
            GeminiPrebuiltVoice("Sadaltager", "Knowledgeable"),
            GeminiPrebuiltVoice("Sulafat", "Warm")
        )

        private val VALID_VOICE_NAMES: Map<String, String> =
            ALL_GEMINI_VOICES.associate { it.name.lowercase(Locale.US) to it.name }

        val RECOMMENDED_VOICES_BY_LANG: Map<String, List<GeminiVoiceRecommendation>> = mapOf(
            SecurePrefsManager.LANG_EN to listOf(
                GeminiVoiceRecommendation("Charon", "Best EN", "Crisp informative Ultron tone"),
                GeminiVoiceRecommendation("Kore", "Firm", "Balanced high-clarity English"),
                GeminiVoiceRecommendation("Fenrir", "Dynamic", "High-energy command presence")
            ),
            SecurePrefsManager.LANG_HI to listOf(
                GeminiVoiceRecommendation("Orus", "Best HI", "Strong clear Devanagari articulation"),
                GeminiVoiceRecommendation("Sadaltager", "Natural", "Knowledgeable conversational Hindi"),
                GeminiVoiceRecommendation("Sulafat", "Warm", "Friendly natural Hindi flow")
            ),
            SecurePrefsManager.LANG_GU to listOf(
                GeminiVoiceRecommendation("Sadaltager", "Best GU", "Clear, natural Gujarati cadence"),
                GeminiVoiceRecommendation("Sulafat", "Warm", "Expressive everyday Gujarati"),
                GeminiVoiceRecommendation("Iapetus", "Clear", "Crisp pronunciation & pacing")
            )
        )

        private val GUJARATI_ROMAN_HINTS = setOf(
            "kem", "chho", "majama", "tamaro", "maru", "tamne", "mane", "gujarati", "aavjo", "su", "shu"
        )
        private val HINDI_ROMAN_HINTS = setOf(
            "namaste", "kaise", "kya", "mera", "tumhara", "bhai", "accha", "theek", "karo", "batao", "hindi"
        )
    }
}
