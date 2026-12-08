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
 * Limits for "within tolerance" (OK) and "perfect". The OK limits are deliberately generous: they were tuned on a
 * real phone recording (front camera, loose jersey, legs partly out of frame) where a good plank wobbled around
 * a 155 degree hip angle with dips into the 130s and elbow points drifting about.
 */
data class PlankTolerances(
    val minVisibility: Float = 0.3f,
    /** A leg point outside the image is only trusted if MediaPipe is at least this sure of it... */
    val offFrameMinVisibility: Float = 0.5f,
    /** ...and it is no further than this (in image widths/heights) beyond the edge. */
    val offFrameMargin: Float = 0.4f,
    val okBodyDeg: Double = 28.0,
    // The hip angle limits apply both ways (sagging and piking); the sag limits below are stricter for hips that drop.
    val okHipDeg: Double = 130.0,
    val okElbowDrop: Double = 0.10,
    val okElbowOffset: Double = 0.9,
    // The thigh must carry on from the torso: shoulder-hip-knee. On all fours the thigh hangs straight down (about 90),
    // which the shoulder-hip-ankle angle hides because the shin trails out behind. A good plank read 150-180 here
    // in three real runs (0.4.2, 0.5.17, 0.5.22; the dips to 151-157 should not cost a perfect grade); frames with the knees
    // on the floor read 108-144, so one limit of 150 serves both. A knee plank with the thigh in
    // line with the torso is a straight line to the knee and passes.
    val okKneeLineDeg: Double = 150.0,
    val perfectKneeLineDeg: Double = 150.0,
    // PERFECT deliberately has no body-angle limit: that angle is measured against the camera's horizon, so a phone
    // propped at a slight tilt (one real run read a straight plank as 12-17 degrees) must not cost a perfect grade.
    // Perfect is about the shape of the body (straight hips, forearm propped) and staying in the green zone.
    val perfectHipDeg: Double = 160.0,
    // Sag: how far the hips may bend DOWN from straight (extension, [PlankMetrics.hipBendDeg] below 0), degrees. Two 0.8.0 planks
    // filmed from low by the head (7 and 8 Dec, issue #26) let the hips down to the floor and carried on, PERFECT or OK: resting on
    // the forearms the shoulders are low, so hips on the floor bend the body only 16-24 degrees down. The good holds in the same
    // runs bent at most 15 down. The unsigned angle couldn't tell them from the side-on tutorial video, whose plank bends 15-17
    // degrees UP (a slight pike, the hips raised): same angle, the other way. A sag of more than 16 ends the plank (as getting
    // up does); more than 15 costs PERFECT. Replaying both runs, 16 catches every drop (7 Dec: 46, 50 s; 8 Dec: 32, 42, 50,
    // 69 s) and warns nowhere in their good stretches. 15 or 14 would cost good holds their gold (they reach 14.7 down).
    val okSagDeg: Double = 16.0,
    val perfectSagDeg: Double = 15.0,
    // 0.30 originally; a real run showed single-frame dips to 0.20-0.29 (a sleeve moving the elbow landmark) on a
    // steady plank, each of which dented the aura. Lying flat reads about 0.0, so 0.20 still tells them apart.
    val perfectElbowDrop: Double = 0.20,
    val perfectElbowOffset: Double = 0.45,
)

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
    /** Angle at the hip between shoulder and lower point, degrees (180 = perfectly straight; 180 when [lower] is 'H'). */
    val hipAngleDeg: Double,
    /** How far the elbow sits below the shoulder, as a fraction of torso length. */
    val elbowDropRatio: Double,
    /** How far the elbow is sideways of the shoulder, as a fraction of torso length. */
    val elbowOffsetRatio: Double,
    /** Lowest visibility among the joints used. */
    val minVisibility: Float,
    /**
     * Angle at the hip between shoulder and knee, degrees (180 = the thigh carries straight on from the torso), or null
     * when no knee can be seen. This is what separates a plank (or knee plank) from being on all fours.
     */
    val kneeLineDeg: Double? = null,
    /** Lowest MediaPipe presence among the joints used (logged as evidence; see PlankTracker on the cat). */
    val minPresence: Float = 1f,
    /**
     * The bend at the hip from straight, signed, degrees: 180 minus [hipAngleDeg], positive when the hips are above the
     * shoulder-to-lower-point line in the picture (flexion: a pike), negative below it (extension: a sag). 0 when [lower] is 'H'.
     */
    val hipBendDeg: Double = 0.0,
)

private fun Landmark.inFrame() = x in -0.02f..1.02f && y in -0.02f..1.02f
private fun Landmark.within(margin: Float) = x in -margin..(1f + margin) && y in -margin..(1f + margin)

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
        (l.visibility >= minVisibility && l.inFrame()) ||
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
): PlankMetrics? {
    val j = pickJoints(landmarks, minVisibility, offFrameMinVisibility, offFrameMargin) ?: return null
    val s = j.shoulder; val e = j.elbow; val h = j.hip; val lowerPoint = j.lower
    fun px(l: Landmark) = l.x * aspect
    val torso = hypot((px(s) - px(h)).toDouble(), (s.y - h.y).toDouble())
    val bodyAngle = atan2(abs(lowerPoint.y - s.y).toDouble(), abs(px(lowerPoint) - px(s)).toDouble()) * RAD_TO_DEG
    val hipAngle = if (j.lowerCode == 'H') 180.0 else angleAt(px(h), h.y, px(s), s.y, px(lowerPoint), lowerPoint.y)
    val kneeLine = j.knee?.let { angleAt(px(h), h.y, px(s), s.y, px(it), it.y) }
    // which side of the shoulder-to-lower-point line the hip is on (the picture's y points down)
    val dx = (px(lowerPoint) - px(s)).toDouble(); val dy = (lowerPoint.y - s.y).toDouble()
    val below = (dx * (h.y - s.y) - dy * (px(h) - px(s))) * (if (dx < 0) -1.0 else 1.0) > 0
    val hipBend = if (j.lowerCode == 'H') 0.0 else (180.0 - hipAngle) * (if (below) -1.0 else 1.0)
    return PlankMetrics(
        side = if (j.left) 'L' else 'R',
        lower = j.lowerCode,
        bodyAngleDeg = bodyAngle,
        hipAngleDeg = hipAngle,
        elbowDropRatio = if (torso < 1e-6) 0.0 else (e.y - s.y) / torso,
        elbowOffsetRatio = if (torso < 1e-6) Double.MAX_VALUE else abs(px(e) - px(s)) / torso,
        minVisibility = minOf(s.visibility, e.visibility, h.visibility, if (j.lowerCode == 'H') 1f else lowerPoint.visibility),
        kneeLineDeg = kneeLine,
        minPresence = minOf(s.presence, e.presence, h.presence, if (j.lowerCode == 'H') 1f else lowerPoint.presence),
        hipBendDeg = hipBend,
    )
}

/**
 * Grades already-measured [PlankMetrics] (visibility is checked by the caller). [targetOffset] is how far the hip is
 * from the green goal zone (1 = its edge); when given, a perfect plank must be inside the zone.
 */
fun gradeMetrics(m: PlankMetrics, tol: PlankTolerances = PlankTolerances(), targetOffset: Float? = null): PlankGrade {
    val ok = m.bodyAngleDeg <= tol.okBodyDeg &&
        m.hipAngleDeg >= tol.okHipDeg &&
        -m.hipBendDeg <= tol.okSagDeg &&
        (m.kneeLineDeg == null || m.kneeLineDeg >= tol.okKneeLineDeg) &&
        m.elbowDropRatio >= tol.okElbowDrop &&
        m.elbowOffsetRatio <= tol.okElbowOffset
    if (!ok) return PlankGrade.NOT_PLANK
    val perfect = m.hipAngleDeg >= tol.perfectHipDeg &&
        -m.hipBendDeg <= tol.perfectSagDeg &&
        (m.kneeLineDeg == null || m.kneeLineDeg >= tol.perfectKneeLineDeg) &&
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
 * [aspect] is image width / height, so angles are measured in true proportions, not normalised ones.
 */
fun gradePlank(
    landmarks: List<Landmark>,
    aspect: Float = 1f,
    tol: PlankTolerances = PlankTolerances(),
    target: PlankTarget? = null,
): PlankGrade {
    val m = plankMetrics(landmarks, aspect, tol.minVisibility, tol.offFrameMinVisibility, tol.offFrameMargin)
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
