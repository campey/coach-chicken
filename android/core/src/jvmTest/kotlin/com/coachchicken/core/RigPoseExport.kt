package com.coachchicken.core

import java.io.File
import kotlin.test.Test

/**
 * A development tool, not a check: poses a real rig with a real recorded plank through [retarget] and [poseSkeleton], for rendering
 * in Blender (see docs/CHARACTERS.md, "Checking the retargeting on the real rig"). It runs only when asked:
 *
 *     RIG_FILE=rig.txt POSE_OUT=pose.txt gradle :core:jvmTest --tests '*RigPoseExport*'
 *
 * rig.txt (written by the Blender script) has `bone <name> <parent|-> w x y z` lines (parents first, rest local rotations) and
 * `joint <HumanJoint> x y z` lines (rest positions), in Blender's space (Z up). The recorded plank is a pose-log row from the
 * cat_run fixture (2D image coordinates); it is placed in the same space with image right = +X, image up = +Z, and, since a 2D
 * log has no depth, the body's left side set towards spine x down (the person faces the floor in a plank). The app will use
 * MediaPipe's 3D world landmarks instead.
 */
class RigPoseExport {
    @Test fun exportAPlankPose() {
        val rigFile = System.getenv("RIG_FILE") ?: return
        val out = File(System.getenv("POSE_OUT") ?: return)
        val bones = ArrayList<RigBone>()
        val rest = LinkedHashMap<HumanJoint, Vec3>()
        File(rigFile).readLines().forEach { line ->
            val p = line.trim().split(' ')
            when (p[0]) {
                "bone" -> bones += RigBone(p[1], p[2].takeIf { it != "-" }, Quat(p[3].toDouble(), p[4].toDouble(), p[5].toDouble(), p[6].toDouble()))
                "joint" -> rest[HumanJoint.valueOf(p[1])] = Vec3(p[2].toDouble(), p[3].toDouble(), p[4].toDouble())
            }
        }
        val t = System.getenv("POSE_T")?.toLong() ?: 20184L // a perfect plank in cat_run.csv
        val measured = plankFromLog(t)
        val human = retarget(rest, measured)
        val local = poseSkeleton(bones, BoneMap.CC_BASE.deltasByName(human))
        val g = groundOffset(rest, human, Vec3(0.0, 0.0, 1.0)) // Blender's up is Z
        out.writeText("offset ${g.x} ${g.y} ${g.z}\n" + local.entries.joinToString("\n", postfix = "\n") { (n, q) -> "$n ${q.w} ${q.x} ${q.y} ${q.z}" })
        println("wrote ${local.size} bone rotations for t=$t to $out")
    }

    /** A built character's rig.txt (CHARACTER_RIG=<out>/rig.txt) reads, and its own rest pose leaves it as bound. */
    @Test fun aBuiltCharacterRigPosesItsRestPose() {
        val rig = CharacterRig.parse(File(System.getenv("CHARACTER_RIG") ?: return).readText(), BoneMap.CC_BASE)
        val lms = List(PoseIdx.COUNT) { Landmark(0.5f, 0.5f, 0f) }.toMutableList()
        fun put(i: Int, j: HumanJoint) { val m = rig.rest.getValue(j); lms[i] = Landmark(0.5f, 0.5f, 1f, world = Vec3(m.x, -m.y, -m.z)) }
        put(PoseIdx.L_SHOULDER, HumanJoint.L_SHOULDER); put(PoseIdx.R_SHOULDER, HumanJoint.R_SHOULDER); put(PoseIdx.L_ELBOW, HumanJoint.L_ELBOW)
        put(PoseIdx.R_ELBOW, HumanJoint.R_ELBOW); put(PoseIdx.L_WRIST, HumanJoint.L_WRIST); put(PoseIdx.R_WRIST, HumanJoint.R_WRIST)
        put(PoseIdx.L_HIP, HumanJoint.L_HIP); put(PoseIdx.R_HIP, HumanJoint.R_HIP); put(PoseIdx.L_KNEE, HumanJoint.L_KNEE); put(PoseIdx.R_KNEE, HumanJoint.R_KNEE)
        put(PoseIdx.L_ANKLE, HumanJoint.L_ANKLE); put(PoseIdx.R_ANKLE, HumanJoint.R_ANKLE); put(PoseIdx.L_FOOT_INDEX, HumanJoint.L_TOE)
        put(PoseIdx.R_FOOT_INDEX, HumanJoint.R_TOE); put(PoseIdx.L_EAR, HumanJoint.HEAD); put(PoseIdx.R_EAR, HumanJoint.HEAD)
        val (measured, turn) = rig.measure(lms, Vec3(0.0, 1.0, 0.0), front = false)!!
        val pose = rig.poseFrom(measured, turn, hands = Hands.OPEN, fingerLength = 1.0) // the rig as bound: open hands, full fingers
        val worst = rig.bones.maxOf { it.bindLocal.normalized().angleTo(pose.locals.getValue(it.name)) }
        println("${rig.bones.size} bones; worst turn from bind ${worst} rad; offset ${pose.offset}")
        kotlin.test.assertTrue(worst < 1e-4 && pose.offset.length < 1e-6)
    }

    /**
     * The app's own path on a built character (CHARACTER_RIG=<out>/rig.txt CHARACTER_POSE_OUT=pose.txt): a recorded plank, given depth
     * as [plankFromLog] does and turned into detector landmarks (2D and world), through [CharacterRig.pose] and
     * [CharacterPose.frameFor]. tools/character/pose_glb.py writes the result into the .glb's nodes, as the renderer does, and
     * render_frame.py draws it with the fitted camera and the detector's 2D points on top.
     */
    @Test fun exportACharacterPose() {
        val rig = CharacterRig.parse(File(System.getenv("CHARACTER_RIG") ?: return).readText(), BoneMap.CC_BASE)
        val out = File(System.getenv("CHARACTER_POSE_OUT") ?: return)
        val t = System.getenv("POSE_T")?.toLong() ?: 20184L
        val (lms, aspect) = System.getenv("RECORDING")?.let { landmarksFromRecording(it, t) } ?: landmarksFromLog(t)
        val (measured, turn) = rig.measure(lms, Vec3(0.0, 1.0, 0.0), front = false)!!
        val pose = rig.poseFrom(measured, turn, hands = Hands.OPEN, fingerLength = 1.0) // the rig as bound: open hands, full fingers
        val f = pose.frameFor(lms, aspect)!!
        fun v(p: Vec3) = "${p.x} ${p.y} ${p.z}"
        out.writeText(buildString {
            appendLine("offset ${v(pose.offset)}")
            appendLine("aspect $aspect")
            appendLine("frame ${v(f.eye)} ${v(f.forward)} ${v(f.up)} ${v(f.right)} ${f.left} ${f.rightEdge} ${f.bottom} ${f.top}")
            lms.forEachIndexed { i, l -> if (l.visibility >= 0.5f) appendLine("lm $i ${l.x} ${l.y}") }
            pose.locals.forEach { (n, q) -> appendLine("bone $n ${q.w} ${q.x} ${q.y} ${q.z}") }
        })
        println("wrote ${pose.locals.size} bones and the camera for t=$t to $out")
    }

    /**
     * A row of a pose log written with the detector's 3D points (POSE_LOG3D=<log>, POSE_T, PLANKING=1 for the plank floor) posed as
     * the app does (CharacterDriver: gravity from the log's VIEW line, the front camera if the log says so), for render_frame.py.
     * Prints the joints' heights above the lowest one, to see what touches the floor.
     */
    @Test fun exportFromA3dLog() {
        val path = System.getenv("POSE_LOG3D") ?: return
        val rig = CharacterRig.parse(File(System.getenv("CHARACTER_RIG") ?: return).readText(), BoneMap.CC_BASE)
        val out = File(System.getenv("CHARACTER_POSE_OUT") ?: return)
        val t = System.getenv("POSE_T")?.toLong() ?: 30000L
        val planking = System.getenv("PLANKING") == "1"
        val lines = File(path).readLines()
        val front = lines.any { it.contains("camera=front") }
        val up = lines.lastOrNull { it.startsWith("# ") && it.contains(" VIEW ") && it.split(' ')[1].toLong() <= t }
            ?.substringAfter("screen_up=")?.substringBefore(' ')?.split(',')?.map { it.toDouble() }?.let { Vec3(it[0], it[1], it.getOrElse(2) { 0.0 }) }
        val header = lines.first { it.startsWith("t_ms,") }.split(',')
        val row = lines.filter { it.isNotEmpty() && it[0].isDigit() }.map { it.split(',') }.first { it.size == header.size && it[0].toLong() >= t && it[2] != "NO_BODY" }
        fun d(c: String) = header.indexOf(c).takeIf { it >= 0 }?.let { row[it].toDoubleOrNull() }
        val names = mapOf(PoseIdx.NOSE to "nose", PoseIdx.L_SHOULDER to "lsho", PoseIdx.R_SHOULDER to "rsho", PoseIdx.L_ELBOW to "lelb", PoseIdx.R_ELBOW to "relb",
            PoseIdx.L_WRIST to "lwri", PoseIdx.R_WRIST to "rwri", PoseIdx.L_HIP to "lhip", PoseIdx.R_HIP to "rhip", PoseIdx.L_KNEE to "lkne", PoseIdx.R_KNEE to "rkne",
            PoseIdx.L_ANKLE to "lank", PoseIdx.R_ANKLE to "rank", PoseIdx.L_EAR to "lear", PoseIdx.R_EAR to "rear", PoseIdx.L_FOOT_INDEX to "lfoot", PoseIdx.R_FOOT_INDEX to "rfoot")
        val lms = List(PoseIdx.COUNT) { i ->
            val n = names[i] ?: return@List Landmark(0f, 0f, 0f)
            val x = d("${n}_x") ?: return@List Landmark(0f, 0f, 0f); val y = d("${n}_y") ?: return@List Landmark(0f, 0f, 0f)
            val w = d("${n}_wx")?.let { wx -> Vec3(wx, d("${n}_wy")!!, d("${n}_wz")!!) }
            val vis = if (System.getenv("USE_VIS") == "1") d("${n}_v") ?: 1.0 else 1.0 // the log's visibility, as the app sees it
            Landmark(x.toFloat(), y.toFloat(), vis.toFloat(), world = w)
        }
        val aspect = d("aspect") ?: (4.0 / 3)
        val pose = CharacterDriver(rig).pose(lms, up, front, planking)!!
        val view = System.getenv("VIEW")?.split(',')?.map { it.toDouble() } // the overlay's edges in picture units, as the app passes them
        val f = pose.frameFor(lms, aspect, up?.let { cameraUpInModel(it, front) })!!.let { if (view != null) it.over(aspect, view[0], view[1], view[2], view[3]) else it }
            .let { if (System.getenv("ORTHO") == "1") it else it.withPerspective(pictureVerticalFov(aspect), floorUnder(pose.joints, rig.floorHeight), pose.joints[HumanJoint.HIPS]) }
            .let { f0 -> System.getenv("ORBIT")?.split(',')?.map { it.toDouble() * kotlin.math.PI / 180 }?.let { (y, p) -> f0.orbited(f0.eye + f0.forward * f0.focus, y, p) } ?: f0 } // the drift
            .let { if (System.getenv("PULL") == "1") it.framing(rig.drawnJoints(pose).values).let { (b, sh) -> it.dollied(b, sh) } else it } // pulled back to the whole player
        val low = pose.joints.values.minOf { it.y }
        val drawn = rig.nodeOrigins(pose)
        println("drawn vs joints: " + listOf("CC_Base_L_ToeBase" to HumanJoint.L_TOE, "CC_Base_R_ToeBase" to HumanJoint.R_TOE, "CC_Base_L_Forearm" to HumanJoint.L_ELBOW,
            "CC_Base_R_Forearm" to HumanJoint.R_ELBOW, "CC_Base_L_Hand" to HumanJoint.L_WRIST, "CC_Base_R_Hand" to HumanJoint.R_WRIST, "CC_Base_L_Foot" to HumanJoint.L_ANKLE).joinToString {
            (n, j) -> "$j ${"%.3f".format(drawn.getValue(n).y - low)} vs ${"%.3f".format(pose.joints.getValue(j).y - low)}" })
        println("t=${row[0]} planking=$planking up=$up front=$front heights: " + pose.joints.entries.joinToString { (k, v) -> "$k ${"%.2f".format(v.y - low)}" })
        fun v(p: Vec3) = "${p.x} ${p.y} ${p.z}"
        out.writeText(buildString {
            appendLine("offset ${v(pose.offset)}"); appendLine("aspect $aspect")
            appendLine("frame ${v(f.eye)} ${v(f.forward)} ${v(f.up)} ${v(f.right)} ${f.left} ${f.rightEdge} ${f.bottom} ${f.top} ${f.focus} ${if (f.perspective) 1 else 0}")
            if (view != null) appendLine("aspect ${(view[1] - view[0]) / (view[3] - view[2])}") // the overlay's shape, not the picture's
            lms.forEachIndexed { i, l -> if (l.visibility >= 0.5f && names.containsKey(i)) appendLine("lm $i ${l.x} ${l.y}") }
            rig.matrices(pose).forEach { (n, m) -> appendLine("matrix $n ${m.joinToString(" ")}") }
        })
    }

    /** A recording's frame (RECORDING=<path to a recording, e.g. app/src/test/resources/run.txt>; the first at or after [t] with joints). */
    private fun landmarksFromRecording(name: String, t: Long): Pair<List<Landmark>, Double> {
        val rec = PlankRecordingCodec.decode(File(name).readText())!!
        val frame = rec.frames.first { it.tMs >= t && it.joints != null }
        val xy = HashMap<Int, Pair<Double, Double>>()
        PoseLog.LOGGED.forEachIndexed { q, idx ->
            val x = frame.joints!![2 * q]; val y = frame.joints!![2 * q + 1]
            if (!x.isNaN() && !y.isNaN()) xy[idx] = x.toDouble() to y.toDouble()
        }
        return withGuessedDepth(xy, rec.aspect.toDouble())
    }

    /** A pose-log row as the detector's landmarks: 2D as logged, world from the 2D plus depth guessed as in [plankFromLog]. */
    private fun landmarksFromLog(t: Long): Pair<List<Landmark>, Double> {
        val lines = readFixture("cat_run.csv").lines().filter { it.isNotBlank() && !it.startsWith("#") }
        val header = lines.first().split(',')
        val row = lines.drop(1).map { it.split(',') }.first { it[0].toLong() >= t }
        val aspect = row[header.indexOf("aspect")].toDouble()
        val names = mapOf(
            PoseIdx.NOSE to "nose", PoseIdx.L_SHOULDER to "lsho", PoseIdx.R_SHOULDER to "rsho", PoseIdx.L_ELBOW to "lelb",
            PoseIdx.R_ELBOW to "relb", PoseIdx.L_WRIST to "lwri", PoseIdx.R_WRIST to "rwri", PoseIdx.L_HIP to "lhip", PoseIdx.R_HIP to "rhip",
            PoseIdx.L_KNEE to "lkne", PoseIdx.R_KNEE to "rkne", PoseIdx.L_ANKLE to "lank", PoseIdx.R_ANKLE to "rank",
            PoseIdx.L_EAR to "lear", PoseIdx.R_EAR to "rear",
        )
        fun xy(name: String): Pair<Double, Double>? {
            val x = row.getOrNull(header.indexOf("${name}_x"))?.toDoubleOrNull() ?: return null
            val y = row.getOrNull(header.indexOf("${name}_y"))?.toDoubleOrNull() ?: return null
            return x to y
        }
        return withGuessedDepth(names.mapNotNull { (i, n) -> xy(n)?.let { i to it } }.toMap(), aspect)
    }

    /** 2D points (by landmark index) as landmarks with world positions: the picture's, plus depth guessed as in [plankFromLog]. */
    private fun withGuessedDepth(points: Map<Int, Pair<Double, Double>>, aspect: Double): Pair<List<Landmark>, Double> {
        // model space (x right, y up) from the picture, then the body's left side pushed towards spine x down, as plankFromLog does
        val flat = points.mapValues { (_, p) -> Vec3(p.first * aspect, -p.second, 0.0) }
        val hips = Vec3.midpoint(flat.getValue(PoseIdx.L_HIP), flat.getValue(PoseIdx.R_HIP))
        val chest = Vec3.midpoint(flat.getValue(PoseIdx.L_SHOULDER), flat.getValue(PoseIdx.R_SHOULDER))
        val spine = chest - hips
        val left = (spine cross Vec3(0.0, -1.0, 0.0)).normalized()
        val d = spine.length * 0.25
        val leftIdx = setOf(PoseIdx.L_SHOULDER, PoseIdx.L_ELBOW, PoseIdx.L_WRIST, PoseIdx.L_HIP, PoseIdx.L_KNEE, PoseIdx.L_ANKLE, PoseIdx.L_EAR)
        val rightIdx = setOf(PoseIdx.R_SHOULDER, PoseIdx.R_ELBOW, PoseIdx.R_WRIST, PoseIdx.R_HIP, PoseIdx.R_KNEE, PoseIdx.R_ANKLE, PoseIdx.R_EAR)
        val lms = List(PoseIdx.COUNT) { i ->
            val p = points[i] ?: return@List Landmark(0f, 0f, 0f)
            val m = flat.getValue(i).let { when (i) { in leftIdx -> it + left * d; in rightIdx -> it - left * d; else -> it } }
            Landmark(p.first.toFloat(), p.second.toFloat(), 1f, world = Vec3(m.x, -m.y, -m.z)) // model -> MediaPipe's axes
        }
        return lms to aspect
    }

    private fun plankFromLog(t: Long): Map<HumanJoint, Vec3> {
        val lines = readFixture("cat_run.csv").lines().filter { it.isNotBlank() && !it.startsWith("#") }
        val header = lines.first().split(',')
        val row = lines.drop(1).map { it.split(',') }.first { it[0].toLong() >= t }
        val aspect = row[header.indexOf("aspect")].toDouble()
        fun at(name: String): Vec3? {
            val x = row.getOrNull(header.indexOf("${name}_x"))?.toDoubleOrNull() ?: return null
            val y = row.getOrNull(header.indexOf("${name}_y"))?.toDoubleOrNull() ?: return null
            return Vec3(x * aspect, 0.0, -y)
        }
        val byIndex = mapOf(
            PoseIdx.NOSE to "nose", PoseIdx.L_SHOULDER to "lsho", PoseIdx.R_SHOULDER to "rsho", PoseIdx.L_ELBOW to "lelb",
            PoseIdx.R_ELBOW to "relb", PoseIdx.L_WRIST to "lwri", PoseIdx.R_WRIST to "rwri", PoseIdx.L_HIP to "lhip", PoseIdx.R_HIP to "rhip",
            PoseIdx.L_KNEE to "lkne", PoseIdx.R_KNEE to "rkne", PoseIdx.L_ANKLE to "lank", PoseIdx.R_ANKLE to "rank",
            PoseIdx.L_EAR to "lear", PoseIdx.R_EAR to "rear",
        )
        val flat = jointsFromLandmarks { i -> byIndex[i]?.let(::at) }
        // a 2D log has no depth: put the body's left side towards spine x down, half a hip-width out
        val spine = flat.getValue(HumanJoint.CHEST) - flat.getValue(HumanJoint.HIPS)
        val left = (spine cross Vec3(0.0, 0.0, -1.0)).normalized()
        val d = spine.length * 0.25
        val leftJoints = setOf(HumanJoint.L_SHOULDER, HumanJoint.L_ELBOW, HumanJoint.L_WRIST, HumanJoint.L_HIP, HumanJoint.L_KNEE, HumanJoint.L_ANKLE, HumanJoint.L_TOE)
        val rightJoints = setOf(HumanJoint.R_SHOULDER, HumanJoint.R_ELBOW, HumanJoint.R_WRIST, HumanJoint.R_HIP, HumanJoint.R_KNEE, HumanJoint.R_ANKLE, HumanJoint.R_TOE)
        return flat.mapValues { (j, v) -> when (j) { in leftJoints -> v + left * d; in rightJoints -> v - left * d; else -> v } }
    }
}
