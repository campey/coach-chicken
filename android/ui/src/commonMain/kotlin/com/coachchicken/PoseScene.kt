package com.coachchicken

import com.coachchicken.core.Exercise
import com.coachchicken.core.Exercises
import com.coachchicken.core.PoseIdx
import com.coachchicken.core.HumanJoint
import com.coachchicken.core.Vec3
import com.coachchicken.core.overlayPin
import com.coachchicken.core.OVERLAY_PINS
import com.coachchicken.core.OVERLAY_SNAP_EXTRA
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.graphics.graphicsLayer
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
import com.coachchicken.core.CharacterFrame
import com.coachchicken.core.Landmark
import com.coachchicken.core.PlankGrade
import com.coachchicken.core.PlankTolerances
import com.coachchicken.core.plankMetrics
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

internal val Gold = Color(0xFFFFB300)       // a perfect plank, with its aura
internal val Yellow = Color(0xFFFFF176)     // within tolerance: still a plank
internal val Grey = Color(0xFF9E9E9E)        // not a plank
private val Green = Color(0xFF43A047)      // the goal zone
val Scrim = Color(0xB3000000)

// Shoulders, arms, torso, legs: the joints that matter for a plank.
private val BONES = listOf(
    11 to 12, 11 to 13, 13 to 15, 12 to 14, 14 to 16,
    11 to 23, 12 to 24, 23 to 24, 23 to 25, 25 to 27, 24 to 26, 26 to 28,
)
private val JOINTS = (11..16) + (23..28)

/**
 * The landscape camera HUD, laid out like a phone's camera app. Getting into position: a hint over the picture, and in the
 * strip beside it the flip button, the red record button, close, and the mode strip. While planking: a red timer pill and
 * a stop capsule, small and out of the way of the player.
 */
@Composable
fun SideHud(
    planking: Boolean, reached: Boolean, status: String, hold: Float, timerText: String,
    onStart: () -> Unit, onStop: () -> Unit, onFlip: () -> Unit, onClose: () -> Unit, onCopyLog: (() -> Unit)?,
    exerciseNames: List<String>, panelW: androidx.compose.ui.unit.Dp,
    /** Which mode is picked, and picking one (the strip's names can be tapped). */
    selected: Int = 0, onSelect: (Int) -> Unit = {},
    /** A debug build's screenshots and camera frames: on, off, or null for no button (a release build). */
    debugOn: Boolean? = null, onToggleDebug: () -> Unit = {},
    /** A debug build's pose detector model, stepped through by its button; null for no button. */
    poseModel: String? = null, onNextPoseModel: () -> Unit = {},
    /** Where a debug build's detector runs (CPU or GPU), stepped by its button; null for no button. */
    poseDelegate: String? = null, onNextPoseDelegate: () -> Unit = {},
    /** The camera finds the plank and starts it: a "Scanning…" spinner instead of the record button (a pose session keeps it). */
    scanning: Boolean = false,
) {
    Box(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp)) {
        Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) {
            if (planking) RecordPill(timerText, reached)
            HintPill(status, Modifier.padding(top = if (planking) 8.dp else 0.dp).widthIn(max = 420.dp))
            if (!planking && hold > 0f) {
                LinearProgressIndicator(progress = { hold }, modifier = Modifier.padding(top = 8.dp).width(180.dp))
            }
        }
        if (planking) {
            StopCapsule(onStop, Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 8.dp))
        } else {
            Row(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(panelW - 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(
                    Modifier.weight(1f).fillMaxHeight().padding(start = 44.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CameraRoundButton(onClose, size = 52.dp) { CloseIcon() }
                        GapW(10.dp)
                        CameraRoundButton(onFlip, size = 52.dp) { FlipIcon() }
                    }
                    if (scanning) ScanningIndicator() else ShutterButton(onStart)
                    Column(Modifier.padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        // a debug build's detector: its model and where it runs, a row of their own (four in one row didn't fit)
                        if (poseModel != null || poseDelegate != null) Row(Modifier.padding(bottom = 10.dp).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (poseModel != null) CameraRoundButton(onNextPoseModel, size = 44.dp) { ModelLabel(poseModel) }
                            if (poseModel != null && poseDelegate != null) GapW(10.dp)
                            if (poseDelegate != null) CameraRoundButton(onNextPoseDelegate, size = 44.dp) { ModelLabel(poseDelegate) }
                        }
                        Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (onCopyLog != null) LogButton(onCopyLog)
                            if (debugOn != null) {
                                GapW(10.dp)
                                CameraRoundButton(onToggleDebug, size = 44.dp) { DebugLabel(debugOn) }
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxHeight().padding(start = 4.dp, end = 4.dp), verticalArrangement = Arrangement.Center) {
                    ModeStrip(exerciseNames, selected, onSelect = onSelect)
                }
            }
        }
    }
}

fun statusText(state: UiState, reached: Boolean): String = if (state.exercise == com.coachchicken.core.Exercises.POSE.id) poseStatusText(state) else when {
    state.phase == Phase.PLANKING && reached ->
        if (state.cameraOn) "Goal reached! Keep going, then get up or tap the stop button." else "Goal reached! Keep going, then tap Done."
    state.phase == Phase.PLANKING && state.pose?.resumeInMs != null ->
        "Paused. Get back into plank to carry on: ${(state.pose.resumeInMs + 999) / 1000}s"
    state.phase == Phase.PLANKING && state.pose?.endsInMs != null ->
        "Back into plank! Ending in ${(state.pose.endsInMs + 999) / 1000}s"
    state.phase == Phase.PLANKING && state.pose?.hipInZone == false ->
        "Planking. Aim your hips for the green zone."
    state.phase == Phase.PLANKING ->
        if (state.cameraOn) "Planking. Get up or tap the stop button to end early." else "Planking. Tap Stop to end early."
    !state.cameraOn -> "Get into position, then tap Start plank."
    state.pose == null || state.pose.grade == PlankGrade.NO_BODY ->
        "Prop the phone so the camera sees you side-on, then get into your plank."
    state.pose.headOutOfFrame ->
        "Your head is out of frame. Move the phone further back."
    state.pose.feetOutOfFrame && state.phase == Phase.READY ->
        if (state.pose.aspect < 1f) "Your feet are out of frame. In portrait the phone needs to be about 2 m away, or turn it sideways."
        else "Your feet are out of frame. Move the phone further back."
    state.pose.grade == PlankGrade.NOT_PLANK -> "Get into plank position."
    else -> "Hold it... then keep your hips in the green."
}

/** The hint in the Pose mode: nothing is judged, the skeleton just follows. */
private fun poseStatusText(state: UiState): String = when {
    state.phase == Phase.PLANKING -> if (state.cameraOn) "Posing. Move however you like: the skeleton follows you." else "Posing."
    !state.cameraOn -> "Pose needs the camera."
    state.pose == null || state.pose.grade == PlankGrade.NO_BODY -> "Prop the phone so the camera sees you, then tap the red button."
    else -> "Tap the red button for a minute of posing: the skeleton follows you, nothing is judged."
}

/** The model and delegate buttons' face: the detector's size (LITE, FULL, HEAVY) or where it runs (CPU, GPU). */
@Composable
private fun ModelLabel(model: String) {
    Text(model.uppercase(), color = Color.White, fontSize = 9.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1)
}

/** The debug button's face: DBG, bright when the screenshots and camera frames are on, dim and struck through when off. */
@Composable
private fun DebugLabel(on: Boolean) {
    androidx.compose.material3.Text(
        "DBG", color = if (on) Color.White else Color.White.copy(alpha = 0.45f), fontSize = 13.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        textDecoration = if (on) null else androidx.compose.ui.text.style.TextDecoration.LineThrough,
    )
}

private val Ink = Color(0xFF3B2A20)         // the hand-drawn outline
private val GoldGlow = Color(0xFFFFB300)
private val SparkleGold = Color(0xFFFFE082)

fun DrawScope.drawStar(c: Offset, r: Float, color: Color) {
    val k = 0.22f // how fat the four points are
    val path = Path().apply {
        moveTo(c.x, c.y - r); lineTo(c.x + r * k, c.y - r * k); lineTo(c.x + r, c.y); lineTo(c.x + r * k, c.y + r * k)
        lineTo(c.x, c.y + r); lineTo(c.x - r * k, c.y + r * k); lineTo(c.x - r, c.y); lineTo(c.x - r * k, c.y - r * k); close()
    }
    drawPath(path, color)
}

/** Twinkling stars spawned along the bones: more of them, and wider, the longer the perfect form is held. */
private fun DrawScope.drawSparkles(bones: List<Pair<Offset, Offset>>, aura: Float, streak: Float, nowMs: Long) {
    if (bones.isEmpty()) return
    val count = (6 + 30 * streak * aura).toInt()
    for (i in 0 until count) {
        val period = 700 + (rnd(i * 4) * 700).toInt()
        val t = nowMs + (rnd(i * 4 + 1) * period).toLong()
        val cycle = (t / period).toInt()
        val local = (t % period).toFloat() / period
        val twinkle = sin(PI * local).toFloat()
        val bone = bones[(rnd(i * 131 + cycle * 977 + 1) * bones.size).toInt().coerceAtMost(bones.size - 1)]
        val d = bone.second - bone.first
        val len = hypot(d.x, d.y).coerceAtLeast(1f)
        val along = bone.first + d * rnd(i * 131 + cycle * 977 + 2)
        val spread = (14 + 30 * streak).dp.toPx()
        val side = (rnd(i * 131 + cycle * 977 + 3) - 0.5f) * 2f * spread
        val pos = Offset(along.x - d.y / len * side, along.y + d.x / len * side - local * 10.dp.toPx())
        val r4 = rnd(i * 131 + cycle * 977 + 4)
        val size = (4 + 8 * r4 + 6 * streak).dp.toPx() * (0.4f + 0.6f * twinkle)
        val color = if (r4 > 0.5f) Color.White else SparkleGold
        drawStar(pos, size, color.copy(alpha = (twinkle * (0.55f + 0.45f * aura)).coerceIn(0f, 1f)))
    }
}

/**
 * Draws the green goal zone, then the skeleton, over a FIT_CENTER preview: the image is letterboxed, so normalised
 * coordinates are mapped into that box. Skeleton: gold when the plank is perfect (with a pulsing aura and twinkling
 * sparkles that grow the longer the form is held), plain yellow when it's within tolerance, grey when it isn't a
 * plank. The side the plank is judged on is drawn full size; the far side is smaller and dimmer. Only the judged
 * hip turns green while it is inside the zone.
 */
@Composable
fun PoseOverlay(
    pose: PoseUi?, mirror: Boolean, modifier: Modifier, avatar: Float = 0f, view: () -> WorldView = { WorldView() },
    /** The exercise whose ghost template is drawn as the target to get into, faded in by [templateAlpha] (0..1). */
    exercise: Exercise = Exercises.PLANK, templateAlpha: Float = 0f,
) {
    val sparkling = (pose?.aura ?: 0f) > 0.12f
    val in3d = drawsCharacter && avatar > 0.01f // the 3D world is up: the zone and dots are drawn over it, through its camera
    var clockMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(sparkling, in3d) {
        // only animates while there is something to animate (or a 3D camera to follow)
        while (sparkling || in3d) withFrameNanos { clockMs = it / 1_000_000 }
    }
    // the 3D camera of the last frame drawn (fitted, and as drawn): the zone and dots go over the 3D view through it
    val cameras = remember { arrayOfNulls<CharacterFrame>(2) }
    val drawnJoints = remember { arrayOf<Map<HumanJoint, Vec3>>(emptyMap()) }
    // which way the player faces, as it appears on screen: the ghost turns to match once a body has been seen
    val facingRight = remember { booleanArrayOf(false) }
    BoxWithConstraints(modifier) {
    Canvas(Modifier.matchParentSize()) {
        val aspect = pose?.aspect ?: (4f / 3f)
        val viewAspect = size.width / size.height
        // the whole camera frame, like the live preview; the avatar lives inside this same frame, so the corner marks
        // keep meaning something once the camera has gone
        val w = if (viewAspect > aspect) size.height * aspect else size.width
        val h = if (viewAspect > aspect) size.height else size.width / aspect
        // pinned left while the camera shows; once the scene is up the frame (and the player in it) glides to the centre
        val ox = (size.width - w) / 2 * avatar.coerceIn(0f, 1f)
        val oy = 0f
        fun at(x: Float, y: Float) = Offset(ox + (if (mirror) 1 - x else x) * w, oy + y * h)
        drawCaptureMarks(ox, oy, w, h, 1f)
        if (pose != null && pose.grade != PlankGrade.NO_BODY && pose.landmarks.size >= PoseIdx.COUNT) {
            val nose = pose.landmarks[PoseIdx.NOSE]; val hip = pose.landmarks[PoseIdx.L_HIP]
            if (nose.visibility > 0.3f && hip.visibility > 0.3f) {
                val nx = if (mirror) 1 - nose.x else nose.x; val hx = if (mirror) 1 - hip.x else hip.x
                facingRight[0] = nx > hx
            }
        }
        if (templateAlpha > 0.01f && avatar < 0.01f) drawTemplate(exercise, facingRight[0], ox, oy, w, h, templateAlpha * (0.85f + 0.3f * (0.5f + 0.5f * sin(clockMs / 700.0).toFloat())))
        if (pose == null) return@Canvas
        // once it is an avatar it lives in the field: it turns with the phone like the scene does, and stands on the grass
        val v = view()
        val pxDegX = size.width / (if (size.width > size.height) 80f else 55f)
        val pxDegY = size.height / (if (size.width > size.height) 38f else 70f)
        withTransform({
            if (avatar > 0f) {
                rotate(v.roll * avatar, Offset(size.width / 2, size.height / 2))
                translate(-v.yaw * pxDegX * avatar, v.pitch * pxDegY * avatar)
            }
        }) {
            if (avatar > 0f && !drawsCharacter) drawGroundShadow(pose, avatar, ::at) // the 3D character lays its own on the floor
            // over the camera's picture: the 2D skeleton, dots and zone, as ever (the 3D view is hidden there); in the 3D world they
            // are drawn over it instead (below)
            if (!in3d) drawPoseScene(pose, clockMs, heightPx = h, bones = true) { x, y -> at(x, y) }
        }
    }
    if (drawsCharacter) {
        // the 3D player, over the whole overlay (not just the camera frame's box, so legs past the picture's edge still show), its
        // camera fitted to the picture as the Canvas above lays the frame out, and moving with it. Always composed, and hidden while
        // no body is seen: leaving the composition would tear down the renderer and reload the model
        val seen = pose != null && pose.grade != PlankGrade.NO_BODY
        val aspect = pose?.aspect ?: (4f / 3f)
        CharacterPlayer(
            if (seen) pose!!.landmarks else emptyList(), aspect, { view().up }, front = mirror,
            tint = if (pose?.freePose == true) Gold else when (pose?.grade) { PlankGrade.PERFECT -> Gold; PlankGrade.OK -> Yellow; else -> Grey },
            orbit = { avatar.coerceIn(0f, 1f) }, // the camera drifts around the player once they're in the field
            planking = pose?.freePose != true && (pose?.grade == PlankGrade.PERFECT || pose?.grade == PlankGrade.OK), // posing: never seated on a plank's floor
            pictureView = {
                // the overlay's edges in picture units: the frame is fh tall, fw wide, pinned left until the scene centres it; the
                // front camera's preview is mirrored (by the layer below), so the frame's place is mirrored too
                val wPx = constraints.maxWidth.toFloat(); val hPx = constraints.maxHeight.toFloat()
                val wide = wPx / hPx > aspect
                val fh = if (wide) hPx else wPx / aspect; val fw = fh * aspect
                val ox = (wPx - fw) / 2 * avatar.coerceIn(0f, 1f)
                val left = if (mirror) wPx - ox - fw else ox
                floatArrayOf(-left / fh, (wPx - left) / fh, 0f, hPx / fh)
            },
            // the phone's turn moves the 3D world through its camera, not by sliding the view: it fills the screen, and slid it showed
            // its edge (a panel down the left, 6 Dec)
            pan = { val v = view(); val k = avatar.coerceIn(0f, 1f); floatArrayOf(v.yaw * k, v.pitch * k, v.roll * k) },
            detector = pose?.poseModel ?: "lite",
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    // only in the field: over the camera's picture (finding you, or found again after losing you) its ground would
                    // cover the viewfinder
                    alpha = if (seen) (avatar / 0.3f).coerceIn(0f, 1f) else 0f
                    if (mirror) scaleX = -1f // the preview is mirrored for the front camera; the detector's picture isn't
                },
            onCamera = { fit, camera, drawn -> cameras[0] = fit; cameras[1] = camera; drawnJoints[0] = drawn },
        )
        // the goal zone and form dots over the 3D view: each picture point carried onto the body's plane through the fitted camera,
        // then seen through the drifting, turning one, then pinned to the skeleton as drawn (overlayPin): the dots on its joints, the
        // zone turned, scaled and shifted with them
        Canvas(Modifier.matchParentSize().graphicsLayer { alpha = if (seen) (avatar / 0.3f).coerceIn(0f, 1f) else 0f }) {
            clockMs.let { } // redrawn every frame the camera moves
            val fit = cameras[0]; val camera = cameras[1]
            if (!in3d || pose == null || fit == null || camera == null || pose.grade == PlankGrade.NO_BODY) return@Canvas
            val wPx = size.width; val hPx = size.height
            val wide = wPx / hPx > aspect
            val fh = if (wide) hPx else wPx / aspect; val fw = fh * aspect
            val oxv = (wPx - fw) / 2 * avatar.coerceIn(0f, 1f)
            val left = if (mirror) wPx - oxv - fw else oxv
            val pv = doubleArrayOf((-left / fh).toDouble(), ((wPx - left) / fh).toDouble(), 0.0, (hPx / fh).toDouble())
            fun through(x: Float, y: Float): Offset {
                val p = camera.project(fit.pictureToWorld(x.toDouble() * aspect, y.toDouble(), pv)) ?: return Offset(-1e4f, -1e4f)
                val sx = (p[0] * wPx).toFloat()
                return Offset(if (mirror) wPx - sx else sx, (p[1] * hPx).toFloat())
            }
            fun drawnAt(j: HumanJoint): Offset? = drawnJoints[0][j]?.let { camera.project(it) }?.let {
                val sx = (it[0] * wPx).toFloat()
                Offset(if (mirror) wPx - sx else sx, (it[1] * hPx).toFloat())
            }
            val lms = pose.landmarks
            val pin = overlayPin(lms, { x, y -> through(x, y).let { doubleArrayOf(it.x.toDouble(), it.y.toDouble()) } },
                { j -> drawnAt(j)?.let { doubleArrayOf(it.x.toDouble(), it.y.toDouble()) } })
            val snapped = (OVERLAY_PINS + OVERLAY_SNAP_EXTRA).mapNotNull { (i, j) -> lms.getOrNull(i)?.let { l -> drawnAt(j)?.let { Triple(l.x, l.y, it) } } }
            drawPoseScene(pose, clockMs, heightPx = fh, bones = false) { x, y ->
                snapped.firstOrNull { it.first == x && it.second == y }?.third // a joint's dot on the joint as drawn
                    ?: through(x, y).let { o -> pin?.apply(o.x.toDouble(), o.y.toDouble())?.let { Offset(it[0].toFloat(), it[1].toFloat()) } ?: o }
            }
            // what the phone's camera sees: its picture's corners on the plane through the player's middle, through the 3D camera
            val middle = drawnJoints[0][HumanJoint.HIPS]
            if (middle != null) drawCameraCorners(fit.pictureCorners(aspect.toDouble(), pv, middle).map { c ->
                camera.project(c)?.let { val sx = (it[0] * wPx).toFloat(); Offset(if (mirror) wPx - sx else sx, (it[1] * hPx).toFloat()) }
            })
        }
    }
    }
}

/**
 * The phone camera's frame as the 3D camera sees it (a development aid, with the y p r readout): an L at each of [corners] (top
 * left, top right, bottom right, bottom left, on screen; null where one is behind the camera) along the edges to its neighbours,
 * and a faint line between them. When the 3D camera hasn't drifted or pulled back, they sit on the green viewfinder corners.
 */
fun DrawScope.drawCameraCorners(corners: List<Offset?>) {
    if (corners.size != 4) return
    val ink = Color(0xFFE0F7FA)
    val arm = 40.dp.toPx()
    for (i in 0 until 4) {
        val c = corners[i] ?: continue
        for (n in listOf(corners[(i + 1) % 4], corners[(i + 3) % 4])) {
            n ?: continue
            val d = n - c
            val len = d.getDistance().takeIf { it > 1f } ?: continue
            drawLine(ink.copy(alpha = 0.35f), c, n, 1.dp.toPx())
            drawLine(ink, c, c + d * (minOf(arm, len * 0.2f) / len), 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}

/** A soft shadow under the body and darker spots under the hands, knees and feet, so it reads as lying on the grass. */
fun DrawScope.drawGroundShadow(pose: PoseUi, avatar: Float, at: (Float, Float) -> Offset) {
    val lms = pose.landmarks
    if (lms.size < PoseIdx.COUNT) return
    fun p(i: Int): Offset? = lms[i].takeIf { it.visibility >= 0.3f }?.let { at(it.x, it.y) }
    val touching = listOf(13, 14, 15, 16, 25, 26, 27, 28).mapNotNull(::p)
    val all = listOf(0, 11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28).mapNotNull(::p)
    if (touching.isEmpty() || all.isEmpty()) return
    val ground = touching.maxOf { it.y } + 7.dp.toPx()
    val cx = (all.minOf { it.x } + all.maxOf { it.x }) / 2
    val half = (all.maxOf { it.x } - all.minOf { it.x }) / 2 + 14.dp.toPx()
    drawOval(Color(0xFF0A1A08).copy(alpha = 0.32f * avatar), Offset(cx + 10.dp.toPx() - half, ground - 9.dp.toPx()), Size(2 * half, 20.dp.toPx()))
    listOf(15, 16, 27, 28).mapNotNull(::p).forEach {
        drawOval(Color(0xFF0A1A08).copy(alpha = 0.55f * avatar), Offset(it.x - 17.dp.toPx(), ground - 6.5.dp.toPx()), Size(34.dp.toPx(), 13.dp.toPx()))
    }
}

/**
 * The goal zone, aura glow, sparkles and skeleton for one pose. [map] takes normalised image coordinates to canvas
 * pixels and must scale y by the image height in pixels, which is [heightPx] (the zone's width is in that unit).
 * Shared by the live overlay and the summary card's replay. [baseColor] overrides the grade's colour (to blend them).
 */
fun DrawScope.drawPoseScene(
    pose: PoseUi, nowMs: Long, baseColor: Color? = null, heightPx: Float = size.height, yaw: Float = 0f, pitch: Float = 0f,
    /** False where the 3D character is the player (issue #14): then only the zone, form dots and hip marker are drawn. */
    bones: Boolean = true,
    map: (Float, Float) -> Offset,
) {
        fun at(x: Float, y: Float) = map(x, y)
        fun at(l: Landmark) = at(l.x, l.y)
        val h = heightPx

        pose.target?.let { t ->
            val a = at(t.ax, t.ay)
            val b = at(t.bx, t.by)
            val len = hypot(b.x - a.x, b.y - a.y)
            if (len > 1f) {
                val reach = t.halfWidth * h // the zone's half-width, in pixels
                val nx = -(b.y - a.y) / len * reach
                val ny = (b.x - a.x) / len * reach
                val zone = Path().apply {
                    moveTo(a.x + nx, a.y + ny); lineTo(b.x + nx, b.y + ny)
                    lineTo(b.x - nx, b.y - ny); lineTo(a.x - nx, a.y - ny); close()
                }
                drawPath(zone, Green.copy(alpha = 0.28f))
                drawLine(Green.copy(alpha = 0.7f), Offset(a.x + nx, a.y + ny), Offset(b.x + nx, b.y + ny), 2.dp.toPx())
                drawLine(Green.copy(alpha = 0.7f), Offset(a.x - nx, a.y - ny), Offset(b.x - nx, b.y - ny), 2.dp.toPx())
                drawLine(
                    Green, a, b, 3.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(28f, 18f)),
                )
            }
        }

        if (pose.landmarks.size < 29) return
        val lms = pose.landmarks
        fun visible(i: Int) = lms[i].visibility >= 0.3f
        val base = baseColor ?: when (pose.grade) {
            PlankGrade.PERFECT -> Gold
            PlankGrade.OK -> Yellow
            else -> Grey
        }
        val visibleBones = BONES.filter { (a, b) -> visible(a) && visible(b) }.map { (a, b) -> at(lms[a]) to at(lms[b]) }

        if (bones && pose.aura > 0.02f) { // the cheesy part: a pulsing gold glow, bigger the longer the form is held
            val pulse = 0.88f + 0.12f * sin(nowMs / 1200.0 * 2 * PI).toFloat()
            val power = pose.aura * pulse
            val grow = 1f + 1.2f * pose.streak
            listOf(52f to 0.04f, 40f to 0.06f, 30f to 0.08f, 22f to 0.10f, 15f to 0.14f, 9f to 0.20f).forEach { (width, alpha) ->
                val a = (alpha * power * (1f + 0.5f * pose.streak)).coerceAtMost(0.6f)
                visibleBones.forEach { (p, q) ->
                    drawLine(GoldGlow.copy(alpha = a), p, q, width.dp.toPx() * (0.45f + 0.55f * power) * grow, StrokeCap.Round)
                }
            }
            JOINTS.forEach { // soft radial halos: bright gold in the middle, fading to nothing
                if (visible(it)) {
                    val c = at(lms[it])
                    val r = (12 + 22 * power * grow).dp.toPx()
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(SparkleGold.copy(alpha = 0.55f * power), GoldGlow.copy(alpha = 0.20f * power), Color.Transparent),
                            center = c, radius = r,
                        ),
                        radius = r, center = c,
                    )
                }
            }
            drawSparkles(visibleBones, pose.aura, pose.streak, nowMs)
        }

        val palette = BonePalette(ink = Ink, fill = base, shine = Color.White)
        if (bones) drawBoneSkeleton(lms, { at(it) }, pose.judgedSide, palette, yaw, pitch)
        drawFormDots(pose) { at(it) }
        if (pose.hipInZone == true) {
            val judgedHip = if (pose.judgedSide == 'L') 23 else 24
            if (visible(judgedHip)) drawCircle(Green, 9.dp.toPx(), at(lms[judgedHip]))
        }
}

private val TemplateBlue = Color(0xFF00B4FF)
private val FrameGreen = Color(0xFF5FD078)

/**
 * The ghost of [exercise]: a semi-transparent electric blue skeleton where the player is expected to be. It is drawn into
 * one layer so the bones do not show through each other, then faded to about a fifth of full strength.
 */
private fun DrawScope.drawTemplate(exercise: Exercise, facingRight: Boolean, ox: Float, oy: Float, w: Float, h: Float, strength: Float) {
    val lms = MutableList(PoseIdx.COUNT) { Landmark(0f, 0f, 0f) }
    exercise.template.forEach { (i, xy) -> lms[i] = Landmark(if (facingRight) 1f - xy.first else xy.first, xy.second, 1f) }
    drawIntoCanvas { canvas ->
        val paint = androidx.compose.ui.graphics.Paint().apply { alpha = (0.2f * strength).coerceIn(0f, 1f) }
        canvas.saveLayer(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height), paint)
        drawBoneSkeleton(lms, { Offset(ox + it.x * w, oy + it.y * h) }, 'L', BonePalette(ink = Color(0xFFD6F4FF), fill = TemplateBlue, shine = Color.White), 0f, 0f)
        canvas.restore()
    }
}

private val InLine = Color(0xFF5FD078)
private val NearLine = Color(0xFFFFB300)
private val OffLine = Color(0xFFFF6E40)

/**
 * The three form dots, shoulder, hip and knee on the side being judged, joined by a line: green while the thigh carries
 * straight on from the torso (a plank, or a knee plank), amber as it starts to bend, orange when it is bent as on all fours.
 * Behind each, a faint disc as wide as the detector is unsure of the point ([uncertaintyRadiusDp]): a sure joint has none to
 * speak of, a guessed one a wide halo, so a dot drawn from a guess shows it. The knee is drawn down to the detector's own limit
 * ([PoseUi.legMinVisibility]), as the grading uses it.
 */
private fun DrawScope.drawFormDots(pose: PoseUi, at: (Landmark) -> Offset) {
    val lms = pose.landmarks
    if (lms.size < PoseIdx.COUNT || pose.grade == PlankGrade.NO_BODY) return
    val m = plankMetrics(lms, pose.aspect, legMinVisibility = pose.legMinVisibility) ?: return
    val bend = m.thighFlexionDeg?.let { kotlin.math.abs(it) } ?: return
    val ids = if (m.side == 'L') intArrayOf(PoseIdx.L_SHOULDER, PoseIdx.L_HIP, PoseIdx.L_KNEE) else intArrayOf(PoseIdx.R_SHOULDER, PoseIdx.R_HIP, PoseIdx.R_KNEE)
    if (lms[ids[0]].visibility < 0.3f || lms[ids[1]].visibility < 0.3f || lms[ids[2]].visibility < pose.legMinVisibility) return
    val tol = PlankTolerances()
    val color = if (bend <= tol.perfectThighFlexionDeg) InLine else if (bend <= tol.okThighFlexionDeg) NearLine else OffLine
    val pts = ids.map { at(lms[it]) }
    ids.forEachIndexed { k, i ->
        val unsure = (1f - lms[i].visibility).coerceIn(0f, 1f)
        val r = uncertaintyRadiusDp(lms[i].visibility).dp.toPx()
        drawCircle(Color.White.copy(alpha = 0.10f + 0.10f * unsure), r, pts[k])
        drawCircle(Color.White.copy(alpha = 0.30f * unsure), r, pts[k], style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
    }
    drawLine(color.copy(alpha = 0.85f), pts[0], pts[1], 2.5.dp.toPx(), StrokeCap.Round)
    drawLine(color.copy(alpha = 0.85f), pts[1], pts[2], 2.5.dp.toPx(), StrokeCap.Round)
    pts.forEach {
        drawCircle(Color.White, 6.5.dp.toPx(), it)
        drawCircle(color, 4.5.dp.toPx(), it)
    }
}

/** Small green corner marks on the edge of the camera frame, so it is clear where the motion capture works. */
private fun DrawScope.drawCaptureMarks(left: Float, top: Float, width: Float, height: Float, alpha: Float) {
    if (alpha <= 0.01f) return
    val c = FrameGreen.copy(alpha = 0.9f * alpha)
    val arm = 24.dp.toPx(); val sw = 3.dp.toPx(); val inset = 4.dp.toPx()
    val l = left + inset; val t = top + inset; val r = left + width - inset; val b = top + height - inset
    for ((x, y, dx, dy) in listOf(listOf(l, t, 1f, 1f), listOf(r, t, -1f, 1f), listOf(l, b, 1f, -1f), listOf(r, b, -1f, -1f))) {
        drawLine(c, Offset(x, y), Offset(x + dx * arm, y), sw, StrokeCap.Round)
        drawLine(c, Offset(x, y), Offset(x, y + dy * arm), sw, StrokeCap.Round)
    }
}

/**
 * The radius (dp) of the disc behind a form dot whose detector confidence is [visibility] (0..1): the dot's own size when sure,
 * growing with the doubt to 34 dp at none. Drawn faintly, so it reads as "about here" rather than as a second dot.
 */
fun uncertaintyRadiusDp(visibility: Float): Float = 7f + 27f * (1f - visibility).coerceIn(0f, 1f)
