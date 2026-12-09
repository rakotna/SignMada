package com.example.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sqrt

sealed interface WhisperResult {
    data class Success(val text: String) : WhisperResult
    data class Error(val message: String) : WhisperResult
}

/**
 * 16 kHz mono PCM microphone capture with energy-based trailing-silence auto-stop (VAD).
 */
class WhisperHuggingFaceClient(private val context: Context) {

    companion object {
        const val MODEL_ID = WhisperOnnxEngine.MODEL_ID
        private const val SAMPLE_RATE = 16000
        private const val MIN_AUDIO_BYTES = SAMPLE_RATE * 2 / 3 // ~0.33s
        private const val MAX_AUDIO_BYTES = SAMPLE_RATE * 2 * 30 // 30s
        private const val SPEECH_RMS_THRESHOLD = 0.025f
        private const val AUTO_STOP_SILENCE_MS = 1600L
    }

    private val recordingFlag = AtomicBoolean(false)
    private var audioRecord: AudioRecord? = null
    private var recordThread: Thread? = null
    private val pcmStream = ByteArrayOutputStream()

    @Volatile
    private var peakAmplitude = 0

    fun isRecording(): Boolean = recordingFlag.get()

    fun startRecording(
        onRms: (Float) -> Unit,
        onDurationSec: (Int) -> Unit,
        onAutoStopped: (FloatArray, Boolean) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            onError("Permission microphone requise.")
            return false
        }

        stopAndDiscard()

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        } catch (_: SecurityException) {
            onError("Permission microphone refusée.")
            return false
        } catch (e: Exception) {
            onError("Impossible d'ouvrir le microphone (${e.message ?: "erreur"}).")
            return false
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            onError("Microphone non initialisé.")
            return false
        }

        synchronized(pcmStream) {
            pcmStream.reset()
        }
        peakAmplitude = 0
        audioRecord = recorder
        recordingFlag.set(true)

        try {
            recorder.startRecording()
        } catch (_: Exception) {
            recordingFlag.set(false)
            runCatching { recorder.release() }
            audioRecord = null
            onError("Impossible de démarrer l'enregistrement micro.")
            return false
        }

        val worker = Thread({
            val shortBuf = ShortArray(1024)
            val startMs = SystemClock.elapsedRealtime()
            var lastSec = -1
            var speechFrames = 0
            var speechStarted = false
            var lastSpeechMs = startMs
            var autoTrigger = false

            while (recordingFlag.get()) {
                val readCount = recorder.read(shortBuf, 0, shortBuf.size)
                if (readCount > 0) {
                    var sumSq = 0.0
                    val byteChunk = ByteArray(readCount * 2)
                    for (i in 0 until readCount) {
                        val s = shortBuf[i].toInt()
                        val a = abs(s)
                        if (a > peakAmplitude) peakAmplitude = a
                        sumSq += (s * s).toDouble()
                        byteChunk[i * 2] = (s and 0xFF).toByte()
                        byteChunk[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                    }
                    val rms = sqrt(sumSq / readCount).toFloat() / 32768f
                    onRms((rms * 7f).coerceIn(0.05f, 1f))

                    val nowMs = SystemClock.elapsedRealtime()
                    val sec = ((nowMs - startMs) / 1000L).toInt()
                    if (sec != lastSec) {
                        lastSec = sec
                        onDurationSec(sec)
                    }

                    if (rms >= SPEECH_RMS_THRESHOLD) {
                        speechFrames++
                        if (speechFrames >= 3) {
                            speechStarted = true
                        }
                        lastSpeechMs = nowMs
                    } else if (speechStarted && (nowMs - lastSpeechMs) >= AUTO_STOP_SILENCE_MS) {
                        autoTrigger = true
                        recordingFlag.set(false)
                    }

                    val totalSize: Int
                    synchronized(pcmStream) {
                        pcmStream.write(byteChunk)
                        totalSize = pcmStream.size()
                    }
                    if (totalSize >= MAX_AUDIO_BYTES) {
                        autoTrigger = true
                        recordingFlag.set(false)
                        break
                    }
                    if (autoTrigger) break
                } else if (readCount < 0) {
                    break
                }
            }
            if (autoTrigger) {
                val pcmBytes = synchronized(pcmStream) {
                    val copy = pcmStream.toByteArray()
                    pcmStream.reset()
                    copy
                }
                val hasAudio = peakAmplitude > 120
                releaseRecorderOnly()
                val floats = if (pcmBytes.size >= MIN_AUDIO_BYTES) pcm16BytesToFloat(pcmBytes) else FloatArray(0)
                onAutoStopped(floats, hasAudio)
            }
        }, "WhisperAudioCapture").apply {
            isDaemon = true
            start()
        }
        recordThread = worker
        return true
    }

    fun stopRecordingAndGetPcm(): Pair<FloatArray, Boolean> {
        recordingFlag.set(false)
        runCatching { recordThread?.join(800) }
        recordThread = null
        releaseRecorderOnly()
        val hasAudio = peakAmplitude > 120
        val pcmBytes = synchronized(pcmStream) {
            val copy = pcmStream.toByteArray()
            pcmStream.reset()
            copy
        }
        if (pcmBytes.size < MIN_AUDIO_BYTES) {
            return FloatArray(0) to hasAudio
        }
        return pcm16BytesToFloat(pcmBytes) to hasAudio
    }

    fun stopAndDiscard() {
        recordingFlag.set(false)
        runCatching { recordThread?.join(500) }
        recordThread = null
        releaseRecorderOnly()
        synchronized(pcmStream) {
            pcmStream.reset()
        }
    }

    private fun pcm16BytesToFloat(pcmBytes: ByteArray): FloatArray {
        val sampleCount = pcmBytes.size / 2
        val out = FloatArray(sampleCount)
        for (i in 0 until sampleCount) {
            val lo = pcmBytes[i * 2].toInt() and 0xFF
            val hi = pcmBytes[i * 2 + 1].toInt() shl 8
            val sample = (hi or lo).toShort().toInt()
            out[i] = sample / 32768.0f
        }
        return out
    }

    private fun releaseRecorderOnly() {
        val rec = audioRecord
        audioRecord = null
        if (rec != null) {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
    }
}
