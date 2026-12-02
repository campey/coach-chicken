package com.coachchicken

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import java.time.LocalDate
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.TextButton
import com.coachchicken.core.CalendarDay
import com.coachchicken.core.SessionRecord
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlinx.datetime.toJavaLocalDate
import java.util.Locale
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val vm: CoachViewModel by viewModels()
    private val coach get() = vm.coach

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge() // transparent bars; icon colour follows the system light/dark setting
        Reminders.ensureChannel(this)
        Reminders.schedule(this) // the next daily reminder, if they are on
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    val state by coach.state.collectAsStateWithLifecycle()
                    val context = LocalContext.current
                    val clipboard = LocalClipboardManager.current
                    // The session opens either way; without camera permission only the buttons work.
                    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                        coach.openSession(camera = granted)
                    }
                    val onStartSession = {
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                        if (granted) coach.openSession(camera = true) else askCamera.launch(Manifest.permission.CAMERA)
                    }
                    val copyLog: (() -> Unit)? =
                        if (coach.hasPoseLog()) ({ clipboard.setText(AnnotatedString(coach.poseLogText())) }) else null

                    var lore by rememberSaveable { mutableStateOf(false) }
                    var showReminders by rememberSaveable { mutableStateOf(false) }
                    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                        if (uri != null) {
                            val result = runCatching { BackupManager(context).export(uri) }
                            Toast.makeText(context, result.fold({ "Backed up $it planks" }, { "The backup failed: ${it.message}" }), Toast.LENGTH_LONG).show()
                        }
                    }
                    val restoreBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                        if (uri != null) {
                            val result = runCatching { BackupManager(context).restore(uri) }
                            val message = result.fold(
                                { r -> if (r == null) "That file is not an Aura Farm backup" else "Restored ${r.sessionsAdded} planks (${r.replaysAdded} replays)" },
                                { "The restore failed: ${it.message}" },
                            )
                            coach.reloadHome()
                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        }
                    }
                    val reminderSettings = remember { ReminderSettings(context) }
                    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                        reminderSettings.enabled = granted
                        Reminders.schedule(context)
                        if (!granted) Toast.makeText(context, "Notifications are off for Aura Farm in the phone's settings", Toast.LENGTH_LONG).show()
                    }
                    // Reminders are on by default, so the first time the app opens it asks for the permission they need (once).
                    LaunchedEffect(Unit) {
                        if (!reminderSettings.askedForPermission && reminderSettings.enabled && !Reminders.notificationsAllowed(context)) {
                            reminderSettings.askedForPermission = true
                            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    val uriHandler = LocalUriHandler.current
                    val day = state.day
                    if (showReminders) {
                        ReminderDialog(
                            initialEnabled = reminderSettings.enabled,
                            onDismiss = { showReminders = false },
                            onTest = { Reminders.scheduleTest(context); Toast.makeText(context, "A test cluck is coming in a minute. Lock your phone!", Toast.LENGTH_LONG).show() },
                            onSave = { enabled ->
                                showReminders = false
                                if (enabled && !Reminders.notificationsAllowed(context)) {
                                    askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) // saves once they answer
                                } else {
                                    reminderSettings.enabled = enabled
                                    Reminders.schedule(context)
                                }
                            },
                        )
                    }
                    if (lore) {
                        LoreScreen { lore = false }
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
                            camera = { front, m, onPose -> AndroidCamera(front, m, onPose) },
                        )
                        Phase.HOME -> HomeScreen(
                            state, onStartSession, copyLog,
                            onLore = { lore = true },
                            onReminders = { showReminders = true },
                            onBackup = { exportBackup.launch("aura-farm-backup-${LocalDate.now()}.zip") },
                            onRestore = { restoreBackup.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                            onIssues = { uriHandler.openUri(ISSUES_URL) },
                        ) { coach.openDay(it.date) }
                        Phase.DONE -> {
                            val card = state.card ?: CardData(SessionRecord("plank", kotlinx.datetime.Clock.System.now(), state.elapsedMs, true), null)
                            DoneFlow(card, coach::dismissDone)
                        }
                    }
                }
            }
        }
    }

    // Leaving the foreground winds the session up (no foreground service yet). Rotating is not leaving.
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) coach.onAppStopped()
    }
}
