package com.ultron.ai.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.ultron.ai.core.CoreActivityState
import com.ultron.ai.core.UltronRuntimeState
import com.ultron.ai.data.prefs.SecurePrefsManager
import java.util.Locale
import java.util.UUID

class UltronSpeechEngine(
    private val context: Context,
    private val prefs: SecurePrefsManager
) : TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    private var activeRecognizer: SpeechRecognizer? = null

    init {
        mainHandler.post {
            tts = TextToSpeech(context.applicationContext, this)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.apply {
                language = Locale.US
                setPitch(0.75f)
                setSpeechRate(0.96f)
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
        }
    }

    fun speak(text: String) {
        if (!prefs.isVoiceRepliesEnabled() || text.isBlank()) return
        mainHandler.post {
            if (!ttsReady) return@post
            val utteranceId = UUID.randomUUID().toString()
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }
    }

    fun stopSpeaking() {
        mainHandler.post {
            tts?.stop()
            if (UltronRuntimeState.coreState.value == CoreActivityState.SPEAKING) {
                UltronRuntimeState.setCoreState(CoreActivityState.IDLE)
            }
        }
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

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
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
        mainHandler.post {
            destroyRecognizerOnMain()
            tts?.stop()
            tts?.shutdown()
            tts = null
            ttsReady = false
        }
    }
}
