package com.coachchicken

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.interop.UIKitView
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.ComposeUIViewController
import com.coachchicken.core.Landmark
import kotlinx.coroutines.MainScope
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import platform.Foundation.NSFileManager
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.writeToURL
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleDefault
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleAlert
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UIKit.UIWindowScene
import platform.UniformTypeIdentifiers.UTTypeZIP
import platform.darwin.NSObject

/**
 * The iOS app's whole UI: called from Swift (`MainViewControllerKt.MainViewController(camera: PoseCamera(), characters:
 * CharacterStage())`). [characters] draws the 3D player (issue #14).
 */
@OptIn(androidx.compose.runtime.ExperimentalComposeApi::class)
fun MainViewController(camera: IosCamera?, characters: IosCharacterRenderer?): UIViewController = ComposeUIViewController(configure = {
    iosCharacters = characters
    // UI tests (launched with -uitest) read the screens through accessibility: keep Compose's accessibility tree in sync always then
    if (platform.Foundation.NSProcessInfo.processInfo.arguments.contains("-uitest")) {
        accessibilitySyncOptions = androidx.compose.ui.platform.AccessibilitySyncOptions.Always(debugLogger = null)
    }
}) {
    val app = remember { IosApp(camera) }
    DisposableEffect(Unit) { onDispose { app.coach.release() } }
    AuraFarmApp(app.coach, app.host)
}

/** The iOS side of the app, built once: files, reminders, the session controller and the host. */
private class IosApp(private val cam: IosCamera?) {
    val files = IosFiles()
    val reminders = IosReminders(files)
    val coach = CoachController(MainScope(), IosCoachPlatform(files, reminders))
    private val backups = Backups(files, NSBundleVersion.version)
    private var picker: RestorePicker? = null // the picker's delegate must outlive the call

    init {
        reminders.schedule()
        val center = NSNotificationCenter.defaultCenter
        // Leaving the app winds the session up, as on Android (no background session yet).
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { _ -> coach.onAppStopped() }
        center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, NSOperationQueue.mainQueue) { _ -> coach.reloadHome(); reminders.schedule() }
    }

    val host = object : AppHost {
        // Without a camera (or permission) the session still runs, with the buttons, as on Android.
        override fun requestCamera(onResult: (Boolean) -> Unit) {
            if (cam == null) return onResult(false)
            when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
                AVAuthorizationStatusAuthorized -> onResult(true)
                AVAuthorizationStatusNotDetermined -> AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                    dispatch_async(dispatch_get_main_queue()) { onResult(granted) }
                }
                else -> onResult(false)
            }
        }

        override fun showMessage(text: String) {
            val alert = UIAlertController.alertControllerWithTitle(null, message = text, preferredStyle = UIAlertControllerStyleAlert)
            alert.addAction(UIAlertAction.actionWithTitle("OK", style = UIAlertActionStyleDefault, handler = null))
            topViewController()?.presentViewController(alert, animated = true, completion = null)
        }

        override fun exportBackup() {
            val (bytes, _) = backups.export()
            val date = Clock.System.todayIn(TimeZone.currentSystemDefault())
            val url = NSURL.fileURLWithPath(NSTemporaryDirectory() + "aura-farm-backup-$date.zip")
            if (!bytes.toNSData().writeToURL(url, atomically = true)) { showMessage("The backup failed: could not write the file"); return }
            val export = UIDocumentPickerViewController(forExportingURLs = listOf(url), asCopy = true)
            topViewController()?.presentViewController(export, animated = true) { }
        }

        override fun restoreBackup(onRestored: () -> Unit) {
            val p = RestorePicker { url ->
                val data: platform.Foundation.NSData? = platform.Foundation.NSData.dataWithContentsOfURL(url)
                val result = data?.let { backups.restore(it.toByteArray()) }
                onRestored()
                showMessage(if (result == null) "That file is not an Aura Farm backup" else "Restored ${result.sessionsAdded} planks (${result.replaysAdded} replays)")
                NSFileManager.defaultManager.removeItemAtURL(url, error = null)
            }
            picker = p
            val open = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeZIP), asCopy = true)
            open.delegate = p
            topViewController()?.presentViewController(open, animated = true, completion = null)
        }

        override val reminders: ReminderHost = this@IosApp.reminders

        // MediaPipe's heavy model, as Android's, or lite, picked in the session's options; either falls back to lite on the CPU
        override val poseModels: List<String> = listOf("heavy", "lite")
        // Vision (Apple's own) lives on the vision-experiment branch
        override fun poseModelNote(id: String): String? = when (id) { "full" -> "Not on iPhone"; "vision" -> "Experiment, not in this build"; else -> null }
        // always the GPU first (PoseCamera.swift), lite on the CPU if it can't: no choice to offer
        override val poseDelegates: List<String> = listOf("gpu")

        override val camera: @Composable (front: Boolean, modifier: Modifier, onPose: (List<Landmark>?, Float) -> Unit) -> Unit =
            { front, modifier, onPose ->
                val c = cam
                if (c == null) Box(modifier.background(Color.Black))
                else {
                    val model = coach.state.collectAsState().value.poseModel
                    key(front, model) { // flipping the camera, or changing the detector, starts it afresh
                    val latest = rememberUpdatedState(onPose)
                    UIKitView(
                        factory = { c.start(front, model, PoseSink({ lm, aspect -> latest.value(lm, aspect) }, { coach.onDetectorTime(it) })) },
                        modifier = modifier,
                        onRelease = { c.stop() },
                    )
                    }
                }
            }
    }
}

/** Receives the picked backup file. */
private class RestorePicker(private val onPicked: (NSURL) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        (didPickDocumentsAtURLs.firstOrNull() as? NSURL)?.let(onPicked)
    }
}

/** The view controller on top, to present sheets and alerts from. */
private fun topViewController(): UIViewController? {
    var vc = (UIApplication.sharedApplication.connectedScenes.firstOrNull() as? UIWindowScene)?.keyWindow?.rootViewController
    while (vc?.presentedViewController != null) vc = vc.presentedViewController
    return vc
}

private object NSBundleVersion {
    val version: String = platform.Foundation.NSBundle.mainBundle.infoDictionary?.get("CFBundleShortVersionString") as? String ?: "dev"
}
