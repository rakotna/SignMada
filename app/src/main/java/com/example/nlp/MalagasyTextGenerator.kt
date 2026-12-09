package com.example.nlp

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.os.SystemClock
import com.example.model.SignEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class GlossTranslationResult(
    val rawInput: String,
    val normalizedGlosses: List<String>,
    val ruleSentence: String?,
    val rulePattern: String?,
    val neuralSentence: String?,
    val neuralSafe: Boolean,
    val finalSentence: String?,
    val sourceLabel: String,
    val corrections: List<String>,
    val unknownTokens: List<String>,
    val knownOnlyTokens: List<String>
)

class MalagasyTextGenerator(private val context: Context) {

    companion object {
        private const val PAD_ID = 0L
        private const val BOS_ID = 1L
        private const val EOS_ID = 2L
        private const val UNK_ID = 3L
        private const val MAX_SEQ_LEN = 120
    }

    val grammarEngine = MalagasyGrammarEngine(context)

    private val onnxLock = ReentrantLock()

    @Volatile
    private var onnxInitialized = false

    @Volatile
    private var released = false

    private var ortEnv: OrtEnvironment? = null
    private var encoderSession: OrtSession? = null
    private var decoderSession: OrtSession? = null
    private var itos: List<String> = emptyList()
    private var stoi: Map<Char, Long> = emptyMap()

    suspend fun ensureLoaded(): Long = withContext(Dispatchers.IO) {
        val t0 = SystemClock.elapsedRealtime()
        grammarEngine.ensureLoaded()
        if (onnxInitialized || released) {
            return@withContext (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
        }
        onnxLock.withLock {
            if (onnxInitialized || released) {
                return@withLock (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
            }
            val vocabJson = context.assets.open("vocab_chars.json")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            val arr = JSONArray(vocabJson)
            val list = ArrayList<String>(arr.length())
            val map = HashMap<Char, Long>(arr.length())
            for (i in 0 until arr.length()) {
                val tok = arr.getString(i)
                list.add(tok)
                if (i > 3 && tok.length == 1) {
                    map[tok[0]] = i.toLong()
                }
            }
            itos = list
            stoi = map

            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
            }
            val encBytes = context.assets.open("encoder_int8.onnx").use { it.readBytes() }
            val decBytes = context.assets.open("decoder_int8.onnx").use { it.readBytes() }
            val enc = env.createSession(encBytes, opts)
            val dec = env.createSession(decBytes, opts)

            ortEnv = env
            encoderSession = enc
            decoderSession = dec
            onnxInitialized = true
            (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
        }
    }

    fun isOnnxReady(): Boolean = onnxInitialized && !released

    fun indexCorpus(entries: List<SignEntry>) {
        grammarEngine.ensureLoaded()
        grammarEngine.indexSignCorpus(entries)
    }

    fun suggestNextWords(currentInput: String, maxCount: Int = 8): List<String> {
        return grammarEngine.suggestContextualGlosses(currentInput, maxCount)
    }

    fun normalizeSpokenToCorpus(spokenText: String): String {
        val norm = grammarEngine.normalizeInput(spokenText, spokenMode = true)
        return norm.glosses.joinToString(" ")
    }

    fun toAvatarSignInput(text: String, spokenMode: Boolean = true): String {
        return grammarEngine.toAvatarSignInput(text, spokenMode = spokenMode)
    }

    fun translateGlosses(
        rawInput: String,
        spokenTranscript: String? = null,
        spokenMode: Boolean = false
    ): GlossTranslationResult {
        grammarEngine.ensureLoaded()
        val norm = grammarEngine.normalizeInput(
            rawInput,
            spokenMode = spokenMode || !spokenTranscript.isNullOrBlank()
        )
        if (norm.glosses.isEmpty()) {
            val cleanSpoken = formatSpokenFallback(spokenTranscript)
            return GlossTranslationResult(
                rawInput = rawInput,
                normalizedGlosses = emptyList(),
                ruleSentence = null,
                rulePattern = null,
                neuralSentence = null,
                neuralSafe = false,
                finalSentence = cleanSpoken,
                sourceLabel = if (cleanSpoken != null) "Whisper Malagasy" else "Vide",
                corrections = norm.corrections,
                unknownTokens = norm.unknownTokens,
                knownOnlyTokens = norm.knownOnlyTokens
            )
        }

        val ruleHit = if (norm.unknownTokens.isEmpty()) {
            grammarEngine.applyRules(norm.glosses)
        } else {
            null
        }

        val neural = if (onnxInitialized && !released && norm.unknownTokens.isEmpty() && norm.knownOnlyTokens.isEmpty()) {
            runOnnxGreedy(norm.glosses.joinToString(" "))
        } else {
            null
        }

        val safeNeural = if (neural != null && norm.unknownTokens.isEmpty()) {
            grammarEngine.isSafeNeuralOutput(neural, norm.glosses)
        } else {
            false
        }

        val hybrid = if (norm.unknownTokens.isEmpty() && ruleHit == null && !(safeNeural && norm.knownOnlyTokens.isEmpty())) {
            grammarEngine.composeHybridMalagasy(norm.glosses, norm.inferredTime)
        } else {
            null
        }

        val cleanSpoken = formatSpokenFallback(spokenTranscript)

        val (finalSentence, sourceLabel) = when {
            ruleHit != null -> ruleHit.first to "Règle : ${ruleHit.second}"
            safeNeural && norm.knownOnlyTokens.isEmpty() -> neural to "Modèle ONNX int8"
            hybrid != null -> hybrid to if (norm.knownOnlyTokens.isNotEmpty()) "Composition signes" else "Générateur hybride"
            cleanSpoken != null -> cleanSpoken to "Whisper Malagasy"
            norm.unknownTokens.isNotEmpty() -> null to "Inconnu"
            else -> null to "Hors grammaire"
        }

        return GlossTranslationResult(
            rawInput = rawInput,
            normalizedGlosses = norm.glosses,
            ruleSentence = ruleHit?.first,
            rulePattern = ruleHit?.second,
            neuralSentence = neural,
            neuralSafe = safeNeural,
            finalSentence = finalSentence,
            sourceLabel = sourceLabel,
            corrections = norm.corrections,
            unknownTokens = norm.unknownTokens,
            knownOnlyTokens = norm.knownOnlyTokens
        )
    }

    private fun formatSpokenFallback(spokenTranscript: String?): String? {
        val cleaned = spokenTranscript?.trim().orEmpty()
        if (cleaned.isEmpty()) return null
        val cap = cleaned.replaceFirstChar { it.uppercaseChar() }
        return if (cap.last() in charArrayOf('.', '?', '!')) cap else "$cap."
    }

    suspend fun generatePhrases(
        topic: MalagasyTopic,
        seedInput: String,
        count: Int = 4
    ): List<GeneratedMalagasyPhrase> {
        grammarEngine.ensureLoaded()
        val norm = grammarEngine.normalizeInput(seedInput)
        val out = ArrayList<GeneratedMalagasyPhrase>(count)

        val live = translateGlosses(seedInput)
        if (live.finalSentence != null && live.normalizedGlosses.isNotEmpty()) {
            out.add(
                GeneratedMalagasyPhrase(
                    glosses = live.normalizedGlosses.joinToString(" "),
                    malagasyText = live.finalSentence,
                    sourceLabel = live.sourceLabel,
                    topic = topic
                )
            )
        }

        val need = (count - out.size).coerceAtLeast(1)
        val sampled = grammarEngine.sampleFromToutesLesPhrases(
            topic = topic,
            seedGlosses = norm.glosses,
            count = count
        )
        for (item in sampled) {
            if (out.size >= count) break
            if (out.none { it.malagasyText.equals(item.malagasyText, ignoreCase = true) }) {
                out.add(item)
            }
        }
        return out.take(count.coerceAtLeast(need))
    }

    private fun runOnnxGreedy(glossText: String): String? {
        if (glossText.isBlank() || itos.isEmpty()) return null
        return onnxLock.withLock {
            val env = ortEnv ?: return@withLock null
            val enc = encoderSession ?: return@withLock null
            val dec = decoderSession ?: return@withLock null
            if (released) return@withLock null

            val srcIds = encodeSrc(glossText)
            val vocabSize = itos.size

            runCatching {
                OnnxTensor.createTensor(env, arrayOf(srcIds)).use { srcTensor ->
                    enc.run(mapOf("src" to srcTensor)).use { encRes ->
                        val memTensor = encRes[0] as OnnxTensor
                        val ys = ArrayList<Long>(32).apply { add(BOS_ID) }
                        for (step in 0 until MAX_SEQ_LEN) {
                            val tgtArr = LongArray(ys.size) { ys[it] }
                            var nextId = EOS_ID
                            OnnxTensor.createTensor(env, arrayOf(tgtArr)).use { tgtTensor ->
                                dec.run(mapOf("tgt" to tgtTensor, "memory" to memTensor)).use { decRes ->
                                    val lgTensor = decRes[0] as OnnxTensor
                                    val fb = lgTensor.floatBuffer
                                    val offset = (ys.size - 1) * vocabSize
                                    var bestIdx = 0
                                    var bestVal = Float.NEGATIVE_INFINITY
                                    for (v in 0 until vocabSize) {
                                        val score = fb.get(offset + v)
                                        if (score > bestVal) {
                                            bestVal = score
                                            bestIdx = v
                                        }
                                    }
                                    nextId = bestIdx.toLong()
                                }
                            }
                            ys.add(nextId)
                            if (nextId == EOS_ID || nextId == PAD_ID) break
                        }
                        decodeIds(ys.drop(1))
                    }
                }
            }.getOrNull()
        }
    }

    private fun encodeSrc(text: String): LongArray {
        val clippedLen = minOf(text.length, MAX_SEQ_LEN - 1)
        val out = LongArray(clippedLen + 1)
        for (i in 0 until clippedLen) {
            out[i] = stoi[text[i]] ?: UNK_ID
        }
        out[clippedLen] = EOS_ID
        return out
    }

    private fun decodeIds(ids: List<Long>): String {
        val sb = StringBuilder(ids.size)
        for (id in ids) {
            if (id == EOS_ID || id == PAD_ID) break
            val idx = id.toInt()
            if (idx > 3 && idx < itos.size) {
                sb.append(itos[idx])
            }
        }
        return sb.toString()
    }

    fun release() {
        onnxLock.withLock {
            released = true
            onnxInitialized = false
            runCatching { encoderSession?.close() }
            runCatching { decoderSession?.close() }
            runCatching { ortEnv?.close() }
            encoderSession = null
            decoderSession = null
            ortEnv = null
        }
    }
}
