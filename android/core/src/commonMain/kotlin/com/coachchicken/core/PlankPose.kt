package com.coachchicken.core

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot

/** A pose landmark in image-normalised coordinates (0..1, y pointing down). */
/** [presence]: MediaPipe's separate per-joint score for "this joint is in the picture at all"; logged, not yet used to judge. */
/**
 * [x], [y]: the joint in the picture (0..1, y down). [world]: MediaPipe's 3D "world" position in metres (origin between the hips;
 * x right, y down, z away from the camera), when the detector gave one; it drives the 3D character (see [mediaPipeWorldToModel]).
 */
data class Landmark(val x: Float, val y: Float, val visibility: Float = 1f, val presence: Float = 1f, val world: Vec3? = null)

/** Indices into MediaPipe's 33-point pose model. */
object PoseIdx {
    const val NOSE = 0
    const val L_SHOULDER = 11; const val R_SHOULDER = 12
    const val L_ELBOW = 13; const val R_ELBOW = 14
    const val L_WRIST = 15; const val R_WRIST = 16
    const val L_HIP = 23; const val R_HIP = 24
    const val L_KNEE = 25; const val R_KNEE = 26
    const val L_ANKLE = 27; const val R_ANKLE = 28
    const val L_EAR = 7; const val R_EAR = 8
    const val L_EYE_INNER = 1; const val L_EYE_OUTER = 3; const val R_EYE_INNER = 4; const val R_EYE_OUTER = 6
    const val L_PINKY = 17; const val R_PINKY = 18; const val L_INDEX = 19; const val R_INDEX = 20; const val L_THUMB = 21; const val R_THUMB = 22
    const val L_HEEL = 29; const val R_HEEL = 30
    const val L_FOOT_INDEX = 31; const val R_FOOT_INDEX = 32 // the toes
    const val COUNT = 33
}

enum class PoseReading { NO_BODY, NOT_PLANK, PLANK }

/** How good the plank looks: PERFECT is gold, OK is within tolerance (still a plank), NOT_PLANK is not. */
enum class PlankGrade {
    NO_BODY, NOT_PLANK, OK, PERFECT;

    val reading: PoseReading
        get() = when (this) {
            NO_BODY -> PoseReading.NO_BODY
            NOT_PLANK -> PoseReading.NOT_PLANK
            else -> PoseReading.PLANK
        }
}

/**
 * Limits for "within tolerance" (OK) and "perfect". Bends at the hip are in degrees from straight, as a clinician would say
 * them: 0 is straight, flexion (the hips up, a pike) is positive, extension (the hips down, a sag) negative; a limit is how far
 * either way is allowed. The OK limits are deliberately generous: they were tuned on a real phone recording (front camera,
 * loose jersey, legs partly out of frame) where a good plank wobbled around 25 degrees of flexion with dips to 50 and elbow
 * points drifting about.
 */
data class PlankTolerances(
    val minVisibility: Float = 0.3f,
    /** A leg point outside the image is only trusted if MediaPipe is at least this sure of it... */
    val offFrameMinVisibility: Float = 0.5f,
    /** ...and it is no further than this (in image widths/heights) beyond the edge. */
    val offFrameMargin: Float = 0.4f,
    val okBodyDeg: Double = 28.0,
    // Hip flexion (a pike) allowed, degrees. 50 (a hip angle of 130) since 0.4: see the class comment.
    val okFlexionDeg: Double = 50.0,
    val okElbowDrop: Double = 0.10,
    val okElbowOffset: Double = 0.9,
    // The thigh must carry on from the torso: its flexion at the hip, shoulder-hip-knee, either way. On all fours the thigh hangs
    // straight down (90 of flexion), which the line to the ankle hides because the shin trails out behind. A good plank read
    // 0-30 here in three real runs (0.4.2, 0.5.17, 0.5.22, then as angles of 150-180; the bends to 23-29 should not cost a
    // perfect grade); frames with the knees on the floor read 36-72, so one limit of 30 serves both. A knee plank with the
    // thigh in line with the torso is straight to the knee and passes.
    val okThighFlexionDeg: Double = 30.0,
    val perfectThighFlexionDeg: Double = 30.0,
    // PERFECT deliberately has no body-angle limit: that angle is measured against the camera's horizon, so a phone
    // propped at a slight tilt (one real run read a straight plank as 12-17 degrees) must not cost a perfect grade.
    // Perfect is about the shape of the body (straight hips, forearm propped) and staying in the green zone.
    // Hip flexion allowed for a perfect plank (a hip angle of 160).
    val perfectFlexionDeg: Double = 20.0,
    // Hip extension (a sag, [PlankMetrics.hipFlexionDeg] below 0) allowed, degrees. Two 0.8.0 planks filmed from low by the head
    // (7 and 8 Dec, issue #26) let the hips down to the floor and carried on, PERFECT or OK: resting on the forearms the shoulders
    // are low, so hips on the floor read only 16-24 of extension. The good holds in the same runs read at most 15. An unsigned
    // angle couldn't tell them from the side-on tutorial video, whose plank reads 15-17 of FLEXION (a slight pike): the same
    // bend, the other way. More than 16 of extension ends the plank (as getting up does); more than 15 costs PERFECT. Replaying
    // both runs, 16 catches every drop (7 Dec: 46, 50 s; 8 Dec: 32, 42, 50, 69 s) and warns nowhere in their good stretches; 15 or
    // 14 would cost good holds their gold (they reach 14.7).
    val okExtensionDeg: Double = 16.0,
    val perfectExtensionDeg: Double = 15.0,
    // 0.30 originally; a real run showed single-frame dips to 0.20-0.29 (a sleeve moving the elbow landmark) on a
    // steady plank, each of which dented the aura. Lying flat reads about 0.0, so 0.20 still tells them apart.
    val perfectElbowDrop: Double = 0.20,
    val perfectElbowOffset: Double = 0.45,
    // The hips' height above the floor as a share of the shoulders' ([PlankMetrics.hipHeight]), from the 3D points levelled by the
    // phone's gravity; judged only when there is gravity (from the start of the hold) and 3D points. Lower ends the plank, as too
    // much extension does. Replaying the 7 and 8 Dec runs (issue #26): hips on the floor read 0.50-0.62 in the first drops of
    // each, the good holds 0.67-1.3 (the lowest, 0.665-0.68, late in each run as the hips tire). The 8 Dec run's later drops
    // (50 and 68-73 s) read 0.64-0.69 and only the extension limit catches them, so this adds to the angle rules, not replaces
    // them. What it adds: drop frames with only 15 of extension (8 Dec 33.8, 41.9 s), and a sag with the legs out of the picture,
    // where the angle is measured to the hip itself and can't see one. Its one cost there: a single frame (8 Dec 54.3 s) while
    // shifting, where the app warned anyway.
    val okHipHeight: Double = 0.62,
    // The elbow must bend no tighter than this (shoulder-elbow-wrist in the picture, degrees): propped on the forearms it is near a
    // right angle. Lying flat with the head on the hands (14 Dec, 0.8.0-26.19, 77-88 s) folds it to 33-54 and graded OK, the elbows
    // below the shoulders, the body straight; every plank frame of the eight 3D runs read 55 or more (almost all 60 and up).
    val minElbowBendDeg: Double = 57.0,
    // The hips' height ([okHipHeight]) fails a forearm plank only with at least this much sag at the hip (degrees of extension), or
    // with the legs unmeasured (the line to the hip alone, where the angle can't see a sag). Replayed over every 3D log (18 runs,
    // about 8,700 plank frames), the height alone failed 160: at 9-16 of sag real drops the angle let through (8 Dec, 15 and 0.54;
    // 26.12, down to 0.30), at -7..+1 straight bodies the 3D read a little low (the 17 Dec cat run, its camera frames good planks;
    // heavy's 3D runs a few hundredths low). At 6 it released 39 of them and no frame under 0.55; at 8, two of 0.54.
    val minHeightSagDeg: Double = 6.0,
    // The lower knee's height above the floor in the picture ([PlankMetrics.kneeClearance]) is measured but not judged: a knee
    // plank is a plank (the owner, 14 Dec: forearm, high and knee planks are all planks, of different types). Kneeling read
    // 0.05-0.13 of the torso, planks 0.15-0.32 (14 Dec log), which is what will tell the knee plank apart. Judged at 0.09 for a
    // day, it also cut a real plank's start, and flipped near the limit while kneeling.
    // A knee, ankle or toe in the picture counts from this confidence: [minVisibility] for lite. Heavy (Android's model since
    // 26.26) rates legs lower for the same accuracy: on 119 camera frames its knees and ankles under 0.1 sat a median 0.07 of the
    // torso from lite's sure ones, under 0.3 0.08, over 0.5 0.06; and with 0.3 it dropped the legs in 43% of a run with the whole
    // body in the picture (16 Dec 26.24, a knee plank logged as a forearm one, its knee rated 0.12). See [forDetector].
    val legMinVisibility: Float = minVisibility,
) {
    companion object {
        /** The tolerances for the pose detector's [model] ("lite", "full", "heavy", "vision"): heavy's legs count from 0.1. */
        fun forDetector(model: String): PlankTolerances = if (model == "heavy") PlankTolerances(legMinVisibility = 0.1f) else PlankTolerances()
    }
}

/** The leg points, judged against [PlankTolerances.legMinVisibility] rather than [PlankTolerances.minVisibility]. */
val LEG_POINTS = setOf(PoseIdx.L_KNEE, PoseIdx.R_KNEE, PoseIdx.L_ANKLE, PoseIdx.R_ANKLE, PoseIdx.L_FOOT_INDEX, PoseIdx.R_FOOT_INDEX)

/**
 * Whether the detector was sure enough of point [index] ([landmark]) to draw it: the limits the grading uses, so the live bones,
 * the card's replay and its hip line show what was judged (a leg against its own limit).
 */
fun PlankTolerances.sees(index: Int, landmark: Landmark?): Boolean =
    landmark != null && landmark.visibility >= (if (index in LEG_POINTS) legMinVisibility else minVisibility)

/**
 * Which plank it is: all are planks (the owner, 14 Dec), told apart in the picture by the arms (straight: on the hands) and the knees
 * (on the floor). [id] is what the pose log writes.
 */
enum class PlankType(val id: String) { FOREARM("forearm"), HIGH("high"), KNEE("knee"), HIGH_KNEE("high-knee") }

/**
 * The elbow's bend (shoulder-elbow-wrist in the picture) from which the arms are straight: a high plank. On the 14 Dec demonstration
 * the forearm plank read 74-86 degrees, the high plank 152-167.
 */
const val HIGH_PLANK_ELBOW_DEG = 120.0

/**
 * The knee clearance ([PlankMetrics.kneeClearance]) under which the knees are down: a knee plank. Kneeling read 0.03-0.13 of the
 * torso (14 Dec, both runs), full planks 0.15 and up (forearm 0.15-0.30, high 0.21-0.46, and the earlier landscape runs').
 */
const val KNEES_DOWN_CLEARANCE = 0.14

/**
 * ...and the knee bent more than this (hip-knee-ankle in the picture, degrees, 180 = straight): with the hips dropped in a full plank
 * the knees come near the floor too, but the legs stay straight. Kneeling read a median 136-141 (9 in 10 frames under 143-151; 14
 * Dec, both runs); hip drops 150-171 (7, 8 and 13 Dec).
 */
const val KNEE_BENT_DEG = 150.0

/**
 * ...but once kneeling (the steady type a knee plank), the knee may open to this before it is a full plank again: a knee plank with
 * the shins nearly flat sits at the 150 limit and flickered across it, read in turn as a knee plank (hips straight) and a forearm
 * plank sagging 15-19 to the ankle, and warned twice (17 Dec 26.26, knee 149-153 at 72-81 s, the knees 0.02-0.04 off the floor).
 * Straightening onto the toes opens it to 164-172 (that run), so a knee plank still ends at once; a hip drop in a full plank never
 * starts kneeling, so it is judged against [KNEE_BENT_DEG] as before (26.14, 25 s: 157-159, the knees 0.05-0.06 off the floor).
 */
const val KNEE_STAYS_BENT_DEG = 160.0

/**
 * Knees on the floor: near it in the picture and bent ([KNEES_DOWN_CLEARANCE], [KNEE_BENT_DEG]; [kneeling] already, the knee may
 * open to [KNEE_STAYS_BENT_DEG]).
 */
fun kneesDown(kneeClearance: Double?, kneeAngleDeg: Double?, kneeling: Boolean = false): Boolean =
    kneeClearance != null && kneeClearance < KNEES_DOWN_CLEARANCE && kneeAngleDeg != null &&
        kneeAngleDeg < if (kneeling) KNEE_STAYS_BENT_DEG else KNEE_BENT_DEG

/** The plank's type from its [PlankMetrics]: straight arms make it high, knees down a knee plank. */
fun plankType(m: PlankMetrics): PlankType {
    val hands = (m.elbowAngleDeg ?: 0.0) >= HIGH_PLANK_ELBOW_DEG
    val knees = kneesDown(m.kneeClearance, m.kneeAngleDeg, m.kneeling)
    return when {
        hands && knees -> PlankType.HIGH_KNEE
        hands -> PlankType.HIGH
        knees -> PlankType.KNEE
        else -> PlankType.FOREARM
    }
}

/**
 * The plank's type held steady: read frame by frame it flickers at its limits, so a new type takes over once it has been read for
 * [holdMs] in a row ([update] says when). Frames that aren't a plank (null) leave it as it is.
 */
class PlankTypeFilter(private val holdMs: Long = 1000) {
    /** The steady type, or null before the first plank frame. */
    var type: PlankType? = null
        private set
    private var candidate: PlankType? = null
    private var since = 0L

    /** Takes this frame's type ([seen], null if not a plank) at [nowMs]; true when the steady type changes, the first one included. */
    fun update(nowMs: Long, seen: PlankType?): Boolean {
        if (seen == null) return false
        if (type == null) { type = seen; candidate = null; return true }
        if (seen == type) { candidate = null; return false }
        if (seen != candidate) { candidate = seen; since = nowMs; return false }
        if (nowMs - since < holdMs) return false
        type = seen; candidate = null
        return true
    }

    fun reset() { type = null; candidate = null }
}

/** The numbers [gradePlank] decides on, so they can be logged and the thresholds tuned. */
data class PlankMetrics(
    /** 'L' or 'R': the side of the body the camera sees best. */
    val side: Char,
    /**
     * The lowest body point that was visible enough, and inside the frame, to measure the body line to:
     * 'A' ankle, else 'K' knee, else 'H' hip only (legs out of frame; the line is then just the torso).
     */
    val lower: Char,
    /** Angle of the shoulder-to-lower-point line above horizontal, degrees (0 = flat). */
    val bodyAngleDeg: Double,
    /**
     * The bend at the hip, degrees from straight: flexion (the hips above the shoulder-to-lower-point line in the picture, a pike)
     * positive, extension (below it, a sag) negative. 0 when [lower] is 'H'. Measured to the ankle when it's seen, so with the
     * knees straight it is the hip's own flexion; a bent knee adds to it.
     */
    val hipFlexionDeg: Double,
    /** How far the elbow sits below the shoulder, as a fraction of torso length. */
    val elbowDropRatio: Double,
    /** How far the elbow is sideways of the shoulder, as a fraction of torso length. */
    val elbowOffsetRatio: Double,
    /** Lowest visibility among the joints used. */
    val minVisibility: Float,
    /**
     * The thigh's flexion at the hip, shoulder-hip-knee, degrees from straight (signed as [hipFlexionDeg]; 0 = the thigh carries
     * straight on from the torso), or null when no knee can be seen. This is what separates a plank (or knee plank) from being on
     * all fours (about 90 of flexion).
     */
    val thighFlexionDeg: Double? = null,
    /** Lowest MediaPipe presence among the joints used (logged as evidence; see PlankTracker on the cat). */
    val minPresence: Float = 1f,
    /**
     * The hips' height above the floor as a share of the shoulders' (both measured from the floor under the lowest joint, in 3D
     * levelled by gravity: [LevelledBody]). About 0.7-1 in a plank, about half with the hips on the floor. Null without gravity or
     * 3D points.
     */
    val hipHeight: Double? = null,
    /**
     * The lower knee's height above the floor in the picture, as a share of the torso's length: the floor is the lowest of the
     * elbows, wrists and toes seen well enough. Near 0 on the knees; 0.15-0.3 in a plank. Null without a knee or a floor point.
     */
    val kneeClearance: Double? = null,
    /** The elbow's bend in the picture, shoulder-elbow-wrist, degrees (180 = straight), on the judged side; null without a wrist. */
    val elbowAngleDeg: Double? = null,
    /** The knee's bend in the picture, hip-knee-ankle, degrees (180 = straight), on the judged side; null without knee and ankle. */
    val kneeAngleDeg: Double? = null,
    /** Measured as already kneeling ([plankMetrics]'s hint): the knee rule's wider limit applies ([kneesDown]). */
    val kneeling: Boolean = false,
)

private fun Landmark.inFrame() = x in -0.02f..1.02f && y in -0.02f..1.02f
private fun Landmark.within(margin: Float) = x in -margin..(1f + margin) && y in -margin..(1f + margin)

/**
 * Whether a leg point counts, as the grading has it: inside the picture and seen at [legMinVisibility], or a little past its edge
 * (within [PlankTolerances.offFrameMargin]) and seen at [PlankTolerances.offFrameMinVisibility]. The heels turn the 3D feet by it.
 */
fun PlankTolerances.legPointCounts(l: Landmark?, legMinVisibility: Float = this.legMinVisibility): Boolean =
    l != null && ((l.visibility >= legMinVisibility && l.inFrame()) || (l.visibility >= offFrameMinVisibility && l.within(offFrameMargin)))

/** The joints a plank is judged on: the better-seen side of the body, with the lowest usable leg point. */
internal class PlankJoints(
    val left: Boolean,
    val shoulder: Landmark,
    val elbow: Landmark,
    val hip: Landmark,
    /** 'A' ankle, 'K' knee, 'H' hip only. */
    val lowerCode: Char,
    val lower: Landmark,
    /** The knee, when it can be seen, whichever leg point the body line is measured to. */
    val knee: Landmark? = null,
)

internal fun pickJoints(
    landmarks: List<Landmark>,
    minVisibility: Float,
    offFrameMinVisibility: Float = 0.5f,
    offFrameMargin: Float = 0.4f,
    /** The legs' own limit inside the picture ([PlankTolerances.legMinVisibility]). */
    legMinVisibility: Float = minVisibility,
): PlankJoints? {
    if (landmarks.size < PoseIdx.COUNT) return null
    fun score(sho: Int, elb: Int, hip: Int, kne: Int, ank: Int) =
        listOf(sho, elb, hip).sumOf { landmarks[it].visibility.toDouble() } +
            maxOf(landmarks[kne].visibility, landmarks[ank].visibility)
    val useLeft = score(PoseIdx.L_SHOULDER, PoseIdx.L_ELBOW, PoseIdx.L_HIP, PoseIdx.L_KNEE, PoseIdx.L_ANKLE) >=
        score(PoseIdx.R_SHOULDER, PoseIdx.R_ELBOW, PoseIdx.R_HIP, PoseIdx.R_KNEE, PoseIdx.R_ANKLE)
    val s = landmarks[if (useLeft) PoseIdx.L_SHOULDER else PoseIdx.R_SHOULDER]
    val e = landmarks[if (useLeft) PoseIdx.L_ELBOW else PoseIdx.R_ELBOW]
    val h = landmarks[if (useLeft) PoseIdx.L_HIP else PoseIdx.R_HIP]
    val knee = landmarks[if (useLeft) PoseIdx.L_KNEE else PoseIdx.R_KNEE]
    val ankle = landmarks[if (useLeft) PoseIdx.L_ANKLE else PoseIdx.R_ANKLE]
    fun usable(l: Landmark) =
        (l.visibility >= legMinVisibility && l.inFrame()) ||
            (l.visibility >= offFrameMinVisibility && l.within(offFrameMargin))
    val seenKnee = knee.takeIf { usable(it) }
    return when {
        usable(ankle) -> PlankJoints(useLeft, s, e, h, 'A', ankle, seenKnee)
        seenKnee != null -> PlankJoints(useLeft, s, e, h, 'K', knee, seenKnee)
        else -> PlankJoints(useLeft, s, e, h, 'H', h)
    }
}

/**
 * Measures the better-seen side of the body, or null if there aren't enough landmarks.
 * Missing legs are tolerated: ankle if usable, else knee, else the hip alone. A leg point inside the image is usable
 * if it is visible enough. One beyond the edge is MediaPipe's extrapolation of where the leg must be: on a real phone
 * recording it was plausible but noisy, so it is only used when the model is fairly sure and it isn't far off-screen.
 */
fun plankMetrics(
    landmarks: List<Landmark>,
    aspect: Float = 1f,
    minVisibility: Float = 0.3f,
    offFrameMinVisibility: Float = 0.5f,
    offFrameMargin: Float = 0.4f,
    body: LevelledBody? = null,
    /** Already in a knee plank (the steady type): the knee may open further before it counts as straight ([KNEE_STAYS_BENT_DEG]). */
    kneeling: Boolean = false,
    /** How sure the detector must be of a knee, ankle or toe inside the picture ([PlankTolerances.legMinVisibility]). */
    legMinVisibility: Float = minVisibility,
): PlankMetrics? {
    val picked = pickJoints(landmarks, minVisibility, offFrameMinVisibility, offFrameMargin, legMinVisibility) ?: return null
    fun px(l: Landmark) = l.x * aspect
    val torso = hypot((px(picked.shoulder) - px(picked.hip)).toDouble(), (picked.shoulder.y - picked.hip.y).toDouble())
    val kneeClear = kneeClearance(landmarks, aspect, torso, minVisibility, offFrameMinVisibility, offFrameMargin, legMinVisibility)
    val ankle = landmarks[if (picked.left) PoseIdx.L_ANKLE else PoseIdx.R_ANKLE]
        .takeIf { (it.visibility >= legMinVisibility && it.inFrame()) || (it.visibility >= offFrameMinVisibility && it.within(offFrameMargin)) }
    val kneeAngle = picked.knee?.let { k -> ankle?.let { a -> angleAt(px(k), k.y, px(picked.hip), picked.hip.y, px(a), a.y) } }
    // knees down (a knee plank): the body line runs to the knee, its contact. To the lifted ankle the hips read sagging: 45 frames of
    // the 14 Dec knee plank were NOT_PLANK for "extension" while the camera frames showed a straight line from shoulder to knee
    val j = if (kneesDown(kneeClear, kneeAngle, kneeling) && picked.knee != null) {
        PlankJoints(picked.left, picked.shoulder, picked.elbow, picked.hip, 'K', picked.knee, picked.knee)
    } else picked
    val s = j.shoulder; val e = j.elbow; val h = j.hip; val lowerPoint = j.lower
    val wrist = landmarks[if (j.left) PoseIdx.L_WRIST else PoseIdx.R_WRIST].takeIf { it.visibility >= minVisibility }
    val bodyAngle = atan2(abs(lowerPoint.y - s.y).toDouble(), abs(px(lowerPoint) - px(s)).toDouble()) * RAD_TO_DEG
    // the bend at the hip towards [end], from straight: flexion (the hip above the shoulder-to-end line; the picture's y points
    // down) positive, extension negative
    fun flexion(end: Landmark): Double {
        val angle = angleAt(px(h), h.y, px(s), s.y, px(end), end.y)
        val dx = (px(end) - px(s)).toDouble(); val dy = (end.y - s.y).toDouble()
        val below = (dx * (h.y - s.y) - dy * (px(h) - px(s))) * (if (dx < 0) -1.0 else 1.0) > 0
        return (180.0 - angle) * (if (below) -1.0 else 1.0)
    }
    return PlankMetrics(
        side = if (j.left) 'L' else 'R',
        lower = j.lowerCode,
        bodyAngleDeg = bodyAngle,
        hipFlexionDeg = if (j.lowerCode == 'H') 0.0 else flexion(lowerPoint),
        elbowDropRatio = if (torso < 1e-6) 0.0 else (e.y - s.y) / torso,
        elbowOffsetRatio = if (torso < 1e-6) Double.MAX_VALUE else abs(px(e) - px(s)) / torso,
        // the leg point was already found usable against its own limit ([legMinVisibility])
        minVisibility = minOf(s.visibility, e.visibility, h.visibility, if (j.lowerCode == 'H' || lowerPoint.visibility >= legMinVisibility) 1f else lowerPoint.visibility),
        thighFlexionDeg = j.knee?.let { flexion(it) },
        minPresence = minOf(s.presence, e.presence, h.presence, if (j.lowerCode == 'H') 1f else lowerPoint.presence),
        hipHeight = body?.heightShare(HumanJoint.HIPS, of = HumanJoint.CHEST),
        kneeClearance = kneeClear,
        elbowAngleDeg = wrist?.let { angleAt(px(e), e.y, px(s), s.y, px(it), it.y) },
        kneeAngleDeg = kneeAngle,
        kneeling = kneeling,
    )
}

/**
 * [PlankMetrics.kneeClearance]: the lower usable knee's height over the lowest usable elbow, wrist or toe, over [torso]. Landscape
 * pictures only (every session is filmed in landscape since the camera session turns the screen): perspective lowers whatever is
 * nearer the camera, and a portrait run filmed from the feet (0.5.17) had a plank's knee below its elbows. Measured from the toes
 * alone, or from a line through forearm and toe, it was worse on the 8 and 9 Dec runs (the feet far from a phone by the head
 * read higher); from the lowest point it held on every landscape run.
 */
private fun kneeClearance(
    landmarks: List<Landmark>, aspect: Float, torso: Double, minVisibility: Float, offFrameMinVisibility: Float, offFrameMargin: Float,
    legMinVisibility: Float = minVisibility,
): Double? {
    if (torso < 1e-6 || aspect < 1f) return null
    fun usable(l: Landmark, inside: Float) = (l.visibility >= inside && l.inFrame()) || (l.visibility >= offFrameMinVisibility && l.within(offFrameMargin))
    val knee = listOf(PoseIdx.L_KNEE, PoseIdx.R_KNEE).map { landmarks[it] }.filter { usable(it, legMinVisibility) }.maxOfOrNull { it.y } ?: return null
    val floor = listOf(PoseIdx.L_ELBOW, PoseIdx.R_ELBOW, PoseIdx.L_WRIST, PoseIdx.R_WRIST).map { landmarks[it] }.filter { usable(it, minVisibility) } +
        listOf(PoseIdx.L_FOOT_INDEX, PoseIdx.R_FOOT_INDEX).map { landmarks[it] }.filter { usable(it, legMinVisibility) }
    if (floor.isEmpty()) return null
    val floorY = floor.maxOf { it.y }
    return (floorY - knee) / torso
}

/**
 * Grades already-measured [PlankMetrics] (visibility is checked by the caller). [targetOffset] is how far the hip is
 * from the green goal zone (1 = its edge); when given, a perfect plank must be inside the zone.
 */
fun gradeMetrics(m: PlankMetrics, tol: PlankTolerances = PlankTolerances(), targetOffset: Float? = null): PlankGrade {
    val ok = m.bodyAngleDeg <= tol.okBodyDeg &&
        m.hipFlexionDeg <= tol.okFlexionDeg &&
        -m.hipFlexionDeg <= tol.okExtensionDeg &&
        (m.thighFlexionDeg == null || abs(m.thighFlexionDeg) <= tol.okThighFlexionDeg) &&
        m.elbowDropRatio >= tol.okElbowDrop &&
        m.elbowOffsetRatio <= tol.okElbowOffset &&
        // the hips' height is a forearm plank's check (hips on the floor): a knee plank's hips sit lower against its shoulders by
        // nature (0.56 in a good knee plank, 14 Dec), and so do a high plank's, up on straight arms (good ones read down to 0.45 over
        // every log; a good one at 0.61 paused, 16 Dec 26.24; every high-plank drop under 0.45 the angle already caught)
        (m.hipHeight == null || m.hipHeight >= tol.okHipHeight || plankType(m) != PlankType.FOREARM ||
            (m.lower != 'H' && -m.hipFlexionDeg < tol.minHeightSagDeg)) &&
        (m.elbowAngleDeg == null || m.elbowAngleDeg >= tol.minElbowBendDeg)
    if (!ok) return PlankGrade.NOT_PLANK
    val perfect = m.hipFlexionDeg <= tol.perfectFlexionDeg &&
        -m.hipFlexionDeg <= tol.perfectExtensionDeg &&
        (m.thighFlexionDeg == null || abs(m.thighFlexionDeg) <= tol.perfectThighFlexionDeg) &&
        m.elbowDropRatio >= tol.perfectElbowDrop &&
        m.elbowOffsetRatio <= tol.perfectElbowOffset &&
        (targetOffset == null || targetOffset <= 1f)
    return if (perfect) PlankGrade.PERFECT else PlankGrade.OK
}

/**
 * Is this a side-on plank, and how good? Uses whichever side of the body the camera sees best. With a [target] (the green
 * goal zone), a perfect plank must also keep its hip inside it.
 *  - the shoulder-to-ankle line is near horizontal (to the knee, or just the hip, when the legs are out of frame),
 *  - the body is straight at the hip (no sagging or piking),
 *  - the upper arm props the shoulder up: the elbow sits well below the shoulder, roughly underneath it.
 *    This is what tells a plank from simply lying on the floor.
 *
 * With the [body] in 3D, levelled by gravity, the hips must also stay well above the floor ([PlankMetrics.hipHeight]).
 *
 * [aspect] is image width / height, so angles are measured in true proportions, not normalised ones.
 */
fun gradePlank(
    landmarks: List<Landmark>,
    aspect: Float = 1f,
    tol: PlankTolerances = PlankTolerances(),
    target: PlankTarget? = null,
    body: LevelledBody? = null,
    /** Already in a knee plank (the steady type): see [plankMetrics]. */
    kneeling: Boolean = false,
): PlankGrade {
    val m = plankMetrics(landmarks, aspect, tol.minVisibility, tol.offFrameMinVisibility, tol.offFrameMargin, body, kneeling, tol.legMinVisibility)
        ?: return PlankGrade.NO_BODY
    if (m.minVisibility < tol.minVisibility) return PlankGrade.NO_BODY
    val offset = target?.let { t -> plankHip(landmarks, tol, t.side)?.let { t.offset(it, aspect) } }
    return gradeMetrics(m, tol, offset)
}

/** [gradePlank] collapsed to "is it a plank at all" (OK or PERFECT). */
fun readPlank(landmarks: List<Landmark>, aspect: Float = 1f, tol: PlankTolerances = PlankTolerances()): PoseReading =
    gradePlank(landmarks, aspect, tol).reading

/** Angle in degrees at vertex (vx, vy) between the rays to (ax, ay) and (bx, by). */
private fun angleAt(vx: Float, vy: Float, ax: Float, ay: Float, bx: Float, by: Float): Double {
    val ux = (ax - vx).toDouble(); val uy = (ay - vy).toDouble()
    val wx = (bx - vx).toDouble(); val wy = (by - vy).toDouble()
    val denom = hypot(ux, uy) * hypot(wx, wy)
    if (denom < 1e-9) return 0.0
    return acos(((ux * wx + uy * wy) / denom).coerceIn(-1.0, 1.0)) * RAD_TO_DEG
}

/** Radians to degrees: the same constant as java.lang.Math.toDegrees, so results are identical on every platform. */
private const val RAD_TO_DEG = 180.0 / kotlin.math.PI
