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
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker

/**
 * Runs MediaPipe Pose on camera frames (on the analysis thread) and reports the first person's
 * landmarks plus the upright image's aspect ratio (width / height). Reports null when nobody is found.
 */
class PoseAnalyzer(
    context: Context,
    /** MediaPipe's model size: "lite" (the app's), or in a debug build "full" or "heavy" (assets/pose_landmarker_<model>.task). */
    model: String = "lite",
    /** How long the detector took on the frame, ms; called just before [onResult] for it. */
    private val onTime: (Long) -> Unit = {},
    private val onResult: (landmarks: List<Landmark>?, aspect: Float) -> Unit,
) : ImageAnalysis.Analyzer, AutoCloseable {

    private val landmarker: PoseLandmarker? = run {
        val started = android.os.SystemClock.elapsedRealtime()
        runCatching {
            val base = BaseOptions.builder().setModelAssetPath("pose_landmarker_$model.task").build()
            PoseLandmarker.createFromOptions(
                context,
                PoseLandmarker.PoseLandmarkerOptions.builder()
                    .setBaseOptions(base)
                    .setRunningMode(RunningMode.VIDEO)
                    .setNumPoses(1)
                    .build(),
            )
        }.onSuccess {
            SessionDebug.sink?.invoke("DETECTOR_LOADED $model ms=${android.os.SystemClock.elapsedRealtime() - started}")
        }.onFailure {
            Log.e(TAG, "Could not load pose model $model", it)
            SessionDebug.sink?.invoke("DETECTOR_FAILED $model ${it.javaClass.simpleName}") // in the pose log: no frame will be analysed
        }.getOrNull()
    }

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
            val result = lm.detectForVideo(BitmapImageBuilder(upright).build(), ts)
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
        const val TAG = "PoseAnalyzer"
    }
}
