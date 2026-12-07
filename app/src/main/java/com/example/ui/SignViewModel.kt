package com.example.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.camera.CameraHandAnalyzer
import com.example.camera.SignHandMatcher
import com.example.data.SignRepository
import com.example.model.SignEntry
import com.example.model.SignSequence
import com.example.nlp.GeneratedMalagasyPhrase
import com.example.nlp.MalagasyTextGenerator
import com.example.nlp.MalagasyTopic
import com.example.voice.OfflineVoiceEngine
import com.example.voice.VoiceEngineState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SignUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val allSigns: List<SignEntry> = emptyList(),
    val filteredSigns: List<SignEntry> = emptyList(),
    val categories: List<String> = emptyList(),
    val selectedCategory: String = "All",
    val onlyWithVideo: Boolean = false,
    val searchQuery: String = "",
    val featuredSign: SignEntry? = null,
    val savedIds: Set<String> = emptySet(),
    val recentSigns: List<SignEntry> = emptyList(),
    val onboardingDone: Boolean? = null,
    val sequenceQueue: List<SignEntry> = emptyList(),
    val sequenceInput: String = "manahoana salama misaotra",
    val unmatchedTokens: List<String> = emptyList(),
    val selectedGeneratorTopic: MalagasyTopic = MalagasyTopic.AUTO,
    val generatedPhrases: List<GeneratedMalagasyPhrase> = emptyList(),
    val nextWordSuggestions: List<String> = emptyList()
) {
    val totalVideoCount: Int get() = allSigns.count { it.hasVideo }
}

sealed interface DetailLoadState {
    data object Loading : DetailLoadState
    data class Ready(val entry: SignEntry, val sequence: SignSequence) : DetailLoadState
    data class Error(val message: String) : DetailLoadState
}

sealed interface ModelLoadState {
    data class Loading(val stage: String, val progress: Float) : ModelLoadState
    data class Ready(val loadDurationMs: Long) : ModelLoadState
    data class Error(val message: String) : ModelLoadState
}

class SignViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SignRepository(application.applicationContext)
    val handMatcher = SignHandMatcher(application.applicationContext)
    val handAnalyzer = CameraHandAnalyzer(application.applicationContext, handMatcher)
    private val textGenerator = MalagasyTextGenerator()
    private val voiceEngine = OfflineVoiceEngine(application.applicationContext) { spoken ->
        onSpokenTranscriptReceived(spoken)
    }
    val voiceState: StateFlow<VoiceEngineState> = voiceEngine.state

    private val _uiState = MutableStateFlow(SignUiState())
    val uiState: StateFlow<SignUiState> = _uiState.asStateFlow()

    private val _detailState = MutableStateFlow<DetailLoadState>(DetailLoadState.Loading)
    val detailState: StateFlow<DetailLoadState> = _detailState.asStateFlow()

    private val _featuredSequence = MutableStateFlow<SignSequence?>(null)
    val featuredSequence: StateFlow<SignSequence?> = _featuredSequence.asStateFlow()

    private val _modelLoadState = MutableStateFlow<ModelLoadState>(
        ModelLoadState.Loading("Préparation des signatures…", 0.15f)
    )
    val modelLoadState: StateFlow<ModelLoadState> = _modelLoadState.asStateFlow()

    private var preloadJob: Job? = null

    init {
        loadAll()
        preloadHandModel()
    }

    fun preloadHandModel() {
        if (_modelLoadState.value is ModelLoadState.Ready) return
        if (preloadJob?.isActive == true) return
        preloadJob = viewModelScope.launch(Dispatchers.IO) {
            val startMs = SystemClock.elapsedRealtime()
            try {
                _modelLoadState.value = ModelLoadState.Loading("Chargement des 869 signatures 64D…", 0.30f)
                handMatcher.ensureLoaded()
                _modelLoadState.value = ModelLoadState.Loading("Initialisation MediaPipe CPU…", 0.70f)
                handAnalyzer.initialize()
                val elapsed = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
                _modelLoadState.value = ModelLoadState.Ready(elapsed)
            } catch (e: Exception) {
                _modelLoadState.value = ModelLoadState.Error(
                    e.message ?: "Impossible de charger le modèle MediaPipe"
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        handAnalyzer.release()
        voiceEngine.release()
    }

    private fun loadAll() {
        viewModelScope.launch {
            try {
                val catalog = repository.loadCatalog()
                val categoryOrder = listOf(
                    "All",
                    "Greetings",
                    "Family & People",
                    "Actions & Verbs",
                    "Food & Drink",
                    "Nature & Animals",
                    "Places",
                    "Time & Days",
                    "Numbers & ABC",
                    "Everyday Life"
                )
                val present = catalog.map { it.category }.toSet()
                val categories = categoryOrder.filter { it == "All" || it in present }

                val featured = catalog.firstOrNull { it.id == "manahoana" }
                    ?: catalog.firstOrNull { it.hasVideo && it.averageHandClarity >= 85 }
                    ?: catalog.firstOrNull()

                if (featured != null) {
                    launch {
                        runCatching { repository.loadSequence(featured) }
                            .onSuccess { _featuredSequence.value = it }
                    }
                }

                textGenerator.indexCorpus(catalog)
                val initialGenerated = textGenerator.generatePhrases(
                    topic = _uiState.value.selectedGeneratorTopic,
                    seedInput = _uiState.value.sequenceInput
                )

                _uiState.update { state ->
                    val next = state.copy(
                        isLoading = false,
                        allSigns = catalog,
                        categories = categories,
                        featuredSign = featured,
                        generatedPhrases = initialGenerated,
                        nextWordSuggestions = textGenerator.predictNextWords(state.sequenceInput)
                    )
                    applyFiltersAndSequence(next)
                }

                combine(
                    repository.savedIdsFlow,
                    repository.recentIdsFlow,
                    repository.onboardingDoneFlow
                ) { saved, recent, onboardingDone ->
                    Triple(saved, recent, onboardingDone)
                }.collect { (saved, recent, onboardingDone) ->
                    _uiState.update { state ->
                        val byId = state.allSigns.associateBy { it.id }
                        state.copy(
                            savedIds = saved,
                            recentSigns = recent.mapNotNull { byId[it] },
                            onboardingDone = onboardingDone
                        )
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message ?: "Unable to load Malagasy sign corpus."
                    )
                }
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { state ->
            applyFilters(state.copy(searchQuery = query))
        }
    }

    fun onCategorySelected(category: String) {
        _uiState.update { state ->
            applyFilters(state.copy(selectedCategory = category))
        }
    }

    fun onToggleVideoFilter() {
        _uiState.update { state ->
            applyFilters(state.copy(onlyWithVideo = !state.onlyWithVideo))
        }
    }

    fun toggleSaved(signId: String) {
        viewModelScope.launch {
            repository.toggleSaved(signId)
        }
    }

    fun completeOnboarding() {
        _uiState.update { it.copy(onboardingDone = true) }
        viewModelScope.launch {
            repository.setOnboardingDone()
        }
    }

    fun openSign(signId: String) {
        viewModelScope.launch {
            val catalog = _uiState.value.allSigns.ifEmpty { repository.loadCatalog() }
            val entry = catalog.firstOrNull { it.id == signId }
            if (entry == null) {
                _detailState.value = DetailLoadState.Error("Sign not found.")
                return@launch
            }
            _detailState.value = DetailLoadState.Loading
            repository.recordRecent(entry.id)
            runCatching { repository.loadSequence(entry) }
                .onSuccess { seq -> _detailState.value = DetailLoadState.Ready(entry, seq) }
                .onFailure { err ->
                    _detailState.value = DetailLoadState.Error(err.message ?: "Failed to decode sign.")
                }
        }
    }

    suspend fun getSequenceFor(entry: SignEntry): SignSequence? {
        return runCatching { repository.loadSequence(entry) }.getOrNull()
    }

    fun onSequenceInputChange(input: String) {
        _uiState.update { state ->
            applySequenceParsing(
                state.copy(
                    sequenceInput = input,
                    nextWordSuggestions = textGenerator.predictNextWords(input)
                )
            )
        }
    }

    fun appendWordToSequence(entry: SignEntry) {
        appendWordText(entry.word)
    }

    fun appendWordText(word: String) {
        _uiState.update { state ->
            val trimmed = state.sequenceInput.trim()
            val updated = if (trimmed.isEmpty()) word else "$trimmed $word"
            applySequenceParsing(
                state.copy(
                    sequenceInput = updated,
                    nextWordSuggestions = textGenerator.predictNextWords(updated)
                )
            )
        }
    }

    fun clearSequence() {
        _uiState.update { state ->
            applySequenceParsing(
                state.copy(
                    sequenceInput = "",
                    nextWordSuggestions = textGenerator.predictNextWords("")
                )
            )
        }
    }

    fun onGeneratorTopicSelected(topic: MalagasyTopic) {
        _uiState.update { state ->
            state.copy(
                selectedGeneratorTopic = topic,
                generatedPhrases = textGenerator.generatePhrases(topic, state.sequenceInput)
            )
        }
    }

    fun generateMalagasyPhrases() {
        _uiState.update { state ->
            state.copy(
                generatedPhrases = textGenerator.generatePhrases(
                    topic = state.selectedGeneratorTopic,
                    seedInput = state.sequenceInput
                )
            )
        }
    }

    fun useGeneratedPhrase(phrase: GeneratedMalagasyPhrase) {
        onSequenceInputChange(phrase.malagasyText)
    }

    fun onSpokenTranscriptReceived(rawSpoken: String) {
        val normalized = textGenerator.normalizeSpokenToCorpus(rawSpoken)
        if (normalized.isNotBlank()) {
            _uiState.update { state ->
                applySequenceParsing(
                    state.copy(
                        sequenceInput = normalized,
                        nextWordSuggestions = textGenerator.predictNextWords(normalized),
                        generatedPhrases = textGenerator.generatePhrases(
                            topic = state.selectedGeneratorTopic,
                            seedInput = normalized
                        )
                    )
                )
            }
        }
    }

    fun toggleVoiceListening() {
        voiceEngine.startListening()
    }

    fun setVoiceLanguage(tag: String) {
        voiceEngine.setLanguageTag(tag)
    }

    fun speakPhrase(text: String) {
        voiceEngine.speak(text)
    }

    private fun applyFiltersAndSequence(state: SignUiState): SignUiState {
        return applySequenceParsing(applyFilters(state))
    }

    private fun applyFilters(state: SignUiState): SignUiState {
        val q = state.searchQuery.trim().lowercase()
        val filtered = state.allSigns.filter { entry ->
            val matchesCat = state.selectedCategory == "All" || entry.category == state.selectedCategory
            val matchesVideo = !state.onlyWithVideo || entry.hasVideo
            val matchesQuery = q.isEmpty() ||
                entry.word.lowercase().contains(q) ||
                entry.category.lowercase().contains(q)
            matchesCat && matchesVideo && matchesQuery
        }
        return state.copy(filteredSigns = filtered)
    }

    private fun applySequenceParsing(state: SignUiState): SignUiState {
        if (state.allSigns.isEmpty()) return state
        val byWord = state.allSigns.associateBy { it.word.lowercase() }
        val byId = state.allSigns.associateBy { it.id.lowercase() }
        val tokens = state.sequenceInput
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        val matched = mutableListOf<SignEntry>()
        val unmatched = mutableListOf<String>()
        var i = 0
        while (i < tokens.size) {
            val twoWord = if (i + 1 < tokens.size) "${tokens[i]} ${tokens[i + 1]}".lowercase() else null
            val twoMatch = twoWord?.let { byWord[it] ?: byId[it.replace(" ", "_")] }
            if (twoMatch != null) {
                matched.add(twoMatch)
                i += 2
                continue
            }
            val clean = tokens[i].lowercase().trim(',', '.', '!', '?')
            val single = byWord[clean] ?: byId[clean]
            if (single != null) {
                matched.add(single)
            } else if (clean.isNotEmpty()) {
                unmatched.add(tokens[i])
            }
            i += 1
        }
        return state.copy(sequenceQueue = matched, unmatchedTokens = unmatched)
    }
}
