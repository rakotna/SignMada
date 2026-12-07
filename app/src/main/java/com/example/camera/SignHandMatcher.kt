package com.example.camera

import android.content.Context
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class HandTrackSignature(
    val motionMagnitude: Float,
    val keyframes: Array<FloatArray> // 5 x 64
)

data class SignSignature(
    val id: String,
    val word: String,
    val category: String,
    val qualityWeight: Float,
    val leftTrack: HandTrackSignature?,
    val rightTrack: HandTrackSignature?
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

    private val historyBuffer = ArrayDeque<Pair<FloatArray?, FloatArray?>>(30)
    private val voteWindow = ArrayDeque<String>(6)
    private var smoothLeft: FloatArray? = null
    private var smoothRight: FloatArray? = null

    val isLoaded: Boolean get() = signatures.isNotEmpty()
    val signatureCount: Int get() = signatures.size

    suspend fun ensureLoaded() = withContext(Dispatchers.IO) {
        if (signatures.isNotEmpty()) return@withContext
        val raw = context.assets.open("hand_signatures.bin").use { it.readBytes() }
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val magic = ByteArray(4)
        buf.get(magic)
        val headerTag = String(magic, Charsets.US_ASCII)
        require(headerTag == "SHN2") { "Invalid hand_signatures.bin format: $headerTag" }

        val count = buf.int
        val parsed = ArrayList<SignSignature>(count)
        for (i in 0 until count) {
            val id = readUtf8(buf)
            val word = readUtf8(buf)
            val category = readUtf8(buf)
            val qualityWeight = buf.float
            val flags = buf.get().toInt() and 0xFF
            val hasLeft = (flags and 1) != 0
            val hasRight = (flags and 2) != 0
            val leftTrack = if (hasLeft) readTrack(buf) else null
            val rightTrack = if (hasRight) readTrack(buf) else null
            parsed.add(
                SignSignature(
                    id = id,
                    word = word,
                    category = category,
                    qualityWeight = qualityWeight,
                    leftTrack = leftTrack,
                    rightTrack = rightTrack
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

    private fun readTrack(buf: ByteBuffer): HandTrackSignature {
        val motion = buf.float
        val kf = Array(KEYFRAME_COUNT) {
            FloatArray(DESCRIPTOR_DIM) { buf.float }
        }
        return HandTrackSignature(motionMagnitude = motion, keyframes = kf)
    }

    @Synchronized
    fun clearHistory() {
        historyBuffer.clear()
        voteWindow.clear()
        smoothLeft = null
        smoothRight = null
    }

    @Synchronized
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
            if (historyBuffer.isEmpty()) {
                smoothLeft = null
                smoothRight = null
                voteWindow.clear()
            }
            return HandRecognitionFrame(
                handsCount = 0,
                overlays = emptyList(),
                candidates = emptyList(),
                imageWidth = imageWidth,
                imageHeight = imageHeight
            )
        }

        var rawLeft: FloatArray? = null
        var rawRight: FloatArray? = null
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
            if (isRight && rawRight == null) {
                rawRight = desc
            } else if (!isRight && rawLeft == null) {
                rawLeft = desc
            } else if (rawLeft == null) {
                rawLeft = desc
            } else if (rawRight == null) {
                rawRight = desc
            }
        }

        // EMA smoothing suppresses frame-to-frame MediaPipe jitter
        val liveLeft = emaSmooth(smoothLeft, rawLeft)?.also { smoothLeft = it }
        val liveRight = emaSmooth(smoothRight, rawRight)?.also { smoothRight = it }

        if (historyBuffer.size >= 30) {
            historyBuffer.removeFirst()
        }
        historyBuffer.addLast(Pair(liveLeft, liveRight))

        val leftSeq = sampleFiveAnchors(historyBuffer.mapNotNull { it.first })
        val rightSeq = sampleFiveAnchors(historyBuffer.mapNotNull { it.second })

        if (leftSeq == null && rightSeq == null) {
            return HandRecognitionFrame(
                handsCount = hands.size,
                overlays = overlays,
                candidates = emptyList(),
                imageWidth = imageWidth,
                imageHeight = imageHeight
            )
        }

        val leftMotion = computeMotion(leftSeq)
        val rightMotion = computeMotion(rightSeq)
        val twoLiveHands = liveLeft != null && liveRight != null

        val top = ArrayList<Pair<SignSignature, Float>>(4)
        for (sig in signatures) {
            val rawScore = scoreSignature(
                sig = sig,
                leftSeq = leftSeq,
                rightSeq = rightSeq,
                leftMotion = leftMotion,
                rightMotion = rightMotion,
                twoLiveHands = twoLiveHands
            )
            // Apply quality weight + temporal consensus boost
            val consensusBoost = if (voteWindow.count { it == sig.id } >= 2) 0.03f else 0f
            val finalScore = rawScore * sig.qualityWeight + consensusBoost
            if (finalScore > 0.45f) {
                insertTop(top, sig, finalScore, maxCount = 3)
            }
        }

        top.firstOrNull()?.let { (bestSig, _) ->
            if (voteWindow.size >= 5) voteWindow.removeFirst()
            voteWindow.addLast(bestSig.id)
        }

        val candidates = top.map { (sig, score) ->
            val pct = ((score - 0.40f) / 0.52f * 100f).toInt().coerceIn(50, 99)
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

    private fun emaSmooth(prev: FloatArray?, curr: FloatArray?): FloatArray? {
        if (curr == null) return null
        if (prev == null) return curr
        val out = FloatArray(DESCRIPTOR_DIM)
        var sumSq = 0f
        for (i in 0 until DESCRIPTOR_DIM) {
            val v = prev[i] * 0.40f + curr[i] * 0.60f
            out[i] = v
            sumSq += v * v
        }
        val norm = sqrt(sumSq).coerceAtLeast(1e-5f)
        for (i in 0 until DESCRIPTOR_DIM) out[i] /= norm
        return out
    }

    private fun sampleFiveAnchors(samples: List<FloatArray>): Array<FloatArray>? {
        if (samples.isEmpty()) return null
        val m = samples.size
        return Array(KEYFRAME_COUNT) { k ->
            val idx = if (m > 1) (k * (m - 1) / 4.0f).roundToInt().coerceIn(0, m - 1) else 0
            samples[idx]
        }
    }

    private fun computeMotion(anchors: Array<FloatArray>?): Float {
        if (anchors == null || anchors.size < KEYFRAME_COUNT) return 0f
        var sum = 0f
        for (k in 0 until KEYFRAME_COUNT - 1) {
            var d = 0f
            val a = anchors[k]
            val b = anchors[k + 1]
            for (i in 0 until DESCRIPTOR_DIM) {
                val diff = b[i] - a[i]
                d += diff * diff
            }
            sum += sqrt(d)
        }
        return sum / (KEYFRAME_COUNT - 1)
    }

    private fun scoreSignature(
        sig: SignSignature,
        leftSeq: Array<FloatArray>?,
        rightSeq: Array<FloatArray>?,
        leftMotion: Float,
        rightMotion: Float,
        twoLiveHands: Boolean
    ): Float {
        val lScore = scoreTrack(sig.leftTrack, leftSeq, leftMotion)
        val rScore = scoreTrack(sig.rightTrack, rightSeq, rightMotion)

        val singleFallback = if (!twoLiveHands) {
            val seqOnly = rightSeq ?: leftSeq
            val motOnly = if (rightSeq != null) rightMotion else leftMotion
            maxOf(
                scoreTrack(sig.rightTrack, seqOnly, motOnly),
                scoreTrack(sig.leftTrack, seqOnly, motOnly)
            )
        } else 0f

        return if (twoLiveHands && sig.leftTrack != null && sig.rightTrack != null) {
            (lScore + rScore) * 0.5f + 0.045f
        } else {
            maxOf(lScore, rScore, singleFallback)
        }
    }

    private fun scoreTrack(
        track: HandTrackSignature?,
        liveSeq: Array<FloatArray>?,
        liveMotion: Float
    ): Float {
        if (track == null || liveSeq == null) return 0f
        val kf = track.keyframes
        val liveLast = liveSeq.last()

        // 1. Best instantaneous pose cosine similarity
        var bestInstant = 0f
        for (i in 0 until KEYFRAME_COUNT) {
            val c = cosine(kf[i], liveLast)
            if (c > bestInstant) bestInstant = c
        }

        // 2. 5x5 Dynamic Time Warping similarity across temporal anchors
        val dtwSim = dtwCosineSimilarity(kf, liveSeq)

        // 3. Motion magnitude agreement (distinguishes static vs dynamic signs)
        val motDiff = abs(track.motionMagnitude - liveMotion)
        val motFactor = (1f - (motDiff * 0.35f)).coerceIn(0.84f, 1.0f)

        return (bestInstant * 0.42f + dtwSim * 0.58f) * motFactor
    }

    private fun dtwCosineSimilarity(a: Array<FloatArray>, b: Array<FloatArray>): Float {
        val n = KEYFRAME_COUNT
        val dp = Array(n + 1) { FloatArray(n + 1) { Float.POSITIVE_INFINITY } }
        dp[0][0] = 0f
        for (i in 1..n) {
            for (j in 1..n) {
                val cost = 1f - cosine(a[i - 1], b[j - 1])
                val prevMin = minOf(dp[i - 1][j], dp[i][j - 1], dp[i - 1][j - 1])
                dp[i][j] = cost + prevMin
            }
        }
        val avgCost = dp[n][n] / (n * 1.35f)
        return (1f - avgCost).coerceIn(0f, 1f)
    }

    private fun buildDescriptor(pts: List<NormalizedLandmark>): FloatArray? {
        if (pts.size < 21) return null
        val wx = pts[0].x()
        val wy = -pts[0].y()
        val mx = pts[9].x()
        val my = -pts[9].y()
        val scale = hypot((mx - wx).toDouble(), (my - wy).toDouble()).toFloat()
        if (scale < 1e-4f) return null

        val vec = FloatArray(DESCRIPTOR_DIM)
        var idx = 0

        // 1..20 relative 2D coordinates (40 floats)
        for (i in 1 until 21) {
            val px = pts[i].x()
            val py = -pts[i].y()
            vec[idx++] = (px - wx) / scale
            vec[idx++] = (py - wy) / scale
        }

        // 5 finger extension ratios (5 floats)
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

        // 10 joint flexion / curl cosines (10 floats)
        val fingers = arrayOf(
            intArrayOf(1, 2, 3, 4),
            intArrayOf(5, 6, 7, 8),
            intArrayOf(9, 10, 11, 12),
            intArrayOf(13, 14, 15, 16),
            intArrayOf(17, 18, 19, 20)
        )
        for (f in fingers) {
            val m = f[0]
            val p = f[1]
            val t = f[3]
            vec[idx++] = cosAngle(
                pts[m].x() - wx, -pts[m].y() - wy,
                pts[p].x() - pts[m].x(), -pts[p].y() - (-pts[m].y())
            )
            vec[idx++] = cosAngle(
                pts[p].x() - pts[m].x(), -pts[p].y() - (-pts[m].y()),
                pts[t].x() - pts[p].x(), -pts[t].y() - (-pts[p].y())
            )
        }

        // 4 adjacent finger spread cosines (4 floats)
        val spreadPairs = arrayOf(4 to 8, 8 to 12, 12 to 16, 16 to 20)
        for ((a, b) in spreadPairs) {
            vec[idx++] = cosAngle(
                pts[a].x() - wx, -pts[a].y() - wy,
                pts[b].x() - wx, -pts[b].y() - wy
            )
        }

        // 4 thumb-to-tip distances + 1 palm width compactness (5 floats)
        val tx = pts[4].x()
        val ty = -pts[4].y()
        for (tip in intArrayOf(8, 12, 16, 20)) {
            val dist = hypot((pts[tip].x() - tx).toDouble(), (-pts[tip].y() - ty).toDouble()).toFloat() / scale
            vec[idx++] = min(dist / 3.0f, 1.0f)
        }
        val palmWidth = hypot(
            (pts[5].x() - pts[17].x()).toDouble(),
            (-pts[5].y() - (-pts[17].y())).toDouble()
        ).toFloat() / scale
        vec[idx] = min(palmWidth / 2.0f, 1.0f)

        var sumSq = 0f
        for (v in vec) sumSq += v * v
        val norm = sqrt(sumSq).coerceAtLeast(1e-5f)
        for (i in vec.indices) vec[i] /= norm
        return vec
    }

    private fun cosAngle(ax: Float, ay: Float, bx: Float, by: Float): Float {
        val na = hypot(ax.toDouble(), ay.toDouble()).toFloat()
        val nb = hypot(bx.toDouble(), by.toDouble()).toFloat()
        if (na < 1e-5f || nb < 1e-5f) return 0.5f
        val c = ((ax * bx + ay * by) / (na * nb)).coerceIn(-1f, 1f)
        return (c + 1f) * 0.5f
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

    companion object {
        const val DESCRIPTOR_DIM = 64
        const val KEYFRAME_COUNT = 5
    }
}
