package com.example.ui.screens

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
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SignLanguage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.model.SignEntry
import com.example.model.SignSequence
import com.example.ui.SignUiState
import com.example.ui.components.GlassCard
import com.example.ui.components.GradientPillButton
import com.example.ui.components.SignAvatarCanvas
import com.example.ui.components.SignListCard
import com.example.ui.theme.AccentCoral
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentViolet
import com.example.ui.theme.BorderGlass
import com.example.ui.theme.SignMadaGradient
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceCardElevated
import com.example.ui.theme.SurfaceGlass
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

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
    loadSequence: suspend (SignEntry) -> SignSequence?,
    onSequenceInputChange: (String) -> Unit,
    onClearSequence: () -> Unit,
    onOpenSign: (SignEntry) -> Unit
) {
    val presets = listOf(
        "manahoana salama misaotra",
        "izaho tia madagasikara",
        "andao mianatra",
        "azafady rano mofo"
    )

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
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column {
            Text(
                text = "Phrase Sequence",
                style = MaterialTheme.typography.headlineMedium,
                color = TextPrimary
            )
            Text(
                text = "Chain Malagasy signs into a continuous avatar performance",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }

        // Input Box
        GlassCard(shape = RoundedCornerShape(22.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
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
                                    text = "Type Malagasy words (e.g. manahoana salama)…",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = TextMuted
                                )
                            }
                            inner()
                        }
                    }
                )
                if (uiState.sequenceInput.isNotEmpty()) {
                    IconButton(onClick = onClearSequence) {
                        Icon(
                            imageVector = Icons.Rounded.ClearAll,
                            contentDescription = "Clear phrase",
                            tint = AccentCoral
                        )
                    }
                }
            }
        }

        // Preset Phrases
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(presets) { preset ->
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(SurfaceCardElevated)
                        .border(1.dp, BorderGlass, CircleShape)
                        .clickable {
                            activeWordIndex = 0
                            isPlaying = true
                            onSequenceInputChange(preset)
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = preset,
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentCyan
                    )
                }
            }
        }

        // Live Sequence Avatar Stage
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .height(290.dp),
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
                                .size(40.dp)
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
                            modifier = Modifier.size(40.dp)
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
                            text = "Enter Malagasy words above to sign",
                            style = MaterialTheme.typography.bodyLarge,
                            color = TextSecondary
                        )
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
