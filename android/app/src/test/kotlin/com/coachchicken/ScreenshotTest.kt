package com.coachchicken

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.coachchicken.core.Streak
import com.coachchicken.core.buildCalendar
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.minus
import org.junit.Rule
import org.junit.Test

class ScreenshotTest {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, theme = "android:Theme.Material.NoActionBar")

    @Test fun home() {
        val today = LocalDate(2026, 11, 4)
        val cal = buildCalendar(today, mapOf(today.minus(1, DateTimeUnit.DAY) to listOf(LocalTime(9, 5)), today.minus(2, DateTimeUnit.DAY) to listOf(LocalTime(18, 30), LocalTime(7, 10))))
        paparazzi.snapshot {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { HomeScreen(UiState(calendar = cal, streak = Streak(2, false)), {}, null) {} }
            }
        }
    }

    /** A lost streak (issue #17): 0 days, nothing today, a plank most other days; the card invites a new streak. */
    @Test fun homeLostStreak() {
        val today = LocalDate(2026, 12, 6)
        val cal = buildCalendar(today, (2..20).associate { today.minus(it, DateTimeUnit.DAY) to listOf(LocalTime(8, 30)) })
        paparazzi.snapshot {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { HomeScreen(UiState(calendar = cal, streak = Streak(0, false)), {}, null) {} }
            }
        }
    }

    /** Streak days today (issue #20): day one starts the streak, day 42 is a lore milestone (the longest line), day 4 an ordinary day. */
    @Test fun homeStreakDayOne() = homeOnStreakDay(1)
    @Test fun homeStreakMilestone() = homeOnStreakDay(42)
    @Test fun homeStreakOrdinaryDay() = homeOnStreakDay(4)

    private fun homeOnStreakDay(days: Int) {
        val today = LocalDate(2026, 12, 6)
        val cal = buildCalendar(today, (0 until days).associate { today.minus(it, DateTimeUnit.DAY) to listOf(LocalTime(8, 30)) })
        paparazzi.snapshot {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { HomeScreen(UiState(calendar = cal, streak = Streak(days, true)), {}, null) {} }
            }
        }
    }

    /** The home menu panel (the popup around it cannot be rendered headless): every row with its icon, and the pose-log row disabled. */
    @Test fun homeMenu() {
        paparazzi.snapshot {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF0B1230)).padding(16.dp)) {
                HudMenuPanel(
                    listOf(
                        MenuEntry(MenuIcon.LOG, "Save pose log", false) {},
                        MenuEntry(MenuIcon.BELL, "Daily reminder") {},
                        MenuEntry(MenuIcon.BACKUP, "Back up data") {},
                        MenuEntry(MenuIcon.RESTORE, "Restore data") {},
                        MenuEntry(MenuIcon.CHICKEN, "A chicken?") {},
                        MenuEntry(MenuIcon.ISSUE, "Log an issue") {},
                    ),
                )
            }
        }
    }

    @Test fun lore() {
        paparazzi.snapshot { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { LoreScreen("0.7.0") {} } } }
    }

    private fun card(): CardData {
        val text = javaClass.classLoader!!.getResource("run.txt")!!.readText()
        val rec = com.coachchicken.core.PlankRecordingCodec.decode(text)!!
        return CardData(com.coachchicken.core.SessionRecord("plank", rec.startedAt, rec.durationMs, true), rec)
    }

    @Test fun plankCard() {
        paparazzi.snapshot { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { androidx.compose.foundation.layout.Box(Modifier.padding(16.dp)) { PlankCardView(card()) } } } }
    }

    /**
     * A card from a plank that kept its 3D points: it replays with the 3D character, which a screenshot can't draw (no GPU), so
     * this shows the field with the zone and dots but no 2D skeleton or shadow, and checks the 3D path composes.
     */
    @Test fun plankCard3d() {
        val base = card()
        val rec = base.recording!!
        val frames = rec.frames.map { fr ->
            val lms = fr.landmarks ?: return@map fr
            com.coachchicken.core.RecFrame(fr.tMs, fr.grade, fr.aura, fr.hipFlexionDeg, lms.map {
                if (it.visibility <= 0f) it else it.copy(visibility = 0.9f, world = com.coachchicken.core.Vec3(it.x * 1.33, it.y.toDouble(), 0.0))
            })
        }
        val rec3d = com.coachchicken.core.PlankRecording(rec.startedAt, rec.aspect, rec.mirror, rec.goalMs, rec.durationMs, rec.completed, frames, rec.target, rec.scene, detector = "heavy")
        paparazzi.snapshot { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { androidx.compose.foundation.layout.Box(Modifier.padding(16.dp)) { PlankCardView(base.copy(recording = rec3d)) } } } }
    }

    /**
     * A plank whose knees were out of the picture (a tester's: 16 of 242 frames with a hip angle): the chart shows the few readings as
     * dots and says why the rest are missing.
     */
    @Test fun plankCardKneesUnseen() {
        val base = card()
        val rec = base.recording!!
        val frames = rec.frames.mapIndexed { i, fr -> com.coachchicken.core.RecFrame(fr.tMs, fr.grade, fr.aura, if (fr.tMs >= 0 && i % 15 != 0) null else fr.hipFlexionDeg, fr.landmarks) }
        val sparse = com.coachchicken.core.PlankRecording(rec.startedAt, rec.aspect, rec.mirror, rec.goalMs, rec.durationMs, rec.completed, frames, rec.target, rec.scene)
        paparazzi.snapshot { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { androidx.compose.foundation.layout.Box(Modifier.padding(16.dp)) { PlankCardView(base.copy(recording = sparse)) } } } }
    }

    /** The first frame of the win beat has the egg at scale 0; that used to crash on a zero-radius gradient. */
    @Test fun winBeat() {
        paparazzi.snapshot { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { WinBeat(62_000, com.coachchicken.core.Scene.FARM) {} } } }
    }

    /** The egg at every stage of the pop, including the zero-size start. */
    @Test fun winEggStages() {
        for (p in listOf(0f, 0.02f, 0.1f, 0.2f, 0.6f, 1f)) {
            paparazzi.snapshot(name = "egg${(p * 100).toInt()}") {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawWinEgg(p, 1.3f) }
            }
        }
    }

    /** The win beat's banner once it has slid in, over the field. */
    // the phone camera's frame through the 3D camera: drifted (a skewed frame), one corner behind the camera, and none (no body)
    @Test fun cameraCorners() {
        val o = androidx.compose.ui.geometry.Offset(0f, 0f)
        listOf(
            "drifted" to listOf(o.copy(300f, 120f), o.copy(1500f, 200f), o.copy(1400f, 780f), o.copy(380f, 900f)),
            "behind" to listOf(o.copy(300f, 120f), null, o.copy(1400f, 780f), o.copy(380f, 900f)),
            "none" to emptyList(),
        ).forEach { (name, corners) ->
            paparazzi.snapshot(name = name) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF4E8A3A))) { drawCameraCorners(corners) }
            }
        }
    }

    @Test fun winBanner() {
        paparazzi.snapshot { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                SceneWorld(com.coachchicken.core.Scene.FARM, { WorldView() }, { 1f }, Modifier.fillMaxSize())
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawWinEgg(1f, 1.3f) }
                WinBanner(62_000, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(bottom = 24.dp))
            }
        } } }
    }

    /** The launcher icon: its two layers stacked and cropped to a circle and a rounded square, as a phone's launcher would. */
    @Test fun launcherIcon() {
        paparazzi.snapshot {
            androidx.compose.foundation.layout.Row(Modifier.background(androidx.compose.ui.graphics.Color(0xFF202124)).padding(16.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                for (shape in listOf<androidx.compose.ui.graphics.Shape>(androidx.compose.foundation.shape.CircleShape, androidx.compose.foundation.shape.RoundedCornerShape(40.dp))) {
                    androidx.compose.foundation.layout.Box(Modifier.size(220.dp).clip(shape)) {
                        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_background), null, Modifier.fillMaxSize())
                        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }

    /** The picture on the right of a reminder notification: the chicken's head on purple, in a circle (it used to be cropped). */
    @Test fun notificationPicture() {
        paparazzi.snapshot {
            val context = androidx.compose.ui.platform.LocalContext.current
            androidx.compose.foundation.layout.Row(Modifier.background(androidx.compose.ui.graphics.Color(0xFF202124)).padding(16.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                for (px in listOf(192, 96)) {
                    val bmp = chickenHeadBitmap(context, px)!!
                    androidx.compose.foundation.Image(bmp.asImageBitmap(), null, Modifier.size((px / 2).dp))
                }
            }
        }
    }

    @Test fun doneScreen() {
        paparazzi.snapshot { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { DoneScreen(card()) {} } } }
    }
}

/** A short phone: the calendar drops to fewer weeks instead of scrolling. */
class ShortScreenshotTest {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.NEXUS_5, theme = "android:Theme.Material.NoActionBar")

    @Test fun homeOnAShortPhone() {
        val today = LocalDate(2026, 11, 4)
        val cal = buildCalendar(today, mapOf(today.minus(1, DateTimeUnit.DAY) to listOf(LocalTime(9, 5))))
        paparazzi.snapshot {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { HomeScreen(UiState(calendar = cal, streak = Streak(1, true)), {}, null) {} }
            }
        }
    }
}

/** The session start sequence, frame by frame, in landscape with a stand-in camera feed. */
class StartSequenceScreenshotTest {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.NEXUS_5.copy(orientation = com.android.resources.ScreenOrientation.LANDSCAPE, screenWidth = 1920, screenHeight = 1080),
        theme = "android:Theme.Material.NoActionBar",
    )

    private fun pose(): PoseUi {
        val text = javaClass.classLoader!!.getResource("run.txt")!!.readText()
        val rec = com.coachchicken.core.PlankRecordingCodec.decode(text)!!
        val frame = rec.frames.first { it.tMs >= 20_000 && it.landmarks != null }
        val lms = frame.landmarks!!
        return PoseUi(lms, rec.aspect, com.coachchicken.core.PlankGrade.PERFECT, 1f, aura = 0.8f, streak = 0.5f, judgedSide = rec.target?.side, target = rec.target)
    }

    private fun fromPoints(vararg pts: Pair<Int, Pair<Float, Float>>): PoseUi {
        val lms = MutableList(33) { com.coachchicken.core.Landmark(0f, 0f, 0f) }
        pts.forEach { (i, xy) -> lms[i] = com.coachchicken.core.Landmark(xy.first, xy.second, 1f) }
        return PoseUi(lms, 1.3333f, com.coachchicken.core.PlankGrade.OK, 1f, aura = 0f, streak = 0f)
    }

    /** The three form dots on a full plank, a knee plank and all fours (right side), with the capture corner marks. */
    @Test fun formDots() {
        val plank = fromPoints(12 to (0.25f to 0.50f), 14 to (0.25f to 0.62f), 24 to (0.50f to 0.54f), 26 to (0.65f to 0.56f), 28 to (0.80f to 0.58f))
        val knee = fromPoints(12 to (0.25f to 0.50f), 14 to (0.25f to 0.62f), 24 to (0.50f to 0.56f), 26 to (0.68f to 0.62f), 28 to (0.78f to 0.52f))
        val fours = fromPoints(12 to (0.30f to 0.50f), 14 to (0.30f to 0.64f), 24 to (0.60f to 0.50f), 26 to (0.60f to 0.76f), 28 to (0.86f to 0.78f))
        for ((name, pz) in listOf("plank" to plank, "knee" to knee, "fours" to fours)) {
            paparazzi.snapshot(name = name) {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF3A6B30))) {
                    // over the camera's picture (avatar 0): with the 3D world up the dots go through its camera, which Paparazzi can't run
                    PoseOverlay(pz, mirror = false, modifier = Modifier.fillMaxSize(), avatar = 0f)
                }
            }
        }
    }

    /**
     * The form dots' uncertainty discs: every point sure (the discs no wider than the dots), half sure, and the knee barely seen
     * (0.15, under lite's limit but over heavy's 0.1, so it is drawn with a wide disc).
     */
    @Test fun formDotsUncertainty() {
        fun plank(shoulder: Float, hip: Float, knee: Float): PoseUi {
            val pts = listOf(12 to (0.25f to 0.50f), 14 to (0.25f to 0.62f), 24 to (0.50f to 0.54f), 26 to (0.65f to 0.56f), 28 to (0.80f to 0.58f))
            val vis = mapOf(12 to shoulder, 24 to hip, 26 to knee)
            val lms = MutableList(33) { com.coachchicken.core.Landmark(0f, 0f, 0f) }
            pts.forEach { (i, xy) -> lms[i] = com.coachchicken.core.Landmark(xy.first, xy.second, vis[i] ?: 1f) }
            return PoseUi(lms, 1.3333f, com.coachchicken.core.PlankGrade.OK, 1f, legMinVisibility = 0.1f)
        }
        for ((name, pz) in listOf("dotsSure" to plank(1f, 1f, 1f), "dotsHalfSure" to plank(0.6f, 0.5f, 0.5f), "dotsKneeGuessed" to plank(0.95f, 0.9f, 0.15f))) {
            paparazzi.snapshot(name = name) {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF3A6B30))) {
                    // over the camera's picture (avatar 0): with the 3D world up the dots go through its camera, which Paparazzi can't run
                    PoseOverlay(pz, mirror = false, modifier = Modifier.fillMaxSize(), avatar = 0f)
                }
            }
        }
    }

    /**
     * The session's options, full screen: a release build's (Full greyed, "Debug build only"; Vision "iOS only"; debug pictures off)
     * focused on the pose model, and a debug build's (both saved; Full picked); and the least, one model and the pose log alone.
     */
    @Test fun optionsPanel() {
        fun sections(debug: Boolean) = sessionOptions(
            models = if (debug) listOf("heavy", "full", "lite") else listOf("heavy", "lite"), model = "heavy", onModel = {},
            modelNote = { when (it) { "full" -> "Debug build only"; "vision" -> "iOS only"; else -> null } },
            delegates = listOf("gpu", "cpu"), delegate = "gpu", onDelegate = {},
            debugCapture = debug, onDebugCapture = {}, saveLog = debug, onSaveLog = {},
        )
        for ((name, debug) in listOf("optionsRelease" to false, "optionsDebug" to true)) {
            paparazzi.snapshot(name = name) { OptionsPanel(sections(debug), onReset = {}, onClose = {}) }
        }
        paparazzi.snapshot(name = "optionsLogOff") {
            // Save pose log off: Debug pictures greyed out, "Needs Save pose log" (scrolled into view by the narrow list below)
            OptionsPanel(sessionOptions(listOf("heavy"), "heavy", {}, { null }, listOf("gpu"), "gpu", {}, debugCapture = true, onDebugCapture = {}, saveLog = false, onSaveLog = {}), onReset = {}, onClose = {}, initialFocus = "Debug pictures")
        }
        paparazzi.snapshot(name = "optionsLogOnly") {
            OptionsPanel(sessionOptions(listOf("heavy"), "heavy", {}, { null }, listOf("gpu"), "gpu", {}, null, {}, saveLog = true, onSaveLog = {}), onReset = {}, onClose = {})
        }
    }

    /** The get-into-position screen: the blue ghost template where the player should be, before anyone is found. */
    @Test fun templateGhost() {
        paparazzi.snapshot(name = "ghost") {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color(0xFF5B6B58), androidx.compose.ui.graphics.Color(0xFF2B2F2A))))) {
                PoseOverlay(null, mirror = true, modifier = Modifier.fillMaxSize(), templateAlpha = 1f)
            }
        }
    }

    /** The HUD in the get-into-position state and while planking, over a stand-in picture. */
    @Test fun hud() {
        for (planking in listOf(false, true)) {
            paparazzi.snapshot(name = if (planking) "hudPlanking" else "hudReady") {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF3A6B30))) {
                    PoseOverlay(null, mirror = true, modifier = Modifier.fillMaxSize(), avatar = if (planking) 1f else 0f, templateAlpha = if (planking) 0f else 1f)
                    SideHud(
                        planking, false, if (planking) "Planking. Get up or tap the stop button to end early." else "Get into plank position.", 0f, "0:58",
                        {}, {}, {}, {}, listOf("Plank", "More"), 240.dp,
                        scanning = !planking, // waiting for a plank: the spinner, not the record button
                        onOptions = {}, // the cog, bottom right
                    )
                }
            }
        }
    }

    /** The start screen in the Pose mode (picked in the strip), with the options cog and without; and posing. */
    @Test fun hudPose() {
        for ((name, posing, cog) in listOf(Triple("hudPoseReady", false, true), Triple("hudPoseReadyNoOptions", false, false), Triple("hudPosing", true, true))) {
            paparazzi.snapshot(name = name) {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF3A6B30))) {
                    PoseOverlay(null, mirror = true, modifier = Modifier.fillMaxSize(), avatar = if (posing) 1f else 0f)
                    SideHud(
                        posing, false, statusText(UiState(phase = if (posing) Phase.PLANKING else Phase.READY, cameraOn = true, exercise = "pose"), false), 0f, "0:42",
                        {}, {}, {}, {}, listOf("Plank", "Pose"), 240.dp, selected = 1,
                        onOptions = if (cog) ({}) else null,
                    )
                }
            }
        }
    }

    @Test fun sequence() {
        val p = pose()
        for (progress in listOf(0f, 0.08f, 0.2f, 0.3f, 0.38f, 0.5f, 1f)) {
            paparazzi.snapshot(name = "p${(progress * 100).toInt()}") {
                StartSequenceLayers(
                    progress, { WorldView(yaw = 5f, pitch = 2f, roll = 3f) }, { 1f }, Modifier.fillMaxSize(),
                    camera = { m ->
                        // the live preview: the whole 4:3 frame, pinned to the left
                        androidx.compose.foundation.layout.Box(m) {
                            androidx.compose.foundation.layout.Box(
                                Modifier.fillMaxHeight().aspectRatio(4f / 3f)
                                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color(0xFF5B6B58), androidx.compose.ui.graphics.Color(0xFF2B2F2A)))),
                            )
                        }
                    },
                    pose = { av -> PoseOverlay(p, mirror = true, modifier = Modifier.fillMaxSize(), avatar = av, view = { WorldView(yaw = 5f, pitch = 2f, roll = 3f) }) },
                )
            }
        }
    }
}
