package com.coachchicken

import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.coachchicken.core.Vec3
import com.coachchicken.core.debugShotsDue
import com.coachchicken.core.debugFramesDue
import com.coachchicken.core.formatFixed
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
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coachchicken.core.Landmark
import com.coachchicken.core.PlankGrade
import com.coachchicken.core.PlankTolerances
import com.coachchicken.core.plankMetrics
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
    /** Hands over where the phone's gravity is read (null when it isn't), for measuring the body in 3D. */
    onGravity: (() -> Vec3?) -> Unit = {},
    /** Picks the session's mode before starting: an exercise id (core's Exercises). */
    onSelectExercise: (String) -> Unit = {},
    /** Turns a debug build's automatic screenshots and camera frames on or off. */
    onToggleDebug: () -> Unit = {},
    /** The pose detector's models to pick from (more than one only in a debug build), and picking one. */
    poseModels: List<String> = listOf("lite"),
    onSelectPoseModel: (String) -> Unit = {},
    /** Why a model this build doesn't offer can't be picked (greyed out in the options), or null to leave it out. */
    poseModelNote: (String) -> String? = { null },
    /** Puts every option back to the platform's default (RESET in the options). */
    onResetOptions: () -> Unit = {},
    /** Whether each run's pose log is saved when it ends (the options). */
    onSetSaveLog: (Boolean) -> Unit = {},
    /** Where the detector may run (more than one only in a debug build), and picking one. */
    poseDelegates: List<String> = listOf("cpu"),
    onSelectPoseDelegate: (String) -> Unit = {},
    /** The platform's camera: shows the preview in [modifier] and reports each frame's pose (landmarks, picture aspect). */
    camera: @Composable (front: Boolean, modifier: Modifier, onPose: (List<Landmark>?, Float) -> Unit) -> Unit,
) {
    val onCam = state.cameraOn
    val fg = if (onCam) Color.White else MaterialTheme.colorScheme.onBackground
    val scrim = if (onCam) Scrim else Color.Transparent
    val reached = state.phase == Phase.PLANKING && state.elapsedMs >= state.goalMs

    KeepScreenOn(true)
    // A camera session switches the screen to landscape by itself: held upright, the whole screen turns sideways, which
    // is the cue to turn the phone to match. It goes back to following the phone when the session closes.
    LockOrientation(if (onCam) ScreenLock.LANDSCAPE else null)
    // The start sequence: looking for you -> found -> the camera bounces away -> just the avatar in a field.
    val progress = remember { Animatable(0f) }
    // lost (out of view, or the detector glitching: TrackingWatch), it fades back to the camera's picture, and returns when found
    val tracked = !state.trackingLost
    LaunchedEffect(state.phase, onCam, tracked) {
        if (onCam && state.phase == Phase.PLANKING && tracked) progress.animateTo(1f, tween(if (progress.value > 0.05f) 1200 else 2400, easing = LinearEasing))
        else progress.animateTo(0f, tween(450))
    }
    // a debug build saves screenshots (and the camera's frame) at 1, 10, 30 and 60 s into the hold, unless turned off on the start
    // screen (taking them by hand meant reaching over the phone, which the detector saw)
    val debugShot = rememberDebugScreenshot()
    val shotsUpTo = remember { longArrayOf(0L) }
    LaunchedEffect(state.phase, state.elapsedMs) {
        if (state.phase != Phase.PLANKING) { shotsUpTo[0] = 0L; return@LaunchedEffect }
        if (state.debugPictures) debugShotsDue(shotsUpTo[0], state.elapsedMs).forEach { debugShot?.invoke("${state.exercise}-${it}s") }
        shotsUpTo[0] = state.elapsedMs
    }
    // ...and, with them on, the camera's frame every [DEBUG_FRAME_EVERY_MS], named by the pose log's clock, to test detectors on
    val debugFrame = rememberDebugCameraFrame()
    val framesUpTo = remember { longArrayOf(0L) }
    LaunchedEffect(state.phase, state.elapsedMs) {
        if (state.phase != Phase.PLANKING) { framesUpTo[0] = 0L; return@LaunchedEffect }
        if (state.debugPictures && debugFramesDue(framesUpTo[0], state.elapsedMs) > 0) state.pose?.let {
            debugFrame?.invoke("${state.exercise}-t${formatFixed(it.logMs / 1000.0, 1)}s")
        }
        framesUpTo[0] = state.elapsedMs
    }
    // ...and the moment a plank is warned (the form lost for a second: most lapses end there, recovered) and the moment it pauses
    // (lost for the grace), to see what the grading saw
    val warned = state.phase == Phase.PLANKING && state.pose?.endsInMs != null
    LaunchedEffect(warned) {
        if (warned && state.debugPictures) debugShot?.invoke("${state.exercise}-warn-${state.elapsedMs / 1000}s")
    }
    val paused = state.phase == Phase.PLANKING && state.pose?.resumeInMs != null
    LaunchedEffect(paused) {
        if (paused && state.debugPictures) debugShot?.invoke("${state.exercise}-pause-${state.elapsedMs / 1000}s")
    }
    val exercise = Exercises.byId(state.exercise)
    val modes = Exercises.all
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(onCam) { while (onCam) withFrameNanos { clock.floatValue = it / 1e9f } } // read only while drawing, so no recomposition
    val worldView = rememberWorldView(listen = onCam, enabled = onCam && progress.value > 0.02f)
    DisposableEffect(Unit) {
        onGravity { worldView.value.up }
        onDispose { onGravity { null } }
    }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(if (onCam) Color.Black else MaterialTheme.colorScheme.background)) {
        // in landscape with the camera on, the frame takes the left of the screen at full height and the controls the rest
        val landscape = maxWidth > maxHeight
        val frameW = minOf(maxWidth, maxHeight * (4f / 3f))
        val panelW = maxWidth - frameW
        val sidePanel = landscape && onCam && panelW >= 180.dp
        if (onCam) {
            CameraLayer(state, onPose, progress.value, { worldView.value }, { clock.floatValue }, camera)
            state.pose?.let {
                // Matches the log's t_ms, so a screen recording can be lined up with a pasted log.
                Text(
                    "t=${formatFixed(it.logMs / 1000.0, 1)}s  y${formatFixed(worldView.value.yaw.toDouble(), 0)} p${formatFixed(worldView.value.pitch.toDouble(), 0)} r${formatFixed(worldView.value.roll.toDouble(), 0)}",
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomStart).systemBarsPadding().padding(8.dp),
                )
            }
        }

        val planking = state.phase == Phase.PLANKING
        // the session's options, behind a cog (a beta's controls: the pose model, where it runs, debug pictures, the pose log)
        var optionsOpen by remember { mutableStateOf(false) }
        // a remembered model or place this build can't run (full, from a debug build, in a release) goes back to the first offered
        LaunchedEffect(poseModels, poseDelegates) {
            if (state.poseModel !in poseModels) onSelectPoseModel(poseModels.first())
            if (state.poseDelegate !in poseDelegates) onSelectPoseDelegate(poseDelegates.first())
        }
        val hasOptions = true // there is always the pose log to save
        val primaryLabel = if (state.phase == Phase.READY) "Start ${exercise.name.lowercase()}" else if (reached) "Done" else "Stop"
        val primaryClick = if (state.phase == Phase.READY) onStartPlank else onEnd
        val primaryStyle = if (state.phase == Phase.READY || reached) HudStyle.PRIMARY else HudStyle.STOP
        val extras = buildList {
            if (state.phase == Phase.READY) add("Close" to onClose)
            // the other mode, to switch to (Plank / Pose)
            if (state.phase == Phase.READY) modes.firstOrNull { it.id != exercise.id }?.let { other -> add(other.name to { onSelectExercise(other.id) }) }
            if (onCam) add((if (state.frontCamera) "Rear cam" else "Front cam") to onFlip)
            if (state.phase == Phase.READY && hasOptions) add("Options" to { optionsOpen = true })
        }
        val extraButtons: @Composable RowScope.() -> Unit = {
            extras.forEach { (label, click) -> HudButton(label, click, Modifier.weight(1f)) }
        }
        val timerText = if (reached) "+" + formatElapsed(state.elapsedMs - state.goalMs) else formatTime(state.goalMs - state.elapsedMs)
        val status = statusText(state, reached)
        val hold = state.pose?.holdProgress ?: 0f

        if (sidePanel) {
            SideHud(
                planking, reached, status, hold, timerText, onStartPlank, onEnd, onFlip, onClose, modes.map { it.name }, panelW,
                selected = modes.indexOf(exercise), onSelect = { onSelectExercise(modes[it].id) },
                onOptions = if (hasOptions) ({ optionsOpen = true }) else null,
                // a plank is started by the camera finding it; a pose session (nothing to detect) by the record button
                scanning = exercise.id != Exercises.POSE.id,
            )
        } else
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                if (!onCam && !landscape) {
                    Image(rememberVectorPainter(ChickenArt), contentDescription = null, modifier = Modifier.size(width = 56.dp, height = 110.dp))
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
        if (optionsOpen && state.phase == Phase.READY) OptionsPanel(
            sessionOptions(
                models = poseModels, model = state.poseModel, onModel = onSelectPoseModel, modelNote = poseModelNote,
                delegates = poseDelegates, delegate = state.poseDelegate, onDelegate = onSelectPoseDelegate,
                debugCapture = if (debugShot != null) state.debugCapture else null,
                onDebugCapture = { on -> if (on != state.debugCapture) onToggleDebug() },
                saveLog = state.saveLog, onSaveLog = onSetSaveLog,
            ),
            onReset = onResetOptions,
            onClose = { optionsOpen = false },
        )
    }
}

/** Camera preview, skeleton overlay and the pose analyser; only exists while the camera is on. */
@Composable
private fun CameraLayer(
    state: UiState, onPose: (List<Landmark>?, Float) -> Unit, progress: Float, view: () -> WorldView, nowSec: () -> Float,
    camera: @Composable (front: Boolean, modifier: Modifier, onPose: (List<Landmark>?, Float) -> Unit) -> Unit,
) {
    val latestOnPose = rememberUpdatedState(onPose)
    // the target ghost shows until a plank is found, then fades away
    val inPosition = state.pose?.grade.let { it == PlankGrade.OK || it == PlankGrade.PERFECT }
    // ...and the finding-you overlay (dim layer, dashed frame, crosshair) clears the moment a body is seen
    val bodyFound = state.pose?.grade.let { it != null && it != PlankGrade.NO_BODY }
    val free = state.exercise == Exercises.POSE.id // posing: no ghost to match
    val ghostTarget = if (free || state.phase != Phase.READY || inPosition) 0f else if (bodyFound) 0.55f else 1f
    val ghost by androidx.compose.animation.core.animateFloatAsState(ghostTarget, tween(450), label = "ghost")
    val findingAlpha by androidx.compose.animation.core.animateFloatAsState(if (bodyFound) 0f else 1f, tween(350), label = "finding")
    StartSequenceLayers(
        progress, view, nowSec, Modifier.fillMaxSize(), positionAlpha = findingAlpha,
        skyOnly = { drawsCharacter && bodyFound && progress >= 1f }, // the 3D world is up: it shows only with the player
        camera = { m -> camera(state.frontCamera, m) { lm, aspect -> latestOnPose.value(lm, aspect) } },
        pose = { avatar -> PoseOverlay(state.pose, mirror = state.frontCamera, modifier = Modifier.fillMaxSize(), avatar = avatar, view = view, templateAlpha = ghost) },
    )
}
