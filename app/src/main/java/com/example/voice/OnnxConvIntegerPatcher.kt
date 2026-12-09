package com.example.voice

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Rewrites unsupported ONNX `ConvInteger` (opset 10) nodes produced by
 * `onnxruntime.quantization.quantize_dynamic` into standard FP32 `Cast -> (Sub) -> Conv -> Cast(INT32)`
 * nodes supported natively by `onnxruntime-android` on ARM/x86 CPUs.
 *
 * Uses streaming protobuf wire I/O (< 1 MB RAM) so 90+ MB models never trigger OOM.
 */
object OnnxConvIntegerPatcher {

    private const val WIRE_VARINT = 0
    private const val WIRE_FIXED64 = 1
    private const val WIRE_LENGTH_DELIMITED = 2
    private const val WIRE_FIXED32 = 5

    private const val ONNX_FLOAT = 1L
    private const val ONNX_INT32 = 6L

    private data class ParsedNode(
        val inputs: List<String>,
        val outputs: List<String>,
        val name: String,
        val opType: String,
        val domain: String,
        val rawAttributes: List<ByteArray>
    )

    private data class TinyTensorInfo(
        val name: String,
        val isAllZero: Boolean
    )

    fun resolveAndroidCompatibleModel(sourceFile: File, cacheDir: File): File {
        val patchedFile = File(cacheDir, "${sourceFile.nameWithoutExtension}_android_v1.onnx")
        if (patchedFile.exists() &&
            patchedFile.length() > 1_000_000L &&
            patchedFile.lastModified() >= sourceFile.lastModified()
        ) {
            return patchedFile
        }
        val tmpPatched = File(cacheDir, "${sourceFile.nameWithoutExtension}_android_v1.onnx.part")
        val count = patchFile(sourceFile, tmpPatched)
        return if (count > 0 && tmpPatched.exists() && tmpPatched.length() > 1_000_000L) {
            if (patchedFile.exists()) patchedFile.delete()
            if (!tmpPatched.renameTo(patchedFile)) {
                tmpPatched.copyTo(patchedFile, overwrite = true)
                tmpPatched.delete()
            }
            patchedFile
        } else {
            runCatching { tmpPatched.delete() }
            sourceFile
        }
    }

    /**
     * Returns the number of `ConvInteger` nodes rewritten. If 0, [destFile] is deleted.
     */
    fun patchFile(sourceFile: File, destFile: File): Int {
        // Pass 1: Quick scan to detect ConvInteger presence and check tiny zero-point initializers
        val scan = scanGraphMeta(sourceFile)
        if (!scan.hasConvInteger) {
            return 0
        }

        val graphBodyTmp = File(destFile.parentFile, "${destFile.name}.graph.tmp")
        var replacedCount = 0

        try {
            BufferedInputStream(FileInputStream(sourceFile), 64 * 1024).use { rawIn ->
                val cin = CountingInputStream(rawIn)
                BufferedOutputStream(FileOutputStream(destFile), 64 * 1024).use { finalOut ->
                    while (true) {
                        val tag = readVarintOrEof(cin)
                        if (tag < 0L) break
                        val fieldNum = (tag ushr 3).toInt()
                        val wireType = (tag and 7L).toInt()

                        if (fieldNum == 7 && wireType == WIRE_LENGTH_DELIMITED) {
                            val graphLen = readVarintStrict(cin)
                            BufferedOutputStream(FileOutputStream(graphBodyTmp), 64 * 1024).use { gOut ->
                                replacedCount = rewriteGraphStream(
                                    cin = cin,
                                    graphLen = graphLen,
                                    gOut = gOut,
                                    zeroInitializers = scan.zeroInitializers
                                )
                                gOut.flush()
                            }
                            if (replacedCount == 0) {
                                finalOut.flush()
                                break
                            }
                            writeVarint(finalOut, tag)
                            writeVarint(finalOut, graphBodyTmp.length())
                            BufferedInputStream(FileInputStream(graphBodyTmp), 64 * 1024).use { gIn ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val r = gIn.read(buf)
                                    if (r <= 0) break
                                    finalOut.write(buf, 0, r)
                                }
                            }
                        } else {
                            copyWireField(cin, finalOut, tag, wireType)
                        }
                    }
                    finalOut.flush()
                }
            }
        } finally {
            runCatching { graphBodyTmp.delete() }
        }

        if (replacedCount == 0) {
            runCatching { destFile.delete() }
        }
        return replacedCount
    }

    private data class ScanResult(
        val hasConvInteger: Boolean,
        val zeroInitializers: Set<String>
    )

    private fun scanGraphMeta(sourceFile: File): ScanResult {
        var hasConvInt = false
        val zeros = HashSet<String>()

        BufferedInputStream(FileInputStream(sourceFile), 64 * 1024).use { rawIn ->
            val cin = CountingInputStream(rawIn)
            while (true) {
                val tag = readVarintOrEof(cin)
                if (tag < 0L) break
                val fieldNum = (tag ushr 3).toInt()
                val wireType = (tag and 7L).toInt()

                if (fieldNum == 7 && wireType == WIRE_LENGTH_DELIMITED) {
                    val graphLen = readVarintStrict(cin)
                    val endPos = cin.count + graphLen
                    while (cin.count < endPos) {
                        val gTag = readVarintStrict(cin)
                        val gField = (gTag ushr 3).toInt()
                        val gWire = (gTag and 7L).toInt()
                        when {
                            gField == 1 && gWire == WIRE_LENGTH_DELIMITED -> {
                                val nLen = readVarintStrict(cin).toInt()
                                val nBytes = readExactBytes(cin, nLen)
                                val parsed = parseNode(nBytes)
                                if (parsed.opType == "ConvInteger") {
                                    hasConvInt = true
                                }
                            }
                            gField == 5 && gWire == WIRE_LENGTH_DELIMITED -> {
                                val tLen = readVarintStrict(cin)
                                if (tLen <= 4096L) {
                                    val tBytes = readExactBytes(cin, tLen.toInt())
                                    val info = parseTinyTensorInfo(tBytes)
                                    if (info != null && info.isAllZero) {
                                        zeros.add(info.name)
                                    }
                                } else {
                                    skipFully(cin, tLen)
                                }
                            }
                            else -> skipWirePayload(cin, gWire)
                        }
                    }
                } else {
                    skipWirePayload(cin, wireType)
                }
            }
        }
        return ScanResult(hasConvInt, zeros)
    }

    private fun rewriteGraphStream(
        cin: CountingInputStream,
        graphLen: Long,
        gOut: OutputStream,
        zeroInitializers: Set<String>
    ): Int {
        val endPos = cin.count + graphLen
        var replaced = 0
        var nodeCounter = 0

        while (cin.count < endPos) {
            val gTag = readVarintStrict(cin)
            val gField = (gTag ushr 3).toInt()
            val gWire = (gTag and 7L).toInt()

            if (gField == 1 && gWire == WIRE_LENGTH_DELIMITED) {
                val nodeLen = readVarintStrict(cin).toInt()
                val nodeBytes = readExactBytes(cin, nodeLen)
                val node = parseNode(nodeBytes)

                if (node.opType == "ConvInteger" && node.inputs.size >= 2 && node.outputs.isNotEmpty()) {
                    val replacementNodes = buildConvReplacement(node, nodeCounter++, zeroInitializers)
                    for (rep in replacementNodes) {
                        writeVarint(gOut, gTag)
                        writeVarint(gOut, rep.size.toLong())
                        gOut.write(rep)
                    }
                    replaced++
                } else {
                    writeVarint(gOut, gTag)
                    writeVarint(gOut, nodeBytes.size.toLong())
                    gOut.write(nodeBytes)
                }
            } else {
                copyWireField(cin, gOut, gTag, gWire)
            }
        }
        return replaced
    }

    private fun buildConvReplacement(
        node: ParsedNode,
        idx: Int,
        zeroInitializers: Set<String>
    ): List<ByteArray> {
        val outNodes = ArrayList<ByteArray>(7)
        val prefix = "__android_conv_${idx}"

        val xIn = node.inputs[0]
        val wIn = node.inputs[1]
        val xZp = node.inputs.getOrNull(2)?.takeIf { it.isNotBlank() && it !in zeroInitializers }
        val wZp = node.inputs.getOrNull(3)?.takeIf { it.isNotBlank() && it !in zeroInitializers }
        val yOut = node.outputs[0]

        val xf = "${prefix}_xf"
        outNodes.add(buildCastNode("${prefix}_cast_x", xIn, xf, ONNX_FLOAT))
        val xReady = if (xZp != null) {
            val xzpF = "${prefix}_xzp_f"
            val xSub = "${prefix}_x_sub"
            outNodes.add(buildCastNode("${prefix}_cast_xzp", xZp, xzpF, ONNX_FLOAT))
            outNodes.add(buildBinaryNode("${prefix}_sub_x", "Sub", xf, xzpF, xSub))
            xSub
        } else {
            xf
        }

        val wf = "${prefix}_wf"
        outNodes.add(buildCastNode("${prefix}_cast_w", wIn, wf, ONNX_FLOAT))
        val wReady = if (wZp != null) {
            val wzpF = "${prefix}_wzp_f"
            val wSub = "${prefix}_w_sub"
            outNodes.add(buildCastNode("${prefix}_cast_wzp", wZp, wzpF, ONNX_FLOAT))
            outNodes.add(buildBinaryNode("${prefix}_sub_w", "Sub", wf, wzpF, wSub))
            wSub
        } else {
            wf
        }

        val yFloat = "${prefix}_yf"
        outNodes.add(
            buildNodeBytes(
                inputs = listOf(xReady, wReady),
                outputs = listOf(yFloat),
                name = "${node.name}_fp32",
                opType = "Conv",
                rawAttributes = node.rawAttributes
            )
        )
        outNodes.add(buildCastNode("${prefix}_cast_out", yFloat, yOut, ONNX_INT32))
        return outNodes
    }

    private fun buildCastNode(name: String, input: String, output: String, toType: Long): ByteArray {
        val attr = ByteArrayOutputStream(20).apply {
            // AttributeProto: name="to" (1), i=toType (3), type=INT=2 (20)
            writeStringField(this, 1, "to")
            writeVarint(this, (3L shl 3) or WIRE_VARINT.toLong())
            writeVarint(this, toType)
            writeVarint(this, (20L shl 3) or WIRE_VARINT.toLong())
            writeVarint(this, 2L)
        }.toByteArray()
        return buildNodeBytes(
            inputs = listOf(input),
            outputs = listOf(output),
            name = name,
            opType = "Cast",
            rawAttributes = listOf(attr)
        )
    }

    private fun buildBinaryNode(name: String, opType: String, a: String, b: String, out: String): ByteArray {
        return buildNodeBytes(
            inputs = listOf(a, b),
            outputs = listOf(out),
            name = name,
            opType = opType,
            rawAttributes = emptyList()
        )
    }

    private fun buildNodeBytes(
        inputs: List<String>,
        outputs: List<String>,
        name: String,
        opType: String,
        rawAttributes: List<ByteArray>
    ): ByteArray {
        val baos = ByteArrayOutputStream(192)
        for (inp in inputs) writeStringField(baos, 1, inp)
        for (out in outputs) writeStringField(baos, 2, out)
        if (name.isNotEmpty()) writeStringField(baos, 3, name)
        writeStringField(baos, 4, opType)
        for (attr in rawAttributes) {
            writeVarint(baos, (5L shl 3) or WIRE_LENGTH_DELIMITED.toLong())
            writeVarint(baos, attr.size.toLong())
            baos.write(attr)
        }
        return baos.toByteArray()
    }

    private fun parseNode(bytes: ByteArray): ParsedNode {
        val inputs = ArrayList<String>(4)
        val outputs = ArrayList<String>(2)
        var name = ""
        var opType = ""
        var domain = ""
        val attrs = ArrayList<ByteArray>(4)

        val stream = bytes.inputStream()
        while (true) {
            val tag = readVarintOrEof(stream)
            if (tag < 0L) break
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 7L).toInt()
            if (wireType == WIRE_LENGTH_DELIMITED) {
                val len = readVarintStrict(stream).toInt()
                val payload = readExactBytes(stream, len)
                when (fieldNum) {
                    1 -> inputs.add(payload.toString(Charsets.UTF_8))
                    2 -> outputs.add(payload.toString(Charsets.UTF_8))
                    3 -> name = payload.toString(Charsets.UTF_8)
                    4 -> opType = payload.toString(Charsets.UTF_8)
                    5 -> attrs.add(payload)
                    7 -> domain = payload.toString(Charsets.UTF_8)
                }
            } else {
                skipWirePayload(stream, wireType)
            }
        }
        return ParsedNode(inputs, outputs, name, opType, domain, attrs)
    }

    private fun parseTinyTensorInfo(bytes: ByteArray): TinyTensorInfo? {
        var name = ""
        var dataType = 0
        var hasNumericData = false
        var allZero = true

        val stream = bytes.inputStream()
        while (true) {
            val tag = readVarintOrEof(stream)
            if (tag < 0L) break
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 7L).toInt()
            when {
                fieldNum == 2 && wireType == WIRE_VARINT -> {
                    dataType = readVarintStrict(stream).toInt()
                }
                fieldNum == 8 && wireType == WIRE_LENGTH_DELIMITED -> {
                    val len = readVarintStrict(stream).toInt()
                    name = readExactBytes(stream, len).toString(Charsets.UTF_8)
                }
                fieldNum == 9 && wireType == WIRE_LENGTH_DELIMITED -> {
                    val len = readVarintStrict(stream).toInt()
                    val raw = readExactBytes(stream, len)
                    hasNumericData = true
                    if (raw.any { it.toInt() != 0 }) allZero = false
                }
                fieldNum == 5 && wireType == WIRE_LENGTH_DELIMITED -> {
                    // packed or repeated int32_data
                    val len = readVarintStrict(stream).toInt()
                    val raw = readExactBytes(stream, len)
                    hasNumericData = true
                    if (raw.any { it.toInt() != 0 }) allZero = false
                }
                fieldNum == 5 && wireType == WIRE_VARINT -> {
                    hasNumericData = true
                    if (readVarintStrict(stream) != 0L) allZero = false
                }
                else -> skipWirePayload(stream, wireType)
            }
        }
        if (name.isEmpty()) return null
        val isIntType = dataType == 2 || dataType == 3 || dataType == 6 // UINT8=2, INT8=3, INT32=6
        return TinyTensorInfo(name = name, isAllZero = isIntType && hasNumericData && allZero)
    }

    private fun writeStringField(out: OutputStream, fieldNum: Int, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeVarint(out, (fieldNum.toLong() shl 3) or WIRE_LENGTH_DELIMITED.toLong())
        writeVarint(out, bytes.size.toLong())
        out.write(bytes)
    }

    private fun copyWireField(input: InputStream, out: OutputStream, tag: Long, wireType: Int) {
        writeVarint(out, tag)
        when (wireType) {
            WIRE_VARINT -> writeVarint(out, readVarintStrict(input))
            WIRE_FIXED64 -> out.write(readExactBytes(input, 8))
            WIRE_FIXED32 -> out.write(readExactBytes(input, 4))
            WIRE_LENGTH_DELIMITED -> {
                val len = readVarintStrict(input)
                writeVarint(out, len)
                var remaining = len
                val buf = ByteArray(64 * 1024)
                while (remaining > 0L) {
                    val toRead = minOf(remaining, buf.size.toLong()).toInt()
                    val r = input.read(buf, 0, toRead)
                    if (r <= 0) throw EOFException("Unexpected EOF while copying protobuf field")
                    out.write(buf, 0, r)
                    remaining -= r
                }
            }
            else -> throw IllegalStateException("Unsupported protobuf wireType=$wireType")
        }
    }

    private fun skipWirePayload(input: InputStream, wireType: Int) {
        when (wireType) {
            WIRE_VARINT -> readVarintStrict(input)
            WIRE_FIXED64 -> skipFully(input, 8L)
            WIRE_FIXED32 -> skipFully(input, 4L)
            WIRE_LENGTH_DELIMITED -> skipFully(input, readVarintStrict(input))
            else -> throw IllegalStateException("Unsupported protobuf wireType=$wireType")
        }
    }

    private fun readExactBytes(input: InputStream, count: Int): ByteArray {
        val out = ByteArray(count)
        var off = 0
        while (off < count) {
            val r = input.read(out, off, count - off)
            if (r <= 0) throw EOFException("Unexpected EOF reading $count bytes")
            off += r
        }
        return out
    }

    private fun skipFully(input: InputStream, count: Long) {
        var remaining = count
        val buf = ByteArray(16 * 1024)
        while (remaining > 0L) {
            val toRead = minOf(remaining, buf.size.toLong()).toInt()
            val r = input.read(buf, 0, toRead)
            if (r <= 0) throw EOFException("Unexpected EOF skipping $count bytes")
            remaining -= r
        }
    }

    private fun readVarintOrEof(input: InputStream): Long {
        var shift = 0
        var result = 0L
        var first = true
        while (true) {
            val b = input.read()
            if (b < 0) {
                return if (first) -1L else throw EOFException("Truncated varint")
            }
            first = false
            result = result or ((b.toLong() and 0x7FL) shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
            if (shift > 63) throw IllegalStateException("Malformed varint")
        }
    }

    private fun readVarintStrict(input: InputStream): Long {
        val v = readVarintOrEof(input)
        if (v < 0L) throw EOFException("Unexpected EOF reading varint")
        return v
    }

    private fun writeVarint(out: OutputStream, value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write((v.toInt() and 0x7F) or 0x80)
            v = v ushr 7
        }
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var count: Long = 0L
            private set

        override fun read(): Int {
            val r = super.read()
            if (r >= 0) count++
            return r
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val r = super.read(b, off, len)
            if (r > 0) count += r.toLong()
            return r
        }

        override fun skip(n: Long): Long {
            val r = super.skip(n)
            if (r > 0) count += r
            return r
        }
    }
}
