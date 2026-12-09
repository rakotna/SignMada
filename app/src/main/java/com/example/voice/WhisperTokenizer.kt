package com.example.voice

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Decodes Whisper GPT-2 byte-level BPE token IDs and resolves special prompt IDs
 * directly from Hugging Face `tokenizer.json` + `generation_config.json`.
 */
class WhisperTokenizer private constructor(
    private val idToToken: Array<String?>,
    private val specialTokenIds: Set<Int>,
    val sotTokenId: Int,
    val mgLangTokenId: Int,
    val transcribeTokenId: Int,
    val noTimestampsTokenId: Int,
    val eosTokenId: Int,
    val suppressTokens: Set<Int>,
    val beginSuppressTokens: Set<Int>
) {
    private val unicodeToByte: Map<Char, Byte> = buildUnicodeToByteMap()

    fun buildMalagasyPromptIds(): LongArray = longArrayOf(
        sotTokenId.toLong(),
        mgLangTokenId.toLong(),
        transcribeTokenId.toLong(),
        noTimestampsTokenId.toLong()
    )

    fun decode(ids: List<Int>): String {
        val bytes = ByteArrayOutputStream(ids.size * 6)
        for (id in ids) {
            if (id == eosTokenId) break
            if (id in specialTokenIds || id >= noTimestampsTokenId) continue
            if (id < 0 || id >= idToToken.size) continue
            val tok = idToToken[id] ?: continue
            for (ch in tok) {
                val b = unicodeToByte[ch]
                if (b != null) {
                    bytes.write(b.toInt() and 0xFF)
                } else {
                    bytes.write(ch.toString().toByteArray(Charsets.UTF_8))
                }
            }
        }
        return bytes.toByteArray()
            .toString(Charsets.UTF_8)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    companion object {
        fun load(tokenizerFile: File, generationConfigFile: File?): WhisperTokenizer {
            val root = JSONObject(tokenizerFile.readText(Charsets.UTF_8))
            val modelVocab = root.getJSONObject("model").getJSONObject("vocab")
            val addedTokens = root.optJSONArray("added_tokens")

            var maxId = 51865
            val keys = modelVocab.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val id = modelVocab.getInt(k)
                if (id > maxId) maxId = id
            }
            if (addedTokens != null) {
                for (i in 0 until addedTokens.length()) {
                    val id = addedTokens.getJSONObject(i).getInt("id")
                    if (id > maxId) maxId = id
                }
            }

            val idToToken = arrayOfNulls<String>(maxId + 1)
            val keys2 = modelVocab.keys()
            while (keys2.hasNext()) {
                val k = keys2.next()
                val id = modelVocab.getInt(k)
                if (id in idToToken.indices) idToToken[id] = k
            }

            val specialIds = HashSet<Int>()
            val tokenToId = HashMap<String, Int>()
            if (addedTokens != null) {
                for (i in 0 until addedTokens.length()) {
                    val obj = addedTokens.getJSONObject(i)
                    val id = obj.getInt("id")
                    val content = obj.getString("content")
                    val isSpecial = obj.optBoolean("special", true)
                    if (id in idToToken.indices) idToToken[id] = content
                    if (isSpecial) specialIds.add(id)
                    tokenToId[content] = id
                }
            }

            var sotId = tokenToId["<|startoftranscript|>"] ?: 50258
            var mgId = tokenToId["<|mg|>"] ?: 50349
            val transcribeId = tokenToId["<|transcribe|>"] ?: 50359
            var noTimestampsId = tokenToId["<|notimestamps|>"] ?: 50363
            var eosId = tokenToId["<|endoftext|>"] ?: 50257

            val suppress = HashSet<Int>()
            val beginSuppress = HashSet<Int>()

            if (generationConfigFile != null && generationConfigFile.exists()) {
                runCatching {
                    val gen = JSONObject(generationConfigFile.readText(Charsets.UTF_8))
                    if (gen.has("decoder_start_token_id")) sotId = gen.getInt("decoder_start_token_id")
                    if (gen.has("eos_token_id")) eosId = gen.getInt("eos_token_id")
                    if (gen.has("no_timestamps_token_id")) noTimestampsId = gen.getInt("no_timestamps_token_id")
                    gen.optJSONObject("lang_to_id")?.let { langMap ->
                        if (langMap.has("<|mg|>")) mgId = langMap.getInt("<|mg|>")
                    }
                    gen.optJSONArray("suppress_tokens")?.let { arr ->
                        for (i in 0 until arr.length()) suppress.add(arr.getInt(i))
                    }
                    gen.optJSONArray("begin_suppress_tokens")?.let { arr ->
                        for (i in 0 until arr.length()) beginSuppress.add(arr.getInt(i))
                    }
                }
            }

            specialIds.add(sotId)
            specialIds.add(eosId)

            return WhisperTokenizer(
                idToToken = idToToken,
                specialTokenIds = specialIds,
                sotTokenId = sotId,
                mgLangTokenId = mgId,
                transcribeTokenId = transcribeId,
                noTimestampsTokenId = noTimestampsId,
                eosTokenId = eosId,
                suppressTokens = suppress,
                beginSuppressTokens = beginSuppress
            )
        }

        private fun buildUnicodeToByteMap(): Map<Char, Byte> {
            val bs = ArrayList<Int>(256)
            for (b in 33..126) bs.add(b)
            for (b in 161..172) bs.add(b)
            for (b in 174..255) bs.add(b)
            val cs = ArrayList<Int>(bs)
            var n = 0
            for (b in 0..255) {
                if (b !in bs) {
                    bs.add(b)
                    cs.add(256 + n)
                    n++
                }
            }
            val map = HashMap<Char, Byte>(256)
            for (i in bs.indices) {
                map[cs[i].toChar()] = bs[i].toByte()
            }
            return map
        }
    }
}
