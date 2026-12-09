package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SignLanguage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.model.SignEntry
import com.example.model.SignSequence
import com.example.nlp.GeneratedMalagasyPhrase
import com.example.nlp.MalagasyTopic
import com.example.ui.SignUiState
import com.example.ui.components.GlassCard
import com.example.ui.components.GradientPillButton
import com.example.ui.components.SignAvatarCanvas
import com.example.ui.components.SignListCard
import com.example.ui.theme.AccentCoral
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.AccentViolet
import com.example.ui.theme.BorderGlass
import com.example.ui.theme.SignMadaGradient
import com.example.ui.theme.StatusDetected
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceCardElevated
import com.example.ui.theme.SurfaceGlass
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.voice.VoiceEngineState
import com.example.voice.VoiceRecognitionMode
import com.example.voice.WhisperHuggingFaceClient

@Composable
fun SavedScreen(
    uiState: SignUiState,
    onSignClick: (SignEntry) -> Unit,
    onToggleSave: (String) -> Unit,
    onBrowseClick: () -> Unit
) {
    val savedSigns = remember(uiState.allSigns, uiState.savedIds) {
        uiState.allSigns.filter { it.id in uiState.savedIds }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .widthIn(max = 680.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Text(
            text = "Saved Signs",
            style = MaterialTheme.typography.headlineMedium,
            color = TextPrimary
        )
        Text(
            text = "${savedSigns.size} bookmarked for practice",
            style = MaterialTheme.typography.bodyMedium,
            color = AccentCyan
        )
        Spacer(Modifier.height(16.dp))

        if (savedSigns.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 96.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 24.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(SurfaceCardElevated)
                            .border(1.dp, BorderGlass, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkBorder,
                            contentDescription = null,
                            tint = AccentCoral,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "No saved signs yet",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Bookmark any Malagasy sign from Home, Explore, or the Avatar Player to build your personal practice list.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(20.dp))
                    GradientPillButton(
                        text = "Explore 871 Signs",
                        onClick = onBrowseClick,
                        modifier = Modifier.testTag("saved_explore_button")
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(savedSigns, key = { it.id }) { entry ->
                    SignListCard(
                        entry = entry,
                        isSaved = true,
                        onClick = { onSignClick(entry) },
                        onToggleSave = { onToggleSave(entry.id) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SequenceScreen(
    uiState: SignUiState,
    voiceState: VoiceEngineState,
    loadSequence: suspend (SignEntry) -> SignSequence?,
    onSequenceInputChange: (String) -> Unit,
    onClearSequence: () -> Unit,
    onAppendSuggestedWord: (String) -> Unit,
    onTopicSelected: (MalagasyTopic) -> Unit,
    onGeneratePhrases: () -> Unit,
    onUseGeneratedPhrase: (GeneratedMalagasyPhrase) -> Unit,
    onToggleVoiceMic: () -> Unit,
    onDownloadWhisperModel: () -> Unit,
    onSelectVoiceMode: (VoiceRecognitionMode) -> Unit,
    onSelectVoiceLanguage: (String) -> Unit,
    onSpeakText: (String) -> Unit,
    onOpenSign: (SignEntry) -> Unit
) {
    val context = LocalContext.current
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
        if (granted) {
            onToggleVoiceMic()
        }
    }

    var activeWordIndex by remember(uiState.sequenceQueue) { mutableIntStateOf(0) }
    var activeSequence by remember { mutableStateOf<SignSequence?>(null) }
    var isPlaying by remember { mutableStateOf(true) }
    var framePos by remember { mutableFloatStateOf(0f) }

    val queue = uiState.sequenceQueue

    LaunchedEffect(queue, activeWordIndex) {
        if (queue.isEmpty()) {
            activeSequence = null
            return@LaunchedEffect
        }
        val safeIdx = activeWordIndex.coerceIn(0, queue.lastIndex)
        if (safeIdx != activeWordIndex) activeWordIndex = safeIdx
        framePos = 0f
        activeSequence = loadSequence(queue[safeIdx])
    }

    LaunchedEffect(activeSequence, isPlaying, queue.size) {
        val seq = activeSequence ?: return@LaunchedEffect
        if (!isPlaying || seq.frameCount <= 1 || queue.isEmpty()) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNs != 0L) {
                    val dt = (now - lastNs) / 1_000_000_000f
                    val next = framePos + dt * 24f
                    if (next >= seq.frameCount - 1f) {
                        framePos = 0f
                        activeWordIndex = (activeWordIndex + 1) % queue.size
                    } else {
                        framePos = next
                    }
                }
                lastNs = now
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .widthIn(max = 680.dp)
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Voix & Texte Malagasy",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary
                )
                Text(
                    text = "Dictée vocale + générateur hors-ligne (871 signes)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(StatusDetected.copy(alpha = 0.16f))
                    .border(1.dp, StatusDetected.copy(alpha = 0.45f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = if (uiState.isOnnxReady) "ONNX int8 • Règles" else "Règles + Offline",
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusDetected
                )
            }
        }

        // Input Box + Offline Voice Mic + Offline TTS Speak
        GlassCard(shape = RoundedCornerShape(22.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = uiState.sequenceInput,
                        onValueChange = onSequenceInputChange,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = TextPrimary),
                        cursorBrush = SolidColor(AccentCyan),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sequence_phrase_input"),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (uiState.sequenceInput.isEmpty()) {
                                    Text(
                                        text = "Tapez ou parlez (ex. manahoana salama)…",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = TextMuted
                                    )
                                }
                                inner()
                            }
                        }
                    )
                    if (uiState.sequenceInput.isNotEmpty()) {
                        val speakTarget = uiState.glossTranslation?.finalSentence
                            ?: uiState.lastSpokenMalagasy
                            ?: uiState.sequenceInput
                        IconButton(
                            onClick = { onSpeakText(speakTarget) },
                            enabled = voiceState.ttsReady,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("sequence_tts_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = "Lire la phrase à voix haute",
                                tint = if (voiceState.ttsReady) AccentCyan else TextMuted
                            )
                        }
                        IconButton(
                            onClick = onClearSequence,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ClearAll,
                                contentDescription = "Clear phrase",
                                tint = AccentCoral
                            )
                        }
                    }
                }

                // Voice Model Controls Row (Whisper ONNX int8 local + Android Offline fallback)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val micActive = voiceState.isListening
                    val micBusy = voiceState.isTranscribing || voiceState.isDownloadingModel
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    micActive -> AccentCoral.copy(alpha = 0.25f)
                                    micBusy -> AccentViolet.copy(alpha = 0.25f)
                                    else -> AccentCyan.copy(alpha = 0.16f)
                                }
                            )
                            .border(
                                1.dp,
                                when {
                                    micActive -> AccentCoral
                                    micBusy -> AccentViolet
                                    else -> AccentCyan.copy(alpha = 0.6f)
                                },
                                CircleShape
                            )
                            .clickable(enabled = !micBusy) {
                                if (voiceState.recognitionMode == VoiceRecognitionMode.WHISPER_HF &&
                                    !voiceState.isWhisperModelDownloaded
                                ) {
                                    onDownloadWhisperModel()
                                } else if (hasAudioPermission) {
                                    onToggleVoiceMic()
                                } else {
                                    audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("sequence_voice_mic_button"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (micActive) Icons.Rounded.GraphicEq else Icons.Rounded.Mic,
                            contentDescription = "Dictée vocale",
                            tint = if (micActive) AccentCoral else AccentCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = when {
                                voiceState.isDownloadingModel ->
                                    "Téléch. ${(voiceState.downloadProgress * 100).toInt()}%"
                                voiceState.isTranscribing -> "Whisper…"
                                micActive && voiceState.recognitionMode == VoiceRecognitionMode.WHISPER_HF ->
                                    "Stop (${voiceState.recordingSeconds}s)"
                                micActive -> "Écoute…"
                                voiceState.recognitionMode == VoiceRecognitionMode.WHISPER_HF &&
                                    !voiceState.isWhisperModelDownloaded -> "Télécharger Whisper"
                                voiceState.recognitionMode == VoiceRecognitionMode.WHISPER_HF -> "Whisper ONNX"
                                else -> "Parler (Android)"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        VoiceRecognitionMode.entries.forEach { mode ->
                            val active = voiceState.recognitionMode == mode
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(CircleShape)
                                    .background(if (active) AccentViolet.copy(alpha = 0.35f) else SurfaceCardElevated)
                                    .border(1.dp, if (active) AccentCyan else BorderGlass, CircleShape)
                                    .clickable { onSelectVoiceMode(mode) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("voice_mode_${mode.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) TextPrimary else TextSecondary
                                )
                            }
                        }
                    }
                }

                if (voiceState.recognitionMode == VoiceRecognitionMode.WHISPER_HF) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = WhisperHuggingFaceClient.MODEL_ID,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                voiceState.isWhisperModelDownloaded ->
                                    "ONNX prêt (${voiceState.downloadedSizeMb} Mo)"
                                voiceState.isHfTokenConfigured -> "Téléchargement requis"
                                else -> "HF_TOKEN requis"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                voiceState.isWhisperModelDownloaded -> StatusDetected
                                voiceState.isHfTokenConfigured -> AccentCyan
                                else -> AccentGold
                            }
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Langue dictée hors-ligne :",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("mg-MG" to "MG", "fr-FR" to "FR").forEach { (tag, code) ->
                                val active = voiceState.selectedLanguageTag == tag
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                        .clip(CircleShape)
                                        .background(if (active) AccentViolet.copy(alpha = 0.35f) else SurfaceCardElevated)
                                        .border(1.dp, if (active) AccentViolet else BorderGlass, CircleShape)
                                        .clickable { onSelectVoiceLanguage(tag) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("voice_lang_$code"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = code,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (active) TextPrimary else TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = voiceState.isListening ||
                        voiceState.isTranscribing ||
                        voiceState.isDownloadingModel ||
                        voiceState.statusMessage != null
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (voiceState.isDownloadingModel) {
                            LinearProgressIndicator(
                                progress = { voiceState.downloadProgress.coerceIn(0.02f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(CircleShape),
                                color = AccentCyan,
                                trackColor = SurfaceCardElevated
                            )
                        } else if (voiceState.isTranscribing) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape),
                                color = AccentCyan,
                                trackColor = SurfaceCardElevated
                            )
                        } else if (voiceState.isListening) {
                            val animatedRms by animateFloatAsState(
                                targetValue = voiceState.rmsLevel.coerceIn(0.05f, 1f),
                                label = "voice_rms"
                            )
                            LinearProgressIndicator(
                                progress = { animatedRms },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape),
                                color = AccentCoral,
                                trackColor = SurfaceCardElevated
                            )
                        }
                        val displayMsg = when {
                            voiceState.partialText.isNotBlank() -> "En cours : \"${voiceState.partialText}\""
                            else -> voiceState.statusMessage.orEmpty()
                        }
                        if (displayMsg.isNotBlank()) {
                            val msgColor = when {
                                voiceState.isStatusError -> AccentCoral
                                voiceState.isListening || voiceState.isTranscribing || voiceState.isDownloadingModel -> AccentCyan
                                voiceState.lastRawTranscript.isNotBlank() || voiceState.isWhisperModelDownloaded -> StatusDetected
                                else -> TextSecondary
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(msgColor.copy(alpha = 0.12f))
                                    .border(1.dp, msgColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = displayMsg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = msgColor
                                )
                            }
                        }
                    }
                }
            }
        }

        // Generated Proper Malagasy Sentence (53 Grammatical Rules + ONNX int8)
        uiState.glossTranslation?.let { translation ->
            if (translation.normalizedGlosses.isNotEmpty() || translation.unknownTokens.isNotEmpty()) {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("generated_sentence_card"),
                    shape = RoundedCornerShape(22.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Phrase Malagasy générée",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(
                                        if (translation.finalSentence != null) StatusDetected.copy(alpha = 0.16f)
                                        else AccentCoral.copy(alpha = 0.16f)
                                    )
                                    .border(
                                        1.dp,
                                        if (translation.finalSentence != null) StatusDetected.copy(alpha = 0.45f)
                                        else AccentCoral.copy(alpha = 0.45f),
                                        CircleShape
                                    )
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = translation.sourceLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (translation.finalSentence != null) StatusDetected else AccentCoral
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = translation.finalSentence
                                    ?: "Combinaison non couverte (vérifiez les glosses ci-dessous)",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = if (translation.finalSentence != null) AccentCyan else AccentCoral,
                                modifier = Modifier.weight(1f)
                            )
                            if (translation.finalSentence != null) {
                                IconButton(
                                    onClick = { onSpeakText(translation.finalSentence) },
                                    enabled = voiceState.ttsReady,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("generated_sentence_tts_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                        contentDescription = "Lire la phrase générée",
                                        tint = if (voiceState.ttsReady) AccentCyan else TextMuted
                                    )
                                }
                            }
                        }

                        if (!uiState.lastSpokenMalagasy.isNullOrBlank()) {
                            Text(
                                text = "Voix captée : \"${uiState.lastSpokenMalagasy}\"",
                                style = MaterialTheme.typography.labelSmall,
                                color = AccentCyan.copy(alpha = 0.85f)
                            )
                        }
                        if (!translation.neuralSentence.isNullOrBlank() &&
                            translation.neuralSentence != translation.finalSentence
                        ) {
                            Text(
                                text = "ONNX int8 : ${translation.neuralSentence}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        if (translation.corrections.isNotEmpty()) {
                            Text(
                                text = "Corrections : ${translation.corrections.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = AccentGold
                            )
                        }
                        if (translation.unknownTokens.isNotEmpty()) {
                            Text(
                                text = "Mots inconnus : ${translation.unknownTokens.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = AccentCoral
                            )
                        }
                        if (translation.knownOnlyTokens.isNotEmpty()) {
                            Text(
                                text = "Signes hors grammaire : ${translation.knownOnlyTokens.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                }
            }
        }

        // Grammar-aware Lexicon Suggestions (replaces old N-gram)
        if (uiState.nextWordSuggestions.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Suggestions grammaticales (Lexique)",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(uiState.nextWordSuggestions) { word ->
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(CircleShape)
                                .background(SurfaceCardElevated)
                                .border(1.dp, BorderGlass, CircleShape)
                                .clickable { onAppendSuggestedWord(word) }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag("lexicon_word_$word"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "+ $word",
                                style = MaterialTheme.typography.labelMedium,
                                color = AccentCyan
                            )
                        }
                    }
                }
            }
        }

        // Live Sequence Avatar Stage
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .height(276.dp),
            shape = RoundedCornerShape(26.dp)
        ) {
            if (activeSequence != null && queue.isNotEmpty()) {
                val currentEntry = queue.getOrNull(activeWordIndex)
                Box(modifier = Modifier.fillMaxSize()) {
                    SignAvatarCanvas(
                        sequence = activeSequence!!,
                        framePosition = framePos,
                        showFaceDetails = true,
                        showQualityDots = false,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = 12.dp, bottom = 52.dp)
                    )

                    if (currentEntry != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(14.dp)
                                .clip(CircleShape)
                                .background(SignMadaGradient)
                                .clickable { onOpenSign(currentEntry) }
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = currentEntry.word.replaceFirstChar { it.uppercaseChar() },
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(12.dp)
                            .clip(CircleShape)
                            .background(SurfaceGlass)
                            .border(1.dp, BorderGlass, CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { isPlaying = !isPlaying },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("sequence_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause sequence" else "Play sequence",
                                tint = AccentCyan
                            )
                        }
                        Text(
                            text = "Sign ${activeWordIndex + 1} of ${queue.size}",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        IconButton(
                            onClick = {
                                activeWordIndex = 0
                                framePos = 0f
                                isPlaying = true
                            },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay,
                                contentDescription = "Restart sequence",
                                tint = AccentCoral
                            )
                        }
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.SignLanguage,
                            contentDescription = null,
                            tint = AccentViolet,
                            modifier = Modifier.size(42.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Parlez, tapez ou générez une phrase Malagasy",
                            style = MaterialTheme.typography.bodyLarge,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        // Offline Malagasy Text Generator Card
        GlassCard(shape = RoundedCornerShape(22.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = AccentGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Générateur de texte Malagasy",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = if (uiState.isOnnxReady) {
                                    "53 règles + ONNX int8 (${uiState.onnxLoadMs ?: 0} ms) + toutes_les_phrases.tsv"
                                } else {
                                    "53 règles grammaticales + toutes_les_phrases.tsv (offline)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(CircleShape)
                            .background(SignMadaGradient)
                            .clickable { onGeneratePhrases() }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("malagasy_generate_button"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Générer des phrases Malagasy",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (uiState.isGeneratingPhrases) "…" else "Générer",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                }

                // Topic Filter Row
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(MalagasyTopic.entries) { topic ->
                        val selected = topic == uiState.selectedGeneratorTopic
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) AccentViolet.copy(alpha = 0.35f)
                                    else SurfaceCardElevated
                                )
                                .border(
                                    1.dp,
                                    if (selected) AccentCyan else BorderGlass,
                                    CircleShape
                                )
                                .clickable { onTopicSelected(topic) }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("generator_topic_${topic.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = topic.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) TextPrimary else TextSecondary
                            )
                        }
                    }
                }

                uiState.generatedPhrases.forEachIndexed { idx, phrase ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(SurfaceCardElevated.copy(alpha = 0.85f))
                            .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                            .clickable {
                                activeWordIndex = 0
                                isPlaying = true
                                onUseGeneratedPhrase(phrase)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("generated_phrase_card_$idx"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = phrase.malagasyText.replaceFirstChar { it.uppercaseChar() },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = AccentCyan,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Glosses : ${phrase.glosses} • ${phrase.sourceLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onSpeakText(phrase.malagasyText) },
                            enabled = voiceState.ttsReady,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = "Écouter en voix hors-ligne",
                                tint = if (voiceState.ttsReady) TextPrimary else TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Matched Word Chips
        if (queue.isNotEmpty()) {
            Text(
                text = "Matched Signs (${queue.size})",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                queue.forEachIndexed { idx, entry ->
                    val isCurrent = idx == activeWordIndex
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (isCurrent) SurfaceCardElevated else SurfaceCard)
                            .border(
                                1.2.dp,
                                if (isCurrent) SignMadaGradient else SolidColor(BorderGlass),
                                CircleShape
                            )
                            .clickable {
                                activeWordIndex = idx
                                framePos = 0f
                                isPlaying = true
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = entry.word,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isCurrent) AccentCyan else TextPrimary
                        )
                    }
                }
            }
        }

        if (uiState.unmatchedTokens.isNotEmpty()) {
            Text(
                text = "Not in corpus: ${uiState.unmatchedTokens.joinToString(", ")}",
                style = MaterialTheme.typography.bodyMedium,
                color = AccentCoral
            )
        }
    }
}
