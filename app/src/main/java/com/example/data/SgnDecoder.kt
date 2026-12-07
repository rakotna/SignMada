package com.example.data

import com.example.model.SignSequence
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

object SgnDecoder {
    fun decode(inputStream: InputStream): SignSequence {
        val raw = GZIPInputStream(inputStream).use { it.readBytes() }
        require(raw.size >= 8) { "Invalid SGN stream" }

        val headerLen = (raw[0].toInt() and 0xFF) or
            ((raw[1].toInt() and 0xFF) shl 8) or
            ((raw[2].toInt() and 0xFF) shl 16) or
            ((raw[3].toInt() and 0xFF) shl 24)

        val headerJson = String(raw, 4, headerLen, Charsets.UTF_8)
        val head = JSONObject(headerJson)

        val word = head.optString("word", "")
        val n = head.getInt("n")
        val q = head.optInt("Q", 8192)
        val hasLeft = head.optBoolean("lh", false)
        val hasRight = head.optBoolean("rh", false)
        val leftMask = parseIntArray(head.optJSONArray("mL"), n)
        val rightMask = parseIntArray(head.optJSONArray("mR"), n)

        val bodyOffset = 4 + headerLen
        val buf = ByteBuffer.wrap(raw, bodyOffset, raw.size - bodyOffset)
            .order(ByteOrder.LITTLE_ENDIAN)

        val pose = readDeltaSection(buf, n, SignSequence.POSE_LANDMARKS, q)
        val face = readDeltaSection(buf, n, SignSequence.FACE_LANDMARKS, q)
        val leftHand = if (hasLeft) readDeltaSection(buf, n, SignSequence.HAND_LANDMARKS, q) else null
        val rightHand = if (hasRight) readDeltaSection(buf, n, SignSequence.HAND_LANDMARKS, q) else null

        return SignSequence(
            word = word,
            frameCount = n,
            q = q,
            hasLeftHand = hasLeft,
            hasRightHand = hasRight,
            leftMask = leftMask,
            rightMask = rightMask,
            pose = pose,
            face = face,
            leftHand = leftHand,
            rightHand = rightHand
        )
    }

    private fun parseIntArray(arr: JSONArray?, expectedSize: Int): IntArray {
        if (arr == null) return IntArray(expectedSize)
        val out = IntArray(arr.length())
        for (i in 0 until arr.length()) {
            out[i] = arr.optInt(i, 0)
        }
        return out
    }

    private fun readDeltaSection(
        buf: ByteBuffer,
        frameCount: Int,
        pointCount: Int,
        q: Int
    ): FloatArray {
        val stride = pointCount * 3
        val out = FloatArray(frameCount * stride)
        val acc = IntArray(stride)
        val invQ = 1.0f / q.toFloat()

        for (f in 0 until frameCount) {
            val base = f * stride
            for (j in 0 until stride) {
                val delta = buf.short.toInt()
                val next = if (f == 0) delta else (acc[j] + delta).toShort().toInt()
                acc[j] = next
                out[base + j] = next * invQ
            }
        }
        return out
    }
}
