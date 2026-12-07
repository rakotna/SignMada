package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.DetailLoadState
import com.example.ui.components.AnnotatedVideoPlayer
import com.example.ui.components.GlassCard
import com.example.ui.components.GradientPillButton
import com.example.ui.components.SignAvatarCanvas
import com.example.ui.components.SignMadaBackground
import com.example.ui.theme.AccentCoral
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentGold
import com.example.ui.theme.AccentViolet
import com.example.ui.theme.BorderGlass
import com.example.ui.theme.MidnightBg
import com.example.ui.theme.SignMadaGradient
import com.example.ui.theme.StatusDetected
import com.example.ui.theme.StatusHeld
import com.example.ui.theme.StatusInterpolated
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceCardElevated
import com.example.ui.theme.SurfaceGlass
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun DetailScreen(
    detailState: DetailLoadState,
    savedIds: Set<String>,
    onBack: () -> Unit,
    onToggleSave: (String) -> Unit
) {
    BackHandler(onBack = onBack)

    SignMadaBackground {
        when (detailState) {
            is DetailLoadState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AccentCyan)
                }
            }

            is DetailLoadState.Error -> {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = detailState.message,
                            style = MaterialTheme.typography.titleLarge,
                            color = AccentCoral
                        )
                        Spacer(Modifier.height(16.dp))
                        GradientPillButton(text = "Go Back", onClick = onBack)
                    }
                }
            }

            is DetailLoadState.Ready -> {
                val entry = detailState.entry
                val sequence = detailState.sequence
                val isSaved = entry.id in savedIds
                val context = LocalContext.current

                var showVideo by remember(entry.id) { mutableStateOf(false) }
                var isPlaying by remember(entry.id) { mutableStateOf(true) }
                var isLooping by remember(entry.id) { mutableStateOf(true) }
                var showFaceDetails by remember(entry.id) { mutableStateOf(true) }
                var speedIndex by remember(entry.id) { mutableIntStateOf(1) }
                val speeds = listOf(0.5f, 1.0f, 1.5f)
                val speed = speeds[speedIndex]
                var framePos by remember(entry.id) { mutableFloatStateOf(0f) }

                LaunchedEffect(entry.id, isPlaying, isLooping, speed, showVideo) {
                    if (showVideo || !isPlaying || sequence.frameCount <= 1) return@LaunchedEffect
                    var lastNs = 0L
                    while (true) {
                        withFrameNanos { now ->
                            if (lastNs != 0L) {
                                val dt = (now - lastNs) / 1_000_000_000f
                                val next = framePos + dt * 25f * speed
                                if (next >= sequence.frameCount - 1f) {
                                    if (isLooping) {
                                        framePos = 0f
                                    } else {
                                        framePos = (sequence.frameCount - 1).toFloat()
                                        isPlaying = false
                                    }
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
                        .navigationBarsPadding()
                        .widthIn(max = 680.dp)
                        .align(Alignment.TopCenter)
                        .verticalScroll(rememberScrollState())
                ) {
                    // Hero Interactive Stage
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_featured_backdrop),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            MidnightBg.copy(alpha = 0.40f),
                                            MidnightBg.copy(alpha = 0.25f),
                                            MidnightBg
                                        )
                                    )
                                )
                        )

                        if (showVideo && entry.videoFile != null) {
                            AnnotatedVideoPlayer(
                                assetVideoPath = entry.videoFile,
                                speed = speed,
                                isLooping = isLooping,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .statusBarsPadding()
                                    .padding(top = 56.dp, bottom = 12.dp, start = 16.dp, end = 16.dp)
                                    .clip(RoundedCornerShape(24.dp))
                            )
                        } else {
                            SignAvatarCanvas(
                                sequence = sequence,
                                framePosition = framePos,
                                showFaceDetails = showFaceDetails,
                                showQualityDots = true,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .statusBarsPadding()
                                    .padding(top = 52.dp, bottom = 58.dp)
                            )
                        }

                        // Top Controls Row (Back + Mode Switcher + Top Save)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(SurfaceGlass)
                                    .border(1.dp, BorderGlass, CircleShape)
                                    .testTag("detail_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Navigate back",
                                    tint = Color.White
                                )
                            }

                            if (entry.hasVideo) {
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(SurfaceGlass)
                                        .border(1.dp, BorderGlass, CircleShape)
                                        .padding(4.dp)
                                ) {
                                    ModeTabPill(
                                        label = "Avatar",
                                        selected = !showVideo,
                                        onClick = { showVideo = false },
                                        testTag = "mode_avatar_tab"
                                    )
                                    ModeTabPill(
                                        label = "Video",
                                        selected = showVideo,
                                        onClick = { showVideo = true },
                                        testTag = "mode_video_tab"
                                    )
                                }
                            }

                            IconButton(
                                onClick = { onToggleSave(entry.id) },
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(SurfaceGlass)
                                    .border(1.dp, BorderGlass, CircleShape)
                                    .testTag("detail_top_save_button")
                            ) {
                                Icon(
                                    imageVector = if (isSaved) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                                    contentDescription = if (isSaved) "Remove bookmark" else "Bookmark sign",
                                    tint = if (isSaved) AccentCoral else Color.White
                                )
                            }
                        }

                        // Playback Controls Strip when in Avatar Mode
                        if (!showVideo) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(SurfaceGlass)
                                    .border(1.dp, BorderGlass, RoundedCornerShape(20.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = {
                                        if (!isPlaying && framePos >= sequence.frameCount - 1f) {
                                            framePos = 0f
                                        }
                                        isPlaying = !isPlaying
                                    },
                                    modifier = Modifier
                                        .size(42.dp)
                                        .testTag("avatar_play_pause_button")
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (isPlaying) "Pause avatar" else "Play avatar",
                                        tint = AccentCyan
                                    )
                                }

                                Slider(
                                    value = framePos.coerceIn(0f, (sequence.frameCount - 1).coerceAtLeast(1).toFloat()),
                                    onValueChange = {
                                        isPlaying = false
                                        framePos = it
                                    },
                                    valueRange = 0f..(sequence.frameCount - 1).coerceAtLeast(1).toFloat(),
                                    colors = SliderDefaults.colors(
                                        thumbColor = AccentCoral,
                                        activeTrackColor = AccentCyan,
                                        inactiveTrackColor = SurfaceCardElevated
                                    ),
                                    modifier = Modifier.weight(1f)
                                )

                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(SurfaceCardElevated)
                                        .clickable { speedIndex = (speedIndex + 1) % speeds.size }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                        .testTag("avatar_speed_button")
                                ) {
                                    Text(
                                        text = "${speed}x",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary
                                    )
                                }

                                IconButton(
                                    onClick = { isLooping = !isLooping },
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Repeat,
                                        contentDescription = "Toggle loop",
                                        tint = if (isLooping) AccentCyan else TextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                IconButton(
                                    onClick = { showFaceDetails = !showFaceDetails },
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Face,
                                        contentDescription = "Toggle facial expressions",
                                        tint = if (showFaceDetails) AccentCoral else TextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Body Metadata & Bento Cards
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 22.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Column {
                            Text(
                                text = entry.word.replaceFirstChar { it.uppercaseChar() },
                                style = MaterialTheme.typography.displaySmall,
                                color = TextPrimary
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%d frames • %.1fs",
                                        entry.frames,
                                        entry.durationSeconds
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = AccentGold
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.Verified,
                                        contentDescription = null,
                                        tint = AccentCyan,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (entry.hasVideo) "Video + Avatar" else "Holistic Avatar",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary
                                    )
                                }
                            }
                        }

                        // Quality Legend Chips
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            QualityDotLabel(StatusDetected, "Detected")
                            QualityDotLabel(StatusInterpolated, "Interpolated")
                            QualityDotLabel(StatusHeld, "Held")
                        }

                        Text(
                            text = stringResource(R.string.detail_timeline),
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary
                        )

                        // Full-width Bento Card: Hand Detection Quality
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(AccentViolet.copy(alpha = 0.25f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PanTool,
                                        contentDescription = null,
                                        tint = AccentCoral,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "HAND DETECTION CLARITY",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    val lPct = entry.left.realPct
                                    val rPct = entry.right.realPct
                                    Text(
                                        text = "Left: ${lPct?.let { "$it%" } ?: "Resting"}  •  Right: ${rPct?.let { "$it%" } ?: "Resting"}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    LinearProgressIndicator(
                                        progress = { entry.averageHandClarity / 100f },
                                        color = AccentCyan,
                                        trackColor = SurfaceCardElevated,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(CircleShape)
                                    )
                                }
                            }
                        }

                        // 2-Column Bento Cards: Category & SGN Compression
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            GlassCard(
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(22.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Category,
                                        contentDescription = null,
                                        tint = AccentCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = "CATEGORY",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextMuted
                                        )
                                        Text(
                                            text = entry.category,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = TextPrimary
                                        )
                                    }
                                }
                            }

                            GlassCard(
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(22.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DataObject,
                                        contentDescription = null,
                                        tint = AccentCoral,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = "SGN STREAM",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextMuted
                                        )
                                        Text(
                                            text = "${(entry.bytesSgn / 1024f).toInt().coerceAtLeast(1)} KB",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = TextPrimary
                                        )
                                    }
                                }
                            }
                        }

                        // Primary CTA: Replay Sign
                        GradientPillButton(
                            text = stringResource(R.string.detail_play_sequence),
                            trailingIcon = Icons.AutoMirrored.Rounded.ArrowForward,
                            onClick = {
                                showVideo = false
                                framePos = 0f
                                isPlaying = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("detail_replay_button")
                        )

                        // Two Secondary Pill Buttons: Save + Share
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SecondaryActionPill(
                                icon = if (isSaved) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                                label = stringResource(if (isSaved) R.string.detail_saved else R.string.detail_save),
                                highlighted = isSaved,
                                onClick = { onToggleSave(entry.id) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("detail_save_button")
                            )
                            SecondaryActionPill(
                                icon = Icons.Rounded.Share,
                                label = stringResource(R.string.detail_share),
                                highlighted = false,
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(
                                            Intent.EXTRA_TEXT,
                                            "Learning Malagasy Sign Language on SignMada: \"${entry.word}\" (${entry.category}, ${entry.frames} frames)"
                                        )
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Share Sign"))
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("detail_share_button")
                            )
                        }

                        Spacer(Modifier.height(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) SignMadaGradient else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent)))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = if (selected) Color.White else TextSecondary
        )
    }
}

@Composable
private fun SecondaryActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(50.dp)
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .background(if (highlighted) AccentCoral.copy(alpha = 0.22f) else SurfaceCardElevated)
            .border(1.dp, if (highlighted) AccentCoral else BorderGlass, CircleShape)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (highlighted) AccentCoral else TextPrimary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary
        )
    }
}

@Composable
private fun QualityDotLabel(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
    }
}
