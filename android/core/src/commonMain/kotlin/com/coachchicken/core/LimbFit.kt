package com.coachchicken.core

import kotlin.math.abs

/*
 * The limbs of a held plank fitted, not rebuilt by rule (issue #16). Chosen over fitting the legs alone or smoothing the joints'
 * paths by spikes scored with the replay (1 Jan 2027, branch 16-fit-spikes, the two fixture logs): floating went from 6.2 / 22.4 cm
 * (median / 90th percentile) to 0.4 / 0.6 with the feet at the picture's edge, 13.5 / 19.1 to 0.2 / 0.5 in the high plank, one
 * elbow off the floor from 2.9 / 6.6 to 0.6 / 1.1 cm, while the seen limbs moved 1-3 degrees (median) from where they were seen.
 *
 * Each drawn bone points exactly along its held joints' direction (checked: 0.00 degrees), with the skeleton's own lengths. So the
 * fit solves for directions, using the drawn body's lengths, shoulders and hips, and writes them back into the held joints.
 */

/** How strongly each segment keeps the direction it was seen in (the unit of the other weights). */
const val LIMB_FIT_DATA = 1.0
/**
 * How strongly the front contacts and the back ones are held to one floor, per metre. At 5 the spike left 2.2 / 4.5 cm floating with
 * the feet at the edge; at 20, 0.4 / 0.6, the seen limbs bending 3.0 degrees (median) where the legs were lost, 1.0 where all seen.
 */
const val LIMB_FIT_FLOOR = 20.0
/** How strongly last frame's solution is kept (a fixed memory of one frame): jitter 0.3-0.6 cm a frame, as before. */
const val LIMB_FIT_TIME = 0.5
/** How strongly an unseen knee is kept straight and an unseen foot as the rule guessed it. */
const val LIMB_FIT_PRIOR = 0.3
/** How strongly each direction is held to unit length. */
private const val LIMB_FIT_NORM = 10.0
/**
 * The floor anchored to the body: the shoulders no nearer it than this much of the arm that holds them up (the upper arm on the
 * forearms, the whole arm on the hands). Left free, the spike lifted the floor to the torso where the arms were badly seen (26 Dec
 * log, 36.99 s: 0.7 cm floating, the skeleton lying flat, chest down); anchored, the same frame is a plank at 1.3 cm.
 */
const val LIMB_FIT_ANCHOR = 0.8
/** How strongly the anchor pushes back, per metre it is passed. */
const val LIMB_FIT_ANCHOR_WEIGHT = 20.0
private const val LIMB_FIT_ITERATIONS = 8

/** Last frame's solution, the fit's memory ([fitPlankLimbs]). Clear it when the plank's contacts change. */
class LimbFitMemory {
    internal var dirs: List<Vec3>? = null
    internal var toes: List<Vec3>? = null
    fun clear() { dirs = null; toes = null }
}

/**
 * [held] (a held plank's joints, in the drawn body's axes) with the limbs fitted by Gauss–Newton least squares: the upper arms,
 * forearms, thighs and shins (directions) and each foot (a rigid turn: toe and heel together), with the floor's height, so that
 * - each segment whose ends are trusted (not in [unreliable]) points where it was seen, and a trusted heel stays where it was seen;
 * - both front contacts ([prop]) and both back ones ([base]: the balls of the feet or the knees) rest on one floor;
 * - the shoulders stay [LIMB_FIT_ANCHOR] of the arm above that floor or more;
 * - last frame's solution ([memory]) is kept; an unseen knee is straight and an unseen foot as the rule put it.
 * Lengths, shoulders and hips come from [drawn] (the skeleton as posed from [held]); [floorHeight] is the ball of the foot's joint
 * above the floor at rest. Returns [held] itself where a limb's joints are missing.
 */
fun fitPlankLimbs(
    held: Map<HumanJoint, Vec3>, unreliable: Set<HumanJoint>, drawn: Map<HumanJoint, Vec3>, floorHeight: Double, prop: Prop, base: Base,
    memory: LimbFitMemory,
): Map<HumanJoint, Vec3> {
    val sides = listOf("L", "R").map { s -> LimbSide(s) }
    if (sides.any { side -> side.chain.any { held[it] == null || drawn[it] == null } }) return held
    // per side: the shoulder and hip (fixed), the five lengths, the seen directions (upper arm, forearm, thigh, shin, toe), trust
    val shoulder = sides.map { drawn.getValue(it.shoulder) }; val hip = sides.map { drawn.getValue(it.hip) }
    fun len(m: Map<HumanJoint, Vec3>, a: HumanJoint, b: HumanJoint) = (m.getValue(b) - m.getValue(a)).length
    // a segment of no length has no direction to fit (and would put NaN in the memory for the rest of the plank)
    if (sides.any { s -> s.segments.any { (a, b) -> len(held, a, b) < 1e-9 || len(drawn, a, b) < 1e-9 } }) return held
    val lens = sides.map { s -> s.segments.map { (a, b) -> len(drawn, a, b) } }
    val seen = sides.map { s -> s.segments.map { (a, b) -> (held.getValue(b) - held.getValue(a)).normalized() } }
    val trusted = sides.map { s -> s.segments.map { (a, b) -> a !in unreliable && b !in unreliable } }
    val heel0 = sides.map { s -> held[s.heel]?.let { (it - held.getValue(s.ankle)).normalized() } }
    val heelTrusted = sides.map { s -> held[s.heel] != null && s.heel !in unreliable && s.ankle !in unreliable }

    val prevDirs = memory.dirs; val prevToes = memory.toes
    val dirs = Array(8) { i -> prevDirs?.get(i) ?: seen[i / 4][i % 4] }
    val turns = Array(2) { Quat.IDENTITY }
    val frontNow = sides.indices.minOf { k -> contactY(prop, shoulder[k], lens[k], dirs[4 * k], dirs[4 * k + 1]) - prop.height }
    var floor = frontNow
    val n = 31 // 8 directions x 3, 2 foot turns x 3, the floor

    repeat(LIMB_FIT_ITERATIONS) {
        // the normal equations built row by row, each row's few non-zero terms only (a row touches at most six of the 31)
        val a = Array(n) { DoubleArray(n) }; val b = DoubleArray(n); val g = DoubleArray(n); val nz = IntArray(n); var count: Int
        fun row(value: Double, fill: (DoubleArray) -> Unit) {
            fill(g); count = 0
            for (i in 0 until n) if (g[i] != 0.0) nz[count++] = i
            for (x in 0 until count) { val i = nz[x]; b[i] -= g[i] * value; for (y in 0 until count) { val j = nz[y]; a[i][j] += g[i] * g[j] } }
            for (x in 0 until count) g[nz[x]] = 0.0
        }
        fun p(i: Int, c: Int) = 3 * i + c
        fun f(k: Int, c: Int) = 24 + 3 * k + c
        // a foot direction's change with its small turn: d(v)/d(w) = -[v]x
        fun footRow(k: Int, v: Vec3, c: Int, w: Double, g: DoubleArray) {
            when (c) {
                0 -> { g[f(k, 1)] += w * v.z; g[f(k, 2)] -= w * v.y }
                1 -> { g[f(k, 0)] -= w * v.z; g[f(k, 2)] += w * v.x }
                else -> { g[f(k, 0)] += w * v.y; g[f(k, 1)] -= w * v.x }
            }
        }
        for (i in 0 until 8) {
            val u = dirs[i]; val l = u.length
            row(LIMB_FIT_NORM * (l - 1)) { g -> g[p(i, 0)] = LIMB_FIT_NORM * u.x / l; g[p(i, 1)] = LIMB_FIT_NORM * u.y / l; g[p(i, 2)] = LIMB_FIT_NORM * u.z / l }
            val side = i / 4; val seg = i % 4
            fun toward(target: Vec3, w: Double) { val e = u - target; for (c in 0..2) row(w * e.c(c)) { g -> g[p(i, c)] = w } }
            if (trusted[side][seg]) toward(seen[side][seg], LIMB_FIT_DATA)
            prevDirs?.let { toward(it[i], LIMB_FIT_TIME) }
        }
        for (k in 0..1) {
            val toe = turns[k].rotate(seen[k][4])
            fun footToward(v: Vec3, target: Vec3, w: Double) { val e = v - target; for (c in 0..2) row(w * e.c(c)) { g -> footRow(k, v, c, w, g) } }
            // the foot's seen pose is kept relative to the shin (the ankle's angle as seen): where the fit turns the shin, the foot's
            // targets turn with it. Held to the world instead, the foot rolled 5 degrees (median) against the leg on the 26 Dec log.
            val shinTurn = Quat.fromTo(seen[k][3], dirs[4 * k + 3].normalized())
            footToward(toe, shinTurn.rotate(seen[k][4]), if (trusted[k][4]) LIMB_FIT_DATA else LIMB_FIT_PRIOR)
            if (heelTrusted[k]) heel0[k]?.let { h -> footToward(turns[k].rotate(h), shinTurn.rotate(h), LIMB_FIT_DATA) }
            prevToes?.let { footToward(toe, it[k], LIMB_FIT_TIME) }
            // an unseen knee kept straight: the shin along the thigh
            if (!trusted[k][3]) { val e = dirs[4 * k + 3] - dirs[4 * k + 2]; for (c in 0..2) row(LIMB_FIT_PRIOR * e.c(c)) { g -> g[p(4 * k + 3, c)] = LIMB_FIT_PRIOR; g[p(4 * k + 2, c)] = -LIMB_FIT_PRIOR } }
            // the front contact on the floor
            val w = LIMB_FIT_FLOOR; val lu = lens[k][0]; val lf = lens[k][1]
            row(w * (contactY(prop, shoulder[k], lens[k], dirs[4 * k], dirs[4 * k + 1]) - prop.height - floor)) { g ->
                g[p(4 * k, 1)] = w * lu; if (prop == Prop.HANDS) g[p(4 * k + 1, 1)] = w * lf; g[30] = -w
            }
            // the back contact on the floor: the ball of the foot, or the knee
            val lt = lens[k][2]; val ls = lens[k][3]; val lfoot = lens[k][4]
            if (base == Base.KNEES) row(w * (hip[k].y + lt * dirs[4 * k + 2].y - PLANK_KNEE_HEIGHT - floor)) { g -> g[p(4 * k + 2, 1)] = w * lt; g[30] = -w }
            else row(w * (hip[k].y + lt * dirs[4 * k + 2].y + ls * dirs[4 * k + 3].y + lfoot * toe.y - floorHeight - floor)) { g ->
                g[p(4 * k + 2, 1)] = w * lt; g[p(4 * k + 3, 1)] = w * ls; footRow(k, toe, 1, w * lfoot, g); g[30] = -w
            }
            // the floor anchored: the shoulder no nearer it than the arm allows (one-sided)
            val reach = LIMB_FIT_ANCHOR * (if (prop == Prop.HANDS) lu + lf else lu)
            val gap = reach - (shoulder[k].y - floor)
            if (gap > 0) row(LIMB_FIT_ANCHOR_WEIGHT * gap) { g -> g[30] = LIMB_FIT_ANCHOR_WEIGHT }
        }
        for (i in 0 until n) a[i][i] += 1e-6
        val dx = solveLinear(a, b) ?: return@repeat
        for (i in 0 until 8) dirs[i] = dirs[i] + Vec3(dx[3 * i], dx[3 * i + 1], dx[3 * i + 2])
        for (k in 0..1) {
            val w = Vec3(dx[24 + 3 * k], dx[25 + 3 * k], dx[26 + 3 * k])
            if (w.length > 1e-12) turns[k] = (Quat.axisAngle(w.normalized(), w.length) * turns[k]).normalized()
        }
        floor += dx[30]
    }

    fun Vec3.finite() = x.isFinite() && y.isFinite() && z.isFinite()
    if (!floor.isFinite() || dirs.any { !it.finite() || it.length < 1e-9 } || turns.any { !(it.w.isFinite() && it.x.isFinite() && it.y.isFinite() && it.z.isFinite()) }) {
        memory.clear(); return held
    }
    val out = LinkedHashMap(held)
    val solved = dirs.map { it.normalized() }
    for ((k, s) in sides.withIndex()) {
        fun put(i: Int, a: HumanJoint, b: HumanJoint) { out[b] = out.getValue(a) + solved[4 * k + i] * len(held, a, b) }
        put(0, s.shoulder, s.elbow); put(1, s.elbow, s.wrist); put(2, s.hip, s.knee); put(3, s.knee, s.ankle)
        out[s.toe] = out.getValue(s.ankle) + turns[k].rotate(seen[k][4]) * len(held, s.ankle, s.toe)
        held[s.heel]?.let { h -> out[s.heel] = out.getValue(s.ankle) + turns[k].rotate(h - held.getValue(s.ankle)) }
    }
    memory.dirs = solved; memory.toes = sides.indices.map { turns[it].rotate(seen[it][4]) }
    return out
}

/** One side's joints for the fit: shoulder to wrist, hip to the ball of the foot, and the heel. */
private class LimbSide(private val s: String) {
    private fun j(n: String) = HumanJoint.valueOf("${s}_$n")
    val shoulder = j("SHOULDER"); val elbow = j("ELBOW"); val wrist = j("WRIST")
    val hip = j("HIP"); val knee = j("KNEE"); val ankle = j("ANKLE"); val toe = j("TOE"); val heel = j("HEEL")
    val chain = listOf(shoulder, elbow, wrist, hip, knee, ankle, toe)
    /** Upper arm, forearm, thigh, shin, foot. */
    val segments = listOf(shoulder to elbow, elbow to wrist, hip to knee, knee to ankle, ankle to toe)
}

/** The height of a front contact: the elbow on the forearms, the wrist on the hands. */
private fun contactY(prop: Prop, shoulder: Vec3, lens: List<Double>, upper: Vec3, fore: Vec3): Double =
    shoulder.y + lens[0] * upper.y + if (prop == Prop.HANDS) lens[1] * fore.y else 0.0

private fun Vec3.c(i: Int) = when (i) { 0 -> x; 1 -> y; else -> z }

/** a x = b by Gaussian elimination with partial pivoting; null if singular. */
internal fun solveLinear(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
    val n = b.size; val m = Array(n) { i -> a[i].copyOf() + b[i] }
    for (c in 0 until n) {
        var p = c
        for (r in c + 1 until n) if (abs(m[r][c]) > abs(m[p][c])) p = r
        if (abs(m[p][c]) < 1e-12) return null
        val t = m[p]; m[p] = m[c]; m[c] = t
        for (r in c + 1 until n) { val q = m[r][c] / m[c][c]; if (q != 0.0) for (k in c..n) m[r][k] -= q * m[c][k] }
    }
    val x = DoubleArray(n)
    for (r in n - 1 downTo 0) { var s = m[r][n]; for (k in r + 1 until n) s -= m[r][k] * x[k]; x[r] = s / m[r][r] }
    return x
}

