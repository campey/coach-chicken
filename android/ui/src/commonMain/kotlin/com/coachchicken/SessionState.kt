package com.coachchicken

import com.coachchicken.core.Landmark
import com.coachchicken.core.PlankGrade
import com.coachchicken.core.PlankRecording
import com.coachchicken.core.PlankTarget
import com.coachchicken.core.PlankTimeline
import com.coachchicken.core.SessionRecord
import com.coachchicken.core.Streak
import com.coachchicken.core.CalendarDay
import kotlinx.datetime.LocalDate

// The state the screens draw: plain data, shared by Android and iOS.

/** HOME: calendar and Start session. READY: in a session, waiting for the plank. PLANKING: timing. DONE: reached the goal. */
enum class Phase { HOME, READY, PLANKING, DONE }

/** The latest camera reading, for drawing the skeleton, the goal zone and the status line. */
data class PoseUi(
    val landmarks: List<Landmark>,
    val aspect: Float,
    val grade: PlankGrade,
    val holdProgress: Float,
    /** While the plank is lapsing and has been warned about: how long until it ends, ms. Otherwise null. */
    val endsInMs: Long? = null,
    /** While an unfinished plank is paused (the form was lost for longer than the grace): how long is left to come back, ms. */
    val resumeInMs: Long? = null,
    /** The camera-session clock, the same as the log's t_ms (shown on screen so a screen recording lines up). */
    val logMs: Long = 0,
    /** 0..1 gold glow: builds within seconds while the plank is perfect. */
    val aura: Float = 0f,
    /** 0..1 how long the perfect form has been held (slow): drives the glow size and the sparkle count. */
    val streak: Float = 0f,
    /** 'L' or 'R': the side of the body the grading and the green zone are judged on; null if no body. */
    val judgedSide: Char? = null,
    /** The green goal zone, once a plank has been seen. */
    val target: PlankTarget? = null,
    /** Whether the hip is inside [target] (null when there's no target or no body). */
    val hipInZone: Boolean? = null,
    /** The head is off the edge of the image: the phone is too close. */
    val headOutOfFrame: Boolean = false,
    /** The ankles are not in the shot (the knees or only the hips were usable): the phone is too close for the person's length. */
    val feetOutOfFrame: Boolean = false,
    /** Free posing (the Pose mode): the skeleton follows the player, ungraded, never seated on a plank's floor. */
    val freePose: Boolean = false,
    /** How sure the detector must be of a leg point for it to be used (its tolerances: 0.3 lite, 0.1 heavy), so the dots match. */
    val legMinVisibility: Float = 0.3f,
    /** The pose detector's model ("lite", "heavy", ...): how the 3D character treats its points depends on it. */
    val poseModel: String = "lite",
)

/** Everything one summary card needs: the logged session, and its replay if one was recorded. */
data class CardData(val record: SessionRecord, val recording: PlankRecording?)

/** The cards of one past day, opened from the calendar. */
data class DayView(val date: LocalDate, val cards: List<CardData>)

data class UiState(
    val phase: Phase = Phase.HOME,
    /** The player isn't tracked well enough to draw (core's TrackingWatch): the session shows the camera's picture until they are. */
    val trackingLost: Boolean = false,
    /** Plank time so far (while PLANKING) or the length of the plank just finished (DONE). */
    val elapsedMs: Long = 0,
    val goalMs: Long = PlankTimeline.DEFAULT_DURATION_MS,
    val calendar: List<List<CalendarDay>> = emptyList(),
    val streak: Streak = Streak(0, false),
    val cameraOn: Boolean = false,
    val frontCamera: Boolean = true,
    val pose: PoseUi? = null,
    /** The card of the plank just finished (shown on the DONE screen). */
    val card: CardData? = null,
    /** A past day opened from the calendar, or null. */
    val day: DayView? = null,
    /** The session's mode, an exercise id (core's Exercises): "plank", or "pose" for a minute of free posing. */
    val exercise: String = "plank",
    /** Whether the automatic screenshots and camera frames are taken (the session's options): on in a debug build, off in a release. */
    val debugCapture: Boolean = false,
    /** Whether each run's pose log is saved when it ends (the session's options): on in a debug build, off in a release. */
    val saveLog: Boolean = false,
    /** The pose detector's model ("lite", "full" or "heavy": MediaPipe's sizes; "vision": Apple's, on iOS), the platform's default
     *  ([CoachPlatform.defaultPoseModel]) unless a debug build's button picked another. */
    val poseModel: String = "lite",
    /** Where the detector runs: "cpu" or "gpu" (the phone's graphics chip; if it can't, lite on the CPU), the platform's default. */
    val poseDelegate: String = "cpu",
) {
    /** The debug pictures are taken only with the pose log saved: they go in its zip ([saveLog] off greys them out in the options). */
    val debugPictures: Boolean get() = saveLog && debugCapture
}
