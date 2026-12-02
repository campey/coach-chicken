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
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.Foundation.NSData
import platform.Foundation.create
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

/** Not steered yet on iOS (issue #7, step 3: CoreMotion): the field holds still, which is how a propped phone looks anyway. */
@Composable
actual fun rememberWorldView(enabled: Boolean): State<WorldView> = remember { mutableStateOf(WorldView()) }
