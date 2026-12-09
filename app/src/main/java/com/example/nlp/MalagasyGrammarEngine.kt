package com.example.nlp

import android.content.Context
import com.example.model.SignEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.text.Normalizer
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

enum class MalagasyTopic(val label: String, val subtitle: String) {
    AUTO("Auto", "Selon vos signes"),
    GREETINGS("Fiarahabana", "Salutations & questions"),
    ACTIONS("Hetsika", "Verbes, passé & futur"),
    NEEDS("Filàna & Fividy", "Besoins, achats & goûts"),
    PLACES_TIME("Toerana & Fotoana", "Lieux, transports & jours"),
    DESCRIPTIONS("Toetra", "États, métiers & adjectifs")
}

data class GeneratedMalagasyPhrase(
    val glosses: String,
    val malagasyText: String,
    val sourceLabel: String,
    val topic: MalagasyTopic
)

data class NormalizationResult(
    val glosses: List<String>,
    val unknownTokens: List<String>,
    val knownOnlyTokens: List<String>,
    val corrections: List<String>,
    val inferredTime: String? = null
)

private data class PatternDef(
    val name: String,
    val trig: List<String>,
    val slots: List<String>,
    val mods: String,
    val needPron: Boolean = false,
    val render: (ModCtx, List<Any>) -> String?
)

private data class ModCtx(
    var pron: String? = null,
    var neg: Boolean = false,
    var time: String? = null,
    var polite: Boolean = false
)

private data class VerbPhrase(
    val verb: String,
    val objs: List<Pair<String, String>>
)

class MalagasyGrammarEngine(private val context: Context) {

    @Volatile
    private var loaded = false

    private val pronMap = HashMap<String, String>()
    private val classes = HashMap<String, Set<String>>()
    private val classLists = HashMap<String, List<String>>()
    private val verbObj = HashMap<String, List<Pair<String, String>>>()
    private val intrans = LinkedHashSet<String>()
    private val greetMap = LinkedHashMap<String, String>()
    private val placeExc = HashMap<String, String>()
    private val dispMap = HashMap<String, String>()
    private val bodyPoss = HashMap<String, String>()
    private val possYou = HashMap<String, String>()
    private val numWords = ArrayList<String>()
    private val digitsMap = HashMap<String, String>()
    private val days = ArrayList<String>()
    private val parts = ArrayList<String>()
    private val months = ArrayList<String>()
    private val tenseTime = HashMap<String, String>()
    private val allowedWords = HashSet<String>()

    private val timeOther = HashSet<String>()
    private val allTime = HashSet<String>()
    private val allVerbs = HashSet<String>()
    private val skillVerbs = setOf(
        "mandihy", "mihazakazaka", "mamaky", "manoratra",
        "mahandro", "miresaka", "milalao", "mitondra", "mianatra"
    )

    private val vocabAll = HashSet<String>()
    private val signWords = HashSet<String>()
    private val signDisplayByKey = HashMap<String, String>()
    private val multiUnderscoreWords = ArrayList<String>()
    private val patterns = ArrayList<PatternDef>()

    private val reverseBodyPoss = HashMap<String, String>()
    private val reversePossYou = HashMap<String, String>()
    private val reversePlaceExc = HashMap<String, String>()
    private val reverseDigitsMap = HashMap<String, String>()

    private val stopWords = setOf("ny", "ve", "no", "any", "eto", "ao", "dia", "amin'ny", "amin")
    private val spokenStopWords = stopWords + setOf(
        "tany", "teto", "tao", "sy", "ary", "mba", "koa", "ka", "fa", "e", "va",
        "tompoko", "ilay", "amin'", "izao", "re", "indray", "honohono"
    )
    private val aliasTokens = mapOf(
        "aho" to "izaho",
        "ahy" to "izaho",
        "amiko" to "izaho",
        "anao" to "ianao",
        "aminao" to "ianao",
        "aminy" to "izy",
        "te" to "maniry"
    )
    private val aliasPhrases = linkedMapOf(
        "iza no anaranao" to "inona anarana",
        "inona ny anaranao" to "inona anarana",
        "misaotra betsaka" to "misaotra",
        "misaotra tompoko" to "misaotra",
        "azafady tompoko" to "azafady",
        "inona no vaovao" to "inona vaovao",
        "inona ny vaovao" to "inona vaovao",
        "firy ny vidin'ny" to "firy",
        "firy ny vidiny" to "firy",
        "manao ahoana ianao" to "manahoana ianao",
        "manao ahoana" to "manahoana ianao",
        "salama ve ianao" to "salama ianao",
        "misaotra anao" to "misaotra ianao",
        "faly mihaona aminao" to "faly mihaona",
        "afaka manampy ahy ve ianao" to "manampy",
        "mandra-pihaona" to "veloma",
        "mandra pihaona" to "veloma",
        "tsy maninona" to "tsara",
        "tonga soa" to "mandrosoa",
        "tsy haiko" to "tsy mahafantatra",
        "fantatro" to "mahafantatra",
        "tsy misy" to "tsy misy",
        "haiko" to "mahafantatra"
    )
    private val expandMap = mapOf(
        "tsy_mahay" to listOf("tsy", "mahay"),
        "mamaky_boky" to listOf("mamaky", "boky"),
        "mandoa_vola" to listOf("mandoa", "vola"),
        "manasa_tanana" to listOf("manasa", "tanana"),
        "tsy_maintsy" to listOf("tsy", "maintsy"),
        "tsy_misy" to listOf("tsy", "misy"),
        "tsy_tia" to listOf("tsy", "tia")
    )
    private val avatarPronounFallback = mapOf(
        "izahay" to "izaho",
        "isika" to "izaho",
        "ianareo" to "ianao"
    )
    private val avatarNumberToSign = mapOf(
        "iray" to "isa",
        "1" to "isa",
        "roa" to "2",
        "telo" to "3",
        "efatra" to "4",
        "dimy" to "5",
        "enina" to "6",
        "fito" to "7",
        "valo" to "8",
        "sivy" to "9",
        "folo" to "10"
    )
    private val modalGlosses = setOf("maniry", "maintsy", "afaka", "mahay", "andao")

    // Voice bridge when user speaks in French
    private val frenchToMalagasy = mapOf(
        "bonjour" to "manahoana", "salut" to "manahoana", "merci" to "misaotra",
        "pardon" to "azafady", "excusez" to "azafady", "oui" to "eny", "non" to "tsia",
        "au revoir" to "veloma", "je" to "izaho", "moi" to "izaho", "tu" to "ianao",
        "vous" to "ianao", "qui" to "iza", "quoi" to "inona", "ou" to "aiza",
        "pourquoi" to "nahoana", "combien" to "firy", "hopital" to "hopitaly",
        "ecole" to "sekoly", "maison" to "trano", "bureau" to "birao",
        "medecin" to "dokotera", "docteur" to "dokotera", "eau" to "rano",
        "riz" to "vary", "pain" to "mofo", "cafe" to "kafe", "the" to "dite",
        "manger" to "mihinana", "boire" to "misotro", "aller" to "mandeha",
        "travailler" to "miasa", "apprendre" to "mianatra", "demain" to "rahampitso",
        "hier" to "omaly", "aujourdhui" to "androany", "famille" to "havana",
        "maman" to "mama", "papa" to "dada", "enfants" to "ankizy", "enfant" to "zanaka",
        "voiture" to "fiarakodia", "malade" to "marary", "heureux" to "faly",
        "triste" to "malahelo", "besoin" to "mila", "acheter" to "mividy",
        "avoir" to "manana", "aimer" to "tia", "pouvoir" to "afaka"
    )

    fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val raw = context.assets.open("lexicon.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(raw)

            parseStringMap(root.getJSONObject("pron"), pronMap)

            val clsObj = root.getJSONObject("classes")
            val clsKeys = clsObj.keys()
            while (clsKeys.hasNext()) {
                val k = clsKeys.next()
                val list = parseStringList(clsObj.getJSONArray(k))
                classLists[k] = list
                classes[k] = list.toSet()
            }

            val verbsObj = root.getJSONObject("verbs")
            val vKeys = verbsObj.keys()
            while (vKeys.hasNext()) {
                val v = vKeys.next()
                val arr = verbsObj.getJSONArray(v)
                val pairs = ArrayList<Pair<String, String>>(arr.length())
                for (i in 0 until arr.length()) {
                    val pairArr = arr.getJSONArray(i)
                    pairs.add(pairArr.getString(0) to pairArr.getString(1))
                }
                verbObj[v] = pairs
            }

            intrans.addAll(parseStringList(root.getJSONArray("intrans")))
            parseStringMap(root.getJSONObject("greet"), greetMap)
            parseStringMap(root.getJSONObject("place_exc"), placeExc)
            parseStringMap(root.getJSONObject("disp"), dispMap)
            parseStringMap(root.getJSONObject("body_poss"), bodyPoss)
            parseStringMap(root.getJSONObject("poss_you"), possYou)
            numWords.addAll(parseStringList(root.getJSONArray("numw")))
            parseStringMap(root.getJSONObject("digits"), digitsMap)
            days.addAll(parseStringList(root.getJSONArray("days")))
            parts.addAll(parseStringList(root.getJSONArray("parts")))
            months.addAll(parseStringList(root.getJSONArray("months")))
            parseStringMap(root.getJSONObject("tense_time"), tenseTime)
            allowedWords.addAll(parseStringList(root.getJSONArray("allowed")))

            timeOther.addAll(days)
            timeOther.addAll(parts)
            timeOther.addAll(months)
            allTime.addAll(tenseTime.keys)
            allTime.addAll(timeOther)
            allVerbs.addAll(verbObj.keys)
            allVerbs.addAll(intrans)

            buildPatterns()

            vocabAll.addAll(pronMap.keys)
            vocabAll.addAll(allTime)
            vocabAll.addAll(numWords)
            vocabAll.addAll(
                listOf(
                    "tsy", "azafady", "maniry", "andao", "afaka", "mahay", "mila",
                    "manana", "tia", "firy", "aiza", "misy", "inona", "nahoana",
                    "manampy", "iza", "mahafantatra", "maintsy", "ora", "taona",
                    "anarana", "vaovao", "mihaona", "marary", "andro"
                )
            )
            classLists.values.forEach { vocabAll.addAll(it) }
            patterns.forEach { vocabAll.addAll(it.trig) }
            vocabAll.addAll(allVerbs)
            vocabAll.addAll(greetMap.keys)

            reverseBodyPoss.clear()
            bodyPoss.forEach { (k, v) -> reverseBodyPoss[stripAccents(v.lowercase())] = k }
            reversePossYou.clear()
            possYou.forEach { (k, v) -> reversePossYou[stripAccents(v.lowercase())] = k }
            reversePlaceExc.clear()
            placeExc.forEach { (k, v) -> reversePlaceExc[stripAccents(v.lowercase())] = k }
            reverseDigitsMap.clear()
            digitsMap.forEach { (digit, word) -> reverseDigitsMap[word] = digit }

            loaded = true
        }
    }

    fun indexSignCorpus(entries: List<SignEntry>) {
        signWords.clear()
        signDisplayByKey.clear()
        multiUnderscoreWords.clear()
        for (e in entries) {
            val id = stripAccents(e.id.lowercase().trim())
            val w = stripAccents(e.word.lowercase().trim()).replace(' ', '_')
            signWords.add(id)
            signDisplayByKey[id] = e.word
            if (w.isNotBlank()) {
                signWords.add(w)
                signDisplayByKey[w] = e.word
            }
        }
        multiUnderscoreWords.addAll(
            signWords.filter { '_' in it }.sortedByDescending { it.length }
        )
    }

    fun normalizeInput(text: String, spokenMode: Boolean = false): NormalizationResult {
        ensureLoaded()
        val corrections = ArrayList<String>()
        var s = stripAccents(text.lowercase())
            .replace(Regex("[^a-z0-9'_\\- ]"), " ")
            .trim()

        // Optional French spoken word bridge for voice mode
        val spaced = s.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (spaced.isNotEmpty()) {
            val bridged = spaced.map { tok ->
                if (tok in vocabAll || tok in signWords) tok else (frenchToMalagasy[tok] ?: tok)
            }
            s = bridged.joinToString(" ")
        }

        for ((k, v) in aliasPhrases) {
            val regex = Regex("(?<![a-z])${Regex.escape(k)}(?![a-z])")
            s = regex.replace(s, v)
        }
        // Normalize hyphenated words only after aliasPhrases (preserves "mandra-pihaona", "an-trano")
        for (m in multiUnderscoreWords) {
            val plain = m.replace('_', ' ')
            val regex = Regex("(?<![a-z_])${Regex.escape(plain)}(?![a-z_])")
            s = regex.replace(s, m)
        }

        val activeStopWords = if (spokenMode) spokenStopWords else stopWords
        val expandedTokens = ArrayList<String>()
        for (rawTok in s.split(Regex("\\s+")).filter { it.isNotBlank() }) {
            val tok = digitsMap[rawTok] ?: aliasTokens[rawTok] ?: rawTok
            if (tok in activeStopWords) continue
            val exp = expandMap[tok]
            if (exp != null) expandedTokens.addAll(exp) else expandedTokens.add(tok)
        }

        val out = ArrayList<String>()
        val unknown = ArrayList<String>()
        val knownOnly = ArrayList<String>()
        var inferredTime: String? = null

        for (rawTok in expandedTokens) {
            val t = rawTok.trim('-')
            if (t.isEmpty()) continue
            if (t in vocabAll) {
                out.add(t)
                continue
            }
            if (t in signWords) {
                out.add(t)
                knownOnly.add(t)
                continue
            }

            // Try spoken Malagasy morphological lemmatization (deconjugation, possessives, locatives)
            val lemma = lemmatizeSpokenToken(t)
            if (lemma != null) {
                if (lemma.inferredTime != null && inferredTime == null) {
                    inferredTime = lemma.inferredTime
                }
                for (lt in lemma.tokens) {
                    if (lt in vocabAll) {
                        out.add(lt)
                    } else if (lt in signWords) {
                        out.add(lt)
                        knownOnly.add(lt)
                    } else {
                        unknown.add(lt)
                    }
                }
                if (lemma.tokens.joinToString(" ") != t) {
                    corrections.add("$t→${lemma.tokens.joinToString(" ")}")
                }
                continue
            }

            // Handle hyphenated sub-words (e.g. "lalam-by" or "basket-ball")
            if ('-' in t) {
                val joinedUnderscore = t.replace('-', '_')
                if (joinedUnderscore in signWords) {
                    out.add(joinedUnderscore)
                    knownOnly.add(joinedUnderscore)
                    continue
                }
            }

            val fixed = safeCorrect(t)
            if (fixed != null) {
                corrections.add("$t→$fixed")
                out.add(fixed)
                if (fixed !in vocabAll) knownOnly.add(fixed)
            } else {
                unknown.add(t)
            }
        }

        val hasExplicitTime = out.any { it in allTime }
        val hasModal = out.any { it in modalGlosses }
        val usableInferredTime = if (!hasExplicitTime && !hasModal) inferredTime else null
        if (spokenMode && usableInferredTime != null) {
            out.add(usableInferredTime)
        }

        return NormalizationResult(
            glosses = out,
            unknownTokens = unknown,
            knownOnlyTokens = knownOnly,
            corrections = corrections,
            inferredTime = inferredTime
        )
    }

    /**
     * Converts raw spoken Malagasy OR glosses into a clean space-separated token string
     * optimized for matching `index.json` signs on the Avatar player:
     * - keeps compound signs whole (mamaky_boky, tsy_maintsy, manasa_tanana…)
     * - maps numbers `iray..folo` to `isa` / `2..10`
     * - maps missing plural pronouns (`izahay`, `isika`, `ianareo`) to closest sign pronouns
     * - preserves inferred past/future markers (`omaly` / `rahampitso`) for sign language order
     */
    fun toAvatarSignInput(text: String, spokenMode: Boolean = true): String {
        ensureLoaded()
        val norm = normalizeInput(text, spokenMode = spokenMode)
        val rawTokens = norm.glosses.toMutableList()
        if (norm.inferredTime != null &&
            rawTokens.none { it in allTime } &&
            rawTokens.none { it in modalGlosses }
        ) {
            rawTokens.add(norm.inferredTime)
        }
        val mapped = ArrayList<String>(rawTokens.size)
        var i = 0
        while (i < rawTokens.size) {
            if (i + 1 < rawTokens.size) {
                val pairUnder = "${rawTokens[i]}_${rawTokens[i + 1]}"
                if (pairUnder in signWords) {
                    mapped.add(pairUnder.replace('_', ' '))
                    i += 2
                    continue
                }
            }
            val tok = rawTokens[i]
            val avatarTok = avatarNumberToSign[tok]
                ?: avatarPronounFallback[tok]
                ?: tok.replace('_', ' ')
            mapped.add(avatarTok)
            i += 1
        }
        return mapped.joinToString(" ")
    }

    fun composeHybridMalagasy(glosses: List<String>, inferredTime: String? = null): String? {
        ensureLoaded()
        if (glosses.isEmpty()) return null

        var pron: String? = null
        var neg = false
        var time: String? = null
        var polite = false
        val body = ArrayList<String>()

        for (g in glosses) {
            when {
                g in pronMap && pron == null -> pron = g
                g == "tsy" && !neg -> neg = true
                g in allTime && time == null -> time = g
                g == "azafady" && !polite -> polite = true
                else -> body.add(g)
            }
        }
        if (time == null && inferredTime != null) time = inferredTime
        if (body.isEmpty() && pron == null) return null

        val tense = tenseTime[time] ?: "present"
        val timeOut = timePhrase(time)
        val pronOut = if (pron != null) (pronMap[pron] ?: "aho") else ""

        fun formatDisplay(tok: String): String {
            dispMap[tok]?.let { return it }
            signDisplayByKey[tok]?.let { return it }
            return tok.replace('_', ' ')
        }

        val first = body.firstOrNull()
        val rendered = when {
            first == "aiza" -> {
                val target = body.drop(1).joinToString(" ") { formatDisplay(it) }
                if (target.isNotBlank()) "Aiza ny $target?" else "Aiza ianao?"
            }
            first == "firy" -> {
                val target = body.drop(1).joinToString(" ") { formatDisplay(it) }
                if (target.isNotBlank()) "Firy ny vidin'ny $target?" else "Firy izao?"
            }
            first == "misy" -> {
                val target = body.drop(1).joinToString(" ") { formatDisplay(it) }
                when {
                    neg && target.isNotBlank() -> sent("tsy misy", target, timeOut)
                    target.isNotBlank() -> sent("misy", target, "ve", timeOut, end = "?")
                    else -> sent(if (neg) "tsy misy" else "misy", timeOut)
                }
            }
            first == "maniry" && body.size >= 2 -> {
                val rest = body.drop(1)
                val v = rest.firstOrNull { it in allVerbs }
                val objs = rest.filter { it != v }.joinToString(" ") { formatDisplay(it) }
                val pred = if (v != null) "te ${conj(v, "future")}" else "te"
                sent(if (neg) "tsy" else "", pred, objs, pronOut.ifEmpty { "aho" }, timeOut)
            }
            body.any { it in allVerbs } -> {
                val v = body.first { it in allVerbs }
                val objs = body.filter { it != v }
                val objPhrase = objs.joinToString(" ") { obj ->
                    val fmt = verbObj[v]?.firstOrNull { (cls, _) -> classes[cls]?.contains(obj) == true }?.second
                    if (fmt != null) {
                        formatObj(fmt, obj)
                    } else if (v == "mandeha") {
                        "any amin'ny ${formatDisplay(obj)}"
                    } else {
                        formatDisplay(obj)
                    }
                }
                val conjugated = conj(v, tense)
                sent(if (neg) "tsy" else "", conjugated, objPhrase, pronOut, timeOut)
            }
            else -> {
                val words = body.joinToString(" ") { formatDisplay(it) }
                sent(if (neg) "tsy" else "", words, pronOut, timeOut)
            }
        }

        return if (polite) "Azafady, ${lowFirst(rendered)}" else rendered
    }

    private data class LemmaMatch(
        val tokens: List<String>,
        val inferredTime: String? = null
    )

    private fun lemmatizeSpokenToken(tok: String): LemmaMatch? {
        reverseBodyPoss[tok]?.let { return LemmaMatch(listOf(it)) }
        reversePossYou[tok]?.let { return LemmaMatch(listOf(it, "ianao")) }
        reversePlaceExc[tok]?.let { return LemmaMatch(listOf(it)) }

        when (tok) {
            "anaranao" -> return LemmaMatch(listOf("anarana", "ianao"))
            "anarako" -> return LemmaMatch(listOf("anarana", "izaho"))
            "ankizinao" -> return LemmaMatch(listOf("ankizy", "ianao"))
            "taiza" -> return LemmaMatch(listOf("aiza"), inferredTime = "omaly")
        }

        // Deconjugate Malagasy verbs: n- (past) / h- (future) -> m-
        if (tok.length >= 4 && (tok[0] == 'n' || tok[0] == 'h')) {
            val mCandidate = "m" + tok.substring(1)
            if (mCandidate in allVerbs || mCandidate in vocabAll || mCandidate in signWords) {
                val tenseMarker = if (tok[0] == 'n') "omaly" else "rahampitso"
                return LemmaMatch(listOf(mCandidate), inferredTime = tenseMarker)
            }
        }

        // Strip locative prefixes an- / am- (e.g. an-trano, an-tsekoly, am-piangonana)
        if (tok.startsWith("an-") || tok.startsWith("am-")) {
            val rawStem = tok.substring(3)
            val candidates = ArrayList<String>(4).apply {
                add(rawStem)
                if (rawStem.startsWith("ts")) add("s" + rawStem.substring(2))
                if (rawStem.startsWith("p")) add("f" + rawStem.substring(1))
                if (rawStem.startsWith("b")) add("v" + rawStem.substring(1))
            }
            val hit = candidates.firstOrNull { it in vocabAll || it in signWords }
            if (hit != null) return LemmaMatch(listOf(hit))
        }

        // Strip possessive suffixes -ko / -nao
        if (tok.length >= 5 && tok.endsWith("ko")) {
            val stem = tok.dropLast(2)
            val hit = listOf(stem, "${stem}a").firstOrNull { it in vocabAll || it in signWords }
            if (hit != null) return LemmaMatch(listOf(hit))
        }
        if (tok.length >= 6 && tok.endsWith("nao")) {
            val stem = tok.dropLast(3)
            val hit = listOf(stem, "${stem}a").firstOrNull { it in vocabAll || it in signWords }
            if (hit != null) return LemmaMatch(listOf(hit, "ianao"))
        }

        return null
    }

    fun applyRules(glosses: List<String>): Pair<String, String>? {
        ensureLoaded()
        if (glosses.isEmpty()) return null
        for (pat in patterns) {
            val res = applyPattern(pat, glosses)
            if (res != null) return res to pat.name
        }
        return null
    }

    fun isSafeNeuralOutput(output: String?, glosses: List<String>): Boolean {
        ensureLoaded()
        if (output.isNullOrBlank() || output == "~") return false
        if (output.last() != '.' && output.last() != '?') return false
        val words = Regex("[a-z'\\-]+").findAll(output.lowercase()).map { it.value }.toList()
        if (words.any { it !in allowedWords }) return false
        val low = output.lowercase()
        val must = HashSet<String>().apply {
            classes["need"]?.let(::addAll)
            classes["where"]?.let(::addAll)
            classes["food"]?.let(::addAll)
        }
        return glosses.filter { it in must }.all { g ->
            low.contains(g) || placeExc[g]?.let { low.contains(it) } == true
        }
    }

    fun suggestContextualGlosses(currentInput: String, maxCount: Int = 8): List<String> {
        ensureLoaded()
        val norm = normalizeInput(currentInput).glosses
        val last = norm.lastOrNull()
        val suggestions = LinkedHashSet<String>()

        if (last == null) {
            listOf("izaho", "ianao", "manahoana", "aiza", "firy", "mila", "mandeha", "andao")
                .forEach { suggestions.add(it) }
        } else {
            // Grammar-aware slot completion!
            val spec = verbObj[last]
            if (spec != null) {
                spec.flatMap { (cls, _) -> classLists[cls].orEmpty().take(3) }
                    .forEach { suggestions.add(it) }
            }
            when (last) {
                "izaho", "ianao", "izy", "isika" -> listOf("mila", "mandeha", "mividy", "mihinana", "manana", "maniry", "afaka", "tsy")
                "mila" -> listOf("dokotera", "rano", "vola", "fanafody", "taxi", "mofo")
                "mividy" -> listOf("vary", "mofo", "akanjo", "kiraro", "boky", "voankazo")
                "manana" -> listOf("zanaka", "vola", "trano", "alika", "fiarakodia")
                "aiza" -> listOf("hopitaly", "sekoly", "birao", "trano", "ianao")
                "firy" -> listOf("vary", "mofo", "ora", "taona", "tapakila")
                "mandeha" -> listOf("sekoly", "hopitaly", "antananarivo", "antsirabe", "bus", "taxi")
                "tsy" -> listOf("maintsy", "misy", "mihinana", "mahay", "tia")
                "marary" -> listOf("nify", "tanana", "vava", "izaho")
                else -> listOf("androany", "rahampitso", "omaly", "azafady", "tsara", "vaovao", "izaho")
            }.forEach { if (it !in norm) suggestions.add(it) }
        }
        return suggestions.take(maxCount)
    }

    suspend fun sampleFromToutesLesPhrases(
        topic: MalagasyTopic,
        seedGlosses: List<String>,
        count: Int = 3
    ): List<GeneratedMalagasyPhrase> = withContext(Dispatchers.IO) {
        ensureLoaded()
        val seedSet = seedGlosses.map { it.lowercase() }.filter { it.length >= 2 }.toSet()
        val topicKeywords = topicKeywordsFor(topic)
        val out = ArrayList<GeneratedMalagasyPhrase>(count)
        val seen = HashSet<String>()

        // Fast stratified sampling from toutes_les_phrases.zip (~7.8 MB deflate -> stream scan with early skip/stop)
        val matchedLines = ArrayList<Pair<String, String>>(120)
        val fallbackLines = ArrayList<Pair<String, String>>(80)

        runCatching {
            context.assets.open("toutes_les_phrases.zip").use { rawIn ->
                ZipInputStream(rawIn).use { zis ->
                    if (zis.nextEntry != null) {
                        val reader = BufferedReader(InputStreamReader(zis, Charsets.UTF_8), 32768)
                        reader.readLine() // skip header
                        var lineIdx = 0
                        val stride = when (topic) {
                            MalagasyTopic.GREETINGS -> 17
                            MalagasyTopic.DESCRIPTIONS -> 97
                            else -> 541
                        }
                        var line = reader.readLine()
                        while (line != null) {
                            val tab = line.indexOf('\t')
                            if (tab > 0) {
                                val g = line.substring(0, tab)
                                val p = line.substring(tab + 1)
                                val gTokens = g.split(' ').toSet()
                                if (seedSet.isNotEmpty() && seedSet.all { it in gTokens }) {
                                    if (matchedLines.size < 120) matchedLines.add(g to p)
                                    if (matchedLines.size >= 40 && seedSet.size >= 2) break
                                } else if (lineIdx % stride == 0) {
                                    if (topic == MalagasyTopic.AUTO || topicKeywords.any { it in gTokens }) {
                                        if (fallbackLines.size < 80) fallbackLines.add(g to p)
                                    }
                                }
                            }
                            lineIdx++
                            // Cap read work when we already have plenty of varied candidates
                            if (matchedLines.size >= 30 && fallbackLines.size >= 40) break
                            line = reader.readLine()
                        }
                    }
                }
            }
        }

        val rng = Random(System.nanoTime())
        val pool = if (matchedLines.isNotEmpty()) {
            matchedLines.shuffled(rng) + fallbackLines.shuffled(rng)
        } else {
            fallbackLines.shuffled(rng)
        }

        for ((g, p) in pool) {
            if (out.size >= count) break
            if (seen.add(p)) {
                out.add(
                    GeneratedMalagasyPhrase(
                        glosses = g,
                        malagasyText = p,
                        sourceLabel = "toutes_les_phrases.tsv",
                        topic = topic
                    )
                )
            }
        }
        out
    }

    private fun topicKeywordsFor(topic: MalagasyTopic): Set<String> = when (topic) {
        MalagasyTopic.AUTO -> emptySet()
        MalagasyTopic.GREETINGS -> setOf("manahoana", "salama", "misaotra", "azafady", "veloma", "vaovao", "mihaona", "aiza", "inona")
        MalagasyTopic.ACTIONS -> setOf("mandeha", "mihinana", "misotro", "mianatra", "miasa", "mamaky", "manoratra", "milalao", "mahay", "andao", "maniry")
        MalagasyTopic.NEEDS -> setOf("mila", "mividy", "manana", "tia", "firy", "misy")
        MalagasyTopic.PLACES_TIME -> setOf("antananarivo", "antsirabe", "sekoly", "hopitaly", "birao", "trano", "rahampitso", "omaly", "androany", "alahady", "zoma")
        MalagasyTopic.DESCRIPTIONS -> setOf("marary", "faly", "malahelo", "dokotera", "tsara", "vaovao", "mena", "mafana", "orana")
    }

    private fun safeCorrect(t: String): String? {
        if (t.length < 4) return null
        val limit = if (t.length < 8) 1 else 2
        var best: String? = null
        var bd = 99
        var tie = false
        for (w in vocabAll union signWords) {
            if (w.isEmpty() || w[0] != t[0] || abs(w.length - t.length) > limit) continue
            val d = levenshtein(t, w)
            if (d < bd) {
                best = w
                bd = d
                tie = false
            } else if (d == bd && w != best) {
                tie = true
            }
        }
        return if (best != null && bd <= limit && !tie) best else null
    }

    private fun buildPatterns() {
        patterns.clear()
        fun p(
            name: String,
            trig: List<String>,
            slots: List<String>,
            mods: String,
            needPron: Boolean = false,
            render: (ModCtx, List<Any>) -> String?
        ) {
            patterns.add(PatternDef(name, trig, slots, mods, needPron, render))
        }

        // 1. Greetings & fixed
        p("greet_howareyou", listOf("manahoana", "ianao"), emptyList(), "") { _, _ -> "Manao ahoana ianao?" }
        p("greet_well_q", listOf("salama", "ianao"), emptyList(), "") { _, _ -> "Salama ve ianao?" }
        p("greet_thanks_you", listOf("misaotra", "ianao"), emptyList(), "") { _, _ -> "Misaotra anao." }
        p("greet_news", listOf("inona", "vaovao"), emptyList(), "") { _, _ -> "Inona ny vaovao?" }
        p("greet_meet", listOf("faly", "mihaona"), emptyList(), "") { _, _ -> "Faly mihaona aminao." }
        p("know", listOf("mahafantatra"), emptyList(), "n") { c, _ -> if (c.neg) "Tsy fantatro." else "Fantatro." }
        for ((w, s) in greetMap) {
            p("greet_$w", listOf(w), emptyList(), "") { _, _ -> s }
        }

        // 2. Questions
        p("where", listOf("aiza"), listOf("where"), "a") { _, v -> "Aiza ny ${disp(v[0] as String)}?" }
        p("where_you", listOf("aiza", "ianao"), emptyList(), "") { _, _ -> "Aiza ianao?" }
        p("price", listOf("firy"), listOf("price"), "a") { _, v -> "Firy ny vidin'ny ${disp(v[0] as String)}?" }
        p("time_now", listOf("firy", "ora"), emptyList(), "") { _, _ -> "Firy ora izao?" }
        p("age", listOf("firy", "taona", "ianao"), emptyList(), "") { _, _ -> "Firy taona ianao?" }
        p("how_many_kids", listOf("firy"), listOf("count_have"), "") { _, v ->
            val key = v[0] as String
            possYou[key]?.let { "Firy ny $it?" }
        }
        p("name", listOf("inona", "anarana"), emptyList(), "") { _, _ -> "Inona ny anaranao?" }
        p("who_you", listOf("iza", "ianao"), emptyList(), "") { _, _ -> "Iza ianao?" }
        p("who_he", listOf("iza", "izy"), emptyList(), "") { _, _ -> "Iza izy?" }
        p("exist_q", listOf("misy"), listOf("exist"), "a") { _, v -> "Misy ${disp(v[0] as String)} ve?" }
        p("why", listOf("nahoana", "ianao"), listOf("why"), "") { _, v -> "Nahoana ianao no ${v[0]}?" }
        p("help", listOf("manampy"), emptyList(), "a") { _, _ -> "Afaka manampy ahy ve ianao?" }
        p("none", listOf("tsy", "misy"), listOf("exist"), "") { _, v -> "Tsy misy ${disp(v[0] as String)}." }
        p("weather_there", listOf("misy"), listOf("weather"), "u") { c, v ->
            sent("misy", v[0] as String, timePhrase(c.time))
        }

        // 3. Verb phrases
        p("must", listOf("tsy", "maintsy"), listOf("VP"), "pu") { c, v ->
            core(c.copy(neg = false), "tsy maintsy ${renderVp(v[0] as VerbPhrase, "future")}")
        }
        p("andao", listOf("andao"), listOf("VP"), "") { _, v ->
            sent("andao", renderVp(v[0] as VerbPhrase, "future"))
        }
        p("want", listOf("maniry"), listOf("VP"), "pnu") { c, v ->
            core(c, "te ${renderVp(v[0] as VerbPhrase, "future")}")
        }
        p("can", listOf("afaka"), listOf("VP"), "pnu") { c, v ->
            core(c, "afaka ${renderVp(v[0] as VerbPhrase, "present")}")
        }
        p("skill", listOf("mahay"), listOf("VPS"), "pn") { c, v ->
            core(c, "mahay ${renderVp(v[0] as VerbPhrase, "present")}")
        }
        p("action", emptyList(), listOf("VP"), "pnt") { c, v ->
            core(c, renderVp(v[0] as VerbPhrase, tenseOf(c)))
        }

        // 4. Needs, buy, have, like
        p("need_count", listOf("mila"), listOf("count_need", "num"), "pnt") { c, v ->
            core(c, conj("mila", tenseOf(c)), "${disp(v[0] as String)} ${v[1]}")
        }
        p("buy_count", listOf("mividy"), listOf("count_need", "num"), "pnt") { c, v ->
            core(c, conj("mividy", tenseOf(c)), "${disp(v[0] as String)} ${v[1]}")
        }
        p("have_count", listOf("manana"), listOf("count_have", "num"), "pnt") { c, v ->
            core(c, conj("manana", tenseOf(c)), "${disp(v[0] as String)} ${v[1]}")
        }
        p("need_adj", listOf("mila"), listOf("attr_noun", "adj_attr"), "pnt") { c, v ->
            core(c, conj("mila", tenseOf(c)), "${v[0]} ${v[1]}")
        }
        p("buy_adj", listOf("mividy"), listOf("attr_noun", "adj_attr"), "pnt") { c, v ->
            core(c, conj("mividy", tenseOf(c)), "${v[0]} ${v[1]}")
        }
        p("have_adj", listOf("manana"), listOf("attr_noun", "adj_attr"), "pnt") { c, v ->
            core(c, conj("manana", tenseOf(c)), "${v[0]} ${v[1]}")
        }
        p("need", listOf("mila"), listOf("need"), "pnt") { c, v ->
            core(c, conj("mila", tenseOf(c)), disp(v[0] as String))
        }
        p("have", listOf("manana"), listOf("have"), "pnt") { c, v ->
            core(c, conj("manana", tenseOf(c)), disp(v[0] as String))
        }
        p("like", listOf("tia"), listOf("like"), "pn") { c, v ->
            core(c, "tia", disp(v[0] as String))
        }
        p("like_person", listOf("tia"), listOf("person"), "pn") { c, v ->
            core(c, "tia", "ny ${v[0]}")
        }

        // 5. States, professions, adjectives
        p("pain", listOf("marary"), listOf("body"), "") { _, v ->
            "Marary ny ${bodyPoss[v[0] as String] ?: v[0]}."
        }
        p("status", emptyList(), listOf("status"), "pnv") { c, v ->
            val st = v[0] as String
            core(c, if (tenseOf(c) == "past") conj(st, "past") else st)
        }
        p("prof", emptyList(), listOf("prof"), "pn", needPron = true) { c, v ->
            core(c, v[0] as String)
        }
        for (g in listOf("qual", "size", "taste", "color", "weather")) {
            p("adj_$g", emptyList(), listOf("${g}_adj", "${g}_noun"), "n") { c, v ->
                sent(if (c.neg) "tsy" else "", v[0] as String, "ny", v[1] as String)
            }
        }
    }

    private fun applyPattern(pat: PatternDef, glosses: List<String>): String? {
        val (ctx, restMutable) = extractMods(glosses, pat.mods)
        val rest = restMutable.toMutableList()
        for (t in pat.trig) {
            if (!rest.remove(t)) return null
        }
        if (pat.needPron && ctx.pron == null) return null

        val vals: List<Any>? = when (pat.slots) {
            listOf("VP") -> parseVp(rest, null)?.let { listOf(it) }
            listOf("VPS") -> parseVp(rest, skillVerbs)?.let { listOf(it) }
            else -> assignSlots(rest, pat.slots)
        }
        if (vals == null) return null

        val rendered = pat.render(ctx, vals) ?: return null
        return if (ctx.polite && 'a' in pat.mods) {
            "Azafady, ${lowFirst(rendered)}"
        } else {
            rendered
        }
    }

    private fun extractMods(g: List<String>, mods: String): Pair<ModCtx, List<String>> {
        val ctx = ModCtx()
        val rest = ArrayList<String>()
        val hasTimeMod = 't' in mods || 'u' in mods || 'v' in mods
        for (t in g) {
            when {
                'p' in mods && t in pronMap && ctx.pron == null -> ctx.pron = t
                'n' in mods && t == "tsy" && !ctx.neg -> ctx.neg = true
                'a' in mods && t == "azafady" && !ctx.polite -> ctx.polite = true
                hasTimeMod && t in allTime && ctx.time == null && timeOk(t, mods) -> ctx.time = t
                else -> rest.add(t)
            }
        }
        return ctx to rest
    }

    private fun timeOk(t: String, mods: String): Boolean {
        if ('t' in mods) return true
        if (t in timeOther || t == "androany") return true
        return t == "omaly" && 'v' in mods
    }

    private fun assignSlots(rest: List<String>, slots: List<String>): List<Any>? {
        if (rest.size != slots.size) return null
        if (slots.isEmpty()) return emptyList()
        if (slots.size == 1) {
            val w = rest[0]
            return if (classes[slots[0]]?.contains(w) == true) listOf(w) else null
        }
        if (slots.size == 2) {
            val (a, b) = rest[0] to rest[1]
            if (classes[slots[0]]?.contains(a) == true && classes[slots[1]]?.contains(b) == true) {
                return listOf(a, b)
            }
            if (classes[slots[0]]?.contains(b) == true && classes[slots[1]]?.contains(a) == true) {
                return listOf(b, a)
            }
        }
        return null
    }

    private fun parseVp(tokens: List<String>, only: Set<String>?): VerbPhrase? {
        val vs = tokens.filter { it in allVerbs }
        if (vs.size != 1) return null
        val v = vs[0]
        if (only != null && v !in only) return null
        val objs = tokens.toMutableList().apply { remove(v) }
        val spec = verbObj[v].orEmpty()
        val maxObjs = if (v == "mandeha") 2 else 1
        if (objs.size > maxObjs) return null

        val res = ArrayList<Pair<String, String>>(objs.size)
        for (o in objs) {
            val fmt = spec.firstOrNull { (cls, _) -> classes[cls]?.contains(o) == true }?.second
                ?: return null
            res.add(fmt to o)
        }
        if (res.size == 2) {
            val vehFlags = res.map { it.first == "veh" }
            if (vehFlags.count { it } != 1) return null
            res.sortBy { it.first == "veh" }
        }
        return VerbPhrase(v, res)
    }

    private fun renderVp(vp: VerbPhrase, tense: String): String {
        val parts = ArrayList<String>(1 + vp.objs.size)
        parts.add(conj(vp.verb, tense))
        for ((fmt, o) in vp.objs) {
            parts.add(formatObj(fmt, o))
        }
        return parts.joinToString(" ")
    }

    private fun formatObj(fmt: String, o: String): String = when (fmt) {
        "place_the" -> "any ${placeExc[o] ?: "amin'ny $o"}"
        "place_proper" -> "any ${disp(o)}"
        "place_dir" -> "any $o"
        "person_to" -> "any amin'ny $o"
        "person_the" -> "ny $o"
        "person_with" -> "amin'ny $o"
        "veh" -> "amin'ny $o"
        else -> disp(o)
    }

    private fun disp(o: String): String {
        dispMap[o]?.let { return it }
        return if (classes["place_proper"]?.contains(o) == true) {
            o.replaceFirstChar { it.uppercaseChar() }
        } else o
    }

    private fun conj(v: String, tense: String): String {
        if (!v.startsWith("m") || v.length < 2) return v
        val prefix = when (tense) {
            "past" -> "n"
            "future" -> "h"
            else -> "m"
        }
        return prefix + v.substring(1)
    }

    private fun core(ctx: ModCtx, pred: String, obj: String = ""): String {
        val pronOut = pronMap[ctx.pron ?: "izaho"] ?: "aho"
        return sent(
            if (ctx.neg) "tsy" else "",
            pred,
            obj,
            pronOut,
            timePhrase(ctx.time)
        )
    }

    private fun sent(vararg parts: String, end: String = "."): String {
        val joined = parts.filter { it.isNotBlank() }.joinToString(" ")
        return capFirst(joined) + end
    }

    private fun timePhrase(t: String?): String {
        if (t.isNullOrBlank()) return ""
        return if (t in tenseTime) t else "amin'ny $t"
    }

    private fun tenseOf(ctx: ModCtx): String = tenseTime[ctx.time] ?: "present"

    private fun capFirst(s: String): String = if (s.isEmpty()) s else s.replaceFirstChar { it.uppercaseChar() }
    private fun lowFirst(s: String): String = if (s.isEmpty()) s else s.replaceFirstChar { it.lowercaseChar() }

    private fun stripAccents(input: String): String {
        val nfd = Normalizer.normalize(input, Normalizer.Form.NFD)
        return nfd.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val cur = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + cost)
                prev = cur
            }
        }
        return dp[b.length]
    }

    private fun parseStringMap(obj: JSONObject, out: MutableMap<String, String>) {
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            out[k] = obj.getString(k)
        }
    }

    private fun parseStringList(arr: JSONArray): List<String> {
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            list.add(arr.getString(i))
        }
        return list
    }
}
