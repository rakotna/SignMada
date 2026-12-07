package com.example.camera

import android.content.Context
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

data class SignSignature(
    val id: String,
    val word: String,
    val category: String,
    val leftKeyframes: Array<FloatArray>?,
    val rightKeyframes: Array<FloatArray>?
)

data class SignMatchCandidate(
    val id: String,
    val word: String,
    val category: String,
    val confidencePct: Int
)

data class DetectedHandOverlay(
    val points: List<Pair<Float, Float>>,
    val isRightHand: Boolean
)

data class HandRecognitionFrame(
    val handsCount: Int,
    val overlays: List<DetectedHandOverlay>,
    val candidates: List<SignMatchCandidate>,
    val imageWidth: Int,
    val imageHeight: Int
)

class SignHandMatcher(private val context: Context) {

    @Volatile
    private var signatures: List<SignSignature> = emptyList()

    private val historyBuffer = ArrayDeque<Pair<FloatArray?, FloatArray?>>(24)

    val isLoaded: Boolean get() = signatures.isNotEmpty()

    suspend fun ensureLoaded() = withContext(Dispatchers.IO) {
        if (signatures.isNotEmpty()) return@withContext
        val raw = context.assets.open("hand_signatures.bin").use { it.readBytes() }
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val magic = ByteArray(4)
        buf.get(magic)
        require(String(magic, Charsets.US_ASCII) == "SHND") { "Invalid hand_signatures.bin" }

        val count = buf.int
        val parsed = ArrayList<SignSignature>(count)
        for (i in 0 until count) {
            val id = readUtf8(buf)
            val word = readUtf8(buf)
            val category = readUtf8(buf)
            val flags = buf.get().toInt() and 0xFF
            val hasLeft = (flags and 1) != 0
            val hasRight = (flags and 2) != 0
            val leftKf = if (hasLeft) readKeyframes(buf) else null
            val rightKf = if (hasRight) readKeyframes(buf) else null
            parsed.add(
                SignSignature(
                    id = id,
                    word = word,
                    category = category,
                    leftKeyframes = leftKf,
                    rightKeyframes = rightKf
                )
            )
        }
        signatures = parsed
    }

    private fun readUtf8(buf: ByteBuffer): String {
        val len = buf.short.toInt() and 0xFFFF
        val bytes = ByteArray(len)
        buf.get(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun readKeyframes(buf: ByteBuffer): Array<FloatArray> {
        return Array(3) {
            FloatArray(45) { buf.float }
        }
    }

    fun clearHistory() {
        historyBuffer.clear()
    }

    fun matchFrame(
        hands: List<List<NormalizedLandmark>>,
        handednessLabels: List<String>,
        isFrontCamera: Boolean,
        imageWidth: Int,
        imageHeight: Int
    ): HandRecognitionFrame {
        if (hands.isEmpty() || signatures.isEmpty()) {
            if (historyBuffer.isNotEmpty()) {
                historyBuffer.removeFirst()
            }
            return HandRecognitionFrame(
                handsCount = 0,
                overlays = emptyList(),
                candidates = emptyList(),
                imageWidth = imageWidth,
                imageHeight = imageHeight
            )
        }

        var liveLeft: FloatArray? = null
        var liveRight: FloatArray? = null
        val overlays = ArrayList<DetectedHandOverlay>(hands.size)

        for (i in hands.indices) {
            val pts = hands[i]
            val rawLabel = handednessLabels.getOrElse(i) { if (i == 0) "Right" else "Left" }
            val isRight = if (isFrontCamera) {
                rawLabel.equals("Left", ignoreCase = true)
            } else {
                rawLabel.equals("Right", ignoreCase = true)
            }

            overlays.add(
                DetectedHandOverlay(
                    points = pts.map { lm -> Pair(lm.x(), lm.y()) },
                    isRightHand = isRight
                )
            )

            val desc = buildDescriptor(pts) ?: continue
            if (isRight && liveRight == null) {
                liveRight = desc
            } else if (!isRight && liveLeft == null) {
                liveLeft = desc
            } else if (liveLeft == null) {
                liveLeft = desc
            } else if (liveRight == null) {
                liveRight = desc
            }
        }

        if (historyBuffer.size >= 24) {
            historyBuffer.removeFirst()
        }
        historyBuffer.addLast(Pair(liveLeft, liveRight))

        val midIdx = historyBuffer.size / 2
        val firstSample = historyBuffer.firstOrNull()
        val midSample = historyBuffer.elementAtOrNull(midIdx)
        val lastSample = historyBuffer.lastOrNull() ?: return HandRecognitionFrame(
            handsCount = hands.size,
            overlays = overlays,
            candidates = emptyList(),
            imageWidth = imageWidth,
            imageHeight = imageHeight
        )

        val twoLiveHands = liveLeft != null && liveRight != null
        val top = ArrayList<Pair<SignSignature, Float>>(4)

        for (sig in signatures) {
            val score = scoreSignature(sig, firstSample, midSample, lastSample, twoLiveHands)
            if (score > 0.42f) {
                insertTop(top, sig, score, maxCount = 3)
            }
        }

        val candidates = top.map { (sig, score) ->
            val pct = ((score - 0.38f) / 0.50f * 100f).toInt().coerceIn(50, 99)
            SignMatchCandidate(
                id = sig.id,
                word = sig.word,
                category = sig.category,
                confidencePct = pct
            )
        }

        return HandRecognitionFrame(
            handsCount = hands.size,
            overlays = overlays,
            candidates = candidates,
            imageWidth = imageWidth,
            imageHeight = imageHeight
        )
    }

    private fun scoreSignature(
        sig: SignSignature,
        first: Pair<FloatArray?, FloatArray?>?,
        mid: Pair<FloatArray?, FloatArray?>?,
        last: Pair<FloatArray?, FloatArray?>,
        twoLiveHands: Boolean
    ): Float {
        val lScore = scoreSide(sig.leftKeyframes, first?.first, mid?.first, last.first)
        val rScore = scoreSide(sig.rightKeyframes, first?.second, mid?.second, last.second)

        val singleFallback = if (!twoLiveHands) {
            val liveOnly = last.second ?: last.first
            val fOnly = first?.second ?: first?.first
            val mOnly = mid?.second ?: mid?.first
            maxOf(
                scoreSide(sig.rightKeyframes, fOnly, mOnly, liveOnly),
                scoreSide(sig.leftKeyframes, fOnly, mOnly, liveOnly)
            )
        } else 0f

        return if (twoLiveHands && sig.leftKeyframes != null && sig.rightKeyframes != null) {
            (lScore + rScore) * 0.5f + 0.04f
        } else {
            maxOf(lScore, rScore, singleFallback)
        }
    }

    private fun scoreSide(
        keyframes: Array<FloatArray>?,
        f0: FloatArray?,
        f1: FloatArray?,
        f2: FloatArray?
    ): Float {
        if (keyframes == null || f2 == null) return 0f
        var bestInstant = 0f
        for (kf in keyframes) {
            val c = cosine(kf, f2)
            if (c > bestInstant) bestInstant = c
        }
        val seqScore = if (f0 != null && f1 != null) {
            (cosine(keyframes[0], f0) + cosine(keyframes[1], f1) + cosine(keyframes[2], f2)) / 3f
        } else {
            bestInstant
        }
        return bestInstant * 0.55f + seqScore * 0.45f
    }

    private fun buildDescriptor(pts: List<NormalizedLandmark>): FloatArray? {
        if (pts.size < 21) return null
        val wx = pts[0].x()
        val wy = -pts[0].y()
        val mx = pts[9].x()
        val my = -pts[9].y()
        val scale = hypot((mx - wx).toDouble(), (my - wy).toDouble()).toFloat()
        if (scale < 1e-4f) return null

        val vec = FloatArray(45)
        var idx = 0
        for (i in 1 until 21) {
            val px = pts[i].x()
            val py = -pts[i].y()
            vec[idx++] = (px - wx) / scale
            vec[idx++] = (py - wy) / scale
        }
        val tips = intArrayOf(4, 8, 12, 16, 20)
        val mcps = intArrayOf(2, 5, 9, 13, 17)
        for (k in 0 until 5) {
            val t = tips[k]
            val m = mcps[k]
            val dt = hypot((pts[t].x() - wx).toDouble(), (-pts[t].y() - wy).toDouble()).toFloat()
            val dm = maxOf(
                hypot((pts[m].x() - wx).toDouble(), (-pts[m].y() - wy).toDouble()).toFloat(),
                1e-4f
            )
            vec[idx++] = min(dt / dm, 3.0f) / 3.0f
        }

        var sumSq = 0f
        for (v in vec) sumSq += v * v
        val norm = sqrt(sumSq).coerceAtLeast(1e-5f)
        for (i in vec.indices) vec[i] /= norm
        return vec
    }

    private fun cosine(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        val len = min(a.size, b.size)
        for (i in 0 until len) {
            dot += a[i] * b[i]
        }
        return dot
    }

    private fun insertTop(
        list: MutableList<Pair<SignSignature, Float>>,
        sig: SignSignature,
        score: Float,
        maxCount: Int
    ) {
        if (list.size < maxCount) {
            list.add(sig to score)
            list.sortByDescending { it.second }
        } else if (score > list.last().second) {
            list[list.lastIndex] = sig to score
            list.sortByDescending { it.second }
        }
    }
}
