package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

data class VoiceEngineState(
    val isListening: Boolean = false,
    val isOnDeviceSupported: Boolean = false,
    val isRecognitionAvailable: Boolean = false,
    val selectedLanguageTag: String = "mg-MG",
    val rmsLevel: Float = 0f,
    val partialText: String = "",
    val lastRawTranscript: String = "",
    val statusMessage: String? = null,
    val ttsReady: Boolean = false
)

class OfflineVoiceEngine(
    private val context: Context,
    private val onFinalSpoken: (String) -> Unit
) {
    private val _state = MutableStateFlow(
        VoiceEngineState(
            isOnDeviceSupported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
            } else {
                false
            },
            isRecognitionAvailable = SpeechRecognizer.isRecognitionAvailable(context)
        )
    )
    val state: StateFlow<VoiceEngineState> = _state.asStateFlow()

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val mgLocale = Locale.Builder().setLanguage("mg").setRegion("MG").build()
                val res = tts?.isLanguageAvailable(mgLocale) ?: TextToSpeech.LANG_NOT_SUPPORTED
                if (res >= TextToSpeech.LANG_AVAILABLE) {
                    tts?.language = mgLocale
                } else {
                    tts?.language = Locale.FRENCH
                }
                _state.update { it.copy(ttsReady = true) }
            }
        }
    }

    fun setLanguageTag(tag: String) {
        _state.update { it.copy(selectedLanguageTag = tag, statusMessage = null) }
    }

    fun startListening() {
        val current = _state.value
        if (current.isListening) {
            stopListening()
            return
        }

        val recognizer = createRecognizer()
        if (recognizer == null) {
            _state.update {
                it.copy(
                    isListening = false,
                    statusMessage = "Aucun module vocal hors-ligne détecté sur cet appareil. Tapez ou générez du texte ci-dessous."
                )
            }
            return
        }

        speechRecognizer?.destroy()
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _state.update {
                    it.copy(
                        isListening = true,
                        partialText = "",
                        rmsLevel = 0f,
                        statusMessage = "Parlez maintenant (${it.selectedLanguageTag})…"
                    )
                }
            }

            override fun onBeginningOfSpeech() = Unit

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                _state.update { it.copy(rmsLevel = normalized) }
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                _state.update { it.copy(isListening = false, rmsLevel = 0f) }
            }

            override fun onError(error: Int) {
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "Aucune parole reconnue. Essayez en Français (fr-FR) ou parlez plus près."
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Silence détecté, réessayez."
                    SpeechRecognizer.ERROR_AUDIO -> "Erreur microphone."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Permission microphone requise."
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                        "Pack hors-ligne absent pour cette langue. Essayez fr-FR ou utilisez le générateur Malagasy."
                    else -> "Reconnaissance vocale hors-ligne indisponible (code $error)."
                }
                _state.update {
                    it.copy(isListening = false, rmsLevel = 0f, statusMessage = msg)
                }
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val best = matches?.firstOrNull().orEmpty().trim()
                _state.update {
                    it.copy(
                        isListening = false,
                        rmsLevel = 0f,
                        partialText = "",
                        lastRawTranscript = best,
                        statusMessage = if (best.isBlank()) "Aucun mot capté" else "Voix captée : \"$best\""
                    )
                }
                if (best.isNotBlank()) {
                    onFinalSpoken(best)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (partial.isNotBlank()) {
                    _state.update { it.copy(partialText = partial) }
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, current.selectedLanguageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }

        try {
            _state.update { it.copy(isListening = true, statusMessage = "Activation du micro hors-ligne…") }
            recognizer.startListening(intent)
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    isListening = false,
                    statusMessage = e.message ?: "Impossible de démarrer la reconnaissance vocale"
                )
            }
        }
    }

    fun stopListening() {
        runCatching { speechRecognizer?.stopListening() }
        _state.update { it.copy(isListening = false, rmsLevel = 0f) }
    }

    fun speak(text: String) {
        if (!_state.value.ttsReady || text.isBlank()) return
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "signmada_offline_tts")
    }

    private fun createRecognizer(): SpeechRecognizer? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
        ) {
            return runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull()
        }
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            return runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        }
        return null
    }

    fun release() {
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
    }
}
