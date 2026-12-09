package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SignLanguage
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.camera.CameraHandAnalyzer
import com.example.camera.HandRecognitionFrame
import com.example.camera.SignHandMatcher
import com.example.ui.ModelLoadState
import com.example.ui.components.GlassCard
import com.example.ui.components.GradientPillButton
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.math.max

private val HAND_BONES = arrayOf(
    0 to 1, 1 to 2, 2 to 3, 3 to 4,
    0 to 5, 5 to 6, 6 to 7, 7 to 8,
    5 to 9, 9 to 10, 10 to 11, 11 to 12,
    9 to 13, 13 to 14, 14 to 15, 15 to 16,
    13 to 17, 17 to 18, 18 to 19, 19 to 20,
    0 to 17
)

@Composable
fun CameraSignToTextScreen(
    modelLoadState: ModelLoadState,
    handMatcher: SignHandMatcher,
    handAnalyzer: CameraHandAnalyzer,
    ttsReady: Boolean,
    onRetryModelLoad: () -> Unit,
    onOpenSignDetail: (String) -> Unit,
    onTranslateSigns: (String) -> String?,
    onSpeakText: (String) -> Unit,
    onSendToSequence: (String) -> Unit
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    val transcriptWords = remember { mutableStateListOf<String>() }
    var useFrontCamera by remember { mutableStateOf(false) }
    var autoCapture by remember { mutableStateOf(true) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var testedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val coroutineScope = rememberCoroutineScope()
    var recognitionFrame by remember {
        mutableStateOf(
            HandRecognitionFrame(
                handsCount = 0,
                overlays = emptyList(),
                candidates = emptyList(),
                imageWidth = 480,
                imageHeight = 640
            )
        )
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            val src = ImageDecoder.createSource(context.contentResolver, uri)
                            ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                            }
                        } else {
                            @Suppress("DEPRECATION")
                            MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                        }
                    }.getOrNull()
                }
                if (decoded != null) {
                    testedBitmap = decoded
                    val frame = withContext(Dispatchers.IO) {
                        handMatcher.ensureLoaded()
                        handAnalyzer.analyzeStaticBitmap(decoded)
                    }
                    recognitionFrame = frame
                }
            }
        }
    }

    // Auto-commit stable top recognition candidate
    var stableCandidateId by remember { mutableStateOf<String?>(null) }
    var stableFrames by remember { mutableIntStateOf(0) }
    LaunchedEffect(recognitionFrame, autoCapture) {
        if (!autoCapture) {
            stableCandidateId = null
            stableFrames = 0
            return@LaunchedEffect
        }
        val top = recognitionFrame.candidates.firstOrNull()
        if (top == null || top.confidencePct < 68) {
            stableCandidateId = null
            stableFrames = 0
            return@LaunchedEffect
        }
        if (top.id == stableCandidateId) {
            stableFrames += 1
            if (stableFrames == 10 && transcriptWords.lastOrNull() != top.word) {
                transcriptWords.add(top.word)
                stableFrames = 0
            }
        } else {
            stableCandidateId = top.id
            stableFrames = 1
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .widthIn(max = 680.dp)
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = stringResource(R.string.camera_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary
                )
                Text(
                    text = stringResource(R.string.camera_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }

            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (autoCapture) AccentViolet.copy(alpha = 0.35f) else SurfaceCard)
                    .border(1.dp, if (autoCapture) AccentCyan else BorderGlass, CircleShape)
                    .clickable { autoCapture = !autoCapture }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .testTag("camera_auto_capture_toggle"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = if (autoCapture) AccentCyan else TextMuted,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (autoCapture) "Auto Add" else "Manual",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextPrimary
                )
            }
        }

        // Model Loading / Ready / Error Indicator Bar
        ModelStatusBanner(
            modelLoadState = modelLoadState,
            onRetry = onRetryModelLoad
        )

        if (!hasCameraPermission) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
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
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = null,
                                tint = AccentCyan,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = stringResource(R.string.camera_permission_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.camera_permission_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(20.dp))
                        GradientPillButton(
                            text = stringResource(R.string.camera_permission_grant),
                            leadingIcon = Icons.Rounded.CameraAlt,
                            onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("camera_grant_button")
                        )
                    }
                }
            }
        } else {
            // Live Camera Viewport + Hand Landmark Overlay
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                val staticBmp = testedBitmap
                if (staticBmp != null) {
                    Image(
                        bitmap = staticBmp.asImageBitmap(),
                        contentDescription = "Selected hand photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    CameraPreviewWithHandTracking(
                        handMatcher = handMatcher,
                        handAnalyzer = handAnalyzer,
                        useFrontCamera = useFrontCamera,
                        onFrameResult = { frame -> recognitionFrame = frame },
                        onError = { err -> cameraError = err },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Hand skeleton overlay mapped to PreviewView FILL_CENTER coordinates
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val imgW = recognitionFrame.imageWidth.coerceAtLeast(1).toFloat()
                    val imgH = recognitionFrame.imageHeight.coerceAtLeast(1).toFloat()
                    val scale = max(size.width / imgW, size.height / imgH)
                    val drawnW = imgW * scale
                    val drawnH = imgH * scale
                    val offsetX = (size.width - drawnW) * 0.5f
                    val offsetY = (size.height - drawnH) * 0.5f

                    for (hand in recognitionFrame.overlays) {
                        val color = if (hand.isRightHand) AccentCoral else AccentCyan
                        val mapped = hand.points.map { (nx, ny) ->
                            Offset(offsetX + nx * drawnW, offsetY + ny * drawnH)
                        }
                        if (mapped.size >= 21) {
                            for ((a, b) in HAND_BONES) {
                                drawLine(
                                    color = color,
                                    start = mapped[a],
                                    end = mapped[b],
                                    strokeWidth = 3.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                            mapped.forEachIndexed { idx, pt ->
                                val isTip = idx == 4 || idx == 8 || idx == 12 || idx == 16 || idx == 20
                                drawCircle(
                                    color = if (isTip) Color.White else color,
                                    radius = if (isTip) 4.dp.toPx() else 2.5.dp.toPx(),
                                    center = pt
                                )
                            }
                        }
                    }
                }

                // Top Status & Flip Camera Controls
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(SurfaceGlass)
                            .border(1.dp, BorderGlass, CircleShape)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (modelLoadState is ModelLoadState.Loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 2.dp,
                                color = AccentCyan
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = "Chargement IA ${(modelLoadState.progress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = AccentCyan
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (recognitionFrame.handsCount > 0) StatusDetected else AccentGold
                                    )
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = when (recognitionFrame.handsCount) {
                                    0 -> "Show hand(s) in frame"
                                    1 -> "1 hand tracked"
                                    else -> "2 hands tracked"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconButton(
                            onClick = {
                                if (testedBitmap != null) {
                                    testedBitmap = null
                                } else {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(SurfaceGlass)
                                .border(1.dp, BorderGlass, CircleShape)
                                .testTag("camera_pick_photo_button")
                        ) {
                            Icon(
                                imageVector = if (testedBitmap != null) Icons.Rounded.Videocam else Icons.Rounded.PhotoLibrary,
                                contentDescription = if (testedBitmap != null) "Return to live camera" else "Test hand photo",
                                tint = AccentCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                testedBitmap = null
                                useFrontCamera = !useFrontCamera
                            },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(SurfaceGlass)
                                .border(1.dp, BorderGlass, CircleShape)
                                .testTag("camera_flip_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Cameraswitch,
                                contentDescription = "Switch front or rear camera",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                cameraError?.let { err ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(12.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(SurfaceGlass)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentCoral
                        )
                    }
                }
            }

            // Live Candidate Matches Row
            if (recognitionFrame.candidates.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    items(recognitionFrame.candidates, key = { it.id }) { cand ->
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(SurfaceCardElevated)
                                .border(1.2.dp, SignMadaGradient, CircleShape)
                                .clickable {
                                    if (transcriptWords.lastOrNull() != cand.word) {
                                        transcriptWords.add(cand.word)
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                .testTag("camera_candidate_${cand.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = cand.word.replaceFirstChar { it.uppercaseChar() },
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "${cand.confidencePct}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusDetected
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.SignLanguage,
                                contentDescription = "View sign avatar",
                                tint = AccentCyan,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { onOpenSignDetail(cand.id) }
                            )
                        }
                    }
                }
            }

            // Recognized Sign-to-Text Transcript Card
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val sentence = transcriptWords.joinToString(" ")
                    val translatedPhrase = remember(sentence) {
                        if (sentence.isBlank()) null else onTranslateSigns(sentence)
                    }
                    val spokenOutput = translatedPhrase ?: sentence
                    Text(
                        text = when {
                            sentence.isEmpty() -> "Recognized Malagasy text will appear here as you sign…"
                            translatedPhrase != null -> translatedPhrase
                            else -> sentence.replaceFirstChar { it.uppercaseChar() }
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (sentence.isEmpty()) TextMuted else TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (sentence.isNotEmpty() && translatedPhrase != null &&
                        !translatedPhrase.equals(sentence, ignoreCase = true)
                    ) {
                        Text(
                            text = "Signes : $sentence",
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionChipButton(
                                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                                label = stringResource(R.string.camera_speak),
                                accent = AccentCyan,
                                enabled = sentence.isNotEmpty() && ttsReady,
                                onClick = { onSpeakText(spokenOutput) },
                                testTag = "camera_speak_button"
                            )
                            ActionChipButton(
                                icon = Icons.Rounded.SignLanguage,
                                label = "Avatar",
                                accent = AccentViolet,
                                enabled = sentence.isNotEmpty(),
                                onClick = { onSendToSequence(sentence) },
                                testTag = "camera_send_sequence_button"
                            )
                        }

                        Row {
                            IconButton(
                                onClick = {
                                    if (sentence.isNotEmpty()) {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("SignMada", spokenOutput))
                                    }
                                },
                                enabled = sentence.isNotEmpty(),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy text",
                                    tint = if (sentence.isNotEmpty()) TextPrimary else TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (transcriptWords.isNotEmpty()) {
                                        transcriptWords.removeAt(transcriptWords.lastIndex)
                                    }
                                },
                                enabled = transcriptWords.isNotEmpty(),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Backspace,
                                    contentDescription = "Delete last word",
                                    tint = if (transcriptWords.isNotEmpty()) TextPrimary else TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { transcriptWords.clear() },
                                enabled = transcriptWords.isNotEmpty(),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ClearAll,
                                    contentDescription = stringResource(R.string.camera_clear),
                                    tint = if (transcriptWords.isNotEmpty()) AccentCoral else TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionChipButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (enabled) accent.copy(alpha = 0.20f) else SurfaceCardElevated.copy(alpha = 0.5f))
            .border(1.dp, if (enabled) accent.copy(alpha = 0.55f) else BorderGlass, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) accent else TextMuted,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) TextPrimary else TextMuted
        )
    }
}

@Composable
private fun ModelStatusBanner(
    modelLoadState: ModelLoadState,
    onRetry: () -> Unit
) {
    when (modelLoadState) {
        is ModelLoadState.Loading -> {
            val animatedProgress by animateFloatAsState(
                targetValue = modelLoadState.progress.coerceIn(0.05f, 0.98f),
                label = "model_load_progress"
            )
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("camera_model_loading_indicator"),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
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
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = AccentCyan
                            )
                            Spacer(Modifier.width(9.dp))
                            Text(
                                text = modelLoadState.stage,
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${(animatedProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = AccentCyan
                        )
                    }
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        color = AccentCyan,
                        trackColor = SurfaceCardElevated
                    )
                }
            }
        }

        is ModelLoadState.Ready -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SurfaceCard.copy(alpha = 0.85f))
                    .border(1.dp, StatusDetected.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("camera_model_ready_badge"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = StatusDetected,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "IA prête en ${modelLoadState.loadDurationMs} ms • DTW 64D",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "CPU • 869",
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusDetected
                )
            }
        }

        is ModelLoadState.Error -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(SurfaceCard.copy(alpha = 0.9f))
                    .border(1.dp, AccentCoral.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("camera_model_error_banner"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = AccentCoral,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = modelLoadState.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentCoral,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(AccentCoral.copy(alpha = 0.2f))
                        .border(1.dp, AccentCoral.copy(alpha = 0.6f), CircleShape)
                        .clickable(onClick = onRetry)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("camera_model_retry_button"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.camera_model_retry),
                        tint = TextPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.camera_model_retry),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraPreviewWithHandTracking(
    handMatcher: SignHandMatcher,
    handAnalyzer: CameraHandAnalyzer,
    useFrontCamera: Boolean,
    onFrameResult: (HandRecognitionFrame) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var activeIsFront by remember { mutableStateOf(useFrontCamera) }
    var isStreaming by remember { mutableStateOf(false) }

    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        }
    }
    val executor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(handAnalyzer) {
        handAnalyzer.attachListeners(
            isFrontProvider = { activeIsFront },
            onResult = onFrameResult,
            onError = onError
        )
        val streamObserver = androidx.lifecycle.Observer<PreviewView.StreamState> { state ->
            isStreaming = state == PreviewView.StreamState.STREAMING
        }
        previewView.previewStreamState.observe(lifecycleOwner, streamObserver)
        onDispose {
            previewView.previewStreamState.removeObserver(streamObserver)
            handAnalyzer.detachListeners()
            executor.shutdown()
        }
    }

    LaunchedEffect(useFrontCamera) {
        handMatcher.clearHistory()
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val cameraProvider = providerFuture.get()
                val hasFront = runCatching { cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)
                val hasBack = runCatching { cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false)

                val selector = when {
                    useFrontCamera && hasFront -> {
                        activeIsFront = true
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    }
                    !useFrontCamera && hasBack -> {
                        activeIsFront = false
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }
                    hasBack -> {
                        activeIsFront = false
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }
                    hasFront -> {
                        activeIsFront = true
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    }
                    else -> {
                        onError("No camera detected on this device or emulator")
                        return@addListener
                    }
                }

                val preview = Preview.Builder().build().apply {
                    surfaceProvider = previewView.surfaceProvider
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .apply {
                        setAnalyzer(executor, handAnalyzer)
                    }
                cameraProvider.unbindAll()
                try {
                    cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                } catch (_: Exception) {
                    // Fallback to preview-only if concurrent ImageAnalysis isn't supported
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview)
                }
            } catch (e: Exception) {
                onError(e.message ?: "Unable to start camera preview")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    Box(modifier = modifier) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )
        if (!isStreaming) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
                    .clip(CircleShape)
                    .background(SurfaceGlass)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "Connecting camera…",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }
    }
}
