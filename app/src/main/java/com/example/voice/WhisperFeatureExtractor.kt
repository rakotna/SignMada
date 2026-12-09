package com.example.voice

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Exact Kotlin port of Hugging Face WhisperFeatureExtractor:
 * 16 kHz mono -> 30 s (480,000 samples) -> 80-bin Slaney Mel spectrogram [1, 80, 3000].
 */
class WhisperFeatureExtractor {

    companion object {
        const val SAMPLE_RATE = 16000
        const val N_FFT = 400
        const val HOP_LENGTH = 160
        const val N_MELS = 80
        const val N_FRAMES = 3000
        const val CHUNK_SAMPLES = SAMPLE_RATE * 30 // 480,000
        private const val N_FREQ_BINS = N_FFT / 2 + 1 // 201
        private const val PAD = N_FFT / 2 // 200
    }

    private val hannWindow = FloatArray(N_FFT) { n ->
        (0.5 * (1.0 - cos(2.0 * PI * n / N_FFT))).toFloat()
    }

    // Precomputed cos/sin DFT tables: [N_FREQ_BINS][N_FFT] -> ~320 KB total
    private val dftCos = Array(N_FREQ_BINS) { k ->
        FloatArray(N_FFT) { n ->
            cos(2.0 * PI * k * n / N_FFT).toFloat()
        }
    }
    private val dftSin = Array(N_FREQ_BINS) { k ->
        FloatArray(N_FFT) { n ->
            (-sin(2.0 * PI * k * n / N_FFT)).toFloat()
        }
    }

    private val melFilters: Array<FloatArray> = buildSlaneyMelFilters()

    /**
     * Returns flattened float32 array of shape [1, 80, 3000] in row-major order.
     */
    fun extract(pcmFloat: FloatArray): FloatArray {
        val clippedLen = min(pcmFloat.size, CHUNK_SAMPLES)
        // Determine active frame count (avoid DFT over trailing zero-padded silence!)
        val activeFrames = if (clippedLen == 0) 0 else min(N_FRAMES, (clippedLen + PAD) / HOP_LENGTH + 2)

        val logSpec = FloatArray(N_MELS * N_FRAMES)
        val magnitudes = FloatArray(N_FREQ_BINS)
        var maxVal = -10.0f

        for (t in 0 until activeFrames) {
            val center = t * HOP_LENGTH
            val frameStart = center - PAD

            for (k in 0 until N_FREQ_BINS) {
                val cRow = dftCos[k]
                val sRow = dftSin[k]
                var re = 0.0f
                var im = 0.0f
                for (n in 0 until N_FFT) {
                    val idx = frameStart + n
                    val sample = when {
                        idx < 0 -> {
                            // Reflect padding matching torch.stft(center=True, pad_mode="reflect")
                            val rIdx = (-idx).coerceAtMost(clippedLen - 1).coerceAtLeast(0)
                            if (clippedLen > 0) pcmFloat[rIdx] else 0f
                        }
                        idx < clippedLen -> pcmFloat[idx]
                        else -> 0f
                    }
                    val windowed = sample * hannWindow[n]
                    re += windowed * cRow[n]
                    im += windowed * sRow[n]
                }
                magnitudes[k] = re * re + im * im
            }

            for (m in 0 until N_MELS) {
                val filterRow = melFilters[m]
                var energy = 0.0f
                for (k in 0 until N_FREQ_BINS) {
                    energy += filterRow[k] * magnitudes[k]
                }
                val lv = log10(max(energy, 1e-10f))
                logSpec[m * N_FRAMES + t] = lv
                if (lv > maxVal) maxVal = lv
            }
        }

        // Fill remaining trailing silent frames with floor (-10.0f)
        if (activeFrames < N_FRAMES) {
            for (m in 0 until N_MELS) {
                val rowOff = m * N_FRAMES
                for (t in activeFrames until N_FRAMES) {
                    logSpec[rowOff + t] = -10.0f
                }
            }
        }

        val clampMin = maxVal - 8.0f
        for (i in logSpec.indices) {
            val clamped = max(logSpec[i], clampMin)
            logSpec[i] = (clamped + 4.0f) / 4.0f
        }
        return logSpec
    }

    /**
     * Slaney Mel filterbank matching transformers.audio_utils.mel_filter_bank(..., norm="slaney", mel_scale="slaney").
     */
    private fun buildSlaneyMelFilters(): Array<FloatArray> {
        fun hzToMel(hz: Double): Double {
            val fSp = 200.0 / 3.0
            val minLogHz = 1000.0
            val minLogMel = minLogHz / fSp
            val logStep = ln(6.4) / 27.0
            return if (hz >= minLogHz) {
                minLogMel + ln(hz / minLogHz) / logStep
            } else {
                hz / fSp
            }
        }

        fun melToHz(mel: Double): Double {
            val fSp = 200.0 / 3.0
            val minLogHz = 1000.0
            val minLogMel = minLogHz / fSp
            val logStep = ln(6.4) / 27.0
            return if (mel >= minLogMel) {
                minLogHz * kotlin.math.exp(logStep * (mel - minLogMel))
            } else {
                fSp * mel
            }
        }

        val melMin = hzToMel(0.0)
        val melMax = hzToMel(SAMPLE_RATE / 2.0) // 8000 Hz
        val melPoints = DoubleArray(N_MELS + 2) { i ->
            melMin + (melMax - melMin) * i / (N_MELS + 1)
        }
        val filterFreqs = DoubleArray(N_MELS + 2) { i -> melToHz(melPoints[i]) }
        val fftFreqs = DoubleArray(N_FREQ_BINS) { k ->
            (SAMPLE_RATE / 2.0) * k / (N_FREQ_BINS - 1)
        }

        return Array(N_MELS) { m ->
            val fLeft = filterFreqs[m]
            val fCenter = filterFreqs[m + 1]
            val fRight = filterFreqs[m + 2]
            val enorm = 2.0 / (fRight - fLeft)
            FloatArray(N_FREQ_BINS) { k ->
                val f = fftFreqs[k]
                val lower = (f - fLeft) / (fCenter - fLeft)
                val upper = (fRight - f) / (fRight - fCenter)
                (max(0.0, min(lower, upper)) * enorm).toFloat()
            }
        }
    }
}
