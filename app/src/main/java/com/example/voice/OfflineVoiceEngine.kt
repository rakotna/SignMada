package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

enum class VoiceRecognitionMode(val label: String) {
    WHISPER_HF("Whisper ONNX"),
    OFFLINE("Android")
}

data class VoiceEngineState(
    val recognitionMode: VoiceRecognitionMode = VoiceRecognitionMode.WHISPER_HF,
    val isListening: Boolean = false,
    val isTranscribing: Boolean = false,
    val isDownloadingModel: Boolean = false,
    val downloadProgress: Float = 0f,
    val isWhisperModelDownloaded: Boolean = false,
    val downloadedSizeMb: Long = 0L,
    val recordingSeconds: Int = 0,
    val isHfTokenConfigured: Boolean = false,
    val isOnDeviceSupported: Boolean = false,
    val isRecognitionAvailable: Boolean = false,
    val selectedLanguageTag: String = "mg-MG",
    val rmsLevel: Float = 0f,
    val partialText: String = "",
    val lastRawTranscript: String = "",
    val statusMessage: String? = null,
    val isStatusError: Boolean = false,
    val ttsReady: Boolean = false
)

class OfflineVoiceEngine(
    private val context: Context,
    private val onFinalSpoken: (String) -> Unit
) {
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val micCapture = WhisperHuggingFaceClient(context)
    private val whisperOnnx = WhisperOnnxEngine(context)

    private val _state = MutableStateFlow(
        VoiceEngineState(
            recognitionMode = if (whisperOnnx.isModelDownloaded() || whisperOnnx.isTokenConfigured()) {
                VoiceRecognitionMode.WHISPER_HF
            } else {
                VoiceRecognitionMode.OFFLINE
            },
            isWhisperModelDownloaded = whisperOnnx.isModelDownloaded(),
            downloadedSizeMb = whisperOnnx.getDownloadedSizeMb(),
            isHfTokenConfigured = whisperOnnx.isTokenConfigured(),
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

    fun setRecognitionMode(mode: VoiceRecognitionMode) {
        if (_state.value.isListening) {
            stopListening()
        }
        val downloaded = whisperOnnx.isModelDownloaded()
        val needsToken = mode == VoiceRecognitionMode.WHISPER_HF && !downloaded && !whisperOnnx.isTokenConfigured()
        val status = when {
            needsToken -> "HF_TOKEN absent dans cette build pour télécharger ${WhisperOnnxEngine.MODEL_ID}."
            mode == VoiceRecognitionMode.WHISPER_HF && !downloaded ->
                "Modèle ONNX int8 prêt à être téléchargé depuis votre dépôt privé Hugging Face."
            else -> null
        }
        _state.update {
            it.copy(
                recognitionMode = mode,
                isWhisperModelDownloaded = downloaded,
                downloadedSizeMb = whisperOnnx.getDownloadedSizeMb(),
                statusMessage = status,
                isStatusError = needsToken
            )
        }
    }

    fun setLanguageTag(tag: String) {
        _state.update { it.copy(selectedLanguageTag = tag, statusMessage = null, isStatusError = false) }
    }

    fun downloadWhisperModel() {
        val cur = _state.value
        if (cur.isDownloadingModel || cur.isTranscribing) return
        if (whisperOnnx.isModelDownloaded()) {
            _state.update {
                it.copy(
                    isWhisperModelDownloaded = true,
                    downloadedSizeMb = whisperOnnx.getDownloadedSizeMb(),
                    statusMessage = "Modèle Whisper ONNX int8 déjà prêt hors-ligne.",
                    isStatusError = false
                )
            }
            return
        }

        _state.update {
            it.copy(
                isDownloadingModel = true,
                downloadProgress = 0.02f,
                statusMessage = "Connexion à Hugging Face (${WhisperOnnxEngine.MODEL_ID}/onnx-int8)…",
                isStatusError = false
            )
        }

        engineScope.launch {
            val res = whisperOnnx.downloadModelIfNeeded { stage, progress ->
                _state.update {
                    it.copy(
                        isDownloadingModel = true,
                        downloadProgress = progress,
                        statusMessage = "$stage (${(progress * 100).toInt()} %)",
                        isStatusError = false
                    )
                }
            }
            when (res) {
                is WhisperResult.Success -> _state.update {
                    it.copy(
                        isDownloadingModel = false,
                        downloadProgress = 1f,
                        isWhisperModelDownloaded = whisperOnnx.isModelDownloaded(),
                        downloadedSizeMb = whisperOnnx.getDownloadedSizeMb(),
                        statusMessage = "Whisper ONNX int8 téléchargé ! Fonctionne maintenant 100 % hors-ligne.",
                        isStatusError = false
                    )
                }
                is WhisperResult.Error -> _state.update {
                    it.copy(
                        isDownloadingModel = false,
                        isWhisperModelDownloaded = whisperOnnx.isModelDownloaded(),
                        downloadedSizeMb = whisperOnnx.getDownloadedSizeMb(),
                        statusMessage = res.message,
                        isStatusError = true
                    )
                }
            }
        }
    }

    fun startListening() {
        val current = _state.value
        if (current.isTranscribing || current.isDownloadingModel) return

        if (current.recognitionMode == VoiceRecognitionMode.WHISPER_HF) {
            if (!whisperOnnx.isModelDownloaded()) {
                downloadWhisperModel()
                return
            }
            toggleWhisperListening()
            return
        }

        if (current.isListening) {
            stopListening()
            return
        }

        startOfflineSpeechRecognizer(current)
    }

    private fun toggleWhisperListening() {
        if (micCapture.isRecording()) {
            val (pcm, hasAudio) = micCapture.stopRecordingAndGetPcm()
            submitWhisperPcm(pcm, hasAudio)
            return
        }

        val started = micCapture.startRecording(
            onRms = { level ->
                _state.update { it.copy(rmsLevel = level) }
            },
            onDurationSec = { sec ->
                _state.update { it.copy(recordingSeconds = sec) }
            },
            onAutoStopped = { pcm, hasAudio ->
                engineScope.launch {
                    submitWhisperPcm(pcm, hasAudio)
                }
            },
            onError = { err ->
                _state.update {
                    it.copy(
                        isListening = false,
                        isTranscribing = false,
                        recordingSeconds = 0,
                        rmsLevel = 0f,
                        statusMessage = err,
                        isStatusError = true
                    )
                }
            }
        )
        if (started) {
            _state.update {
                it.copy(
                    isListening = true,
                    recordingSeconds = 0,
                    partialText = "",
                    rmsLevel = 0.08f,
                    statusMessage = "Parlez en Malagasy… (arrêt auto au silence ou appuyez Stop)",
                    isStatusError = false
                )
            }
        }
    }

    private fun submitWhisperPcm(pcmFloat: FloatArray, hasAudio: Boolean) {
        if (!hasAudio) {
            _state.update {
                it.copy(
                    isListening = false,
                    isTranscribing = false,
                    recordingSeconds = 0,
                    rmsLevel = 0f,
                    statusMessage = "Aucun son capté par le micro (signal nul). Vérifiez le micro ou testez sur téléphone.",
                    isStatusError = true
                )
            }
            return
        }
        if (pcmFloat.size < 5000) {
            _state.update {
                it.copy(
                    isListening = false,
                    isTranscribing = false,
                    recordingSeconds = 0,
                    rmsLevel = 0f,
                    statusMessage = "Enregistrement trop court : parlez au moins 1 seconde.",
                    isStatusError = true
                )
            }
            return
        }

        _state.update {
            it.copy(
                isListening = false,
                isTranscribing = true,
                recordingSeconds = 0,
                rmsLevel = 0f,
                statusMessage = "Transcription locale Whisper ONNX int8…",
                isStatusError = false
            )
        }
        engineScope.launch {
            when (val result = whisperOnnx.transcribePcm(pcmFloat)) {
                is WhisperResult.Success -> {
                    _state.update {
                        it.copy(
                            isTranscribing = false,
                            lastRawTranscript = result.text,
                            statusMessage = "Whisper ONNX : \"${result.text}\"",
                            isStatusError = false
                        )
                    }
                    onFinalSpoken(result.text)
                }
                is WhisperResult.Error -> {
                    _state.update {
                        it.copy(
                            isTranscribing = false,
                            statusMessage = result.message,
                            isStatusError = true
                        )
                    }
                }
            }
        }
    }

    private fun startOfflineSpeechRecognizer(current: VoiceEngineState) {
        val recognizer = createRecognizer()
        if (recognizer == null) {
            _state.update {
                it.copy(
                    isListening = false,
                    statusMessage = "Aucun module vocal Android détecté. Utilisez Whisper ONNX ou tapez ci-dessous.",
                    isStatusError = true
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
                        statusMessage = "Parlez maintenant (${it.selectedLanguageTag})…",
                        isStatusError = false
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
                    SpeechRecognizer.ERROR_NO_MATCH -> "Aucune parole reconnue. Essayez Whisper ONNX ou parlez plus près."
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Silence détecté, réessayez."
                    SpeechRecognizer.ERROR_AUDIO -> "Erreur microphone."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Permission microphone requise."
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                        "Pack hors-ligne absent pour cette langue. Utilisez Whisper ONNX ou fr-FR."
                    else -> "Reconnaissance vocale Android indisponible (code $error)."
                }
                _state.update {
                    it.copy(isListening = false, rmsLevel = 0f, statusMessage = msg, isStatusError = true)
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
                        statusMessage = if (best.isBlank()) "Aucun mot capté" else "Voix captée : \"$best\"",
                        isStatusError = best.isBlank()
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
            _state.update {
                it.copy(
                    isListening = true,
                    statusMessage = "Activation du micro hors-ligne…",
                    isStatusError = false
                )
            }
            recognizer.startListening(intent)
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    isListening = false,
                    statusMessage = e.message ?: "Impossible de démarrer la reconnaissance vocale",
                    isStatusError = true
                )
            }
        }
    }

    fun stopListening() {
        if (micCapture.isRecording()) {
            val (pcm, hasAudio) = micCapture.stopRecordingAndGetPcm()
            submitWhisperPcm(pcm, hasAudio)
            return
        }
        runCatching { speechRecognizer?.stopListening() }
        _state.update { it.copy(isListening = false, recordingSeconds = 0, rmsLevel = 0f) }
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
        micCapture.stopAndDiscard()
        whisperOnnx.release()
        engineScope.cancel()
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
    }
}
