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
 * The session: waiting for the plank (READY), then timing it (PLANKING). With the camera on it shows the
 * preview and skeleton and starts/ends the plank by itself; the buttons are always there as a fallback.
 */
@Composable
fun SessionScreen(
    state: UiState,
    onPose: (List<Landmark>?, Float) -> Unit,
    onStartPlank: () -> Unit,
    onEnd: () -> Unit,
    onClose: () -> Unit,
    onFlip: () -> Unit,
    onCopyLog: (() -> Unit)?,
) {
    val onCam = state.cameraOn
    val fg = if (onCam) Color.White else MaterialTheme.colorScheme.onBackground
    val scrim = if (onCam) Scrim else Color.Transparent
    val reached = state.phase == Phase.PLANKING && state.elapsedMs >= state.goalMs
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    KeepScreenOn(true)
    // A camera session switches the screen to landscape by itself: held upright, the whole screen turns sideways, which
    // is the cue to turn the phone to match. It goes back to following the phone when the session closes.
    val activity = LocalContext.current.findActivity()
    DisposableEffect(onCam) {
        if (onCam) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    // The start sequence: looking for you -> found -> the camera bounces away -> just the avatar in a field.
    val progress = remember { Animatable(0f) }
    LaunchedEffect(state.phase, onCam) {
        if (onCam && state.phase == Phase.PLANKING) progress.animateTo(1f, tween(2400, easing = LinearEasing)) else progress.animateTo(0f, tween(450))
    }
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(onCam) { while (onCam) withFrameNanos { clock.floatValue = it / 1e9f } } // read only while drawing, so no recomposition
    val worldView = rememberWorldView(enabled = onCam && progress.value > 0.02f)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(if (onCam) Color.Black else MaterialTheme.colorScheme.background)) {
        // in landscape with the camera on, the frame takes the left of the screen at full height and the controls the rest
        val frameW = minOf(maxWidth, maxHeight * (4f / 3f))
        val panelW = maxWidth - frameW
        val sidePanel = landscape && onCam && panelW >= 180.dp
        if (onCam) {
            CameraLayer(state, onPose, progress.value, { worldView.value }, { clock.floatValue })
            state.pose?.let {
                // Matches the log's t_ms, so a screen recording can be lined up with a pasted log.
                Text(
                    "t=%.1fs  y%.0f p%.0f r%.0f".format(it.logMs / 1000.0, worldView.value.yaw, worldView.value.pitch, worldView.value.roll),
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomStart).systemBarsPadding().padding(8.dp),
                )
            }
        }

        val planking = state.phase == Phase.PLANKING
        val primaryLabel = if (state.phase == Phase.READY) "Start plank" else if (reached) "Done" else "Stop"
        val primaryClick = if (state.phase == Phase.READY) onStartPlank else onEnd
        val primaryStyle = if (state.phase == Phase.READY || reached) HudStyle.PRIMARY else HudStyle.STOP
        val extras = buildList {
            if (state.phase == Phase.READY) add("Close" to onClose)
            if (onCam) add((if (state.frontCamera) "Rear cam" else "Front cam") to onFlip)
            if (onCam && onCopyLog != null && !planking) add("Copy log" to onCopyLog)
        }
        val extraButtons: @Composable RowScope.() -> Unit = {
            extras.forEach { (label, click) -> HudButton(label, click, Modifier.weight(1f)) }
        }
        val timerText = if (reached) "+" + formatElapsed(state.elapsedMs - state.goalMs) else formatTime(state.goalMs - state.elapsedMs)
        val status = statusText(state, reached)
        val hold = state.pose?.holdProgress ?: 0f

        if (sidePanel) {
            SideHud(planking, reached, status, hold, timerText, onStartPlank, onEnd, onFlip, onClose, onCopyLog, com.coachchicken.core.Exercises.all.map { it.name }, panelW)
        } else
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                if (!onCam && !landscape) {
                    Image(painterResource(R.drawable.ic_chicken), contentDescription = null, modifier = Modifier.size(width = 56.dp, height = 110.dp))
                }
                if (landscape) {
                    // the controls go along the top, next to the timer, and the bottom stays clear
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HudButton(primaryLabel, primaryClick, Modifier.weight(2f), primaryStyle)
                            extraButtons()
                        }
                        if (planking) HudTimer(timerText, reached)
                    }
                } else if (planking) {
                    HudTimer(timerText, reached)
                }
                HudTag(status, Modifier.padding(top = 10.dp))
                if (state.phase == Phase.READY && onCam && hold > 0f) {
                    LinearProgressIndicator(progress = { hold }, modifier = Modifier.padding(top = 8.dp).fillMaxWidth(0.6f))
                }
            }

            if (!landscape) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HudButton(primaryLabel, primaryClick, Modifier.fillMaxWidth(), primaryStyle, height = 56.dp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { extraButtons() }
                }
            }
        }
    }
}

/** Camera preview, skeleton overlay and the pose analyser; only exists while the camera is on. */
@Composable
private fun CameraLayer(
    state: UiState, onPose: (List<Landmark>?, Float) -> Unit, progress: Float, view: () -> WorldView, nowSec: () -> Float,
) {
    val context = LocalContext.current
    val latestOnPose = rememberUpdatedState(onPose)
    val analyzer = remember { PoseAnalyzer(context) { lm, aspect -> latestOnPose.value(lm, aspect) } }
    val executor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) {
        onDispose {
            executor.shutdown()
            executor.awaitTermination(500, TimeUnit.MILLISECONDS)
            analyzer.close()
        }
    }
    // the target ghost shows until a plank is found, then fades away
    val inPosition = state.pose?.grade.let { it == PlankGrade.OK || it == PlankGrade.PERFECT }
    // ...and the finding-you overlay (dim layer, dashed frame, crosshair) clears the moment a body is seen
    val bodyFound = state.pose?.grade.let { it != null && it != PlankGrade.NO_BODY }
    val ghostTarget = if (state.phase != Phase.READY || inPosition) 0f else if (bodyFound) 0.55f else 1f
    val ghost by androidx.compose.animation.core.animateFloatAsState(ghostTarget, tween(450), label = "ghost")
    val findingAlpha by androidx.compose.animation.core.animateFloatAsState(if (bodyFound) 0f else 1f, tween(350), label = "finding")
    StartSequenceLayers(
        progress, view, nowSec, Modifier.fillMaxSize(), positionAlpha = findingAlpha,
        camera = { m -> CameraPreview(front = state.frontCamera, analyzer = analyzer, executor = executor, modifier = m) },
        pose = { avatar -> PoseOverlay(state.pose, mirror = state.frontCamera, modifier = Modifier.fillMaxSize(), avatar = avatar, view = view, templateAlpha = ghost) },
    )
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
    DisposableEffect(front, rotation) {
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
            provider.bindToLifecycle(lifecycleOwner, camera, preview, analysis)
            SessionDebug.sink?.invoke("CAMERA_BOUND display_rot=$rotation front=$front")
        }, ContextCompat.getMainExecutor(context))
        onDispose { runCatching { future.get().unbindAll() } }
    }
    AndroidView({ previewView }, modifier)
}

