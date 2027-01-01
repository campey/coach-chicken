package com.coachchicken.core.spike

import com.coachchicken.core.*

/**
 * Spike 1 (issue #16): the legs of a held plank fitted, not rebuilt by rule. For each leg, the thigh, shin and foot directions
 * (the drawn bones point exactly along them) that best explain, in the least-squares sense:
 * - the seen directions of the segments whose ends the detector is trusted on ([wData]);
 * - the drawn ball of the foot on the floor the front contacts rest on ([wFloor], per metre);
 * - last frame's solution ([wTime]: fixed memory of one frame);
 * - a straight knee and the rule's foot where nothing is seen ([wPrior]);
 * with the skeleton's own bone lengths, read off the drawn body.
 */
class LegFit(private val rig: CharacterRig, val wData: Double = 1.0, val wFloor: Double = 20.0, val wTime: Double = 0.5, val wPrior: Double = 0.3) {
    private val last = HashMap<String, DoubleArray>()
    /** Each seen segment's angle from where the detector saw it, degrees: how far the fit bent the seen legs. */
    val deviation = ArrayList<Double>()

    fun fix(held: Map<HumanJoint, Vec3>, bad: Set<HumanJoint>, poseOf: (Map<HumanJoint, Vec3>) -> CharacterPose): Map<HumanJoint, Vec3> {
        val d = rig.drawnJoints(poseOf(held))
        val front = listOfNotNull(
            listOfNotNull(d[HumanJoint.L_ELBOW]?.y, d[HumanJoint.R_ELBOW]?.y).minOrNull()?.minus(PLANK_ELBOW_HEIGHT),
            listOfNotNull(d[HumanJoint.L_WRIST]?.y, d[HumanJoint.R_WRIST]?.y).minOrNull()?.minus(PLANK_WRIST_HEIGHT),
        ).minOrNull() ?: return held
        val toeTarget = front + rig.floorHeight
        val out = LinkedHashMap(held)
        for (s in listOf("L", "R")) {
            fun j(n: String) = HumanJoint.valueOf("${s}_$n")
            val hipD = d[j("HIP")] ?: continue
            val lens = listOf("HIP" to "KNEE", "KNEE" to "ANKLE", "ANKLE" to "TOE").map { (a, b) -> (d.getValue(j(b)) - d.getValue(j(a))).length }
            val heldDirs = listOf("HIP" to "KNEE", "KNEE" to "ANKLE", "ANKLE" to "TOE").map { (a, b) -> (held.getValue(j(b)) - held.getValue(j(a))).normalized() }
            val seen = listOf("HIP" to "KNEE", "KNEE" to "ANKLE", "ANKLE" to "TOE").map { (a, b) -> j(a) !in bad && j(b) !in bad }
            val x0 = last[s] ?: DoubleArray(9) { heldDirs[it / 3].c(it % 3) }
            val prev = last[s]
            val x = gaussNewton(x0) { x ->
                val dir = List(3) { Vec3(x[3 * it], x[3 * it + 1], x[3 * it + 2]) }
                val r = ArrayList<Double>()
                for (i in 0..2) { val u = dir[i]; r += 10 * (u.length - 1) }
                for (i in 0..2) if (seen[i]) { val e = dir[i] - heldDirs[i]; r += wData * e.x; r += wData * e.y; r += wData * e.z }
                val toe = hipD + dir[0] * lens[0] + dir[1] * lens[1] + dir[2] * lens[2]
                r += wFloor * (toe.y - toeTarget)
                if (prev != null) for (k in 0..8) r += wTime * (x[k] - prev[k])
                if (!seen[1]) { val e = dir[1] - dir[0]; r += wPrior * e.x; r += wPrior * e.y; r += wPrior * e.z }
                if (!seen[2]) { val e = dir[2] - heldDirs[2]; r += wPrior * e.x; r += wPrior * e.y; r += wPrior * e.z }
                r.toDoubleArray()
            }
            last[s] = x
            val dirs = List(3) { Vec3(x[3 * it], x[3 * it + 1], x[3 * it + 2]).normalized() }
            val heldLens = listOf("HIP" to "KNEE", "KNEE" to "ANKLE", "ANKLE" to "TOE").map { (a, b) -> (held.getValue(j(b)) - held.getValue(j(a))).length }
            val knee = held.getValue(j("HIP")) + dirs[0] * heldLens[0]; val ankle = knee + dirs[1] * heldLens[1]; val toe = ankle + dirs[2] * heldLens[2]
            out[j("KNEE")] = knee; out[j("ANKLE")] = ankle; out[j("TOE")] = toe
            // the heel turns with the foot, so its roll about the foot is kept
            held[j("HEEL")]?.let { h -> out[j("HEEL")] = ankle + Quat.fromTo(heldDirs[2], dirs[2]).rotate(h - held.getValue(j("ANKLE"))) }
            for (i in 0..2) if (seen[i]) { deviation += Math.toDegrees(kotlin.math.acos((dirs[i] dot heldDirs[i]).coerceIn(-1.0, 1.0))) }
        }
        return out
    }
}

private fun Vec3.c(i: Int) = when (i) { 0 -> x; 1 -> y; else -> z }
