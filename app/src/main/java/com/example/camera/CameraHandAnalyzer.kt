package com.example.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.core.content.ContextCompat
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult

class CameraHandAnalyzer(
    private val context: Context,
    private val matcher: SignHandMatcher
) : ImageAnalysis.Analyzer {

    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val initLock = Any()

    @Volatile
    private var handLandmarker: HandLandmarker? = null

    @Volatile
    private var isReleased = false

    @Volatile
    private var isFrontCameraProvider: () -> Boolean = { false }

    @Volatile
    private var onResultListener: ((HandRecognitionFrame) -> Unit)? = null

    @Volatile
    private var onErrorListener: ((String) -> Unit)? = null

    val isInitialized: Boolean
        get() = handLandmarker != null

    fun attachListeners(
        isFrontProvider: () -> Boolean,
        onResult: (HandRecognitionFrame) -> Unit,
        onError: (String) -> Unit
    ) {
        isFrontCameraProvider = isFrontProvider
        onResultListener = onResult
        onErrorListener = onError
    }

    fun detachListeners() {
        onResultListener = null
        onErrorListener = null
        isFrontCameraProvider = { false }
    }

    fun initialize() {
        if (handLandmarker != null || isReleased) return
        synchronized(initLock) {
            if (handLandmarker != null || isReleased) return
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath("hand_landmarker.task")
                .setDelegate(Delegate.CPU)
                .build()
            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(2)
                .setMinHandDetectionConfidence(0.45f)
                .setMinHandPresenceConfidence(0.45f)
                .setMinTrackingConfidence(0.45f)
                .setResultListener { result, input ->
                    handleResult(result, input.width, input.height)
                }
                .setErrorListener { e ->
                    val msg = e.message ?: "HandLandmarker error"
                    mainExecutor.execute {
                        onErrorListener?.invoke(msg)
                    }
                }
                .build()
            val created = HandLandmarker.createFromOptions(context, options)
            if (isReleased) {
                created.close()
            } else {
                handLandmarker = created
            }
        }
    }

    override fun analyze(imageProxy: ImageProxy) {
        val landmarker = handLandmarker
        if (landmarker == null || isReleased) {
            imageProxy.close()
            return
        }
        try {
            val rawBitmap = imageProxy.toBitmap()
            val rotation = imageProxy.imageInfo.rotationDegrees.toFloat()
            val isFront = isFrontCameraProvider()

            val matrix = Matrix().apply {
                if (rotation != 0f) postRotate(rotation)
                if (isFront) {
                    postScale(-1f, 1f, rawBitmap.width / 2f, rawBitmap.height / 2f)
                }
            }
            val transformed = Bitmap.createBitmap(
                rawBitmap,
                0,
                0,
                rawBitmap.width,
                rawBitmap.height,
                matrix,
                false
            )
            if (transformed !== rawBitmap) {
                rawBitmap.recycle()
            }
            val mpImage = BitmapImageBuilder(transformed).build()
            landmarker.detectAsync(mpImage, SystemClock.uptimeMillis())
        } catch (e: Exception) {
            val msg = e.message ?: "Frame analysis error"
            mainExecutor.execute {
                onErrorListener?.invoke(msg)
            }
        } finally {
            imageProxy.close()
        }
    }

    private fun handleResult(result: HandLandmarkerResult, width: Int, height: Int) {
        if (isReleased) return
        val listener = onResultListener ?: return
        val hands = result.landmarks()
        val handedness = result.handednesses().map { cats ->
            cats.firstOrNull()?.categoryName() ?: "Right"
        }
        val frame = matcher.matchFrame(
            hands = hands,
            handednessLabels = handedness,
            isFrontCamera = isFrontCameraProvider(),
            imageWidth = width,
            imageHeight = height
        )
        mainExecutor.execute {
            if (!isReleased) {
                listener(frame)
            }
        }
    }

    fun analyzeStaticBitmap(bitmap: Bitmap): HandRecognitionFrame {
        return try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath("hand_landmarker.task")
                .setDelegate(Delegate.CPU)
                .build()
            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.IMAGE)
                .setNumHands(2)
                .setMinHandDetectionConfidence(0.4f)
                .build()
            HandLandmarker.createFromOptions(context, options).use { imageLandmarker ->
                val result = imageLandmarker.detect(BitmapImageBuilder(bitmap).build())
                val hands = result.landmarks()
                val handedness = result.handednesses().map { cats ->
                    cats.firstOrNull()?.categoryName() ?: "Right"
                }
                matcher.matchFrame(
                    hands = hands,
                    handednessLabels = handedness,
                    isFrontCamera = false,
                    imageWidth = bitmap.width,
                    imageHeight = bitmap.height
                )
            }
        } catch (e: Exception) {
            HandRecognitionFrame(0, emptyList(), emptyList(), bitmap.width, bitmap.height)
        }
    }

    fun release() {
        isReleased = true
        detachListeners()
        synchronized(initLock) {
            runCatching { handLandmarker?.close() }
            handLandmarker = null
        }
    }
}
