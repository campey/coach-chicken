package com.coachchicken

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.interop.LocalUIViewController
import com.coachchicken.core.BoneMap
import com.coachchicken.core.CharacterRig
import com.coachchicken.core.Landmark
import com.coachchicken.core.Vec3
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGAffineTransformMake
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIView

/**
 * The 3D character on the iPhone, implemented in Swift and ObjC++ over Filament's iOS library (ios/AuraFarm/CharacterView.mm,
 * CharacterStage.swift) and handed to [MainViewController]. The Kotlin side poses it with core's CharacterRig, as on Android.
 */
interface IosCharacterRenderer {
    /** The bundled character's rig.txt (the build refuses to go without one). */
    fun rigText(): String?
    /** A new view drawing the bundled character; [nodeNames] fix the order of [pose]'s rotations. Null if it couldn't load. */
    fun makeView(nodeNames: List<String>): UIView?
    /** Every node's local rotation (w x y z each, in nodeNames' order) and the root's shift (x y z). */
    fun pose(view: UIView, rotations: FloatArray, offset: FloatArray)
    /** The orthographic camera: eye, forward, up (3 each), then left, right, bottom, top. */
    fun camera(view: UIView, eyeForwardUp: DoubleArray, bounds: DoubleArray)
    /** Multiplies the character's colour (sRGB). */
    fun tint(view: UIView, red: Float, green: Float, blue: Float)
}

/** Set by [MainViewController] before anything is composed. */
internal var iosCharacters: IosCharacterRenderer? = null

private val characterRig: CharacterRig? by lazy {
    iosCharacters?.rigText()?.let { text ->
        runCatching { CharacterRig.parse(text, BoneMap.CC_BASE) }.onFailure { println("CharacterPlayer: bad rig.txt: $it") }.getOrNull()
    }
}

actual val drawsCharacter: Boolean get() = characterRig != null

/**
 * Compose Multiplatform 1.7 puts native views *behind* its canvas and clears the canvas over them, which would blank the field
 * around the character. So the character's view sits *above* the whole Compose view instead, and is placed every frame where this
 * composable's box is on screen: its corners, read through the box's layer transforms (the front camera's mirror, the phone's roll
 * and pan), become the view's affine transform. It ignores touches. The session's buttons don't overlap the player.
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun CharacterPlayer(landmarks: List<Landmark>, aspect: Float, screenUp: () -> Vec3?, front: Boolean, tint: Color, modifier: Modifier) {
    val renderer = iosCharacters ?: return
    val rig = characterRig ?: return
    val host = LocalUIViewController.current.view
    val density = LocalDensity.current.density
    val view = remember { renderer.makeView(rig.bones.map { it.name }) } ?: return
    val box = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val latest by rememberUpdatedState(Triple(landmarks, aspect, screenUp))
    DisposableEffect(view) {
        view.userInteractionEnabled = false
        view.hidden = true
        view.layer.anchorPoint = CGPointMake(0.0, 0.0)
        host.addSubview(view)
        onDispose { view.removeFromSuperview() }
    }
    LaunchedEffect(view, tint) { renderer.tint(view, tint.red, tint.green, tint.blue) }
    LaunchedEffect(view, front) {
        val rotations = FloatArray(rig.bones.size * 4)
        while (true) {
            withFrameNanos { }
            val (lms, a, up) = latest
            val coords = box[0]
            val pose = if (coords != null && coords.isAttached) rig.pose(lms, up(), front) else null
            if (pose == null) { view.hidden = true; continue }
            rig.bones.forEachIndexed { i, b ->
                val q = pose.locals[b.name] ?: b.bindLocal
                rotations[4 * i] = q.w.toFloat(); rotations[4 * i + 1] = q.x.toFloat(); rotations[4 * i + 2] = q.y.toFloat(); rotations[4 * i + 3] = q.z.toFloat()
            }
            renderer.pose(view, rotations, floatArrayOf(pose.offset.x.toFloat(), pose.offset.y.toFloat(), pose.offset.z.toFloat()))
            pose.frameFor(lms, a.toDouble())?.let { f ->
                renderer.camera(
                    view,
                    doubleArrayOf(f.eye.x, f.eye.y, f.eye.z, f.forward.x, f.forward.y, f.forward.z, f.up.x, f.up.y, f.up.z),
                    doubleArrayOf(f.left, f.rightEdge, f.bottom, f.top),
                )
            }
            // place the view over the box as it is drawn: its corners on screen (in points) give the affine transform
            coords!!
            val w = coords.size.width.toFloat(); val h = coords.size.height.toFloat()
            if (w < 1f || h < 1f) { view.hidden = true; continue }
            val o = coords.localToWindow(Offset.Zero) / density
            val x = (coords.localToWindow(Offset(w, 0f)) / density - o) / (w / density)
            val y = (coords.localToWindow(Offset(0f, h)) / density - o) / (h / density)
            view.layer.bounds = CGRectMake(0.0, 0.0, (w / density).toDouble(), (h / density).toDouble())
            view.layer.position = CGPointMake(o.x.toDouble(), o.y.toDouble())
            view.transform = CGAffineTransformMake(x.x.toDouble(), x.y.toDouble(), y.x.toDouble(), y.y.toDouble(), 0.0, 0.0)
            view.hidden = false
        }
    }
    Box(modifier.onGloballyPositioned { box[0] = it })
}
