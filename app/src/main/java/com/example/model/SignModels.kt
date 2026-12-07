package com.example.model

data class HandQuality(
    val raised: Int,
    val detected: Int,
    val realPct: Int?
)

data class SignEntry(
    val id: String,
    val word: String,
    val category: String,
    val sgnFile: String,
    val videoFile: String?,
    val frames: Int,
    val bytesNpz: Int,
    val bytesSgn: Int,
    val left: HandQuality,
    val right: HandQuality
) {
    val hasVideo: Boolean get() = videoFile != null
    val durationSeconds: Float get() = frames / 25f
    val averageHandClarity: Int
        get() {
            val vals = listOfNotNull(left.realPct, right.realPct)
            return if (vals.isEmpty()) 100 else vals.average().toInt()
        }
}

data class SignSequence(
    val word: String,
    val frameCount: Int,
    val q: Int,
    val hasLeftHand: Boolean,
    val hasRightHand: Boolean,
    val leftMask: IntArray,
    val rightMask: IntArray,
    val pose: FloatArray,
    val face: FloatArray,
    val leftHand: FloatArray?,
    val rightHand: FloatArray?
) {
    companion object {
        const val POSE_LANDMARKS = 19
        const val FACE_LANDMARKS = 119
        const val HAND_LANDMARKS = 21
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SignSequence) return false
        return word == other.word && frameCount == other.frameCount
    }

    override fun hashCode(): Int = word.hashCode() * 31 + frameCount
}
