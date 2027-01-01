package com.coachchicken.core.replay

import com.coachchicken.core.CharacterDriver
import com.coachchicken.core.CharacterPose
import com.coachchicken.core.Landmark
import com.coachchicken.core.jointsFromWorldLandmarks
import com.coachchicken.core.unreliableJoints
import com.coachchicken.core.CharacterRig
import com.coachchicken.core.HumanJoint
import com.coachchicken.core.PLANK_ELBOW_HEIGHT
import com.coachchicken.core.PLANK_KNEE_HEIGHT
import com.coachchicken.core.PLANK_WRIST_HEIGHT
import com.coachchicken.core.PoseIdx
import com.coachchicken.core.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil

/** A metric over frames: how many, the median, the 90th percentile, and the share of frames over the metric's threshold. */
data class Summary(val n: Int, val median: Double, val p90: Double, val overShare: Double) {
    companion object {
        fun of(values: List<Double>, threshold: Double): Summary {
            if (values.isEmpty()) return Summary(0, 0.0, 0.0, 0.0)
            val s = values.sorted()
            fun q(p: Double) = s[(ceil(p * s.size).toInt() - 1).coerceIn(0, s.size - 1)]
            return Summary(s.size, q(0.5), q(0.9), s.count { it > threshold }.toDouble() / s.size)
        }
    }
}

/** How the drawn body went wrong over a log's planking frames of one plank type (see [replayBody] for each measure). */
data class BodyScores(
    val frames: Int,
    val unposed: Double,
    val floatingCm: Summary,
    /** Null when the log has no heels (v3 and older). */
    val rollDeg: Summary?,
    val contactGapCm: Summary,
    val jitterCm: Summary,
)

/** The thresholds behind each [Summary.overShare]: floating 5 cm, contact gap 3 cm, foot roll 10°, jitter 2 cm per frame. */
const val FLOATING_OVER_CM = 5.0
const val CONTACT_GAP_OVER_CM = 3.0
const val ROLL_OVER_DEG = 10.0
const val JITTER_OVER_CM = 2.0

/**
 * Replays [log] through [CharacterDriver] with [rig], as the app poses the 3D body (its detector, the front camera, screen-up from
 * the log's VIEW lines, planking from the grade), and measures each PLANKING frame the driver poses, in the rig's space (m, y up):
 * - **floating**: how far the lower drawn toe (knee, in a knee plank) is from the floor the front contacts rest on: |(toe − the rig's
 *   floor height) − (the lower front contact − its prop height)|, cm. The front contacts are the wrists in a high plank, else the
 *   elbows ([PLANK_WRIST_HEIGHT], [PLANK_ELBOW_HEIGHT], [PLANK_KNEE_HEIGHT]).
 * - **contact gap**: the two front contacts' height difference (one elbow or hand off the floor), cm.
 * - **foot roll**: per foot with a seen heel, the angle about the drawn ankle-to-toe line between the drawn foot's up (the foot
 *   node's turn of its rest up) and the seen one (ankle minus heel), degrees.
 * - **jitter**: how far the drawn shoulders' and hips' midpoints moved since the previous posed planking frame, averaged, cm.
 * - **unposed**: the share of planking frames the driver returned no pose for.
 * Keyed by plank type (`forearm`, `high`, `knee`, `high-knee`, `-` for none) and `all`; a type with no planking frames is left out.
 */
/**
 * Whether [f] is fed to the driver as planking, as the app does (PoseScene): any OK or PERFECT frame that isn't free posing, the
 * READY frames before the plank included. The driver learns its held ground from the first [com.coachchicken.core.PLANK_SEAT_FRAMES]
 * of these, so the replay must seat where the app does.
 */
fun drivesAsPlanking(f: LogFrame): Boolean = f.phase != "POSING" && f.grade in setOf("OK", "PERFECT")

fun replayBody(log: PoseLogFile, rig: CharacterRig, configure: (CharacterDriver) -> Unit = {}): Map<String, BodyScores> {
    class Acc { var frames = 0; var unposed = 0; val floating = ArrayList<Double>(); val roll = ArrayList<Double>(); val gap = ArrayList<Double>(); val jitter = ArrayList<Double>() }
    val accs = LinkedHashMap<String, Acc>()
    val driver = CharacterDriver(rig).also { it.detector = log.detector; configure(it) }
    var last: Pair<Vec3, Vec3>? = null
    for (f in log.frames) {
        val planking = f.phase == "PLANKING"
        val pose = driver.pose(f.landmarks, f.screenUp, log.front, planking = drivesAsPlanking(f), aspect = f.aspect)
        if (!planking) { last = null; continue }
        val type = f.type ?: "-"
        val here = listOf(accs.getOrPut(type) { Acc() }, accs.getOrPut("all") { Acc() })
        here.forEach { it.frames++ }
        if (pose == null) { here.forEach { it.unposed++ }; last = null; continue }
        val d = rig.drawnJoints(pose)
        fun y(j: HumanJoint) = d[j]?.y
        val high = type == "high" || type == "high-knee"
        val (lf, rf, prop) = if (high) Triple(HumanJoint.L_WRIST, HumanJoint.R_WRIST, PLANK_WRIST_HEIGHT) else Triple(HumanJoint.L_ELBOW, HumanJoint.R_ELBOW, PLANK_ELBOW_HEIGHT)
        val front = listOfNotNull(y(lf), y(rf))
        if (front.size == 2) {
            val floor = front.min() - prop
            val kneeling = type == "knee" || type == "high-knee"
            val base = if (kneeling) listOfNotNull(y(HumanJoint.L_KNEE), y(HumanJoint.R_KNEE)).minOrNull()?.minus(PLANK_KNEE_HEIGHT)
                else listOfNotNull(y(HumanJoint.L_TOE), y(HumanJoint.R_TOE)).minOrNull()?.minus(rig.floorHeight)
            base?.let { b -> here.forEach { it.floating += abs(b - floor) * 100 } }
            here.forEach { it.gap += abs(front[0] - front[1]) * 100 }
        }
        for (side in listOf("L", "R")) footRoll(rig, pose, d, f.landmarks, side, driver.legMinVisibility)?.let { r -> here.forEach { it.roll += r } }
        val sh = mid(d, HumanJoint.L_SHOULDER, HumanJoint.R_SHOULDER); val hp = mid(d, HumanJoint.L_HIP, HumanJoint.R_HIP)
        if (sh != null && hp != null) {
            last?.let { (ps, ph) -> here.forEach { it.jitter += ((sh - ps).length + (hp - ph).length) / 2 * 100 } }
            last = sh to hp
        } else last = null
    }
    val heels = log.frames.any { it.landmarks[PoseIdx.L_HEEL].world != null }
    return accs.mapValues { (_, a) ->
        BodyScores(a.frames, a.unposed.toDouble() / a.frames, Summary.of(a.floating, FLOATING_OVER_CM),
            if (heels) Summary.of(a.roll, ROLL_OVER_DEG) else null, Summary.of(a.gap, CONTACT_GAP_OVER_CM), Summary.of(a.jitter, JITTER_OVER_CM))
    }
}

private fun mid(d: Map<HumanJoint, Vec3>, a: HumanJoint, b: HumanJoint): Vec3? {
    val p = d[a] ?: return null; val q = d[b] ?: return null
    return Vec3.midpoint(p, q)
}

/**
 * The drawn foot's roll against the seen one, degrees (see [replayBody]); null where the app doesn't trust the heel
 * ([unreliableJoints], at the driver's cutoff). Each foot's roll is read in its own space, against its own knee-ankle-toe plane, so the seen foot (the
 * detector's world points) and the drawn one (the rig's nodes) need not be brought into one space.
 */
private fun footRoll(rig: CharacterRig, pose: CharacterPose, drawn: Map<HumanJoint, Vec3>, landmarks: List<Landmark>, side: String, minVisibility: Float): Double? {
    fun j(n: String) = HumanJoint.valueOf("${side}_$n")
    if (j("HEEL") in unreliableJoints(landmarks, minVisibility)) return null // the heels the driver trusts (0.1 for heavy)
    val seen = jointsFromWorldLandmarks(landmarks)
    val seenRoll = roll(seen[j("KNEE")], seen[j("ANKLE")], seen[j("TOE")], seen[j("ANKLE")]?.let { a -> seen[j("HEEL")]?.let { a - it } }) ?: return null
    val node = "CC_Base_${side}_Foot"
    val w = rig.nodeWorlds(pose)[node] ?: return null
    val (bq, _) = rig.bindWorld[node] ?: return null
    val u = bq.conjugate().rotate(Vec3(0.0, 1.0, 0.0)) // the rest pose's up, in the foot's own frame
    val drawnUp = Vec3(w[0] * u.x + w[4] * u.y + w[8] * u.z, w[1] * u.x + w[5] * u.y + w[9] * u.z, w[2] * u.x + w[6] * u.y + w[10] * u.z)
    val drawnRoll = roll(drawn[j("KNEE")], drawn[j("ANKLE")], drawn[j("TOE")], drawnUp) ?: return null
    var d = drawnRoll - seenRoll
    while (d > 180) d -= 360; while (d < -180) d += 360
    return abs(d)
}

/** [up]'s angle about the ankle-to-toe line from the knee-ankle-toe plane's normal, degrees; null where the points are missing or in line. */
private fun roll(knee: Vec3?, ankle: Vec3?, toe: Vec3?, up: Vec3?): Double? {
    if (knee == null || ankle == null || toe == null || up == null) return null
    val axis = (toe - ankle).normalized()
    val ref = ((knee - ankle) cross (toe - ankle)).perpendicularTo(axis)
    val u = up.perpendicularTo(axis)
    if (ref.length < 1e-6 || u.length < 1e-6) return null
    val r = ref.normalized(); val v = u.normalized()
    return Math.toDegrees(atan2((r cross v) dot axis, r dot v))
}

/** [scores] as a table, one row per plank type. */
fun formatScores(name: String, scores: Map<String, BodyScores>): String = buildString {
    append("$name\n")
    append(String.format("  %-10s %6s %8s %18s %24s %18s %12s\n", "type", "frames", "unposed", "floating cm (>5)", "foot roll ° (>10)    n", "contact gap cm", "jitter cm"))
    for ((type, s) in scores) {
        fun cm(x: Summary) = String.format("%5.1f %5.1f %3.0f%%", x.median, x.p90, x.overShare * 100)
        // a roll measured on no feet is not a score of 0
        val roll = s.rollDeg?.takeIf { it.n > 0 }?.let { String.format("%5.0f %5.0f %3.0f%% %5d", it.median, it.p90, it.overShare * 100, it.n) }
            ?: "n/a (n=${s.rollDeg?.n ?: 0})"
        append(String.format("  %-10s %6d %7.0f%% %18s %24s %18s %12s\n", type, s.frames, s.unposed * 100, cm(s.floatingCm), roll, cm(s.contactGapCm),
            String.format("%5.1f", s.jitterCm.median)))
    }
}
