package com.coachchicken

import com.coachchicken.core.Vec3
import com.coachchicken.core.AuraMeter
import com.coachchicken.core.CalendarDay
import com.coachchicken.core.Streak
import com.coachchicken.core.currentStreak
import com.coachchicken.core.Cue
import com.coachchicken.core.Landmark
import com.coachchicken.core.PlankGrade
import com.coachchicken.core.PlankRecorder
import com.coachchicken.core.PlankRecording
import com.coachchicken.core.TrackingWatch
import com.coachchicken.core.PlankTarget
import com.coachchicken.core.PlankTimeline
import com.coachchicken.core.PlankTracker
import com.coachchicken.core.PoseLog
import com.coachchicken.core.Scene
import com.coachchicken.core.PoseReading
import com.coachchicken.core.SessionRecord
import com.coachchicken.core.buildCalendar
import com.coachchicken.core.completedSessionTimes
import com.coachchicken.core.gradePlank
import com.coachchicken.core.Exercises
import com.coachchicken.core.LevelledBody
import com.coachchicken.core.headOutOfFrame
import com.coachchicken.core.lockTarget
import com.coachchicken.core.plankHip
import com.coachchicken.core.plankMetrics
import com.coachchicken.core.plankType
import com.coachchicken.core.PlankTolerances
import com.coachchicken.core.PlankType
import com.coachchicken.core.SessionOptions
import com.coachchicken.core.PlankTypeFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.todayIn

/** What the session needs from the phone besides the camera: its files, its sounds, a monotonic clock, and a few odds and ends. */
interface CoachPlatform {
    val files: TextFiles
    val sounds: Sounds
    /** Milliseconds on a clock that never jumps (since boot): Android elapsedRealtime, iOS systemUptime. */
    fun elapsedRealtimeMs(): Long
    /** The app's version, for the pose log and backups. */
    val appVersion: String
    /** Takes down any reminder notification still showing (today's plank is in). */
    fun clearShownReminders()
    /** The pose detector's model this platform starts with ([UiState.poseModel]) and where it runs ([UiState.poseDelegate]). */
    val defaultPoseModel: String get() = "lite"
    val defaultPoseDelegate: String get() = "cpu"
    /** Whether the debug pictures ([UiState.debugCapture]) start on: in a debug build; off in a release (they're photos of the player). */
    val defaultDebugCapture: Boolean get() = false
    /** Whether each run's pose log is saved when it ends ([UiState.saveLog]): in a debug build; off in a release. */
    val defaultSaveLog: Boolean get() = false
}

/** The chicken's sounds. See docs/DESIGN.md (the session). */
interface Sounds {
    fun startQuietLoop()
    fun stopQuietLoop()
    fun loudCluck()
    fun squawk()
    fun startWarning()
    fun stopWarning()
    fun release()
}

/**
 * The session's logic, shared by Android and iOS: the phases, the timer and its cues, the tracker, the aura, the goal zone,
 * the replay recording and the pose log. The platform view model owns one and forwards to it.
 */
/** Where the session's options are remembered ([SessionOptions], docs/DATA.md). */
const val OPTIONS_FILE = "options.txt"

class CoachController(private val scope: CoroutineScope, private val platform: CoachPlatform) {
    private val timeline = PlankTimeline()
    private val store = SessionStore(platform.files)
    private val plankStore = PlankStore(platform.files)
    private val recorder = PlankRecorder()
    private var plankStartCameraMs = 0L
    private var plankTarget: PlankTarget? = null
    private var lastAspect = 1f
    private val sounds = platform.sounds
    private val tracker = PlankTracker()
    private val trackingWatch = TrackingWatch()
    private val poseLog = PoseLog()
    private val aura = AuraMeter()
    private var target: PlankTarget? = null
    private var targetFrozen = false
    private var cameraStartedAt = 0L

    // the session's options as last left (options.txt), over the platform's defaults
    private val saved = SessionOptions.decode(runCatching { platform.files.read(OPTIONS_FILE) }.getOrNull())
    private val _state = MutableStateFlow(UiState(goalMs = timeline.durationMs, calendar = loadCalendar(), streak = loadStreak(),
        poseModel = saved.model ?: platform.defaultPoseModel, poseDelegate = saved.delegate ?: platform.defaultPoseDelegate,
        debugCapture = saved.debugPictures ?: platform.defaultDebugCapture, saveLog = saved.saveLog ?: platform.defaultSaveLog))

    /** Remembers the session's options for the next launch. */
    private fun saveOptions() {
        val s = _state.value
        runCatching { platform.files.write(OPTIONS_FILE, SessionOptions(s.poseModel, s.poseDelegate, s.debugCapture, s.saveLog).encode()) }
    }
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var ticker: Job? = null
    private var startedAt: Instant = Clock.System.now()
    private var startedRealtime = 0L

    /** The sessions on disk changed under us (a restored backup): refresh the calendar and the streak. */
    fun reloadHome() = _state.update { it.copy(calendar = loadCalendar(), streak = loadStreak()) }

    private fun loadStreak(): Streak {
        val zone = TimeZone.currentSystemDefault()
        return currentStreak(completedSessionTimes(store.readAll(), zone).keys, Clock.System.todayIn(zone))
    }

    private fun loadCalendar(): List<List<CalendarDay>> {
        val zone = TimeZone.currentSystemDefault()
        return buildCalendar(Clock.System.todayIn(zone), completedSessionTimes(store.readAll(), zone))
    }

    private fun cameraMs() = platform.elapsedRealtimeMs() - cameraStartedAt

    init { SessionDebug.sink = { poseLog.addEvent(cameraMs(), it) } } // what the phone's sensors and screen say, into the pose log

    /** Everything the camera saw in the latest session, ready to paste. */
    fun poseLogText(): String = poseLog.render()

    /** The app's version, as the "A chicken?" page shows it. */
    val appVersion: String get() = platform.appVersion

    /** The pose log's file name: the app version and [stamp] (an ISO time), with only letters, digits, dots and dashes. */
    fun poseLogFileName(stamp: String): String =
        "aura-farm-pose-log-${platform.appVersion}-${stamp.take(19)}.txt".replace(Regex("[^A-Za-z0-9.-]"), "-")

    /** True once the camera has recorded anything this run, so the log can be copied after the session ends. */
    fun hasPoseLog(): Boolean = poseLog.size > 0

    // --- session -------------------------------------------------------------------------

    /** Home -> session. [camera] false when camera permission was refused: the buttons still work. */
    fun openSession(camera: Boolean) {
        if (_state.value.phase != Phase.HOME) return
        tracker.reset()
        trackingWatch.reset()
        resetGoal()
        recorder.clear()
        cameraStartedAt = platform.elapsedRealtimeMs()
        poseLog.clear("camera=${if (_state.value.frontCamera) "front" else "back"} on=$camera detector=${_state.value.poseModel} delegate=${_state.value.poseDelegate} app=${platform.appVersion} (t_ms is the on-screen t= clock)")
        _state.update { it.copy(phase = Phase.READY, elapsedMs = 0, cameraOn = camera, pose = null, goalMs = goalFor(it.exercise)) }
    }

    private fun goalFor(exercise: String) = if (exercise == Exercises.POSE.id) Exercises.POSE_SESSION_MS else timeline.durationMs

    private val posing get() = _state.value.exercise == Exercises.POSE.id

    /** Pick the session's mode before starting ([Exercises]: the plank, or a minute of free posing). */
    fun selectExercise(id: String) {
        if (_state.value.phase != Phase.READY || _state.value.exercise == id) return
        poseLog.addEvent(cameraMs(), "MODE $id")
        tracker.reset()
        resetGoal()
        _state.update { it.copy(exercise = id, goalMs = goalFor(id), pose = null) }
    }

    /** A debug build's automatic screenshots and camera frames, on or off (the button on the session's start screen). */
    /** Whether each run's pose log is saved when it ends (the session's options); off, the debug pictures are off too. */
    fun setSaveLog(on: Boolean) {
        _state.update { it.copy(saveLog = on) }
        saveOptions()
    }

    fun toggleDebugCapture() {
        _state.update { it.copy(debugCapture = !it.debugCapture) }
        saveOptions()
    }

    /** A debug build's choice of where the detector runs ("cpu", "gpu"), picked before starting; logged like the model. */
    fun selectPoseDelegate(id: String) {
        if (_state.value.phase != Phase.READY || _state.value.poseDelegate == id) return
        poseLog.addEvent(cameraMs(), "DELEGATE $id")
        tracker.reset()
        _state.update { it.copy(poseDelegate = id, pose = null) }
        saveOptions()
    }

    /** How long the pose detector took on the frame about to arrive at [onPose], ms: written to its pose log row. */
    @kotlin.concurrent.Volatile private var detectMs: Long? = null

    /** The platform's timing of the detector on the next frame it reports ([onPose]), for the pose log: models differ in cost. */
    fun onDetectorTime(ms: Long) { detectMs = ms }

    /** Every option back to the platform's default (RESET in the options), remembered as such. */
    fun resetOptions() {
        if (_state.value.phase != Phase.READY) return
        val s = _state.value
        if (s.poseModel != platform.defaultPoseModel) poseLog.addEvent(cameraMs(), "DETECTOR ${platform.defaultPoseModel}")
        if (s.poseDelegate != platform.defaultPoseDelegate) poseLog.addEvent(cameraMs(), "DELEGATE ${platform.defaultPoseDelegate}")
        tracker.reset()
        _state.update { it.copy(poseModel = platform.defaultPoseModel, poseDelegate = platform.defaultPoseDelegate, debugCapture = platform.defaultDebugCapture, saveLog = platform.defaultSaveLog, pose = null) }
        saveOptions()
    }

    /** A debug build's pose detector model ("lite", "full", "heavy"), picked before starting; logged, to compare them on one run. */
    fun selectPoseModel(id: String) {
        if (_state.value.phase != Phase.READY || _state.value.poseModel == id) return
        poseLog.addEvent(cameraMs(), "DETECTOR $id")
        tracker.reset()
        _state.update { it.copy(poseModel = id, pose = null) }
        saveOptions()
    }

    /** The plank's type held steady ([PlankTypeFilter]): when it changes mid-plank the green zone moves with it. */
    private val typeFilter = PlankTypeFilter()

    private fun resetGoal() {
        typeFilter.reset()
        aura.reset()
        target = null
        targetFrozen = false
    }

    /** Leave the session without planking. */
    fun closeSession() {
        if (_state.value.phase != Phase.READY) return
        tracker.reset()
        trackingWatch.reset()
        resetGoal()
        _state.update { it.copy(phase = Phase.HOME, cameraOn = false, pose = null) }
    }

    fun flipCamera() {
        poseLog.addEvent(cameraMs(), "FLIP_CAMERA now=${if (_state.value.frontCamera) "back" else "front"}")
        _state.update { it.copy(frontCamera = !it.frontCamera, pose = null) }
    }

    /** Start timing: the button, or the camera seeing a held plank. */
    fun startPlank() {
        if (_state.value.phase != Phase.READY) return
        if (posing) return startPose()
        startedAt = Clock.System.now()
        startedRealtime = platform.elapsedRealtimeMs()
        poseLog.addEvent(cameraMs(), "PLANK_START")
        plankStartCameraMs = cameraMs()
        plankTarget = target
        targetFrozen = target != null // the green zone stops following you once the timer runs
        // Button start while the camera is on: let the tracker know, so getting up is still noticed.
        if (_state.value.cameraOn && !tracker.active) tracker.startedExternally()
        sounds.startQuietLoop()
        _state.update { it.copy(phase = Phase.PLANKING, elapsedMs = 0) }
        startTicker(0L)
    }

    /** A minute of free posing: the clock runs on its own (nothing is judged), and it ends by itself. Nothing is saved. */
    private fun startPose() {
        startedRealtime = platform.elapsedRealtimeMs()
        poseLog.addEvent(cameraMs(), "POSE_START")
        _state.update { it.copy(phase = Phase.PLANKING, elapsedMs = 0) }
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                delay(TICK_MS)
                val elapsed = platform.elapsedRealtimeMs() - startedRealtime
                if (elapsed >= Exercises.POSE_SESSION_MS) { sounds.squawk(); endPose(); break }
                _state.update { it.copy(elapsedMs = elapsed) }
            }
        }
    }

    private fun endPose() {
        if (_state.value.phase != Phase.PLANKING) return
        ticker?.cancel()
        ticker = null
        poseLog.addEvent(cameraMs(), "POSE_END elapsedMs=${platform.elapsedRealtimeMs() - startedRealtime}")
        tracker.reset()
        trackingWatch.reset()
        _state.update { it.copy(phase = Phase.READY, elapsedMs = 0, pose = null) }
    }

    /** Advance the clock and play the cues, from [fromElapsed] (0 at the start; where it stopped, after a pause). */
    private fun startTicker(fromElapsed: Long) {
        ticker?.cancel()
        ticker = scope.launch {
            var prev = fromElapsed
            while (isActive) {
                delay(TICK_MS)
                // lapses (the form lost, then back) don't count: the clock holds through one
                val elapsed = maxOf(prev, tracker.countedMs(platform.elapsedRealtimeMs(), startedRealtime))
                for (cue in timeline.cuesBetween(prev, elapsed)) when (cue) {
                    Cue.LOUD_CLUCK -> sounds.loudCluck()
                    Cue.SQUAWK -> {
                        sounds.stopQuietLoop() // goal reached; the plank carries on in silence
                        sounds.squawk()
                    }
                }
                prev = elapsed
                _state.update { it.copy(elapsedMs = elapsed) }
            }
        }
    }

    /**
     * End the plank: the Stop/Done button, the camera seeing you get up, or the app leaving the foreground.
     * Reaching the goal counts (-> DONE); ending earlier is logged as incomplete and returns to READY.
     * [endedAtRealtime] back-dates the end to when the plank was last held (camera-detected end).
     */
    fun endPlank(endedAtRealtime: Long? = null) {
        if (_state.value.phase != Phase.PLANKING) return
        if (posing) return endPose()
        ticker?.cancel()
        ticker = null
        sounds.stopQuietLoop()
        // A camera-detected end lets the warning finish on its own; any other end silences it.
        if (endedAtRealtime == null) sounds.stopWarning()
        val now = platform.elapsedRealtimeMs()
        // Stopped (or left the app) while paused: the plank ended when the form was lost, so the pause can't complete it.
        val endAt = endedAtRealtime ?: if (tracker.isPaused) now - tracker.lapseMs(now) else now
        // less the lapses it came back from, which don't count (PlankTracker.uncountedMs)
        val elapsed = (endAt - startedRealtime - tracker.uncountedMs).coerceIn(0, now - startedRealtime)
        val completed = timeline.isComplete(elapsed)
        store.append(SessionRecord("plank", startedAt, elapsed, completed))
        poseLog.addEvent(cameraMs(), "PLANK_END completed=$completed elapsedMs=$elapsed")
        if (completed) platform.clearShownReminders() // today's plank is in: any reminder still on the shade is stale
        val record = SessionRecord("plank", startedAt, elapsed, completed)
        val recording = if (_state.value.cameraOn && recorder.size > 0) {
            PlankRecording(
                startedAt = startedAt, aspect = lastAspect, mirror = _state.value.frontCamera, goalMs = timeline.durationMs,
                durationMs = elapsed, completed = completed, frames = recorder.framesFor(plankStartCameraMs, cameraMs()),
                target = plankTarget, scene = Scene.FARM, // the only location so far
                detector = _state.value.poseModel,
            )
        } else null
        if (recording != null) runCatching { plankStore.save(recording) } // a failed save must not lose the session
        tracker.reset()
        trackingWatch.reset()
        resetGoal()
        _state.update {
            it.copy(
                phase = if (completed) Phase.DONE else Phase.READY,
                elapsedMs = elapsed,
                calendar = loadCalendar(),
                streak = loadStreak(),
                cameraOn = it.cameraOn && !completed,
                pose = null,
                card = if (completed) CardData(record, recording) else null,
            )
        }
    }

    fun dismissDone() {
        if (_state.value.phase == Phase.DONE) _state.update { it.copy(phase = Phase.HOME, elapsedMs = 0, card = null) }
    }

    /** Open the cards of a past day (its completed planks, oldest first). Planks from before replays were saved have none. */
    fun openDay(date: LocalDate) {
        scope.launch {
            val zone = TimeZone.currentSystemDefault()
            val cards = withContext(Dispatchers.Default) {
                store.readAll().filter { it.completed && it.startedAt.toLocalDateTime(zone).date == date }
                    .sortedBy { it.startedAt }
                    .map { CardData(it, runCatching { plankStore.load(it.startedAt) }.getOrNull()) }
            }
            if (cards.isNotEmpty()) _state.update { it.copy(day = DayView(date, cards)) }
        }
    }

    fun closeDay() = _state.update { it.copy(day = null) }

    /** The app left the foreground: there is no foreground service yet, so wind the session up. */
    fun onAppStopped() {
        endPlank()
        closeSession()
    }

    // --- camera --------------------------------------------------------------------------

    /** Where the session screen reads the phone's gravity (in the screen's axes), or none. */
    private var gravity: () -> Vec3? = { null }

    /**
     * The session screen reads the phone's gravity once the plank is under way ([rememberWorldView]); from then on each frame's
     * body is also measured in 3D, the right way up ([LevelledBody]), for the checks that need positions, not just angles.
     */
    fun useGravity(source: () -> Vec3?) { gravity = source }

    /** Called from the camera analysis thread for every frame; hops to the main thread. */
    fun onPose(landmarks: List<Landmark>?, aspect: Float) {
        scope.launch {
            val before = _state.value
            if (!before.cameraOn || (before.phase != Phase.READY && before.phase != Phase.PLANKING)) return@launch
            val now = platform.elapsedRealtimeMs()
            val freePose = before.exercise == Exercises.POSE.id
            val body = landmarks?.let { LevelledBody.of(it, gravity(), before.frontCamera) }
            // already kneeling (the steady type), the knee may open further before the plank counts as a full one (KNEE_STAYS_BENT_DEG)
            val kneeling = typeFilter.type == PlankType.KNEE || typeFilter.type == PlankType.HIGH_KNEE
            // the detector's tolerances: heavy rates legs lower for the same accuracy (PlankTolerances.forDetector)
            val tol = PlankTolerances.forDetector(before.poseModel)
            val grade = if (landmarks == null) PlankGrade.NO_BODY else gradePlank(landmarks, aspect, tol, target = target, body = body, kneeling = kneeling)
            val isPlank = grade.reading == PoseReading.PLANK
            // An unfinished plank pauses instead of ending when the form is lost for the grace (a cat in front of the
            // camera looks like getting up), and carries on if the form comes back; see PlankTracker.
            val holdOpen = before.phase == Phase.PLANKING &&
                !timeline.isComplete(tracker.countedMs(now, startedRealtime))
            // tracked well enough to draw? (no body, no torso, or the detector glitching: TrackingWatch). While lost, the plank pauses
            // as when the form is lost, and the session fades back to the camera's picture until the player is found again
            val wasLost = before.trackingLost
            val lost = trackingWatch.update(now, landmarks, aspect)
            if (lost != wasLost) poseLog.addEvent(cameraMs(), if (lost) "TRACKING_LOST" else "TRACKING_FOUND")
            // posing, nothing is judged or timed: no tracker, aura or goal zone (the grade is still logged)
            val event = if (freePose) null else tracker.update(now, if (lost && before.phase == Phase.PLANKING) PoseReading.NO_BODY else grade.reading, holdOpen)
            val auraNow = if (freePose) 0f else aura.update(now, grade == PlankGrade.PERFECT)

            // The green goal zone follows you while you settle into position, then freezes once the timer runs.
            val type = if (!freePose && isPlank) landmarks?.let { plankMetrics(it, aspect, tol.minVisibility, tol.offFrameMinVisibility, tol.offFrameMargin, body, kneeling, tol.legMinVisibility) }?.let(::plankType) else null
            // the green zone is where this type of plank holds its hips: up on the hands they sit higher than on the forearms, and the
            // 14 Dec high plank never got gold, its hips 1.3-2.1 zones above a zone locked in the forearm plank. So once the steady
            // type changes mid-plank, the zone is found again where the hips now are
            if (!freePose && typeFilter.update(now, type) && before.phase == Phase.PLANKING && landmarks != null && isPlank) {
                poseLog.addEvent(cameraMs(), "PLANK_TYPE ${typeFilter.type?.id}")
                lockTarget(landmarks, aspect)?.let { target = it }
            }
            if (freePose) target = null
            else if (landmarks != null && isPlank && !targetFrozen) {
                target = lockTarget(landmarks, aspect)
                if (before.phase == Phase.PLANKING && target != null) targetFrozen = true
            } else if (!isPlank && !targetFrozen && tracker.smoothed < 0.3f) {
                target = null
            }
            val hip = landmarks?.let { plankHip(it, side = target?.side) }
            val offset = if (target != null && hip != null) target!!.offset(hip, aspect) else null

            poseLog.addFrame(cameraMs(), if (freePose && before.phase == Phase.PLANKING) "POSING" else before.phase.name, landmarks, aspect, grade, tracker.smoothed, auraNow, offset, type, detectMs)
            lastAspect = aspect
            // flexion +, extension -; measured with the detector's limits, as graded (heavy's legs count from 0.1)
            val hipDeg = landmarks?.let { plankMetrics(it, aspect, tol.minVisibility, tol.offFrameMinVisibility, tol.offFrameMargin, legMinVisibility = tol.legMinVisibility) }
                ?.takeIf { it.lower != 'H' }?.hipFlexionDeg?.toFloat()
            // the points as the session saw them, unsure ones too: the card judges them as the session did (no body: whatever the model guessed is noise)
            if (!freePose) recorder.add(cameraMs(), grade.ordinal, auraNow, hipDeg, if (grade == PlankGrade.NO_BODY) null else landmarks)
            when (event) {
                PlankTracker.Event.STARTED -> {
                    poseLog.addEvent(cameraMs(), "TRACKER_STARTED")
                    if (before.phase == Phase.READY) startPlank()
                }
                PlankTracker.Event.WARNING -> {
                    poseLog.addEvent(cameraMs(), "TRACKER_WARNING")
                    if (before.phase == Phase.PLANKING) sounds.startWarning()
                }
                PlankTracker.Event.RECOVERED -> {
                    poseLog.addEvent(cameraMs(), "TRACKER_RECOVERED")
                    sounds.stopWarning()
                }
                PlankTracker.Event.PAUSED -> {
                    poseLog.addEvent(cameraMs(), "TRACKER_PAUSED")
                    // the clock stops where it is and the loop goes quiet; the warning finishes on its own
                    ticker?.cancel()
                    ticker = null
                    sounds.stopQuietLoop()
                }
                PlankTracker.Event.RESUMED -> {
                    poseLog.addEvent(cameraMs(), "TRACKER_RESUMED")
                    sounds.stopWarning()
                    if (before.phase == Phase.PLANKING) {
                        // the plank carries on as if never lost: the clock still counts from the original start
                        if (!timeline.isComplete(before.elapsedMs)) sounds.startQuietLoop()
                        startTicker(before.elapsedMs)
                    }
                }
                PlankTracker.Event.ENDED -> {
                    poseLog.addEvent(cameraMs(), "TRACKER_ENDED")
                    // The plank really ended when you first lost it, not when the grace period ran out.
                    if (before.phase == Phase.PLANKING) endPlank(tracker.lastEndedLostAtMs)
                }
                null -> Unit
            }
            val after = _state.value
            if (after.cameraOn && (after.phase == Phase.READY || after.phase == Phase.PLANKING)) {
                val endsIn = if (tracker.isWarning) (tracker.endGraceMs - tracker.lapseMs(now)).coerceAtLeast(0) else null
                _state.update {
                    it.copy(
                        pose = PoseUi(
                            landmarks.orEmpty(), aspect, grade, tracker.holdProgress(now), endsIn,
                            resumeInMs = if (tracker.isPaused) tracker.resumeLeftMs(now) else null,
                            logMs = cameraMs(),
                            aura = auraNow,
                            streak = aura.streak,
                            judgedSide = landmarks?.let { plankMetrics(it, aspect)?.side },
                            target = target,
                            hipInZone = if (target != null && hip != null) target!!.contains(hip, aspect) else null,
                            headOutOfFrame = landmarks != null && grade != PlankGrade.NO_BODY && headOutOfFrame(landmarks),
                            feetOutOfFrame = landmarks != null && grade != PlankGrade.NO_BODY &&
                                plankMetrics(landmarks, aspect, legMinVisibility = tol.legMinVisibility)?.lower.let { it != null && it != 'A' },
                            legMinVisibility = tol.legMinVisibility,
                            poseModel = before.poseModel,
                            freePose = freePose,
                        ),
                        trackingLost = lost,
                    )
                }
            }
        }
    }

    /** The view model is going away. */
    fun release() {
        SessionDebug.sink = null
        sounds.release()
    }

    private companion object {
        const val TICK_MS = 100L
    }
}
