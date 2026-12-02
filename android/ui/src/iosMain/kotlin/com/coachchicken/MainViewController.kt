package com.coachchicken

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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

/** The iOS app's whole UI: called from Swift (`MainViewControllerKt.MainViewController()`). */
fun MainViewController(): UIViewController = ComposeUIViewController {
    val app = remember { IosApp() }
    DisposableEffect(Unit) { onDispose { app.coach.release() } }
    AuraFarmApp(app.coach, app.host)
}

/** The iOS side of the app, built once: files, reminders, the session controller and the host. */
private class IosApp {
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
        // Step 3 of issue #7 adds the camera. Until then a session runs with the buttons, as Android does without camera permission.
        override fun requestCamera(onResult: (Boolean) -> Unit) = onResult(false)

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
                val data = platform.Foundation.NSData.dataWithContentsOfURL(url)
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

        override val camera: @Composable (front: Boolean, modifier: Modifier, onPose: (List<Landmark>?, Float) -> Unit) -> Unit =
            { _, modifier, _ -> Box(modifier.background(Color.Black)) }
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
