package com.example.ui.components

import android.media.MediaPlayer
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.model.SignSequence
import com.example.ui.theme.AccentCoral
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AccentViolet
import com.example.ui.theme.MidnightBg
import com.example.ui.theme.StatusDetected
import com.example.ui.theme.StatusHeld
import com.example.ui.theme.StatusInterpolated
import com.example.ui.theme.SurfaceGlass
import java.io.File
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

private object SignAvatarTopology {
    val POSE_CONNECTIONS = arrayOf(
        11 to 12, 11 to 13, 13 to 15,
        12 to 14, 14 to 16,
        11 to 17, 12 to 18, 17 to 18
    )

    val HAND_CONNECTIONS = arrayOf(
        0 to 1, 1 to 2, 2 to 3, 3 to 4,
        0 to 5, 5 to 6, 6 to 7, 7 to 8,
        5 to 9, 9 to 10, 10 to 11, 11 to 12,
        9 to 13, 13 to 14, 14 to 15, 15 to 16,
        13 to 17, 17 to 18, 18 to 19, 19 to 20,
        0 to 17
    )

    val LIPSO = intArrayOf(14, 39, 26, 58, 23, 6, 80, 114, 83, 96, 71, 115, 68, 67, 66, 0, 9, 10, 11, 59)
    val LIPSI = intArrayOf(19, 28, 25, 57, 24, 5, 81, 113, 82, 85, 76, 116, 77, 78, 79, 4, 22, 21, 20, 60)
    val EYER = intArrayOf(8, 62, 51, 50, 49, 48, 47, 55, 35, 46, 45, 44, 38, 37, 53, 2)
    val EYEL = intArrayOf(92, 111, 103, 104, 105, 106, 107, 118, 65, 63, 109, 94, 95, 100, 101, 102)
    val BROWR = intArrayOf(18, 15, 30, 16, 31)
    val BROWL = intArrayOf(88, 73, 87, 72, 75)
    val OVAL = intArrayOf(3, 89, 74, 86, 69, 64, 108, 90, 117, 84, 91, 70, 110, 93, 99, 98, 112, 97, 43, 40, 56, 41, 42, 36, 54, 13, 34, 27, 61, 33, 52, 7, 12, 29, 17, 32)
    const val NOSE_TIP = 1
}

@Composable
fun SignAvatarCanvas(
    sequence: SignSequence,
    framePosition: Float,
    modifier: Modifier = Modifier,
    showFaceDetails: Boolean = true,
    showQualityDots: Boolean = true
) {
    Canvas(modifier = modifier) {
        val n = sequence.frameCount
        if (n <= 0) return@Canvas

        val clamped = framePosition.coerceIn(0f, (n - 1).toFloat())
        val f0 = floor(clamped).toInt().coerceIn(0, n - 1)
        val f1 = ceil(clamped).toInt().coerceIn(0, n - 1)
        val alpha = clamped - f0

        val w = size.width
        val h = size.height
        val scale = min(w, h) * 1.18f
        val cx = w * 0.5f
        val cy = h * 0.54f

        // Subtle atmospheric spotlight behind avatar
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    AccentViolet.copy(alpha = 0.22f),
                    AccentCyan.copy(alpha = 0.08f),
                    Color.Transparent
                ),
                center = Offset(cx, cy * 0.9f),
                radius = min(w, h) * 0.55f
            ),
            radius = min(w, h) * 0.55f,
            center = Offset(cx, cy * 0.9f)
        )

        fun mapPt(data: FloatArray, stride: Int, idx: Int): Offset {
            val b0 = f0 * stride + idx * 3
            val b1 = f1 * stride + idx * 3
            val x = data[b0] + (data[b1] - data[b0]) * alpha
            val y = data[b0 + 1] + (data[b1 + 1] - data[b0 + 1]) * alpha
            return Offset(cx + x * scale, cy - y * scale)
        }

        val poseStride = SignSequence.POSE_LANDMARKS * 3
        val faceStride = SignSequence.FACE_LANDMARKS * 3
        val handStride = SignSequence.HAND_LANDMARKS * 3

        // 1. Torso soft fill polygon (shoulders 11,12 -> hips 18,17)
        val lShoulder = mapPt(sequence.pose, poseStride, 11)
        val rShoulder = mapPt(sequence.pose, poseStride, 12)
        val lHip = mapPt(sequence.pose, poseStride, 17)
        val rHip = mapPt(sequence.pose, poseStride, 18)

        val torsoPath = Path().apply {
            moveTo(lShoulder.x, lShoulder.y)
            lineTo(rShoulder.x, rShoulder.y)
            lineTo(rHip.x, rHip.y)
            lineTo(lHip.x, lHip.y)
            close()
        }
        drawPath(
            path = torsoPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    AccentViolet.copy(alpha = 0.24f),
                    AccentCyan.copy(alpha = 0.06f)
                ),
                startY = min(lShoulder.y, rShoulder.y),
                endY = maxOf(lHip.y, rHip.y)
            )
        )

        // Neck line from shoulder midpoint to face chin/nose
        val shoulderMid = Offset((lShoulder.x + rShoulder.x) * 0.5f, (lShoulder.y + rShoulder.y) * 0.5f)
        val chinPt = mapPt(sequence.face, faceStride, SignAvatarTopology.OVAL[18])
        drawLine(
            color = AccentViolet.copy(alpha = 0.55f),
            start = shoulderMid,
            end = chinPt,
            strokeWidth = 6.dp.toPx(),
            cap = StrokeCap.Round
        )

        // 2. Pose Skeleton
        for ((a, b) in SignAvatarTopology.POSE_CONNECTIONS) {
            val pa = mapPt(sequence.pose, poseStride, a)
            val pb = mapPt(sequence.pose, poseStride, b)
            val isArm = a >= 13 || b >= 13 || (a in 11..12 && b in 13..14)
            drawLine(
                brush = Brush.linearGradient(
                    colors = if (isArm) listOf(AccentViolet, AccentCyan) else listOf(AccentViolet.copy(alpha = 0.8f), AccentViolet.copy(alpha = 0.5f)),
                    start = pa,
                    end = pb
                ),
                start = pa,
                end = pb,
                strokeWidth = if (isArm) 4.2.dp.toPx() else 2.8.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        for (j in intArrayOf(11, 12, 13, 14, 15, 16)) {
            val pt = mapPt(sequence.pose, poseStride, j)
            drawCircle(color = MidnightBg, radius = 5.5.dp.toPx(), center = pt)
            drawCircle(color = AccentCyan, radius = 3.8.dp.toPx(), center = pt)
        }

        // 3. Face Oval & Expressions
        drawContour(sequence.face, faceStride, SignAvatarTopology.OVAL, closed = true, color = Color(0xFFDFDBFF), strokePx = 2.dp.toPx(), mapFn = ::mapPt)
        if (showFaceDetails) {
            drawContour(sequence.face, faceStride, SignAvatarTopology.EYER, closed = true, color = AccentCyan, strokePx = 1.5.dp.toPx(), mapFn = ::mapPt)
            drawContour(sequence.face, faceStride, SignAvatarTopology.EYEL, closed = true, color = AccentCyan, strokePx = 1.5.dp.toPx(), mapFn = ::mapPt)
            drawContour(sequence.face, faceStride, SignAvatarTopology.BROWR, closed = false, color = Color(0xFFB5B0D6), strokePx = 1.7.dp.toPx(), mapFn = ::mapPt)
            drawContour(sequence.face, faceStride, SignAvatarTopology.BROWL, closed = false, color = Color(0xFFB5B0D6), strokePx = 1.7.dp.toPx(), mapFn = ::mapPt)
            drawContour(sequence.face, faceStride, SignAvatarTopology.LIPSO, closed = true, color = AccentCoral, strokePx = 1.6.dp.toPx(), mapFn = ::mapPt)
            drawContour(sequence.face, faceStride, SignAvatarTopology.LIPSI, closed = true, color = AccentCoral.copy(alpha = 0.65f), strokePx = 1.dp.toPx(), mapFn = ::mapPt)
            val noseTip = mapPt(sequence.face, faceStride, SignAvatarTopology.NOSE_TIP)
            drawCircle(color = Color(0xFFB5B0D6).copy(alpha = 0.6f), radius = 1.8.dp.toPx(), center = noseTip)
        }

        // 4. Articulated Hands
        val frameInt = f0.coerceIn(0, n - 1)
        sequence.leftHand?.let { lh ->
            val maskVal = sequence.leftMask.getOrElse(frameInt) { 1 }
            drawHand(
                data = lh,
                stride = handStride,
                primaryColor = AccentCyan,
                maskState = maskVal,
                showQualityDot = showQualityDots,
                mapFn = ::mapPt
            )
        }
        sequence.rightHand?.let { rh ->
            val maskVal = sequence.rightMask.getOrElse(frameInt) { 1 }
            drawHand(
                data = rh,
                stride = handStride,
                primaryColor = AccentCoral,
                maskState = maskVal,
                showQualityDot = showQualityDots,
                mapFn = ::mapPt
            )
        }
    }
}

private inline fun DrawScope.drawContour(
    data: FloatArray,
    stride: Int,
    indices: IntArray,
    closed: Boolean,
    color: Color,
    strokePx: Float,
    mapFn: (FloatArray, Int, Int) -> Offset
) {
    if (indices.isEmpty()) return
    val path = Path()
    val first = mapFn(data, stride, indices[0])
    path.moveTo(first.x, first.y)
    for (i in 1 until indices.size) {
        val p = mapFn(data, stride, indices[i])
        path.lineTo(p.x, p.y)
    }
    if (closed) path.close()
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private inline fun DrawScope.drawHand(
    data: FloatArray,
    stride: Int,
    primaryColor: Color,
    maskState: Int,
    showQualityDot: Boolean,
    mapFn: (FloatArray, Int, Int) -> Offset
) {
    val alpha = when (maskState) {
        0 -> 0.42f
        3 -> 0.72f
        else -> 1.0f
    }
    val boneColor = primaryColor.copy(alpha = alpha)

    for ((a, b) in SignAvatarTopology.HAND_CONNECTIONS) {
        val pa = mapFn(data, stride, a)
        val pb = mapFn(data, stride, b)
        drawLine(
            color = boneColor,
            start = pa,
            end = pb,
            strokeWidth = 2.4.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
    for (j in 0 until SignSequence.HAND_LANDMARKS) {
        val pt = mapFn(data, stride, j)
        val isTip = j == 4 || j == 8 || j == 12 || j == 16 || j == 20
        val r = if (j == 0) 4.dp.toPx() else if (isTip) 3.dp.toPx() else 2.dp.toPx()
        drawCircle(
            color = if (isTip) Color.White.copy(alpha = alpha) else boneColor,
            radius = r,
            center = pt
        )
    }
    if (showQualityDot) {
        val wrist = mapFn(data, stride, 0)
        val qColor = when (maskState) {
            1 -> StatusDetected
            2 -> StatusInterpolated
            3 -> StatusHeld
            else -> Color.Gray
        }
        drawCircle(color = qColor, radius = 3.2.dp.toPx(), center = Offset(wrist.x + 8.dp.toPx(), wrist.y + 8.dp.toPx()))
    }
}

@Composable
fun AnnotatedVideoPlayer(
    assetVideoPath: String,
    speed: Float,
    isLooping: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var isPlaying by remember { mutableStateOf(true) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }

    val cachedFile = remember(assetVideoPath) {
        val safeName = assetVideoPath.replace("/", "_")
        val outFile = File(context.cacheDir, safeName)
        if (!outFile.exists()) {
            context.assets.open(assetVideoPath).use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }
        outFile
    }

    Box(modifier = modifier) {
        AndroidView(
            factory = { ctx ->
                val container = FrameLayout(ctx)
                val vv = VideoView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        Gravity.CENTER
                    )
                    setVideoPath(cachedFile.absolutePath)
                    setOnPreparedListener { mp ->
                        mediaPlayerRef = mp
                        mp.isLooping = isLooping
                        runCatching {
                            mp.playbackParams = mp.playbackParams.setSpeed(speed)
                        }
                        if (isPlaying) start()
                    }
                    setOnCompletionListener {
                        if (!isLooping) isPlaying = false
                    }
                }
                container.addView(vv)
                container
            },
            update = { container ->
                val vv = container.getChildAt(0) as? VideoView ?: return@AndroidView
                mediaPlayerRef?.let { mp ->
                    runCatching {
                        mp.isLooping = isLooping
                        if (mp.playbackParams.speed != speed) {
                            mp.playbackParams = mp.playbackParams.setSpeed(speed)
                        }
                    }
                }
                if (isPlaying && !vv.isPlaying) {
                    vv.start()
                } else if (!isPlaying && vv.isPlaying) {
                    vv.pause()
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        IconButton(
            onClick = { isPlaying = !isPlaying },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
                .size(48.dp)
                .clip(CircleShape)
                .background(SurfaceGlass)
                .testTag("video_play_pause_button")
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause video" else "Play video",
                tint = Color.White
            )
        }
    }

    DisposableEffect(assetVideoPath) {
        onDispose {
            mediaPlayerRef = null
        }
    }
}
