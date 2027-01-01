package com.coachchicken.core

import java.io.File
import kotlin.test.Test

/**
 * Replays a pose log with 3D points (POSE_LOG3D=<log>, CHARACTER_RIG=<rig.txt>) through the app's 3D path (CharacterDriver, the fit,
 * SteadyCamera) and prints, every half second of the plank, how far the drawn skeleton's shoulders, hips, knees and ankles land on
 * screen from the detector's points (where the form dots are drawn), in % of the picture's height. Does nothing without them.
 */
class OverlayReplay {
    @Test fun replayALog() {
        val path = System.getenv("POSE_LOG3D") ?: return
        val rig = CharacterRig.parse(File(System.getenv("CHARACTER_RIG") ?: return).readText(), BoneMap.CC_BASE)
        val lines = File(path).readLines()
        val front = lines.any { it.contains("camera=front") }
        val header = lines.first { it.startsWith("t_ms,") }.split(',')
        val names = mapOf(PoseIdx.NOSE to "nose", PoseIdx.L_SHOULDER to "lsho", PoseIdx.R_SHOULDER to "rsho", PoseIdx.L_ELBOW to "lelb", PoseIdx.R_ELBOW to "relb",
            PoseIdx.L_WRIST to "lwri", PoseIdx.R_WRIST to "rwri", PoseIdx.L_HIP to "lhip", PoseIdx.R_HIP to "rhip", PoseIdx.L_KNEE to "lkne", PoseIdx.R_KNEE to "rkne",
            PoseIdx.L_ANKLE to "lank", PoseIdx.R_ANKLE to "rank", PoseIdx.L_EAR to "lear", PoseIdx.R_EAR to "rear", PoseIdx.L_FOOT_INDEX to "lfoot", PoseIdx.R_FOOT_INDEX to "rfoot")
        val parts = listOf("sho" to Triple(PoseIdx.L_SHOULDER, PoseIdx.R_SHOULDER, "Upperarm"), "hip" to Triple(PoseIdx.L_HIP, PoseIdx.R_HIP, "Thigh"),
            "kne" to Triple(PoseIdx.L_KNEE, PoseIdx.R_KNEE, "Calf"), "ank" to Triple(PoseIdx.L_ANKLE, PoseIdx.R_ANKLE, "Foot"))
        val driver = CharacterDriver(rig).also { it.detector = if (lines.any { l -> "detector=heavy" in l }) "heavy" else "lite"; it.fitLimbs = System.getenv("FIT") != "0" }
        val steady = SteadyCamera(System.getenv("TAU")?.toDouble() ?: STEADY_TAU_SEC)
        var lastHip: DoubleArray? = null; var jit = 0.0; var pinErr = 0.0; val perJ = DoubleArray(6)
        var nextPrint = 0L
        val sums = DoubleArray(2); var n = 0
        for (line in lines) {
            if (line.isEmpty() || !line[0].isDigit()) continue
            val row = line.split(',')
            if (row.size != header.size || row[1] != "PLANKING" || row[2] == "NO_BODY") continue
            val t = row[0].toLong()
            fun d(c: String) = header.indexOf(c).takeIf { it >= 0 }?.let { row[it].toDoubleOrNull() }
            val up = lines.lastOrNull { it.startsWith("# ") && it.contains(" VIEW ") && it.split(' ')[1].toLong() <= t }
                ?.substringAfter("screen_up=")?.substringBefore(' ')?.split(',')?.map { it.toDouble() }?.let { Vec3(it[0], it[1], it.getOrElse(2) { 0.0 }) }
            val lms = List(PoseIdx.COUNT) { i ->
                val nm = names[i] ?: return@List Landmark(0f, 0f, 0f)
                val x = d("${nm}_x") ?: return@List Landmark(0f, 0f, 0f); val y = d("${nm}_y") ?: return@List Landmark(0f, 0f, 0f)
                Landmark(x.toFloat(), y.toFloat(), (d("${nm}_v") ?: 1.0).toFloat(), world = d("${nm}_wx")?.let { Vec3(it, d("${nm}_wy")!!, d("${nm}_wz")!!) })
            }
            val aspect = d("aspect") ?: (4.0 / 3)
            val pose = driver.pose(lms, up, front, System.getenv("NOSEAT") != "1") ?: continue
            val raw = fit(pose, lms, aspect, up, front, rig) ?: continue
            val f = steady.update(raw, t / 1000.0)
            val drawn = rig.nodeOrigins(pose)
            fun err(cam: CharacterFrame) = parts.map { (_, p) ->
                val (l, r, node) = p
                val pic = Vec3((lms[l].x + lms[r].x) / 2.0 * aspect, (lms[l].y + lms[r].y) / 2.0, 0.0)
                val j = (drawn.getValue("CC_Base_L_$node") + drawn.getValue("CC_Base_R_$node")) * 0.5
                val s = cam.project(j)!!
                Pair(s[0] * aspect - pic.x, s[1] - pic.y)
            }
            val ortho = pose.frameFor(lms, aspect, up?.let { cameraUpInModel(it, front) })!!
            fun errJ(cam: CharacterFrame) = parts.map { (_, p) ->
                val (l, r, _) = p
                val pic = Vec3((lms[l].x + lms[r].x) / 2.0 * aspect, (lms[l].y + lms[r].y) / 2.0, 0.0)
                val jl = when (l) { PoseIdx.L_SHOULDER -> HumanJoint.L_SHOULDER; PoseIdx.L_HIP -> HumanJoint.L_HIP; PoseIdx.L_KNEE -> HumanJoint.L_KNEE; else -> HumanJoint.L_ANKLE }
                val jr = when (r) { PoseIdx.R_SHOULDER -> HumanJoint.R_SHOULDER; PoseIdx.R_HIP -> HumanJoint.R_HIP; PoseIdx.R_KNEE -> HumanJoint.R_KNEE; else -> HumanJoint.R_ANKLE }
                val s = cam.project((pose.joints.getValue(jl) + pose.joints.getValue(jr)) * 0.5)!!
                Pair(s[0] * aspect - pic.x, s[1] - pic.y)
            }
            if (System.getenv("VARIANT") == "ortho") { val a = err(ortho); val b = errJ(ortho); val c = errJ(raw)
                if (t >= nextPrint) { fun fmt(e: List<Pair<Double, Double>>) = parts.indices.joinToString(" ") { "${parts[it].first} ${"%+4.0f".format(e[it].first * 100)},${"%+4.0f".format(e[it].second * 100)}" }
                    println("t=${"%6d".format(t)} orthoDrawn: ${fmt(a)} | orthoJoints: ${fmt(b)} | perspJoints: ${fmt(c)}") }
            }
            val hipS = f.project(pose.joints.getValue(HumanJoint.HIPS))!!
            lastHip?.let { jit += kotlin.math.hypot(hipS[0] - it[0], hipS[1] - it[1]) }; lastHip = hipS
            val pin = overlayPin(lms, { x, y -> doubleArrayOf(x * aspect, y.toDouble()) }, { j -> rig.drawnJoints(pose)[j]?.let { f.project(it) }?.let { doubleArrayOf(it[0] * aspect, it[1]) } })
            if (pin != null) OVERLAY_PINS.forEachIndexed { k, (i, j) -> val q = pin.apply(lms[i].x * aspect, lms[i].y.toDouble()); val s = f.project(rig.drawnJoints(pose).getValue(j))!!; perJ[k] += kotlin.math.hypot(q[0] - s[0] * aspect, q[1] - s[1]) }
            if (pin != null) pinErr += OVERLAY_PINS.take(4).map { (i, j) -> val q = pin.apply(lms[i].x * aspect, lms[i].y.toDouble()); val s = f.project(rig.drawnJoints(pose).getValue(j))!!; kotlin.math.hypot(q[0] - s[0] * aspect, q[1] - s[1]) }.average()
            val es = err(f); val er = err(raw)
            sums[0] += es.take(3).sumOf { kotlin.math.hypot(it.first, it.second) } / 3; sums[1] += er.take(3).sumOf { kotlin.math.hypot(it.first, it.second) } / 3; n++
            if (t >= nextPrint) {
                nextPrint = t + 500
                fun fmt(e: List<Pair<Double, Double>>) = parts.indices.joinToString(" ") { "${parts[it].first} ${"%+4.0f".format(e[it].first * 100)},${"%+4.0f".format(e[it].second * 100)}" }
                val fl = floorUnder(pose.joints, rig.floorHeight) ?: 0.0
                val (bk, sh) = f.framing(rig.drawnJoints(pose).values)
                println("t=${"%6d".format(t)} back ${"%.2f".format(bk)} m (eye ${"%.2f".format((pose.joints.getValue(HumanJoint.HIPS) - f.eye).length)} m off) shift ${"%.2f".format(sh.length)} hipH ${"%.2f".format(pose.joints.getValue(HumanJoint.HIPS).y - fl)} chestH ${"%.2f".format(pose.joints.getValue(HumanJoint.CHEST).y - fl)} picHipY ${"%.2f".format((lms[PoseIdx.L_HIP].y + lms[PoseIdx.R_HIP].y) / 2)} ${row[2].padEnd(9)} steady: ${fmt(es)} | raw: ${fmt(er)}")
            }
        }
        println("pinned dots off their joints ${"%.1f".format(pinErr / n * 100)}%; hip moves ${"%.2f".format(jit / n * 100)}% a frame; by joint " + perJ.joinToString { "%.1f".format(it / n * 100) })
        println("mean error over shoulders, hips, knees: steady ${"%.1f".format(sums[0] / n * 100)}%, raw ${"%.1f".format(sums[1] / n * 100)}% of the picture's height ($n frames)")
    }

    private fun fit(pose: CharacterPose, lms: List<Landmark>, aspect: Double, up: Vec3?, front: Boolean, rig: CharacterRig): CharacterFrame? =
        pose.frameFor(lms, aspect, up?.let { cameraUpInModel(it, front) })
            ?.withPerspective(pictureVerticalFov(aspect), floorUnder(pose.joints, rig.floorHeight), pose.joints[HumanJoint.HIPS])
}
