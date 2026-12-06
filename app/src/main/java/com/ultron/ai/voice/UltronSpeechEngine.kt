package com.ultron.ai.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.ultron.ai.core.CoreActivityState
import com.ultron.ai.core.UltronRuntimeState
import com.ultron.ai.data.prefs.SecurePrefsManager
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UltronVoiceOption(
    val name: String,
    val label: String,
    val localeTag: String,
    val isNetwork: Boolean
)

class UltronSpeechEngine(
    private val context: Context,
    private val prefs: SecurePrefsManager,
    private val geminiTtsClient: GeminiTtsClient = GeminiTtsClient()
) : TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tts: TextToSpeech? = null
    private var mediaPlayer: MediaPlayer? = null
    private var playbackJob: Job? = null
    @Volatile private var ttsReady = false
    private var activeRecognizer: SpeechRecognizer? = null

    private val _availableVoices = MutableStateFlow<List<UltronVoiceOption>>(emptyList())
    val availableVoices: StateFlow<List<UltronVoiceOption>> = _availableVoices.asStateFlow()

    private val _lastVoiceError = MutableStateFlow<String?>(null)
    val lastVoiceError: StateFlow<String?> = _lastVoiceError.asStateFlow()

    init {
        mainHandler.post {
            tts = TextToSpeech(context.applicationContext, this)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.apply {
                setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        UltronRuntimeState.setCoreState(CoreActivityState.SPEAKING)
                    }

                    override fun onDone(utteranceId: String?) {
                        UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
                    }
                })
            }
            ttsReady = true
            refreshVoicesOnMain()
            applyConfigOnMain()
        }
    }

    fun refreshAvailableVoices() {
        mainHandler.post {
            if (ttsReady) {
                refreshVoicesOnMain()
            }
        }
    }

    fun applyVoiceConfig() {
        mainHandler.post {
            if (ttsReady) {
                applyConfigOnMain()
            }
        }
    }

    private fun refreshVoicesOnMain() {
        val engine = tts ?: return
        val voices = runCatching { engine.voices }.getOrNull().orEmpty()
        val deviceLang = Locale.getDefault().language
        val options = voices
            .asSequence()
            .filter { voice ->
                val features = runCatching { voice.features }.getOrNull()
                val notInstalled = features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true
                val lang = voice.locale?.language.orEmpty()
                !notInstalled && (lang.equals("en", ignoreCase = true) || lang.equals(deviceLang, ignoreCase = true))
            }
            .sortedWith(
                compareBy<Voice> { it.isNetworkConnectionRequired }
                    .thenByDescending { it.locale?.language.equals("en", ignoreCase = true) }
                    .thenBy { it.locale?.toLanguageTag().orEmpty() }
                    .thenBy { it.name }
            )
            .map { voice ->
                val localeTag = voice.locale?.toLanguageTag().orEmpty().ifBlank { "en-US" }
                UltronVoiceOption(
                    name = voice.name,
                    label = formatVoiceLabel(voice, localeTag),
                    localeTag = localeTag,
                    isNetwork = voice.isNetworkConnectionRequired
                )
            }
            .distinctBy { it.name }
            .toList()
        _availableVoices.value = options
    }

    private fun formatVoiceLabel(voice: Voice, localeTag: String): String {
        val ignored = setOf(
            "en", "us", "gb", "uk", "in", "au", "ca", "x", "local", "network", "language", "default"
        )
        val codeToken = voice.name
            .split('-', '_')
            .firstOrNull { token ->
                token.isNotBlank() && token.lowercase(Locale.US) !in ignored
            }
            ?.uppercase(Locale.US)
            ?: "VOICE"
        val mode = if (voice.isNetworkConnectionRequired) "Net" else "Local"
        return "$localeTag • $codeToken ($mode)"
    }

    private fun applyConfigOnMain(targetLanguage: UltronVoiceLanguage = UltronVoiceLanguage.ENGLISH) {
        val engine = tts ?: return
        engine.setPitch(prefs.getVoicePitch())
        engine.setSpeechRate(prefs.getVoiceSpeed())

        val voices = runCatching { engine.voices }.getOrNull().orEmpty()
        val selectedName = prefs.getSelectedVoiceName()
        val chosenVoice = if (targetLanguage != UltronVoiceLanguage.ENGLISH) {
            voices.firstOrNull {
                it.locale?.language.equals(targetLanguage.code, ignoreCase = true) &&
                    !it.isNetworkConnectionRequired
            } ?: voices.firstOrNull {
                it.locale?.language.equals(targetLanguage.code, ignoreCase = true)
            }
        } else if (selectedName.isNotBlank()) {
            voices.firstOrNull { it.name == selectedName }
        } else {
            voices.firstOrNull {
                it.name.contains("tpd", ignoreCase = true) && !it.isNetworkConnectionRequired
            } ?: voices.firstOrNull {
                it.name.contains("iom", ignoreCase = true) && !it.isNetworkConnectionRequired
            }
        }

        if (chosenVoice != null) {
            runCatching { engine.voice = chosenVoice }
        } else {
            engine.language = targetLanguage.androidLocale
        }
    }

    fun speak(text: String) {
        if (!prefs.isVoiceRepliesEnabled() || text.isBlank()) return
        speakInternal(text = text, forceLanguage = null)
    }

    fun previewVoice(
        sampleText: String = "Ultron voice calibration active. All systems operational.",
        forceLanguage: UltronVoiceLanguage? = null,
        overrideVoiceName: String? = null
    ) {
        if (sampleText.isBlank()) return
        speakInternal(text = sampleText, forceLanguage = forceLanguage, overrideVoiceName = overrideVoiceName)
    }

    fun clearVoiceError() {
        _lastVoiceError.value = null
    }

    private fun speakInternal(
        text: String,
        forceLanguage: UltronVoiceLanguage?,
        overrideVoiceName: String? = null
    ) {
        stopSpeakingInternal(resetStateToIdle = false)

        val targetLang = forceLanguage ?: geminiTtsClient.detectLanguage(text, prefs.getVoiceLanguageMode())
        val geminiKey = prefs.getGeminiApiKey()

        if (prefs.isGeminiTtsEnabled() && geminiKey.isNotBlank()) {
            val voiceName = overrideVoiceName?.takeIf { it.isNotBlank() }
                ?: geminiTtsClient.resolveVoiceName(targetLang, prefs)
            UltronRuntimeState.setCoreState(CoreActivityState.THINKING)
            playbackJob = engineScope.launch {
                val outFile = File(context.cacheDir, "ultron_tts_current.wav")
                val result = geminiTtsClient.synthesizeToFile(
                    apiKey = geminiKey,
                    text = text,
                    voiceName = voiceName,
                    outputFile = outFile
                )
                result.onSuccess { audioFile ->
                    withContext(Dispatchers.Main) {
                        playAudioFileOnMain(audioFile)
                    }
                }.onFailure { err ->
                    _lastVoiceError.value = err.message ?: "Gemini voice failed, using device TTS."
                    speakWithAndroidTts(text, targetLang)
                }
            }
        } else {
            speakWithAndroidTts(text, targetLang)
        }
    }

    private fun playAudioFileOnMain(audioFile: File) {
        releaseMediaPlayerOnMain()
        val player = MediaPlayer()
        mediaPlayer = player
        runCatching {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            player.setDataSource(audioFile.absolutePath)
            player.prepare()
            val speed = prefs.getVoiceSpeed()
            if (abs(speed - 1.0f) > 0.03f) {
                runCatching {
                    player.playbackParams = player.playbackParams.setSpeed(speed.coerceIn(0.70f, 1.40f))
                }
            }
            player.setOnCompletionListener {
                releaseMediaPlayerOnMain()
                UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
            }
            player.setOnErrorListener { _, _, _ ->
                releaseMediaPlayerOnMain()
                UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
                true
            }
            UltronRuntimeState.setCoreState(CoreActivityState.SPEAKING)
            player.start()
        }.onFailure { err ->
            releaseMediaPlayerOnMain()
            UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
            _lastVoiceError.value = err.message ?: "Audio playback failed."
        }
    }

    private fun speakWithAndroidTts(text: String, targetLang: UltronVoiceLanguage) {
        mainHandler.post {
            if (!ttsReady) {
                UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
                return@post
            }
            applyConfigOnMain(targetLang)
            val utteranceId = UUID.randomUUID().toString()
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }
    }

    fun stopSpeaking() {
        stopSpeakingInternal(resetStateToIdle = true)
    }

    private fun stopSpeakingInternal(resetStateToIdle: Boolean) {
        playbackJob?.cancel()
        playbackJob = null
        mainHandler.post {
            releaseMediaPlayerOnMain()
            tts?.stop()
            if (resetStateToIdle && UltronRuntimeState.coreState.value == CoreActivityState.SPEAKING) {
                UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
            }
        }
    }

    private fun releaseMediaPlayerOnMain() {
        mediaPlayer?.let { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
            }
            runCatching { mp.release() }
        }
        mediaPlayer = null
    }

    fun startListening(
        onPartial: (String) -> Unit = {},
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
                onError("Speech recognition service unavailable on this device.")
                return@post
            }

            stopSpeaking()
            destroyRecognizerOnMain()

            val recognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
            activeRecognizer = recognizer
            UltronRuntimeState.setCoreState(CoreActivityState.LISTENING)

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!partial.isNullOrBlank()) {
                        onPartial(partial)
                    }
                }

                override fun onResults(results: Bundle?) {
                    val transcript = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    destroyRecognizerOnMain()
                    if (transcript.isNotEmpty()) {
                        UltronRuntimeState.setCoreState(CoreActivityState.THINKING)
                        onResult(transcript)
                    } else {
                        UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
                        onError("No speech detected.")
                    }
                }

                override fun onError(error: Int) {
                    destroyRecognizerOnMain()
                    UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
                    onError(mapRecognizerError(error))
                }
            })

            val recognizerLang = when (prefs.getVoiceLanguageMode()) {
                SecurePrefsManager.LANG_EN -> "en-US"
                SecurePrefsManager.LANG_HI -> "hi-IN"
                SecurePrefsManager.LANG_GU -> "gu-IN"
                else -> Locale.getDefault().toLanguageTag()
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, recognizerLang)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            recognizer.startListening(intent)
        }
    }

    fun cancelListening() {
        mainHandler.post {
            destroyRecognizerOnMain()
            if (UltronRuntimeState.coreState.value == CoreActivityState.LISTENING) {
                UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
            }
        }
    }

    private fun destroyRecognizerOnMain() {
        activeRecognizer?.let {
            runCatching { it.cancel() }
            runCatching { it.destroy() }
        }
        activeRecognizer = null
    }

    private fun mapRecognizerError(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "Microphone audio error."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech network timeout."
        SpeechRecognizer.ERROR_NO_MATCH -> "Could not recognize speech."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out."
        else -> "Voice input error ($code)."
    }

    fun shutdown() {
        playbackJob?.cancel()
        playbackJob = null
        engineScope.cancel()
        mainHandler.post {
            destroyRecognizerOnMain()
            releaseMediaPlayerOnMain()
            tts?.stop()
            tts?.shutdown()
            tts = null
            ttsReady = false
        }
    }
}
