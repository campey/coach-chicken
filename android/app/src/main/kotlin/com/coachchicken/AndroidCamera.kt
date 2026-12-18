package com.coachchicken

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import com.coachchicken.core.Exercise
import com.coachchicken.core.Exercises
import com.coachchicken.core.PoseIdx
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.coachchicken.core.Landmark
import com.coachchicken.core.PlankGrade
import com.coachchicken.core.PlankTolerances
import com.coachchicken.core.plankMetrics
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The Android camera for the shared session screen: CameraX preview plus the MediaPipe pose analyser on its own thread.
 * Only exists while the camera is on.
 */
@Composable
fun AndroidCamera(
    front: Boolean, modifier: Modifier, onPose: (List<Landmark>?, Float) -> Unit,
    /** MediaPipe's model size ([PoseAnalyzer]); changing it starts a new analyser. */
    model: String = "lite",
    /** Where the detector runs, "cpu" or "gpu" ([PoseAnalyzer]); changing it starts a new analyser too. */
    delegate: String = "cpu",
    /** The detector's time on each frame, ms, just before that frame's [onPose]. */
    onTime: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    val latestOnPose = rememberUpdatedState(onPose)
    val latestOnTime = rememberUpdatedState(onTime)
    val analyzer = remember(model, delegate) { PoseAnalyzer(context, model, delegate, { latestOnTime.value(it) }) { lm, aspect -> latestOnPose.value(lm, aspect) } }
    val executor = remember(model, delegate) { Executors.newSingleThreadExecutor() }
    DisposableEffect(model, delegate) {
        onDispose {
            executor.shutdown()
            executor.awaitTermination(500, TimeUnit.MILLISECONDS)
            analyzer.close()
        }
    }
    CameraPreview(front = front, analyzer = analyzer, executor = executor, modifier = modifier)
}

@Composable
private fun CameraPreview(front: Boolean, analyzer: ImageAnalysis.Analyzer, executor: java.util.concurrent.Executor, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current
    // The activity handles rotation itself (so the session survives it); re-bind with the new display rotation so
    // the preview and the analysed frames stay upright.
    val configuration = LocalConfiguration.current
    // Flipping between the two landscapes (or back) does not change the configuration, so watch the display itself
    var rotation by remember { mutableIntStateOf(view.display?.rotation ?: Surface.ROTATION_0) }
    DisposableEffect(configuration) {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
        val l = object : android.hardware.display.DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) = Unit
            override fun onDisplayRemoved(id: Int) = Unit
            override fun onDisplayChanged(id: Int) { rotation = view.display?.rotation ?: rotation }
        }
        rotation = view.display?.rotation ?: rotation
        dm.registerDisplayListener(l, null)
        onDispose { dm.unregisterDisplayListener(l) }
    }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_START // the whole frame, pinned to the left (top): the rest of the screen is for the controls
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE // a texture view, so it can scale and fade
        }
    }
    // bound again with a new analyser too (a debug build's model change): bound only on the camera and rotation, the camera kept
    // feeding the old one, closed with its thread, and no frame was analysed again (15 Dec, 26.22)
    DisposableEffect(front, rotation, analyzer, executor) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val provider = future.get()
            val selector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .build()
            val preview = Preview.Builder().setResolutionSelector(selector).setTargetRotation(rotation).build()
                .also { it.surfaceProvider = previewView.surfaceProvider }
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(selector)
                .setTargetRotation(rotation)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
                .also { it.setAnalyzer(executor, analyzer) }
            val camera = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            provider.unbindAll()
            val bound = provider.bindToLifecycle(lifecycleOwner, camera, preview, analysis)
            SessionDebug.sink?.invoke("CAMERA_BOUND display_rot=$rotation front=$front")
            cameraFov(bound)?.let { SessionDebug.sink?.invoke(it) }
        }, ContextCompat.getMainExecutor(context))
        onDispose { runCatching { future.get().unbindAll() } }
    }
    AndroidView({ previewView }, modifier)
}


/**
 * The lens's field of view, for correcting the perspective of a camera propped low and close (docs/CHARACTERS.md): from the sensor's
 * physical size and the shortest focal length, as a pose log line `CAMERA_FOV h=<deg> v=<deg> focal_mm=.. sensor_mm=WxH`
 * (the sensor's own axes, landscape). Null when the camera doesn't say.
 */
@androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
private fun cameraFov(camera: androidx.camera.core.Camera): String? = runCatching {
    val info = androidx.camera.camera2.interop.Camera2CameraInfo.from(camera.cameraInfo)
    val size = info.getCameraCharacteristic(android.hardware.camera2.CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return null
    val focal = info.getCameraCharacteristic(android.hardware.camera2.CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull() ?: return null
    fun fov(mm: Float) = Math.toDegrees(2 * kotlin.math.atan(mm / (2.0 * focal)))
    "CAMERA_FOV h=%.1f v=%.1f focal_mm=%.2f sensor_mm=%.2fx%.2f".format(java.util.Locale.ROOT, fov(size.width), fov(size.height), focal, size.width, size.height)
}.getOrNull()
