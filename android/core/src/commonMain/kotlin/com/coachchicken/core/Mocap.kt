package com.coachchicken.core

import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Cleaning up the detector's points before they drive the 3D character (issue #14): a Gaussian transition model per joint
 * ([PoseFilter]) against the jitter and the outliers (a cat in front of the camera), and the missing joints guessed from the
 * ones seen ([LimbCompletion]): feet out of the picture, mostly. Works in any space: picture coordinates (x times the aspect,
 * so both axes are in picture heights) or the detector's world metres.
 */

/** Tuning for [PoseFilter]. Units are those of the points (picture heights, or metres) and seconds. */
data class PoseFilterParams(
    /** How far a reading strays from where the joint is, typically (its noise), for a fully visible joint. */
    val measurementSigma: Double = 0.02,
    /** How hard a joint can accelerate, typically (the model's freedom to change speed). */
    val accelSigma: Double = 1.5,
    /** A reading further than this many standard deviations from the prediction is an outlier and ignored. */
    val gate: Double = 3.5,
    /** While a joint is unseen or rejected its speed is multiplied by this per second (it coasts to a stop, not off the screen). */
    val coastDecayPerSecond: Double = 0.05,
    /**
     * Seen side on, the detector often swaps a left joint for its right twin (they overlap); a swap looks like a jump no motion
     * explains. When the swapped pairing sits closer to where the two joints are expected, the labels are swapped back first.
     */
    val untangleSides: Boolean = true,
)

/** The left and right twins among MediaPipe's landmarks, for [PoseFilterParams.untangleSides]. */
val SIDE_PAIRS: List<Pair<Int, Int>> = listOf(
    PoseIdx.L_SHOULDER to PoseIdx.R_SHOULDER, PoseIdx.L_ELBOW to PoseIdx.R_ELBOW, PoseIdx.L_WRIST to PoseIdx.R_WRIST,
    PoseIdx.L_HIP to PoseIdx.R_HIP, PoseIdx.L_KNEE to PoseIdx.R_KNEE, PoseIdx.L_ANKLE to PoseIdx.R_ANKLE,
    PoseIdx.L_FOOT_INDEX to PoseIdx.R_FOOT_INDEX, PoseIdx.L_EAR to PoseIdx.R_EAR,
)

/** One joint after filtering: where it is, and how sure (its standard deviation, in the points' units). */
data class FilteredPoint(val position: Vec3, val sigma: Double, val measured: Boolean)

/**
 * A constant-velocity Kalman filter per joint, the same on every axis: each joint is expected to carry on at its speed, give or
 * take [PoseFilterParams.accelSigma]; each reading is weighed against that by its noise (larger for a less visible joint). A
 * reading too unlikely under the model ([PoseFilterParams.gate]) is ignored; the joint's uncertainty grows while it isn't
 * updated, so the gate widens and a joint that really moved is picked up again within a second or so. Causal: no delay.
 */
class PoseFilter(private val params: PoseFilterParams = PoseFilterParams()) {
    private class State(var p: Vec3, var v: Vec3, var pp: Double, var pv: Double, var vv: Double, var lastMs: Long)
    private val joints = HashMap<Int, State>()

    /** Readings this frame, by landmark index: a position and a weight 0..1 (visibility); null or absent when not seen. */
    fun update(tMs: Long, rawReadings: Map<Int, Pair<Vec3, Double>?>): Map<Int, FilteredPoint> {
        val out = HashMap<Int, FilteredPoint>()
        val readings = if (params.untangleSides) untangle(tMs, rawReadings) else rawReadings
        val r0 = params.measurementSigma * params.measurementSigma
        for (i in joints.keys + readings.keys) {
            val reading = readings[i]
            val s = joints[i]
            if (s == null) {
                if (reading != null) joints[i] = State(reading.first, Vec3.ZERO, r0, 0.0, 1.0, tMs).also {
                    out[i] = FilteredPoint(it.p, params.measurementSigma, true)
                }
                continue
            }
            // predict
            val dt = ((tMs - s.lastMs) / 1000.0).coerceIn(0.0, 2.0)
            s.lastMs = tMs
            val q = params.accelSigma * params.accelSigma
            s.p = s.p + s.v * dt
            val pp = s.pp + 2 * dt * s.pv + dt * dt * s.vv + q * dt * dt * dt * dt / 4
            val pv = s.pv + dt * s.vv + q * dt * dt * dt / 2
            val vv = s.vv + q * dt * dt
            s.pp = pp; s.pv = pv; s.vv = vv
            var used = false
            if (reading != null) {
                val r = r0 / reading.second.coerceIn(0.05, 1.0)
                val sInn = s.pp + r
                val y = reading.first - s.p
                if (y.dot(y) / sInn <= params.gate * params.gate * 3) { // chi-square-like gate over up to 3 axes
                    val kp = s.pp / sInn; val kv = s.pv / sInn
                    s.p = s.p + y * kp
                    s.v = s.v + y * kv
                    val npp = (1 - kp) * s.pp; val npv = (1 - kp) * s.pv; val nvv = s.vv - kv * s.pv
                    s.pp = npp; s.pv = npv; s.vv = nvv
                    used = true
                }
            }
            if (!used) s.v = s.v * params.coastDecayPerSecond.pow(dt)
            out[i] = FilteredPoint(s.p, sqrt(s.pp), used)
        }
        return out
    }

    /** Where joint [i] is expected at [tMs] (its last estimate carried on at its speed), or null if never seen. */
    private fun predicted(i: Int, tMs: Long): Vec3? = joints[i]?.let { it.p + it.v * ((tMs - it.lastMs) / 1000.0).coerceIn(0.0, 2.0) }

    private fun untangle(tMs: Long, readings: Map<Int, Pair<Vec3, Double>?>): Map<Int, Pair<Vec3, Double>?> {
        val out = HashMap(readings)
        for ((l, r) in SIDE_PAIRS) {
            val a = readings[l] ?: continue; val b = readings[r] ?: continue
            val pl = predicted(l, tMs) ?: continue; val pr = predicted(r, tMs) ?: continue
            val straight = (a.first - pl).length + (b.first - pr).length
            val swapped = (a.first - pr).length + (b.first - pl).length
            if (swapped < straight * 0.7) { out[l] = b; out[r] = a }
        }
        return out
    }

    fun reset() = joints.clear()
}

/**
 * Guessing the joints the detector didn't see (out of the picture, mostly the feet) from the ones it did, like inverse kinematics
 * run backwards: each missing joint hangs off its parent at the limb's learned length, turned from the parent bone by the angle
 * last seen (or, never seen, carrying straight on, as legs do in a plank). Lengths are learned as running medians while both ends
 * are seen, so they fit the person, not a template; until then they come from [defaultRatios] times the torso.
 */
class LimbCompletion(
    /** Limb lengths as fractions of the shoulder-to-hip length, from an average body (until the person's own are seen). */
    private val defaultRatios: Map<Pair<Int, Int>, Double> = DEFAULT_RATIOS,
    /** How long a last-seen angle is trusted, ms; after that the straight-on guess is used. */
    private val memoryMs: Long = 4000,
) {
    private val lengths = HashMap<Pair<Int, Int>, ArrayDeque<Double>>()
    private val bend = HashMap<Pair<Int, Int>, Pair<Double, Long>>() // limb -> (signed angle from its parent bone, when seen)

    /**
     * [points] seen this frame (by landmark index; a missing key means not seen) -> the same plus guesses for the missing leg and
     * arm joints, flagged in the second map. Learns from what is seen.
     */
    fun complete(tMs: Long, points: Map<Int, Vec3>, learn: Boolean = true): Pair<Map<Int, Vec3>, Set<Int>> {
        val out = HashMap(points)
        val guessed = HashSet<Int>()
        for (side in 0..1) {
            val sho = if (side == 0) PoseIdx.L_SHOULDER else PoseIdx.R_SHOULDER
            val hip = if (side == 0) PoseIdx.L_HIP else PoseIdx.R_HIP
            val chain = if (side == 0) listOf(sho, hip, PoseIdx.L_KNEE, PoseIdx.L_ANKLE, PoseIdx.L_FOOT_INDEX)
            else listOf(sho, hip, PoseIdx.R_KNEE, PoseIdx.R_ANKLE, PoseIdx.R_FOOT_INDEX)
            val torso = out[sho]?.let { a -> out[hip]?.let { b -> (b - a).length } }
            for (k in 2 until chain.size) {
                val gp = chain[k - 2]; val parent = chain[k - 1]; val joint = chain[k]
                val limb = parent to joint
                val a = out[gp]; val b = out[parent]
                val seen = points[joint]
                if (a == null || b == null) continue
                val parentDir = (b - a).normalized()
                if (seen != null && points[parent] != null) {
                    if (learn) {
                        learn(limb, (seen - b).length)
                        bend[limb] = signedAngle(parentDir, (seen - b).normalized()) to tMs
                    }
                    continue
                }
                if (seen != null) continue
                val ratio = defaultRatios[limb]
                val len = median(limb) ?: (if (torso != null && ratio != null) torso * ratio else null) ?: continue
                val remembered = bend[limb]?.takeIf { tMs - it.second <= memoryMs }?.first
                val dir = if (remembered != null) rotateInPlane(parentDir, remembered) else defaultDirection(limb, parentDir)
                out[joint] = b + dir * len
                guessed += joint
            }
        }
        return out to guessed
    }

    private fun learn(limb: Pair<Int, Int>, len: Double) {
        val q = lengths.getOrPut(limb) { ArrayDeque() }
        q.addLast(len); while (q.size > 41) q.removeFirst()
    }

    private fun median(limb: Pair<Int, Int>): Double? = lengths[limb]?.takeIf { it.size >= 5 }?.sorted()?.let { it[it.size / 2] }

    /**
     * The guess with nothing remembered: carrying straight on from the parent bone (legs in a plank), except the foot, which turns
     * off the shin by [FOOT_BEND] towards the floor (whichever way is further down: y grows downwards in the picture and in the
     * detector's world).
     */
    private fun defaultDirection(limb: Pair<Int, Int>, parentDir: Vec3): Vec3 {
        if (limb.second != PoseIdx.L_FOOT_INDEX && limb.second != PoseIdx.R_FOOT_INDEX) return parentDir
        val a = rotateInPlane(parentDir, FOOT_BEND); val b = rotateInPlane(parentDir, -FOOT_BEND)
        return if (a.y >= b.y) a else b
    }

    companion object {
        /** Thigh, shin and foot (heel to toes, roughly) against the shoulder-to-hip length, for an average adult. */
        val DEFAULT_RATIOS: Map<Pair<Int, Int>, Double> = mapOf(
            (PoseIdx.L_HIP to PoseIdx.L_KNEE) to 0.85, (PoseIdx.R_HIP to PoseIdx.R_KNEE) to 0.85,
            (PoseIdx.L_KNEE to PoseIdx.L_ANKLE) to 0.82, (PoseIdx.R_KNEE to PoseIdx.R_ANKLE) to 0.82,
            (PoseIdx.L_ANKLE to PoseIdx.L_FOOT_INDEX) to 0.33, (PoseIdx.R_ANKLE to PoseIdx.R_FOOT_INDEX) to 0.33,
        )
        /** A planted foot points about 80 degrees off the shin, radians. */
        const val FOOT_BEND = 1.4
    }
}

/** The angle from [a] to [b] in the picture's plane (x, y), signed. */
internal fun signedAngle(a: Vec3, b: Vec3): Double = kotlin.math.atan2(a.x * b.y - a.y * b.x, a.x * b.x + a.y * b.y)

/** [d] turned by [angle] in the picture's plane (x, y); z carried along. */
internal fun rotateInPlane(d: Vec3, angle: Double): Vec3 {
    val c = kotlin.math.cos(angle); val s = kotlin.math.sin(angle)
    return Vec3(d.x * c - d.y * s, d.x * s + d.y * c, d.z)
}

/** Picture points: inside the frame (with a small margin) or treated as not seen: the detector's guesses beyond the edge. */
fun inPicture(x: Double, y: Double, margin: Double = 0.02): Boolean = x >= -margin && x <= 1 + margin && y >= -margin && y <= 1 + margin


/**
 * Whether a frame's points make a body at all: its limb lengths against this person's, learned as running medians from the
 * frames accepted. A cat in front of the camera, or a detector that has lost track, gives limbs of the wrong lengths in many
 * places at once, which a per-joint filter can't tell from movement. A rejected frame should be treated as not seen (hold the
 * last pose). Side-agnostic: left and right limbs share a length.
 */
class BodyCoherence(
    /** Reject when the median limb is off its learned length by more than this fraction. */
    private val tolerance: Double = 0.35,
    /** Frames to learn from before judging. */
    private val warmUp: Int = 8,
    /** How many recent frames (both limbs of a kind) the reference lengths come from. */
    private val window: Int = 120,
) {
    private val limbs = listOf(
        PoseIdx.L_SHOULDER to PoseIdx.L_HIP, PoseIdx.R_SHOULDER to PoseIdx.R_HIP, PoseIdx.L_SHOULDER to PoseIdx.L_ELBOW,
        PoseIdx.R_SHOULDER to PoseIdx.R_ELBOW, PoseIdx.L_ELBOW to PoseIdx.L_WRIST, PoseIdx.R_ELBOW to PoseIdx.R_WRIST,
        PoseIdx.L_HIP to PoseIdx.L_KNEE, PoseIdx.R_HIP to PoseIdx.R_KNEE,
    )
    /** Limb kinds (upper body, upper arm, forearm, thigh): left and right share one. */
    private fun kind(k: Int) = k / 2
    private val history = HashMap<Int, ArrayDeque<Double>>()
    private var accepted = 0

    /** The median relative error of this frame's limbs (0 = exactly this person's), or null if too few are seen to judge. */
    fun error(points: Map<Int, Vec3>): Double? {
        val errs = limbs.mapIndexedNotNull { k, (a, b) ->
            val pa = points[a] ?: return@mapIndexedNotNull null; val pb = points[b] ?: return@mapIndexedNotNull null
            val ref = history[kind(k)]?.takeIf { it.size >= 3 }?.sorted()?.let { it[it.size / 2] } ?: return@mapIndexedNotNull null
            kotlin.math.abs((pa - pb).length / ref - 1)
        }.sorted()
        return if (errs.size < 3) null else errs[errs.size / 2]
    }

    /**
     * True when [points] look like the same body. Learns from every frame, accepted or not: limbs foreshorten as the person moves
     * (standing up to a plank changes them), so the reference has to follow; a median over the last [window] frames still
     * ignores a few seconds of nonsense.
     */
    fun accept(points: Map<Int, Vec3>): Boolean {
        val e = error(points)
        val ok = accepted < warmUp || e == null || e <= tolerance
        accepted++
        limbs.forEachIndexed { k, (a, b) ->
            val pa = points[a] ?: return@forEachIndexed; val pb = points[b] ?: return@forEachIndexed
            val q = history.getOrPut(kind(k)) { ArrayDeque() }
            q.addLast((pa - pb).length); while (q.size > window) q.removeFirst()
        }
        return ok
    }
}
