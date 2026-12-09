package com.example.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class WhisperOnnxEngine(private val context: Context) {

    companion object {
        const val MODEL_ID = "EzraFanantenana/whisper-small-malagasy"
        private const val HF_BASE_URL = "https://huggingface.co/$MODEL_ID/resolve/main/onnx-int8"
        private const val DIR_NAME = "whisper-mg-onnx-int8"
        private const val MAX_DECODE_TOKENS = 160
    }

    private data class RepoFileSpec(
        val name: String,
        val required: Boolean,
        val approxMb: Float
    )

    private val repoFiles = listOf(
        RepoFileSpec("tokenizer.json", required = true, approxMb = 2.5f),
        RepoFileSpec("generation_config.json", required = false, approxMb = 0.05f),
        RepoFileSpec("config.json", required = false, approxMb = 0.05f),
        RepoFileSpec("encoder_model.onnx", required = true, approxMb = 90f),
        RepoFileSpec("decoder_model.onnx", required = true, approxMb = 160f),
        RepoFileSpec("decoder_with_past_model.onnx", required = false, approxMb = 150f)
    )

    private val modelDir = File(context.filesDir, DIR_NAME)
    private val featureExtractor = WhisperFeatureExtractor()
    private val engineLock = ReentrantLock()

    @Volatile
    private var sessionsReady = false

    @Volatile
    private var released = false

    private var ortEnv: OrtEnvironment? = null
    private var encoderSession: OrtSession? = null
    private var decoderSession: OrtSession? = null
    private var decoderWithPastSession: OrtSession? = null
    private var tokenizer: WhisperTokenizer? = null

    fun isTokenConfigured(): Boolean {
        val tok = BuildConfig.HF_TOKEN.trim()
        return tok.isNotEmpty() && tok != "HF_TOKEN_DEFAULT_VALUE"
    }

    fun isModelDownloaded(): Boolean {
        val tok = File(modelDir, "tokenizer.json")
        val enc = File(modelDir, "encoder_model.onnx")
        val dec = File(modelDir, "decoder_model.onnx")
        return tok.exists() && tok.length() > 1024L &&
            enc.exists() && enc.length() > 1_000_000L &&
            dec.exists() && dec.length() > 1_000_000L
    }

    fun isReadyForInference(): Boolean = isModelDownloaded()

    fun getDownloadedSizeMb(): Long {
        if (!modelDir.exists()) return 0L
        val bytes = modelDir.listFiles()?.sumOf { if (it.isFile && !it.name.endsWith(".part")) it.length() else 0L } ?: 0L
        return bytes / (1024L * 1024L)
    }

    suspend fun downloadModelIfNeeded(
        onProgress: (stage: String, progress: Float) -> Unit
    ): WhisperResult = withContext(Dispatchers.IO) {
        if (isModelDownloaded()) {
            return@withContext WhisperResult.Success("Modèle ONNX int8 prêt")
        }
        if (!isTokenConfigured()) {
            return@withContext WhisperResult.Error(
                "HF_TOKEN manquant dans cette build. Utilisez l'émulateur AI Studio ou Generate APK avec Secrets."
            )
        }
        if (!isNetworkConnected()) {
            return@withContext WhisperResult.Error(
                "Connexion Internet requise pour télécharger une fois votre modèle Whisper depuis Hugging Face."
            )
        }

        if (!modelDir.exists()) modelDir.mkdirs()
        val token = BuildConfig.HF_TOKEN.trim()
        val totalWeight = repoFiles.sumOf { it.approxMb.toDouble() }.toFloat().coerceAtLeast(1f)
        var completedWeight = 0f

        for (spec in repoFiles) {
            val target = File(modelDir, spec.name)
            if (target.exists() && target.length() > 0L) {
                completedWeight += spec.approxMb
                onProgress("Vérifié : ${spec.name}", (completedWeight / totalWeight).coerceIn(0f, 1f))
                continue
            }

            val err = downloadFileWithRedirects(
                urlStr = "$HF_BASE_URL/${spec.name}",
                token = token,
                destFile = target,
                onFileProgress = { frac ->
                    val overall = (completedWeight + spec.approxMb * frac) / totalWeight
                    onProgress("Téléchargement ${spec.name}…", overall.coerceIn(0.02f, 0.99f))
                }
            )

            if (err != null) {
                if (spec.required) {
                    return@withContext WhisperResult.Error(err)
                }
            } else {
                completedWeight += spec.approxMb
            }
        }

        return@withContext if (isModelDownloaded()) {
            onProgress("Modèle Whisper ONNX int8 prêt hors-ligne !", 1f)
            WhisperResult.Success("Modèle téléchargé")
        } else {
            WhisperResult.Error("Téléchargement incomplet : fichiers ONNX requis manquants.")
        }
    }

    fun deleteDownloadedModel() {
        engineLock.withLock {
            closeSessionsLocked()
            runCatching { modelDir.deleteRecursively() }
        }
    }

    suspend fun transcribePcm(pcmFloat: FloatArray): WhisperResult = withContext(Dispatchers.IO) {
        if (!isModelDownloaded()) {
            return@withContext WhisperResult.Error("Modèle Whisper non encore téléchargé sur l'appareil.")
        }
        if (pcmFloat.isEmpty()) {
            return@withContext WhisperResult.Error("Audio vide.")
        }

        val melFeatures = featureExtractor.extract(pcmFloat)

        engineLock.withLock {
            if (released) {
                return@withLock WhisperResult.Error("Moteur Whisper fermé.")
            }
            val loadErr = ensureSessionsLoadedLocked()
            if (loadErr != null) {
                return@withLock WhisperResult.Error(loadErr)
            }

            val env = ortEnv ?: return@withLock WhisperResult.Error("OrtEnvironment indisponible.")
            val enc = encoderSession ?: return@withLock WhisperResult.Error("Encoder ONNX indisponible.")
            val dec = decoderSession ?: return@withLock WhisperResult.Error("Decoder ONNX indisponible.")
            val tok = tokenizer ?: return@withLock WhisperResult.Error("Tokenizer indisponible.")

            runCatching {
                val encInputName = enc.inputNames.firstOrNull() ?: "input_features"
                val melShape = longArrayOf(
                    1L,
                    WhisperFeatureExtractor.N_MELS.toLong(),
                    WhisperFeatureExtractor.N_FRAMES.toLong()
                )
                OnnxTensor.createTensor(env, FloatBuffer.wrap(melFeatures), melShape).use { melTensor ->
                    enc.run(mapOf(encInputName to melTensor)).use { encRes ->
                        val encHidden = encRes[0] as OnnxTensor
                        val tokenIds = decodeGreedy(env, dec, decoderWithPastSession, encHidden, tok)
                        val text = tok.decode(tokenIds)
                        if (text.isBlank()) {
                            WhisperResult.Error("Aucune parole malgache détectée.")
                        } else {
                            WhisperResult.Success(text)
                        }
                    }
                }
            }.getOrElse { err ->
                WhisperResult.Error("Erreur ONNX Whisper : ${err.message ?: "échec inférence"}")
            }
        }
    }

    private fun decodeGreedy(
        env: OrtEnvironment,
        dec: OrtSession,
        decWithPast: OrtSession?,
        encHidden: OnnxTensor,
        tok: WhisperTokenizer
    ): List<Int> {
        val prompt = tok.buildMalagasyPromptIds()
        val generated = ArrayList<Int>(32)

        var step0Res: OrtSession.Result? = null
        var prevPastRes: OrtSession.Result? = null

        try {
            step0Res = OnnxTensor.createTensor(env, arrayOf(prompt)).use { promptTensor ->
                val inputs = HashMap<String, OnnxTensor>(2)
                for (name in dec.inputNames) {
                    when {
                        name.contains("input_ids") -> inputs[name] = promptTensor
                        name.contains("encoder") -> inputs[name] = encHidden
                    }
                }
                dec.run(inputs)
            }

            val firstLogits = step0Res[0] as OnnxTensor
            var nextId = pickNextToken(
                logitsTensor = firstLogits,
                seqLen = prompt.size,
                tok = tok,
                isFirstStep = true
            )
            if (nextId == tok.eosTokenId) return generated
            generated.add(nextId)

            val canUsePast = decWithPast != null &&
                step0Res.size() > 1 &&
                decWithPast.inputNames.any { it.startsWith("past_key_values.") }

            var usePastActive = canUsePast
            var consecutiveSame = 1

            while (generated.size < MAX_DECODE_TOKENS) {
                if (usePastActive && decWithPast != null) {
                    val pastResult = runCatching {
                        val currentDecSource = prevPastRes ?: step0Res
                        OnnxTensor.createTensor(env, arrayOf(longArrayOf(nextId.toLong()))).use { stepTensor ->
                            val inputs = HashMap<String, OnnxTensor>(decWithPast.inputNames.size)
                            for (inName in decWithPast.inputNames) {
                                when {
                                    inName == "input_ids" -> inputs[inName] = stepTensor
                                    inName.startsWith("past_key_values.") -> {
                                        val presentName = "present." + inName.removePrefix("past_key_values.")
                                        val tensor = if (inName.contains(".encoder.")) {
                                            step0Res.get(presentName).orElse(null) as? OnnxTensor
                                        } else {
                                            currentDecSource.get(presentName).orElse(null) as? OnnxTensor
                                                ?: step0Res.get(presentName).orElse(null) as? OnnxTensor
                                        }
                                        if (tensor != null) {
                                            inputs[inName] = tensor
                                        }
                                    }
                                }
                            }
                            decWithPast.run(inputs)
                        }
                    }.getOrNull()

                    if (pastResult != null) {
                        if (prevPastRes != null && prevPastRes !== step0Res) {
                            runCatching { prevPastRes?.close() }
                        }
                        prevPastRes = pastResult
                        val logits = pastResult[0] as OnnxTensor
                        val picked = pickNextToken(
                            logitsTensor = logits,
                            seqLen = 1,
                            tok = tok,
                            isFirstStep = false
                        )
                        if (picked == tok.eosTokenId) break
                        consecutiveSame = if (picked == nextId) consecutiveSame + 1 else 1
                        if (consecutiveSame >= 5) break
                        nextId = picked
                        generated.add(picked)
                        continue
                    } else {
                        usePastActive = false
                    }
                }

                // Fallback without KV-cache if decoder_with_past_model.onnx is absent or unavailable
                val fullInput = LongArray(prompt.size + generated.size) { idx ->
                    if (idx < prompt.size) prompt[idx] else generated[idx - prompt.size].toLong()
                }
                val picked = OnnxTensor.createTensor(env, arrayOf(fullInput)).use { seqTensor ->
                    val inputs = HashMap<String, OnnxTensor>(2)
                    for (name in dec.inputNames) {
                        when {
                            name.contains("input_ids") -> inputs[name] = seqTensor
                            name.contains("encoder") -> inputs[name] = encHidden
                        }
                    }
                    dec.run(inputs).use { res ->
                        pickNextToken(
                            logitsTensor = res[0] as OnnxTensor,
                            seqLen = fullInput.size,
                            tok = tok,
                            isFirstStep = false
                        )
                    }
                }
                if (picked == tok.eosTokenId) break
                consecutiveSame = if (picked == nextId) consecutiveSame + 1 else 1
                if (consecutiveSame >= 5) break
                nextId = picked
                generated.add(picked)
            }
        } finally {
            if (prevPastRes != null && prevPastRes !== step0Res) {
                runCatching { prevPastRes?.close() }
            }
            runCatching { step0Res?.close() }
        }
        return generated
    }

    private fun pickNextToken(
        logitsTensor: OnnxTensor,
        seqLen: Int,
        tok: WhisperTokenizer,
        isFirstStep: Boolean
    ): Int {
        val fb = logitsTensor.floatBuffer
        val shape = logitsTensor.info.shape
        val vocabSize = shape.last().toInt()
        val lastRowOffset = (seqLen - 1).coerceAtLeast(0) * vocabSize

        var bestId = tok.eosTokenId
        var bestScore = Float.NEGATIVE_INFINITY
        for (id in 0 until vocabSize) {
            if (id != tok.eosTokenId && id >= tok.noTimestampsTokenId) continue
            if (id in tok.suppressTokens) continue
            if (isFirstStep && id in tok.beginSuppressTokens) continue
            val s = fb.get(lastRowOffset + id)
            if (s > bestScore) {
                bestScore = s
                bestId = id
            }
        }
        return bestId
    }

    private fun ensureSessionsLoadedLocked(): String? {
        if (sessionsReady && encoderSession != null && decoderSession != null && tokenizer != null) {
            return null
        }
        return runCatching {
            val tokFile = File(modelDir, "tokenizer.json")
            val genFile = File(modelDir, "generation_config.json")
            val encRaw = File(modelDir, "encoder_model.onnx")
            val decRaw = File(modelDir, "decoder_model.onnx")
            val decPastRaw = File(modelDir, "decoder_with_past_model.onnx")

            val encFile = OnnxConvIntegerPatcher.resolveAndroidCompatibleModel(encRaw, modelDir)
            val decFile = OnnxConvIntegerPatcher.resolveAndroidCompatibleModel(decRaw, modelDir)

            tokenizer = WhisperTokenizer.load(tokFile, genFile)
            val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(threads)
            }
            encoderSession = env.createSession(encFile.absolutePath, opts)
            decoderSession = env.createSession(decFile.absolutePath, opts)
            decoderWithPastSession = if (decPastRaw.exists() && decPastRaw.length() > 1_000_000L) {
                val decPastFile = OnnxConvIntegerPatcher.resolveAndroidCompatibleModel(decPastRaw, modelDir)
                runCatching { env.createSession(decPastFile.absolutePath, opts) }.getOrNull()
            } else {
                null
            }
            sessionsReady = true
            null
        }.getOrElse { err ->
            closeSessionsLocked()
            "Chargement ONNX Whisper échoué : ${err.message ?: "erreur"}"
        }
    }

    private fun downloadFileWithRedirects(
        urlStr: String,
        token: String,
        destFile: File,
        onFileProgress: (Float) -> Unit
    ): String? {
        val partFile = File(destFile.parentFile, "${destFile.name}.part")
        var currentUrl = urlStr
        var conn: HttpURLConnection? = null

        try {
            var redirects = 0
            while (redirects < 6) {
                conn?.disconnect()
                val url = URL(currentUrl)
                val host = url.host.lowercase()
                val isHfHost = host.endsWith("huggingface.co") || host.endsWith("hf.co")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = 20_000
                    readTimeout = 120_000
                    if (isHfHost) {
                        setRequestProperty("Authorization", "Bearer $token")
                    }
                }
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location")
                        ?: return "Redirection vide pour ${destFile.name}."
                    currentUrl = URL(url, loc).toString()
                    redirects++
                    continue
                }
                if (code == 401 || code == 403) {
                    return "Accès refusé ($code) sur $MODEL_ID : vérifiez HF_TOKEN (Read)."
                }
                if (code == 404) {
                    return "Fichier ${destFile.name} absent dans onnx-int8/ sur Hugging Face (404)."
                }
                if (code !in 200..299) {
                    return "Erreur HTTP $code lors du téléchargement de ${destFile.name}."
                }

                val totalLen = conn.contentLengthLong
                var downloaded = 0L
                val buf = ByteArray(64 * 1024)
                var lastPct = -1

                conn.inputStream.use { input ->
                    FileOutputStream(partFile).use { out ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            downloaded += read
                            if (totalLen > 0) {
                                val pct = ((downloaded * 100L) / totalLen).toInt()
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onFileProgress(downloaded.toFloat() / totalLen.toFloat())
                                }
                            }
                        }
                        out.flush()
                    }
                }
                if (destFile.exists()) destFile.delete()
                if (!partFile.renameTo(destFile)) {
                    partFile.copyTo(destFile, overwrite = true)
                    partFile.delete()
                }
                onFileProgress(1f)
                return null
            }
            return "Trop de redirections pour ${destFile.name}."
        } catch (e: Exception) {
            runCatching { partFile.delete() }
            return "Erreur téléchargement ${destFile.name} : ${e.message ?: "réseau"}"
        } finally {
            conn?.disconnect()
        }
    }

    private fun isNetworkConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun closeSessionsLocked() {
        sessionsReady = false
        runCatching { encoderSession?.close() }
        runCatching { decoderSession?.close() }
        runCatching { decoderWithPastSession?.close() }
        runCatching { ortEnv?.close() }
        encoderSession = null
        decoderSession = null
        decoderWithPastSession = null
        ortEnv = null
        tokenizer = null
    }

    fun release() {
        engineLock.withLock {
            released = true
            closeSessionsLocked()
        }
    }
}
