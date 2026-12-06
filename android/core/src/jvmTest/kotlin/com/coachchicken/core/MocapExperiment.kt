package com.coachchicken.core

import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.test.Test

/**
 * A development tool, not a check (issue #14): runs a real pose log through the clean-up ([PoseFilter], [LimbCompletion]) and
 * writes what each method makes of it, for plots and renders. Runs only when asked; the logs are people's, never committed:
 *
 *     POSE_LOG=<a pose log> MOCAP_OUT=<dir> gradle :core:jvmTest --tests '*MocapExperiment*' --rerun-tasks
 */
class MocapExperiment {
    private val joints = listOf("nose", "lsho", "rsho", "lelb", "relb", "lwri", "rwri", "lhip", "rhip", "lkne", "rkne", "lank", "rank", "lear", "rear")
    private val index = mapOf(
        "nose" to PoseIdx.NOSE, "lsho" to PoseIdx.L_SHOULDER, "rsho" to PoseIdx.R_SHOULDER, "lelb" to PoseIdx.L_ELBOW, "relb" to PoseIdx.R_ELBOW,
        "lwri" to PoseIdx.L_WRIST, "rwri" to PoseIdx.R_WRIST, "lhip" to PoseIdx.L_HIP, "rhip" to PoseIdx.R_HIP, "lkne" to PoseIdx.L_KNEE,
        "rkne" to PoseIdx.R_KNEE, "lank" to PoseIdx.L_ANKLE, "rank" to PoseIdx.R_ANKLE, "lear" to PoseIdx.L_EAR, "rear" to PoseIdx.R_EAR,
    )

    private class Row(val t: Long, val phase: String, val grade: String, val raw: Map<Int, Vec3>, val rawAll: Map<Int, Vec3>)

    private fun load(path: String): Pair<List<Row>, Double> {
        var header: List<String>? = null
        val rows = ArrayList<Row>()
        var aspect = 4.0 / 3
        for (line in File(path).readLines()) {
            val l = line.trim()
            if (l.startsWith("t_ms,")) { header = l.split(','); continue }
            val h = header ?: continue
            if (l.isEmpty() || l.startsWith("#")) continue
            val p = l.split(',')
            if (p.size != h.size || p[0].toLongOrNull() == null) continue
            aspect = p[h.indexOf("aspect")].toDoubleOrNull() ?: aspect
            val inside = HashMap<Int, Vec3>(); val all = HashMap<Int, Vec3>()
            for (j in joints) {
                val x = p.getOrNull(h.indexOf("${j}_x"))?.toDoubleOrNull() ?: continue
                val y = p.getOrNull(h.indexOf("${j}_y"))?.toDoubleOrNull() ?: continue
                val v = Vec3(x * aspect, y, 0.0)
                all[index.getValue(j)] = v
                if (inPicture(x, y)) inside[index.getValue(j)] = v
            }
            rows += Row(p[0].toLong(), p[1], p[2], inside, all)
        }
        return rows to aspect
    }

    /** The offline reference: a Gaussian-weighted average over time (looks ahead, so it can't run live), of in-picture points. */
    private fun gaussian(rows: List<Row>, sigmaMs: Double): List<Map<Int, Vec3>> = rows.map { r ->
        val out = HashMap<Int, Vec3>()
        for (i in index.values) {
            var w = 0.0; var acc = Vec3.ZERO
            for (o in rows) {
                val dt = (o.t - r.t).toDouble()
                if (abs(dt) > 3 * sigmaMs) continue
                val p = o.raw[i] ?: continue
                val k = exp(-dt * dt / (2 * sigmaMs * sigmaMs)); w += k; acc = acc + p * k
            }
            if (w > 0.2) out[i] = acc * (1 / w)
        }
        out
    }

    /** Which frames the pipeline believes: coherent, and (with [holdInPlank]) not a non-plank blip inside a held plank. */
    private fun trusted(rows: List<Row>, coherence: Double?, holdInPlank: Boolean): List<Boolean> {
        val body = coherence?.let { BodyCoherence(it) }
        return rows.map { r ->
            val coherent = body == null || body.accept(r.raw)
            // the session holds the plank through a few bad frames (its grace); so does the character: a blip is not seen
            coherent && !(holdInPlank && r.phase == "PLANKING" && r.grade != "PERFECT" && r.grade != "OK")
        }
    }

    private fun filtered(rows: List<Row>, params: PoseFilterParams, coherence: Double? = null, holdInPlank: Boolean = false): List<Map<Int, FilteredPoint>> {
        val f = PoseFilter(params)
        val ok = trusted(rows, coherence, holdInPlank)
        return rows.mapIndexed { k, r -> f.update(r.t, (if (ok[k]) r.raw else emptyMap()).mapValues { (_, v) -> v to 1.0 }) }
    }

    /** Jitter while the plank is held: the mean size of the second difference (how much the motion changes per step). */
    private fun jitter(rows: List<Row>, track: List<Map<Int, Vec3>>, ids: List<Int>): Double {
        var sum = 0.0; var n = 0
        for (k in 1 until rows.size - 1) {
            if (rows[k - 1].phase != "PLANKING" || rows[k + 1].phase != "PLANKING") continue
            if (rows[k].t in 34500L..40500L) continue // the cat: judged separately
            for (i in ids) {
                val a = track[k - 1][i] ?: continue; val b = track[k][i] ?: continue; val c = track[k + 1][i] ?: continue
                sum += (a - b * 2.0 + c).length; n++
            }
        }
        return sum / n
    }

    /** How far the trunk wanders while the cat is in the way (35.2-39.0 s), from where it was just before (the plank was held). */
    private fun catWander(rows: List<Row>, track: List<Map<Int, Vec3>>, ids: List<Int>): Double {
        var worst = 0.0
        for (i in ids) {
            val before = rows.indices.filter { rows[it].t in 31000L..35000L }.mapNotNull { track[it][i] }
            if (before.isEmpty()) continue
            val ref = before.reduce { a, b -> a + b } * (1.0 / before.size)
            for (k in rows.indices) if (rows[k].t in 35200L..39000L) track[k][i]?.let { worst = maxOf(worst, (it - ref).length) }
        }
        return worst
    }

    /** Mean distance from the offline reference (outside the cat): noise and delay together. */
    private fun errVs(rows: List<Row>, track: List<Map<Int, Vec3>>, ref: List<Map<Int, Vec3>>, ids: List<Int>): Double {
        var e = 0.0; var n = 0
        for (k in rows.indices) {
            if (rows[k].t in 34500L..40500L) continue
            for (i in ids) {
                val a = track[k][i] ?: continue; val b = ref[k][i] ?: continue
                // side-agnostic: a left joint matches whichever of the reference's pair is closer (the reference averages swaps)
                val twin = SIDE_PAIRS.firstNotNullOfOrNull { (l, r) -> if (l == i) r else if (r == i) l else null }
                val alt = twin?.let { ref[k][it] }
                e += minOf((a - b).length, alt?.let { (a - it).length } ?: Double.MAX_VALUE); n++
            }
        }
        return e / n
    }

    /** The delay that best lines the filtered hip height up with the offline reference's (ms; positive = late). */
    private fun lag(rows: List<Row>, track: List<Map<Int, Vec3>>, ref: List<Map<Int, Vec3>>): Int {
        val i = PoseIdx.L_HIP
        var best = 0; var bestErr = Double.MAX_VALUE
        for (shift in 0..3) {
            var e = 0.0; var n = 0
            for (k in shift until rows.size) {
                if (rows[k].t in 34500L..40500L) continue
                val a = track[k][i] ?: continue; val b = ref[k - shift][i] ?: continue
                e += (a - b).length; n++
            }
            if (n > 0 && e / n < bestErr) { bestErr = e / n; best = shift }
        }
        return best * 250 // the log's rows are a quarter of a second apart
    }

    @Test fun run() {
        val path = System.getenv("POSE_LOG") ?: return
        val out = File(System.getenv("MOCAP_OUT") ?: return).also { it.mkdirs() }
        val (rows, aspect) = load(path)
        val trunk = listOf(PoseIdx.L_SHOULDER, PoseIdx.L_HIP, PoseIdx.L_KNEE, PoseIdx.NOSE)
        val rawTrack = rows.map { it.raw }
        val reference = gaussian(rows, 300.0)
        val report = StringBuilder("method,jitter,cat_wander,err_vs_offline,lag_ms\n")
        fun score(name: String, t: List<Map<Int, Vec3>>) {
            report.append("$name,${"%.4f".format(jitter(rows, t, trunk))},${"%.3f".format(catWander(rows, t, trunk))},${"%.4f".format(errVs(rows, t, reference, trunk))},${lag(rows, t, reference)}\n")
        }
        score("raw", rawTrack)
        score("gaussian_offline_300ms", reference)
        val sweep = ArrayList<PoseFilterParams>()
        for (untangle in listOf(false, true)) for (r in listOf(0.02, 0.03, 0.05)) for (a in listOf(0.1, 0.25, 0.5, 1.5)) for (g in listOf(3.5, 6.0))
            sweep += PoseFilterParams(measurementSigma = r, accelSigma = a, gate = g, untangleSides = untangle)
        for (tol in listOf(0.2, 0.3, 0.45)) for (p in listOf(PoseFilterParams(measurementSigma = 0.05, accelSigma = 0.25), PoseFilterParams(measurementSigma = 0.03, accelSigma = 0.5)))
            score("coherent${tol}_kalman_r${p.measurementSigma}_a${p.accelSigma}_untangle", filtered(rows, p, tol).map { m -> m.mapValues { it.value.position } })
        for (p in listOf(PoseFilterParams(measurementSigma = 0.05, accelSigma = 0.25)))
            score("hold+coherent0.3_kalman_r${p.measurementSigma}_a${p.accelSigma}_untangle", filtered(rows, p, 0.3, holdInPlank = true).map { m -> m.mapValues { it.value.position } })
        // how many frames each tolerance drops, inside and outside the cat
        for (tol in listOf(0.2, 0.3, 0.45)) {
            val b = BodyCoherence(tol)
            val dropped = rows.filter { !b.accept(it.raw) }.map { it.t }
            report.append("# coherence $tol drops ${dropped.count { it in 35200L..39000L }} of ${rows.count { it.t in 35200L..39000L }} cat frames and ${dropped.count { it !in 35200L..39000L }} of ${rows.count { it.t !in 35200L..39000L }} others\n")
        }
        for (p in sweep) score("kalman_r${p.measurementSigma}_a${p.accelSigma}_g${p.gate}${if (p.untangleSides) "_untangle" else ""}", filtered(rows, p).map { m -> m.mapValues { it.value.position } })

        // the tracks (default filter) for plotting: raw, offline Gaussian, Kalman, Kalman + completion
        val chosen = filtered(rows, PoseFilterParams(measurementSigma = 0.05, accelSigma = 0.25), coherence = 0.3, holdInPlank = true) // the best mix above
        val believed = trusted(rows, 0.3, holdInPlank = true)
        val completion = LimbCompletion()
        val tracks = StringBuilder("t,phase,grade")
        val ids = index.values.toList() + listOf(PoseIdx.L_FOOT_INDEX, PoseIdx.R_FOOT_INDEX)
        val names = joints + listOf("lfoot", "rfoot")
        for (n in names) tracks.append(",${n}_rx,${n}_ry,${n}_ax,${n}_ay,${n}_gx,${n}_gy,${n}_kx,${n}_ky,${n}_cx,${n}_cy,${n}_guess")
        tracks.append('\n')
        var lastKeys: Set<Int> = emptySet()
        rows.forEachIndexed { k, r ->
            val kal = chosen[k].mapValues { it.value.position }
            // completion sees the filtered joints that were measured; it learns limb angles only from believed frames
            if (believed[k]) lastKeys = r.raw.keys // held frames show the held pose: the joints of the last believed frame
            val (comp, guessed) = completion.complete(r.t, kal.filterKeys { it in lastKeys }, learn = believed[k])
            tracks.append("${r.t},${r.phase},${r.grade}")
            for (i in ids) {
                fun v(p: Vec3?) = p?.let { "${"%.4f".format(it.x / aspect)},${"%.4f".format(it.y)}" } ?: ","
                tracks.append(",${v(r.raw[i])},${v(r.rawAll[i])},${v(reference[k][i])},${v(kal[i])},${v(comp[i])},${if (i in guessed) 1 else 0}")
            }
            tracks.append('\n')
        }
        File(out, "tracks.csv").writeText(tracks.toString())

        // completion, checked where the answer is known: hide a seen ankle for a run of frames, guess it, compare
        val comp = StringBuilder("gap_frames,method,median_err_shins,p90_err_shins,n\n")
        for (gap in listOf(1, 4, 12, 40)) for (useMemory in listOf(true, false)) {
            val errs = ArrayList<Double>()
            for (start in rows.indices step gap) {
                val c = LimbCompletion(memoryMs = if (useMemory) 60_000 else -1)
                val hidden = start until minOf(rows.size, start + gap)
                rows.forEachIndexed { k, r ->
                    val seen = if (k in hidden) r.raw - PoseIdx.L_ANKLE else r.raw
                    val (pts, guessed) = c.complete(r.t, seen)
                    if (k in hidden && PoseIdx.L_ANKLE in guessed) {
                        val truth = r.raw[PoseIdx.L_ANKLE] ?: return@forEachIndexed
                        val knee = r.raw[PoseIdx.L_KNEE] ?: return@forEachIndexed
                        val shin = (truth - knee).length
                        if (shin > 0.02) errs += (pts.getValue(PoseIdx.L_ANKLE) - truth).length / shin
                    }
                }
            }
            errs.sort()
            if (errs.isNotEmpty()) comp.append("$gap,${if (useMemory) "last_seen_angle" else "straight_on"},${"%.3f".format(errs[errs.size / 2])},${"%.3f".format(errs[(errs.size * 0.9).toInt()])},${errs.size}\n")
        }
        // the detector's own guesses beyond the edge: are their shins the right length?
        val shinSeen = rows.mapNotNull { r -> r.raw[PoseIdx.L_ANKLE]?.let { a -> r.raw[PoseIdx.L_KNEE]?.let { (a - it).length } } }.sorted()
        val shinBeyond = rows.mapNotNull { r ->
            if (r.raw.containsKey(PoseIdx.L_ANKLE)) null else r.rawAll[PoseIdx.L_ANKLE]?.let { a -> r.raw[PoseIdx.L_KNEE]?.let { (a - it).length } }
        }.sorted()
        comp.append("# shin length (picture heights): seen median ${"%.3f".format(shinSeen[shinSeen.size / 2])} (n=${shinSeen.size}); " +
            "the detector's beyond-the-edge ankles: median ${"%.3f".format(shinBeyond.getOrElse(shinBeyond.size / 2) { 0.0 })}, " +
            "10-90% ${"%.3f".format(shinBeyond.getOrElse(shinBeyond.size / 10) { 0.0 })}-${"%.3f".format(shinBeyond.getOrElse(shinBeyond.size * 9 / 10) { 0.0 })} (n=${shinBeyond.size})\n")
        File(out, "metrics.csv").writeText(report.toString())
        File(out, "completion.csv").writeText(comp.toString())
        println(report); println(comp)
    }
}
