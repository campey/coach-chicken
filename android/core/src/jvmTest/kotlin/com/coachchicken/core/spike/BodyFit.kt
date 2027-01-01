package com.coachchicken.core.spike

import com.coachchicken.core.*

/**
 * Spike 2 (issue #16): the limbs of a held plank fitted together. Upper arms, forearms, thighs, shins and feet (10 directions) and the
 * floor's height, so that in the least-squares sense:
 * - each seen segment points where the detector saw it ([wData]; arms always, legs where their ends are trusted);
 * - both front contacts (elbows, or wrists in a high plank) and both balls of the feet rest on that one floor ([wFloor], per metre);
 * - last frame's solution ([wTime]); a straight knee and the rule's foot where the leg isn't seen ([wPrior]).
 * The torso stays as drawn; the skeleton's own bone lengths, read off the drawn body.
 */
class BodyFit(private val rig: CharacterRig, val wData: Double = 1.0, val wFloor: Double = 5.0, val wTime: Double = 0.5, val wPrior: Double = 0.3,
    val wAnchor: Double = System.getenv("W_ANCHOR")?.toDouble() ?: 20.0, val anchor: Double = System.getenv("ANCHOR")?.toDouble() ?: 0.8) {
    private var last: DoubleArray? = null
    val deviation = ArrayList<Double>()

    private val chains = listOf("L", "R").flatMap { s ->
        listOf(listOf("SHOULDER", "ELBOW", "WRIST"), listOf("HIP", "KNEE", "ANKLE", "TOE")).map { c -> c.map { HumanJoint.valueOf("${s}_$it") } }
    }
    private val segs = chains.flatMap { c -> c.zipWithNext() } // 10 segments, 2 per arm then 3 per leg, left then right

    fun fix(held: Map<HumanJoint, Vec3>, bad: Set<HumanJoint>, poseOf: (Map<HumanJoint, Vec3>) -> CharacterPose): Map<HumanJoint, Vec3> {
        val d = rig.drawnJoints(poseOf(held))
        if (segs.any { (a, b) -> d[a] == null || d[b] == null || held[a] == null || held[b] == null }) return held
        val elbowFloor = minOf(d.getValue(HumanJoint.L_ELBOW).y, d.getValue(HumanJoint.R_ELBOW).y) - PLANK_ELBOW_HEIGHT
        val wristFloor = minOf(d.getValue(HumanJoint.L_WRIST).y, d.getValue(HumanJoint.R_WRIST).y) - PLANK_WRIST_HEIGHT
        val high = wristFloor < elbowFloor - 0.03 // the wrists carry the plank
        val lens = segs.map { (a, b) -> (d.getValue(b) - d.getValue(a)).length }
        val seenDir = segs.map { (a, b) -> (held.getValue(b) - held.getValue(a)).normalized() }
        val seen = segs.map { (a, b) -> a !in bad && b !in bad }
        val prev = last
        val x0 = prev ?: (DoubleArray(30) { seenDir[it / 3].c(it % 3) } + minOf(elbowFloor, wristFloor))
        val x = gaussNewton(x0) { x ->
            val dir = List(10) { Vec3(x[3 * it], x[3 * it + 1], x[3 * it + 2]) }
            val floor = x[30]
            fun end(seg0: Int, n: Int, start: HumanJoint): List<Vec3> { var p = d.getValue(start); return List(n) { i -> p = p + dir[seg0 + i] * lens[seg0 + i]; p } }
            val r = ArrayList<Double>()
            for (u in dir) r += 10 * (u.length - 1)
            for (i in 0 until 10) if (seen[i]) { val e = dir[i] - seenDir[i]; r += wData * e.x; r += wData * e.y; r += wData * e.z }
            for ((k, side) in listOf(0, 5).withIndex()) {
                val arm = end(side, 2, if (k == 0) HumanJoint.L_SHOULDER else HumanJoint.R_SHOULDER)
                val leg = end(side + 2, 3, if (k == 0) HumanJoint.L_HIP else HumanJoint.R_HIP)
                r += wFloor * (if (high) arm[1].y - PLANK_WRIST_HEIGHT - floor else arm[0].y - PLANK_ELBOW_HEIGHT - floor)
                r += wFloor * (leg[2].y - rig.floorHeight - floor)
                if (!seen[side + 3]) { val e = dir[side + 3] - dir[side + 2]; r += wPrior * e.x; r += wPrior * e.y; r += wPrior * e.z }
                if (!seen[side + 4]) { val e = dir[side + 4] - seenDir[side + 4]; r += wPrior * e.x; r += wPrior * e.y; r += wPrior * e.z }
            }
            // the floor anchored to the body: the shoulders no nearer it than the arms allow (one-sided)
            val reach = if (high) lens[0] + lens[1] else lens[0]
            for (sh in listOf(HumanJoint.L_SHOULDER, HumanJoint.R_SHOULDER)) r += wAnchor * maxOf(0.0, anchor * reach - (d.getValue(sh).y - floor))
            if (prev != null) for (k in 0 until 30) r += wTime * (x[k] - prev[k])
            r.toDoubleArray()
        }
        last = x
        val dirs = List(10) { Vec3(x[3 * it], x[3 * it + 1], x[3 * it + 2]).normalized() }
        val out = LinkedHashMap(held)
        for ((i, s) in segs.withIndex()) {
            val (a, b) = s
            out[b] = out.getValue(a) + dirs[i] * (held.getValue(b) - held.getValue(a)).length
            if (seen[i]) deviation += Math.toDegrees(kotlin.math.acos((dirs[i] dot seenDir[i]).coerceIn(-1.0, 1.0)))
        }
        for ((side, s) in listOf(0 to "L", 5 to "R")) {
            val heel = HumanJoint.valueOf("${s}_HEEL"); val ankle = HumanJoint.valueOf("${s}_ANKLE")
            held[heel]?.let { h -> out[heel] = out.getValue(ankle) + Quat.fromTo(seenDir[side + 4], dirs[side + 4]).rotate(h - held.getValue(ankle)) }
        }
        return out
    }
}

private fun Vec3.c(i: Int) = when (i) { 0 -> x; 1 -> y; else -> z }
