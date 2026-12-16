package com.coachchicken

import com.coachchicken.core.Landmark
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
import androidx.compose.runtime.collectAsState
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
            val context = LocalContext.current
            val reminderSettings = remember { ReminderSettings(context) }
            // The session opens either way; without camera permission only the buttons work.
            var onCamera by remember { mutableStateOf<(Boolean) -> Unit>({}) }
            val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> onCamera(granted) }
            var onNotifications by remember { mutableStateOf<(Boolean) -> Unit>({}) }
            val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> onNotifications(granted) }
            val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                if (uri != null) {
                    val result = runCatching { BackupManager(context).export(uri) }
                    Toast.makeText(context, result.fold({ "Backed up $it planks" }, { "The backup failed: ${it.message}" }), Toast.LENGTH_LONG).show()
                }
            }
            var restoredHandler by remember { mutableStateOf<() -> Unit>({}) }
            val restoreBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) {
                    val result = runCatching { BackupManager(context).restore(uri) }
                    val message = result.fold(
                        { r -> if (r == null) "That file is not an Aura Farm backup" else "Restored ${r.sessionsAdded} planks (${r.replaysAdded} replays)" },
                        { "The restore failed: ${it.message}" },
                    )
                    restoredHandler()
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                }
            }
            val host = remember {
                object : AppHost {
                    override fun requestCamera(onResult: (Boolean) -> Unit) {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) onResult(true)
                        else { onCamera = onResult; askCamera.launch(Manifest.permission.CAMERA) }
                    }
                    override fun showMessage(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
                    override fun exportBackup() = exportBackup.launch("aura-farm-backup-${LocalDate.now()}.zip")
                    override fun restoreBackup(onRestored: () -> Unit) {
                        restoredHandler = onRestored
                        restoreBackup.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                    }
                    override val reminders = object : ReminderHost {
                        override var enabled: Boolean
                            get() = reminderSettings.enabled
                            set(v) { reminderSettings.enabled = v }
                        override var askedForPermission: Boolean
                            get() = reminderSettings.askedForPermission
                            set(v) { reminderSettings.askedForPermission = v }
                        override fun notificationsAllowed() = Reminders.notificationsAllowed(context)
                        override fun askPermission(onResult: (Boolean) -> Unit) {
                            onNotifications = onResult
                            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        override fun schedule() = Reminders.schedule(context)
                        override fun scheduleTest() = Reminders.scheduleTest(context)
                    }
                    override val camera: @Composable (front: Boolean, modifier: Modifier, onPose: (List<Landmark>?, Float) -> Unit) -> Unit =
                        { front, m, onPose ->
                            val model by coach.state.collectAsState()
                            AndroidCamera(front, m, onPose, model = model.poseModel, delegate = model.poseDelegate, onTime = coach::onDetectorTime)
                        }
                    // the models this build carries: a debug build downloads full and heavy beside lite (app/build.gradle.kts)
                    // a debug build may pick another model and run it on the CPU, to compare; a release build has heavy on the GPU only
                    private val debuggable = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
                    override val poseModels: List<String> = if (!debuggable) listOf(coach.state.value.poseModel) else listOf("lite", "full", "heavy").filter { m ->
                        runCatching { context.assets.open("pose_landmarker_$m.task").close(); true }.getOrDefault(false)
                    }
                    override val poseDelegates: List<String> = if (debuggable) listOf("cpu", "gpu") else listOf(coach.state.value.poseDelegate)
                }
            }
            AuraFarmApp(coach, host)
        }
    }

    // Leaving the foreground winds the session up (no foreground service yet). Rotating is not leaving.
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) coach.onAppStopped()
    }
}
