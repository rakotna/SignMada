package com.example.nlp

import com.example.model.SignEntry
import java.text.Normalizer
import kotlin.math.min
import kotlin.random.Random

enum class MalagasyTopic(val label: String, val subtitle: String) {
    AUTO("Auto", "Libre + mots clés"),
    GREETINGS("Fiarahabana", "Salutations & politesse"),
    FAMILY("Fianakaviana", "Famille & proches"),
    ACTIONS("Andavanandro", "Actions du quotidien"),
    FOOD("Sakafo", "Repas & boissons"),
    PLACES_TIME("Toerana & Fotoana", "Lieux, jours & temps")
}

data class GeneratedMalagasyPhrase(
    val malagasyText: String,
    val frenchGloss: String,
    val topic: MalagasyTopic
)

class MalagasyTextGenerator {

    private val corpusWords = LinkedHashSet<String>()
    private val normalizedToWord = HashMap<String, String>()
    private val categoryWords = HashMap<String, MutableList<String>>()

    private val bigrams: Map<String, List<String>> = mapOf(
        "manahoana" to listOf("salama", "tompoko", "ianao", "faly", "androany"),
        "salama" to listOf("tsara", "tompoko", "ianao", "izaho", "androany"),
        "izaho" to listOf("salama", "faly", "mianatra", "miasa", "mandeha", "mihinana", "misotro", "mamangy", "miresaka", "mahay", "mila"),
        "ianao" to listOf("salama", "faly", "tsara", "mandrosoa", "avia", "miresaka", "mianatra", "aiza"),
        "faly" to listOf("mihaona", "androany", "misaotra", "sariaka", "tsara"),
        "azafady" to listOf("tompoko", "avia", "mandrosoa", "rano", "mofo", "misaotra", "manontany"),
        "misaotra" to listOf("tompoko", "ianao", "indraindray", "veloma", "tsara"),
        "andao" to listOf("mianatra", "mandeha", "mihinana", "miresaka", "milalao", "miasa"),
        "mianatra" to listOf("malagasy", "sekoly", "boky", "androany", "rahampitso", "izaho"),
        "miasa" to listOf("birao", "trano", "androany", "rahampitso", "mazoto"),
        "mihinana" to listOf("vary", "laoka", "mofo", "voankazo", "sakafo", "atoandro", "hariva"),
        "misotro" to listOf("rano", "kafe", "dite", "ronono", "mamy"),
        "mandeha" to listOf("trano", "sekoly", "birao", "antananarivo", "madagasikara", "fiangonana", "rahampitso"),
        "mamangy" to listOf("fianakaviana", "dadabe", "bebe", "mama", "dada", "havana", "alahady"),
        "trano" to listOf("fianakaviana", "ankohonana", "androany", "hariva", "madio"),
        "fianakaviana" to listOf("salama", "faly", "tsara", "trano", "ankohonana"),
        "ankizy" to listOf("milalao", "mianatra", "faly", "sariaka", "sekoly"),
        "sakafo" to listOf("tsara", "masaka", "mamy", "atoandro", "hariva"),
        "malagasy" to listOf("tsara", "madagasikara", "mianatra", "miresaka"),
        "veloma" to listOf("tompoko", "rahampitso", "misaotra", "salama"),
        "aiza" to listOf("ianao", "trano", "birao", "hopitaly", "sekoly", "gara"),
        "inona" to listOf("sakafo", "anarana", "fotoana", "tsara"),
        "marenina" to listOf("mahay", "miresaka", "malagasy", "mianatra", "faly"),
        "marenina" to listOf("miresaka", "malagasy", "mianatra", "faly")
    )

    private val frenchToMalagasy: Map<String, String> = mapOf(
        "bonjour" to "manahoana",
        "salut" to "manahoana",
        "coucou" to "manahoana",
        "merci" to "misaotra",
        "pardon" to "azafady",
        "excusez" to "azafady",
        "desole" to "azafady",
        "oui" to "eny",
        "non" to "tsia",
        "au revoir" to "veloma",
        "bienvenue" to "mandrosoa",
        "viens" to "avia",
        "allez" to "andao",
        "allons" to "andao",
        "bien" to "tsara",
        "mal" to "ratsy",
        "content" to "faly",
        "heureux" to "faly",
        "triste" to "malahelo",
        "je" to "izaho",
        "moi" to "izaho",
        "tu" to "ianao",
        "vous" to "ianao",
        "qui" to "iza",
        "quoi" to "inona",
        "ou" to "aiza",
        "pourquoi" to "nahoana",
        "quand" to "oviana",
        "famille" to "fianakaviana",
        "maman" to "mama",
        "mere" to "mama",
        "papa" to "dada",
        "pere" to "dada",
        "enfant" to "ankizy",
        "enfants" to "ankizy",
        "maison" to "trano",
        "ecole" to "sekoly",
        "bureau" to "birao",
        "hopital" to "hopitaly",
        "eglise" to "fiangonana",
        "eau" to "rano",
        "pain" to "mofo",
        "riz" to "vary",
        "cafe" to "kafe",
        "the" to "dite",
        "lait" to "ronono",
        "repas" to "sakafo",
        "manger" to "mihinana",
        "boire" to "misotro",
        "travailler" to "miasa",
        "apprendre" to "mianatra",
        "etudier" to "mianatra",
        "parler" to "miresaka",
        "ecouter" to "mihaino",
        "dormir" to "matory",
        "aller" to "mandeha",
        "donner" to "manome",
        "aider" to "manampy",
        "sourd" to "marenina",
        "sourds" to "marenina",
        "aujourdhui" to "androany",
        "demain" to "rahampitso",
        "hier" to "omaly",
        "matin" to "atoandro",
        "soir" to "hariva",
        "dimanche" to "alahady",
        "lundi" to "alatsinainy",
        "samedi" to "asabotsy",
        "madagascar" to "madagasikara",
        "malgache" to "malagasy",
        "madame" to "tompoko",
        "monsieur" to "tompoko"
    )

    private val curatedTemplates: List<GeneratedMalagasyPhrase> = listOf(
        // Greetings
        GeneratedMalagasyPhrase("manahoana salama tompoko", "Bonjour, comment allez-vous ?", MalagasyTopic.GREETINGS),
        GeneratedMalagasyPhrase("faly mihaona ianao androany", "Heureux de vous rencontrer aujourd'hui", MalagasyTopic.GREETINGS),
        GeneratedMalagasyPhrase("azafady mandrosoa avia", "Excusez-moi, entrez s'il vous plaît", MalagasyTopic.GREETINGS),
        GeneratedMalagasyPhrase("izaho salama misaotra tompoko", "Je vais bien, merci beaucoup", MalagasyTopic.GREETINGS),
        GeneratedMalagasyPhrase("veloma rahampitso indray", "Au revoir, à demain", MalagasyTopic.GREETINGS),
        GeneratedMalagasyPhrase("tsara sariaka ianao", "Vous êtes gentil(le) et souriant(e)", MalagasyTopic.GREETINGS),

        // Family
        GeneratedMalagasyPhrase("dada mama fianakaviana salama", "Papa, maman et la famille vont bien", MalagasyTopic.FAMILY),
        GeneratedMalagasyPhrase("izaho mamangy dadabe bebe alahady", "Je rends visite à grand-père et grand-mère dimanche", MalagasyTopic.FAMILY),
        GeneratedMalagasyPhrase("ankizy milalao trano hariva", "Les enfants jouent à la maison le soir", MalagasyTopic.FAMILY),
        GeneratedMalagasyPhrase("ankohonana faly miray trano", "La famille est heureuse ensemble à la maison", MalagasyTopic.FAMILY),
        GeneratedMalagasyPhrase("zoky zandry mianatra sekoly", "L'aîné et le cadet étudient à l'école", MalagasyTopic.FAMILY),

        // Actions
        GeneratedMalagasyPhrase("andao mianatra malagasy androany", "Allons apprendre le malgache aujourd'hui", MalagasyTopic.ACTIONS),
        GeneratedMalagasyPhrase("izaho miasa birao mazoto", "Je travaille au bureau avec énergie", MalagasyTopic.ACTIONS),
        GeneratedMalagasyPhrase("marenina mahay miresaka malagasy", "Les personnes sourdes communiquent en langue des signes malgache", MalagasyTopic.ACTIONS),
        GeneratedMalagasyPhrase("izaho mamaky boky trano hariva", "Je lis un livre à la maison le soir", MalagasyTopic.ACTIONS),
        GeneratedMalagasyPhrase("ianao manampy olona tsara", "Tu aides bien les gens", MalagasyTopic.ACTIONS),
        GeneratedMalagasyPhrase("izaho mihaino miresaka sariaka", "J'écoute et je discute avec joie", MalagasyTopic.ACTIONS),

        // Food
        GeneratedMalagasyPhrase("izaho mihinana vary laoka atoandro", "Je mange du riz et du ragoût à midi", MalagasyTopic.FOOD),
        GeneratedMalagasyPhrase("azafady rano kafe mofo", "S'il vous plaît, de l'eau, du café et du pain", MalagasyTopic.FOOD),
        GeneratedMalagasyPhrase("izaho misotro dite mamy hariva", "Je bois du thé sucré le soir", MalagasyTopic.FOOD),
        GeneratedMalagasyPhrase("sakafo masaka tsara anana hena", "Le repas est bien cuit avec légumes et viande", MalagasyTopic.FOOD),
        GeneratedMalagasyPhrase("voankazo akondro mananasy paoma mamy", "Des fruits : banane, ananas et pomme sucrée", MalagasyTopic.FOOD),

        // Places & Time
        GeneratedMalagasyPhrase("izaho mandeha antananarivo madagasikara", "Je vais à Antananarivo, Madagascar", MalagasyTopic.PLACES_TIME),
        GeneratedMalagasyPhrase("rahampitso alatsinainy sekoly birao", "Demain lundi : école et bureau", MalagasyTopic.PLACES_TIME),
        GeneratedMalagasyPhrase("alahady fianakaviana mandeha fiangonana", "Dimanche la famille va à l'église", MalagasyTopic.PLACES_TIME),
        GeneratedMalagasyPhrase("omaly hariva trano mangatsiaka", "Hier soir la maison était fraîche", MalagasyTopic.PLACES_TIME),
        GeneratedMalagasyPhrase("andao mitsangatsangana antsirabe zoma", "Allons nous promener à Antsirabe vendredi", MalagasyTopic.PLACES_TIME)
    )

    fun indexCorpus(entries: List<SignEntry>) {
        if (entries.isEmpty()) return
        corpusWords.clear()
        normalizedToWord.clear()
        categoryWords.clear()
        for (entry in entries) {
            val word = entry.word.lowercase().trim()
            corpusWords.add(word)
            normalizedToWord[stripAccents(word)] = word
            normalizedToWord[stripAccents(entry.id.replace('_', ' '))] = word
            categoryWords.getOrPut(entry.category) { mutableListOf() }.add(word)
        }
    }

    fun predictNextWords(currentInput: String, maxCount: Int = 6): List<String> {
        if (corpusWords.isEmpty()) return emptyList()
        val tokens = currentInput.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        val last = tokens.lastOrNull()?.let { stripAccents(it) }
        val suggestions = LinkedHashSet<String>()

        if (last != null) {
            bigrams[last]?.forEach { w ->
                if (w in corpusWords) suggestions.add(w)
            }
            // Also prefix matches for word currently being typed
            if (last.length >= 2) {
                corpusWords.filter { stripAccents(it).startsWith(last) && stripAccents(it) != last }
                    .take(3)
                    .forEach { suggestions.add(it) }
            }
        }

        val defaults = listOf(
            "manahoana", "salama", "misaotra", "azafady", "izaho", "ianao",
            "androany", "rahampitso", "fianakaviana", "trano", "mianatra", "malagasy"
        )
        for (d in defaults) {
            if (suggestions.size >= maxCount) break
            if (d in corpusWords && d != last) suggestions.add(d)
        }
        return suggestions.take(maxCount)
    }

    fun generatePhrases(
        topic: MalagasyTopic,
        seedInput: String,
        count: Int = 3
    ): List<GeneratedMalagasyPhrase> {
        if (corpusWords.isEmpty()) return emptyList()
        val results = ArrayList<GeneratedMalagasyPhrase>(count)

        val seeds = seedInput
            .trim()
            .lowercase()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .mapNotNull { resolveWord(it) }
            .distinct()

        // 1. If user gave seed words (or topic == AUTO with seeds), synthesize a Markov sentence first
        if (seeds.isNotEmpty()) {
            val markov = buildMarkovSentence(seeds.first(), seeds.drop(1), topic)
            if (markov.isNotBlank()) {
                results.add(
                    GeneratedMalagasyPhrase(
                        malagasyText = markov,
                        frenchGloss = "Phrase générée hors-ligne à partir de : ${seeds.joinToString(", ")}",
                        topic = topic
                    )
                )
            }
        }

        // 2. Pull verified templates matching the topic (or matching seed words)
        val matchingPool = curatedTemplates.filter { tpl ->
            (topic == MalagasyTopic.AUTO || tpl.topic == topic) &&
                tpl.malagasyText.split(" ").any { it in corpusWords }
        }.sortedByDescending { tpl ->
            seeds.count { s -> tpl.malagasyText.contains(s) }
        }.shuffled(Random(System.nanoTime()))

        for (tpl in matchingPool) {
            if (results.size >= count) break
            val verified = tpl.malagasyText.split(" ").filter { it in corpusWords }.joinToString(" ")
            if (verified.isNotBlank() && results.none { it.malagasyText == verified }) {
                results.add(tpl.copy(malagasyText = verified))
            }
        }

        // 3. Fill any remaining slot with a stochastic Markov walk over the Malagasy corpus
        var guard = 0
        while (results.size < count && guard < 8) {
            guard++
            val starter = when (topic) {
                MalagasyTopic.GREETINGS -> listOf("manahoana", "azafady", "faly", "salama")
                MalagasyTopic.FAMILY -> listOf("fianakaviana", "ankizy", "izaho", "mamangy")
                MalagasyTopic.ACTIONS -> listOf("andao", "izaho", "mianatra", "miasa")
                MalagasyTopic.FOOD -> listOf("izaho", "mihinana", "misotro", "sakafo")
                MalagasyTopic.PLACES_TIME -> listOf("rahampitso", "izaho", "mandeha", "alahady")
                MalagasyTopic.AUTO -> listOf("manahoana", "izaho", "andao", "faly", "rahampitso")
            }.filter { it in corpusWords }.randomOrNull() ?: corpusWords.first()

            val walked = buildMarkovSentence(starter, emptyList(), topic)
            if (walked.isNotBlank() && results.none { it.malagasyText == walked }) {
                results.add(
                    GeneratedMalagasyPhrase(
                        malagasyText = walked,
                        frenchGloss = "Composition N-gram (${topic.label}) • 100% signes disponibles",
                        topic = topic
                    )
                )
            }
        }

        return results
    }

    private fun buildMarkovSentence(
        startWord: String,
        extraSeeds: List<String>,
        topic: MalagasyTopic
    ): String {
        val out = ArrayList<String>(5)
        if (startWord in corpusWords) out.add(startWord)
        extraSeeds.take(2).forEach { s ->
            if (s in corpusWords && s !in out) out.add(s)
        }

        val topicFallbacks = when (topic) {
            MalagasyTopic.GREETINGS -> listOf("salama", "tompoko", "faly", "misaotra", "androany")
            MalagasyTopic.FAMILY -> listOf("fianakaviana", "trano", "salama", "ankohonana", "hariva")
            MalagasyTopic.ACTIONS -> listOf("mianatra", "malagasy", "miasa", "miresaka", "androany")
            MalagasyTopic.FOOD -> listOf("vary", "laoka", "rano", "mofo", "sakafo", "atoandro")
            MalagasyTopic.PLACES_TIME -> listOf("antananarivo", "madagasikara", "rahampitso", "sekoly", "trano")
            MalagasyTopic.AUTO -> listOf("salama", "tsara", "androany", "malagasy", "misaotra")
        }.filter { it in corpusWords }

        while (out.size < 4) {
            val prev = out.lastOrNull()
            val candidates = (prev?.let { bigrams[it] }.orEmpty().filter { it in corpusWords && it !in out })
                .ifEmpty { topicFallbacks.filter { it !in out } }
            val next = candidates.randomOrNull() ?: break
            out.add(next)
        }
        return out.joinToString(" ")
    }

    /**
     * Converts raw speech recognition (Malagasy or French) into clean corpus-matching Malagasy words.
     */
    fun normalizeSpokenToCorpus(spokenText: String): String {
        val cleaned = stripAccents(spokenText.lowercase())
            .replace(Regex("[^a-z0-9'\\s]"), " ")
            .trim()
        if (cleaned.isBlank()) return ""

        // Check multi-word French expressions first
        var working = cleaned
        for ((fr, mg) in frenchToMalagasy) {
            if (' ' in fr && working.contains(fr)) {
                working = working.replace(fr, mg)
            }
        }

        val tokens = working.split(Regex("\\s+")).filter { it.isNotBlank() }
        val mapped = ArrayList<String>(tokens.size)
        for (tok in tokens) {
            val resolved = resolveWord(tok) ?: tok
            mapped.add(resolved)
        }
        return mapped.joinToString(" ")
    }

    private fun resolveWord(rawToken: String): String? {
        val key = stripAccents(rawToken.trim().lowercase())
        if (key.isEmpty()) return null
        normalizedToWord[key]?.let { return it }
        frenchToMalagasy[key]?.let { mg ->
            normalizedToWord[stripAccents(mg)]?.let { return it }
        }
        if (key.length < 3) return null

        // Fuzzy phonetic match within Levenshtein distance <= 2 for corpus words
        var bestWord: String? = null
        var bestDist = 3
        for ((normKey, actualWord) in normalizedToWord) {
            if (kotlin.math.abs(normKey.length - key.length) > 2) continue
            val d = levenshtein(key, normKey)
            if (d < bestDist) {
                bestDist = d
                bestWord = actualWord
                if (d == 1) break
            }
        }
        return bestWord
    }

    private fun stripAccents(input: String): String {
        val nfd = Normalizer.normalize(input, Normalizer.Form.NFD)
        return nfd.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    private fun levenshtein(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        val dp = IntArray(n + 1) { it }
        for (i in 1..m) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..n) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + cost)
                prev = temp
            }
        }
        return dp[n]
    }
}
