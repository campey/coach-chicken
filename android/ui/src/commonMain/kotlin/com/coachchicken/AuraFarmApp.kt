package com.coachchicken

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import com.coachchicken.core.Landmark
import com.coachchicken.core.SessionRecord
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock

/** The daily reminders as the platform keeps them (Android: AlarmManager and preferences; iOS: local notifications). */
interface ReminderHost {
    /** Whether reminders are on (they are by default). */
    var enabled: Boolean
    /** Whether the app has already asked for the notification permission once, on first launch. */
    var askedForPermission: Boolean
    fun notificationsAllowed(): Boolean
    /** Asks for the notification permission; [onResult] gets whether it was granted. */
    fun askPermission(onResult: (Boolean) -> Unit)
    /** Sets (or clears, when off) the next reminder. */
    fun schedule()
    /** A test nudge in about a minute. */
    fun scheduleTest()
}

/** What the app needs from the platform outside the session: permissions, files the person picks, short messages, reminders, the camera. */
interface AppHost {
    /** Asks for the camera if need be; [onResult] gets whether it may be used (the session opens either way). */
    fun requestCamera(onResult: (Boolean) -> Unit)
    /** A short message at the bottom of the screen (a toast on Android). */
    fun showMessage(text: String)
    /** Lets the person pick where to save a backup, and writes it. */
    fun exportBackup()
    /** Lets the person pick a backup, and merges it in; then calls [onRestored]. */
    fun restoreBackup(onRestored: () -> Unit)
    val reminders: ReminderHost
    /** The camera preview and pose detection for the session screen. */
    val camera: @Composable (front: Boolean, modifier: Modifier, onPose: (List<Landmark>?, Float) -> Unit) -> Unit
    /** The pose detector's models this build carries (a debug build: lite, full and heavy, to compare); the camera uses the state's. */
    val poseModels: List<String> get() = listOf("lite")
    /**
     * Why a pose model this build doesn't offer can't be picked, shown under its greyed-out button in the options (null: not shown
     * at all). Full is carried only by debug builds; Apple's Vision was tried on the iPhone.
     */
    fun poseModelNote(id: String): String? = when (id) { "full" -> "Debug build only"; "vision" -> "iOS only"; else -> null }
    /** Where the detector can run (a debug build on Android: the CPU or the GPU, to compare); the camera uses the state's. */
    val poseDelegates: List<String> get() = listOf("cpu")
}

/** The whole app: theme, the first-launch reminder question, and which screen shows. Shared by Android and iOS. */
@Composable
fun AuraFarmApp(coach: CoachController, host: AppHost) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        Surface(Modifier.fillMaxSize()) {
            val state by coach.state.collectAsState()
            val uriHandler = LocalUriHandler.current
            val onStartSession = { host.requestCamera { granted -> coach.openSession(camera = granted) } }
            val saveText = rememberTextFileSaver()
            val shareScope = rememberCoroutineScope()
            // the pose log is saved as a file to attach (a pasted log is hundreds of kilobytes of chat); no longer copied as well
            val copyLog: (() -> Unit)? = if (coach.hasPoseLog()) ({
                val text = coach.poseLogText()
                shareScope.launch {
                    val at = saveText(coach.poseLogFileName(Clock.System.now().toString()), text)
                    host.showMessage(if (at != null) "Pose log saved to $at" else "Couldn't save the pose log")
                }
            }) else null
            // with Save pose log on (the session's options), each run's log is saved when it ends, in one zip with its debug pictures
            // if they're on: nothing to remember to save, and one file to attach
            val saveBundle = rememberDebugBundleSaver()
            val wasActive = androidx.compose.runtime.remember { booleanArrayOf(false) }
            LaunchedEffect(state.phase) {
                val active = state.phase == Phase.PLANKING
                // a run just ended: with Save pose log on, its log is saved, in one zip with its pictures if they were taken
                if (wasActive[0] && !active && state.saveLog) {
                    val name = coach.poseLogFileName(Clock.System.now().toString())
                    if (state.debugPictures && saveBundle != null) {
                        val at = saveBundle(name.removeSuffix(".txt"), coach.poseLogText())
                        host.showMessage(if (at != null) "Pose log and pictures saved to $at" else "Couldn't save the pose log and pictures")
                    } else {
                        val at = saveText(name, coach.poseLogText())
                        host.showMessage(if (at != null) "Pose log saved to $at" else "Couldn't save the pose log")
                    }
                }
                wasActive[0] = active
            }
            var lore by rememberSaveable { mutableStateOf(false) }
            var showReminders by rememberSaveable { mutableStateOf(false) }
            val reminders = host.reminders
            val askNotifications = { after: (Boolean) -> Unit ->
                reminders.askPermission { granted ->
                    after(granted)
                    if (!granted) host.showMessage("Notifications are off for Aura Farm in the phone's settings")
                }
            }
            // Reminders are on by default, so the first time the app opens it asks for the permission they need (once).
            LaunchedEffect(Unit) {
                if (!reminders.askedForPermission && reminders.enabled && !reminders.notificationsAllowed()) {
                    reminders.askedForPermission = true
                    askNotifications { granted -> reminders.enabled = granted; reminders.schedule() }
                }
            }
            if (showReminders) {
                ReminderDialog(
                    initialEnabled = reminders.enabled,
                    onDismiss = { showReminders = false },
                    onTest = { reminders.scheduleTest(); host.showMessage("A test cluck is coming in a minute. Lock your phone!") },
                    onSave = { enabled ->
                        showReminders = false
                        if (enabled && !reminders.notificationsAllowed()) {
                            askNotifications { granted -> reminders.enabled = granted; reminders.schedule() } // saves once they answer
                        } else {
                            reminders.enabled = enabled
                            reminders.schedule()
                        }
                    },
                )
            }
            val day = state.day
            if (lore) {
                LoreScreen(coach.appVersion) { lore = false }
            } else if (day != null) {
                DayScreen(day, coach::closeDay)
            } else when (state.phase) {
                Phase.READY, Phase.PLANKING -> SessionScreen(
                    state = state,
                    onPose = coach::onPose,
                    onStartPlank = coach::startPlank,
                    onEnd = { coach.endPlank() },
                    onClose = coach::closeSession,
                    onFlip = coach::flipCamera,
                    onCopyLog = copyLog,
                    onGravity = coach::useGravity,
                    onSelectExercise = coach::selectExercise,
                    onToggleDebug = coach::toggleDebugCapture,
                    poseModels = host.poseModels,
                    onSelectPoseModel = coach::selectPoseModel,
                    poseModelNote = host::poseModelNote,
                    onResetOptions = coach::resetOptions,
                    onSetSaveLog = coach::setSaveLog,
                    poseDelegates = host.poseDelegates,
                    onSelectPoseDelegate = coach::selectPoseDelegate,
                    camera = host.camera,
                )
                Phase.HOME -> HomeScreen(
                    state, onStartSession, copyLog,
                    onLore = { lore = true },
                    onReminders = { showReminders = true },
                    onBackup = host::exportBackup,
                    onRestore = { host.restoreBackup { coach.reloadHome() } },
                    onIssues = { uriHandler.openUri(ISSUES_URL) },
                ) { coach.openDay(it.date) }
                Phase.DONE -> {
                    val card = state.card ?: CardData(SessionRecord("plank", Clock.System.now(), state.elapsedMs, true), null)
                    DoneFlow(card, coach::dismissDone)
                }
            }
        }
    }
}
