package com.coachchicken

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.useContents
import com.coachchicken.core.formatFixed
import com.coachchicken.core.Vec3
import com.coachchicken.core.screenUpFromDevice
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sign
import platform.CoreMotion.CMAttitudeReferenceFrameXArbitraryCorrectedZVertical
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIInterfaceOrientationLandscapeLeft
import platform.UIKit.UIInterfaceOrientationLandscapeRight
import platform.UIKit.UIInterfaceOrientationPortraitUpsideDown
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.Foundation.NSData
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIImage
import platform.UIKit.UIInterfaceOrientationMask
import platform.UIKit.UIInterfaceOrientationMaskAllButUpsideDown
import platform.UIKit.UIInterfaceOrientationMaskLandscape
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UIWindowScene
import platform.UIKit.UIWindowSceneGeometryPreferencesIOS
import platform.UIKit.popoverPresentationController
import platform.UIKit.setNeedsUpdateOfSupportedInterfaceOrientations

/**
 * The orientations the app allows right now. The iOS app delegate returns [mask] from
 * `application(_:supportedInterfaceOrientationsFor:)`, so a lock from the shared UI is what iOS enforces.
 */
object OrientationLock {
    var mask: UIInterfaceOrientationMask = UIInterfaceOrientationMaskAllButUpsideDown
        private set

    /** [mask] as a plain number, for Swift: `UIInterfaceOrientationMask(rawValue: UInt(OrientationLock.shared.maskBits))`. */
    val maskBits: Long get() = mask.toLong()

    internal fun apply(lock: ScreenLock?) {
        mask = when (lock) {
            ScreenLock.LANDSCAPE -> UIInterfaceOrientationMaskLandscape
            ScreenLock.PORTRAIT -> UIInterfaceOrientationMaskPortrait
            null -> UIInterfaceOrientationMaskAllButUpsideDown
        }
        val scene = UIApplication.sharedApplication.connectedScenes.firstOrNull() as? UIWindowScene ?: return
        scene.keyWindow?.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
        scene.requestGeometryUpdateWithPreferences(UIWindowSceneGeometryPreferencesIOS(interfaceOrientations = mask), errorHandler = null)
    }
}

@Composable
actual fun LockOrientation(lock: ScreenLock?) {
    DisposableEffect(lock) {
        OrientationLock.apply(lock)
        onDispose { OrientationLock.apply(null) }
    }
}

@Composable
actual fun PlatformBackHandler(onBack: () -> Unit) = Unit // no system back on iOS: each page has its own close button

@Composable
actual fun KeepScreenOn(on: Boolean) {
    DisposableEffect(on) {
        UIApplication.sharedApplication.idleTimerDisabled = on
        onDispose { UIApplication.sharedApplication.idleTimerDisabled = false }
    }
}

@Composable
actual fun rememberCardSharer(): suspend (ImageBitmap, String) -> Unit = remember { { picture, text -> share(picture, text) } }

/** Into the app's Documents folder, the way IosPlatform writes its files. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
@Composable
actual fun rememberTextFileSaver(): suspend (String, String) -> String? = remember {
    { name, text ->
        val docs = platform.Foundation.NSSearchPathForDirectoriesInDomains(platform.Foundation.NSDocumentDirectory, platform.Foundation.NSUserDomainMask, true).firstOrNull() as? String
        val ok = docs != null && platform.Foundation.NSString.create(string = text)
            .writeToFile("$docs/$name", atomically = true, encoding = platform.Foundation.NSUTF8StringEncoding, error = null)
        if (ok) "the app's Documents/$name" else null
    }
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun share(picture: ImageBitmap, text: String) {
    val png = Image.makeFromBitmap(picture.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes ?: return
    val data = png.usePinned { NSData.create(bytes = it.addressOf(0), length = png.size.convert()) }
    val image = UIImage.imageWithData(data) ?: return
    val root = (UIApplication.sharedApplication.connectedScenes.firstOrNull() as? UIWindowScene)?.keyWindow?.rootViewController ?: return
    val sheet = UIActivityViewController(activityItems = listOf(image, text), applicationActivities = null)
    sheet.popoverPresentationController?.sourceView = root.view // an iPad shows it as a popover, which needs an anchor
    root.presentViewController(sheet, animated = true, completion = null)
}

/**
 * Live phone orientation from CoreMotion, the same rules as Android's rememberWorldView: yaw and pitch from straight ahead,
 * taken when the plank starts once the readings hold steady ([ViewTurn], issue #31; +-60 and +-20), roll from where "up"
 * falls on the screen (+-20), eased. Motion runs while [listen], so it has settled before the view needs it.
 * Up and pitch come from gravity (device axes as Android's: x right, y up, z out of the screen). The heading needs the
 * attitude matrix, whose convention is checked against gravity once rather than assumed.
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun rememberWorldView(listen: Boolean, enabled: Boolean): State<WorldView> {
    val state = remember { mutableStateOf(WorldView()) }
    val turn = remember { ViewTurn() }
    DisposableEffect(enabled) {
        turn.start(enabled)
        if (enabled) state.value = WorldView()
        onDispose { }
    }
    DisposableEffect(listen) {
        val motion = CMMotionManager()
        if (!listen || !motion.deviceMotionAvailable) return@DisposableEffect onDispose { }
        var columnsAreUp: Boolean? = null
        var lastLog = 0.0
        var settledLogged: Long? = null
        fun ease(cur: Float, target: Float): Float {
            val d = target - cur
            return if (abs(d) < 0.35f) cur else cur + (d - 0.35f * sign(d)) * 0.08f
        }
        motion.deviceMotionUpdateInterval = 1.0 / 60
        motion.startDeviceMotionUpdatesUsingReferenceFrame(CMAttitudeReferenceFrameXArbitraryCorrectedZVertical, toQueue = NSOperationQueue.mainQueue) { m, _ ->
            val dm = m ?: return@startDeviceMotionUpdatesUsingReferenceFrame
            val (ux, uy, uz) = dm.gravity.useContents { Triple(-x.toFloat(), -y.toFloat(), -z.toFloat()) } // up, in device axes
            val r = dm.attitude.rotationMatrix.useContents { floatArrayOf(m11.toFloat(), m12.toFloat(), m13.toFloat(), m21.toFloat(), m22.toFloat(), m23.toFloat(), m31.toFloat(), m32.toFloat(), m33.toFloat()) }
            // which way the matrix maps: if its third column is "up" in device axes it maps reference to device, else the reverse
            val cols = columnsAreUp ?: (abs(r[2] - ux) + abs(r[5] - uy) + abs(r[8] - uz) < abs(r[6] - ux) + abs(r[7] - uy) + abs(r[8] - uz)).also { columnsAreUp = it }
            // the device's z axis (out of the screen) in the reference frame; the view looks the other way
            val (zx, zy) = if (cols) r[6] to r[7] else r[2] to r[5]
            val heading = atan2(-zx, -zy) * 180.0 / PI
            val pitchAbs = (asin((-uz).coerceIn(-1f, 1f)) * 180.0 / PI).toFloat()
            val nowMs = (dm.timestamp * 1000).toLong()
            val fromAhead = turn.reference.update(nowMs, heading, pitchAbs.toDouble())
            if (!turn.on || fromAhead == null) return@startDeviceMotionUpdatesUsingReferenceFrame
            turn.reference.settledAtMs?.takeIf { it != settledLogged }?.let {
                settledLogged = it
                SessionDebug.sink?.invoke("VIEW_REFERENCE heading=${formatFixed(heading, 0)} pitch=${formatFixed(pitchAbs.toDouble(), 0)}")
            }
            val yaw = fromAhead.first.toFloat()
            val pitch = fromAhead.second.toFloat().coerceIn(-20f, 20f)
            val smooth = turn.smooth
            // "up" on the screen for the way the interface is turned (iOS landscapeRight = top of the phone to the left = Android ROTATION_90)
            val turned = (UIApplication.sharedApplication.connectedScenes.firstOrNull() as? UIWindowScene)?.interfaceOrientation
            val quarterTurns = when (turned) {
                UIInterfaceOrientationLandscapeRight -> 1
                UIInterfaceOrientationPortraitUpsideDown -> 2
                UIInterfaceOrientationLandscapeLeft -> 3
                else -> 0
            }
            val screenUp = screenUpFromDevice(Vec3(ux.toDouble(), uy.toDouble(), uz.toDouble()), quarterTurns)
            val sx = screenUp.x.toFloat(); val sy = screenUp.y.toFloat()
            val roll = (atan2(sx, sy) * 180.0 / PI).toFloat().coerceIn(-20f, 20f)
            val eased = WorldView(ease(smooth.yaw, yaw.coerceIn(-60f, 60f)), ease(smooth.pitch, pitch), ease(smooth.roll, roll), screenUp)
            turn.smooth = eased
            state.value = state.value.updatedTo(eased)
            if (dm.timestamp - lastLog > 0.5) {
                lastLog = dm.timestamp
                SessionDebug.sink?.invoke(
                    "VIEW ios turned=$turned up_dev=${formatFixed(ux.toDouble(), 2)},${formatFixed(uy.toDouble(), 2)},${formatFixed(uz.toDouble(), 2)} " +
                        "screen_up=${formatFixed(sx.toDouble(), 2)},${formatFixed(sy.toDouble(), 2)},${formatFixed(screenUp.z, 2)} cols=$cols yaw=${formatFixed(eased.yaw.toDouble(), 0)} " +
                        "pitch=${formatFixed(eased.pitch.toDouble(), 0)}(abs ${formatFixed(pitchAbs.toDouble(), 0)}) roll=${formatFixed(eased.roll.toDouble(), 0)}",
                )
            }
        }
        onDispose { motion.stopDeviceMotionUpdates() }
    }
    return state
}

@Composable
actual fun rememberDebugScreenshot(): ((label: String) -> Unit)? = null // not on iOS yet: the Metal view needs its own capture

@Composable
actual fun rememberDebugCameraFrame(): ((label: String) -> Unit)? = null // no debug pictures on iOS yet

@Composable
actual fun rememberDebugBundleSaver(): (suspend (name: String, log: String) -> String?)? = null // no debug pictures on iOS yet
