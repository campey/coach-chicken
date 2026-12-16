package com.coachchicken

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.coachchicken.core.Landmark
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker

/**
 * Runs MediaPipe Pose on camera frames (on the analysis thread) and reports the first person's
 * landmarks plus the upright image's aspect ratio (width / height). Reports null when nobody is found.
 */
class PoseAnalyzer(
    private val context: Context,
    /** MediaPipe's model size (assets/pose_landmarker_<model>.task): "heavy", the app's; "lite", the fallback; "full", debug builds. */
    model: String = "lite",
    /** Where it runs: "cpu" or "gpu" (the graphics chip). If it can't start there, or keeps failing, lite on the CPU takes over. */
    delegate: String = "cpu",
    /** How long the detector took on the frame, ms; called just before [onResult] for it. */
    private val onTime: (Long) -> Unit = {},
    private val onResult: (landmarks: List<Landmark>?, aspect: Float) -> Unit,
) : ImageAnalysis.Analyzer, AutoCloseable {

    private fun load(model: String, on: String): PoseLandmarker? {
        val started = android.os.SystemClock.elapsedRealtime()
        return runCatching {
            val base = BaseOptions.builder().setModelAssetPath("pose_landmarker_$model.task")
                .setDelegate(if (on == "gpu") Delegate.GPU else Delegate.CPU).build()
            PoseLandmarker.createFromOptions(
                context,
                PoseLandmarker.PoseLandmarkerOptions.builder()
                    .setBaseOptions(base)
                    .setRunningMode(RunningMode.VIDEO)
                    .setNumPoses(1)
                    .build(),
            )
        }.onSuccess {
            SessionDebug.sink?.invoke("DETECTOR_LOADED $model $on ms=${android.os.SystemClock.elapsedRealtime() - started}")
        }.onFailure {
            Log.e(TAG, "Could not load pose model $model on $on", it)
            SessionDebug.sink?.invoke("DETECTOR_FAILED $model $on ${it.javaClass.simpleName}") // in the pose log
        }.getOrNull()
    }

    // the model asked for, where asked; failing that, lite on the CPU (every phone runs it); with neither, no frame is analysed
    @Volatile private var landmarker: PoseLandmarker? = load(model, delegate) ?: if (model == "lite" && delegate == "cpu") null else load("lite", "cpu")
    private var onFallback = landmarker != null && model == "lite" && delegate == "cpu"
    private var failures = 0

    private var lastTimestampMs = -1L

    override fun analyze(image: ImageProxy) {
        try {
            val lm = landmarker ?: return
            val ts = image.imageInfo.timestamp / 1_000_000
            if (ts <= lastTimestampMs) return // MediaPipe needs strictly increasing timestamps
            lastTimestampMs = ts

            val raw = image.toBitmap()
            val rotation = image.imageInfo.rotationDegrees
            val upright = if (rotation == 0) raw else
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)

            DebugCamera.take(upright) // only when a debug screenshot asked for it
            val started = android.os.SystemClock.elapsedRealtimeNanos()
            val result = try {
                lm.detectForVideo(BitmapImageBuilder(upright).build(), ts).also { failures = 0 }
            } catch (t: Throwable) {
                // a model that loads but then keeps failing (a GPU that can't run it after all) gives way to lite on the CPU
                if (++failures >= FAILURES_BEFORE_FALLBACK && !onFallback) {
                    SessionDebug.sink?.invoke("DETECTOR_FAILING ${t.javaClass.simpleName}: falling back to lite on the cpu")
                    landmarker = load("lite", "cpu")?.also { lm.close(); onFallback = true; failures = 0 }
                }
                throw t
            }
            onTime((android.os.SystemClock.elapsedRealtimeNanos() - started) / 1_000_000)
            val world = result.worldLandmarks().firstOrNull() // 3D, metres, for the rigged character
            val points = result.landmarks().firstOrNull()?.mapIndexed { i, it ->
                Landmark(it.x(), it.y(), it.visibility().orElse(0f), it.presence().orElse(0f),
                    world?.getOrNull(i)?.let { w -> com.coachchicken.core.Vec3(w.x().toDouble(), w.y().toDouble(), w.z().toDouble()) })
            }
            onResult(points, upright.width.toFloat() / upright.height)
        } catch (t: Throwable) {
            Log.w(TAG, "Pose analysis failed", t)
        } finally {
            image.close()
        }
    }

    override fun close() {
        landmarker?.close()
    }

    private companion object {
        /** Frames in a row the detector may fail before lite on the CPU takes over. */
        const val FAILURES_BEFORE_FALLBACK = 5
        const val TAG = "PoseAnalyzer"
    }
}
