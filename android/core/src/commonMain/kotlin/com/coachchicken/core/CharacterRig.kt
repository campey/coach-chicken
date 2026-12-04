package com.coachchicken.core

/**
 * One character's rig, as the renderer loads it, and how a detected body poses it (issue #14). [bones] are the .glb's nodes from
 * the scene root down through the skin, parents first, with their rest local rotations; [rest] is where the canonical joints are
 * in the rest pose. Both are in glTF's space (Y up, metres), written by tools/character/gltf_rig.py (see docs/CHARACTERS.md).
 */
class CharacterRig(val bones: List<RigBone>, val rest: Map<HumanJoint, Vec3>, val map: BoneMap) {

    /**
     * The character posed like the body in [landmarks] (which need the detector's world positions; null without them):
     * levelled by gravity ([screenUp], the true vertical in the screen's axes, see [screenUpFromDevice]; null leaves the pose as
     * the camera saw it), turned bone by bone, and brought down onto the floor its rest pose stands on.
     */
    fun pose(landmarks: List<Landmark>, screenUp: Vec3?, front: Boolean, stretch: Map<HumanBone, Double> = emptyMap()): CharacterPose? =
        measure(landmarks, screenUp, front)?.let { (measured, turn) -> poseFrom(measured, turn, stretch) }

    /** The detector's joints in the rig's space, levelled, with the levelling's turn; null without world positions. */
    fun measure(landmarks: List<Landmark>, screenUp: Vec3?, front: Boolean): Pair<Map<HumanJoint, Vec3>, Quat>? {
        if (landmarks.size < PoseIdx.COUNT || landmarks.none { it.world != null }) return null
        val seen = jointsFromWorldLandmarks(landmarks)
        val up = screenUp?.let { cameraUpInModel(it, front) }?.takeIf { it.length > 1e-9 }
        val turn = up?.let { Quat.fromTo(it, Vec3(0.0, 1.0, 0.0)) } ?: Quat.IDENTITY
        return (if (up != null) levelToGravity(seen, up) else seen) to turn
    }

    /** The character posed from [measured] joints (rig space), its limbs lengthened by [stretch]. */
    fun poseFrom(measured: Map<HumanJoint, Vec3>, turn: Quat = Quat.IDENTITY, stretch: Map<HumanBone, Double> = emptyMap()): CharacterPose {
        val deltas = retarget(rest, measured)
        val offset = groundOffset(rest, deltas, Vec3(0.0, 1.0, 0.0), stretch)
        val byName = stretch.mapNotNull { (b, k) -> map.names[b]?.let { it to k } }.toMap()
        return CharacterPose(offset, poseSkeleton(bones, map.deltasByName(deltas)), posedJoints(rest, deltas, stretch).mapValues { (_, v) -> v + offset }, turn, byName)
    }

    /** Every node's local matrix for [pose] (see [nodeMatrices]): what the renderers set. */
    fun matrices(pose: CharacterPose): Map<String, FloatArray> = nodeMatrices(bones, pose.locals, pose.stretch, pose.offset)

    companion object {
        /**
         * Reads gltf_rig.py's text: `bone <name> <parent|-> w x y z [tx ty tz sx sy sz]` (the rest translation and scale are
         * optional: older files lack them) and `joint <HumanJoint> x y z` lines.
         */
        fun parse(text: String, map: BoneMap): CharacterRig {
            val bones = ArrayList<RigBone>()
            val rest = LinkedHashMap<HumanJoint, Vec3>()
            text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.forEach { line ->
                val p = line.split(Regex("\\s+"))
                when (p[0]) {
                    "bone" -> {
                        require(p.size == 7 || p.size == 13) { "bad bone line: $line" }
                        val parent = p[2].takeIf { it != "-" }
                        require(parent == null || bones.any { it.name == parent }) { "bone ${p[1]} comes before its parent $parent" }
                        val n = p.map { it.toDoubleOrNull() }
                        bones += if (p.size == 13) RigBone(p[1], parent, Quat(n[3]!!, n[4]!!, n[5]!!, n[6]!!), Vec3(n[7]!!, n[8]!!, n[9]!!), Vec3(n[10]!!, n[11]!!, n[12]!!))
                        else RigBone(p[1], parent, Quat(n[3]!!, n[4]!!, n[5]!!, n[6]!!))
                    }
                    "joint" -> {
                        require(p.size == 5) { "bad joint line: $line" }
                        rest[HumanJoint.valueOf(p[1])] = Vec3(p[2].toDouble(), p[3].toDouble(), p[4].toDouble())
                    }
                }
            }
            val missingJoints = HumanJoint.entries.filter { it !in rest }
            require(missingJoints.isEmpty()) { "the rig has no rest position for $missingJoints" }
            val names = bones.map { it.name }.toSet()
            val missingBones = map.names.values.filter { it !in names }
            require(missingBones.isEmpty()) { "the rig has none of the bones $missingBones" }
            return CharacterRig(bones, rest, map)
        }
    }
}

/**
 * What the renderer sets: every bone's local rotation (by node name) and a shift of the whole character (glTF space). [joints] are
 * where the canonical joints ended up (shift included) and [cameraTurn] how the levelling turned the camera's axes, for [frameFor].
 */
data class CharacterPose(
    val offset: Vec3,
    val locals: Map<String, Quat>,
    val joints: Map<HumanJoint, Vec3> = emptyMap(),
    val cameraTurn: Quat = Quat.IDENTITY,
    /** How much each lengthened bone is stretched, by node name (see [BoneProportions], [nodeMatrices]). */
    val stretch: Map<String, Double> = emptyMap(),
) {
    /**
     * An orthographic camera that looks the way the phone did and lays the character over the player as the detector saw them in
     * the picture ([landmarks]' 2D positions, x right and y down, in a frame [aspect] wide and 1 high), so whatever is drawn in
     * picture coordinates (the zone, the form dots, the shadow) lines up. Fitted by least squares (a scale and a shift) on the
     * joints seen well; null if fewer than three are.
     */
    fun frameFor(landmarks: List<Landmark>, aspect: Double): CharacterFrame? {
        val seen = jointsFromLandmarks { i ->
            landmarks.getOrNull(i)?.takeIf { it.visibility >= 0.5f }?.let { Vec3(it.x * aspect, it.y.toDouble(), 0.0) }
        }
        val right = cameraTurn.rotate(Vec3(1.0, 0.0, 0.0))
        val up = cameraTurn.rotate(Vec3(0.0, 1.0, 0.0))
        val forward = cameraTurn.rotate(Vec3(0.0, 0.0, -1.0))
        val centre = joints[HumanJoint.HIPS] ?: return null
        val eye = centre - forward * 10.0
        // picture point (u right, v down) against the joint in the camera's plane (q right, w up): u = s q + tu, v = tv - s w
        val pairs = seen.mapNotNull { (j, p) -> joints[j]?.let { (it - eye).let { d -> p to Pair(d dot right, d dot up) } } }
        if (pairs.size < 3) return null
        val mu = pairs.sumOf { it.first.x } / pairs.size; val mv = pairs.sumOf { it.first.y } / pairs.size
        val mq = pairs.sumOf { it.second.first } / pairs.size; val mw = pairs.sumOf { it.second.second } / pairs.size
        var num = 0.0; var den = 0.0
        for ((p, c) in pairs) {
            val dq = c.first - mq; val dw = c.second - mw
            num += (p.x - mu) * dq - (p.y - mv) * dw
            den += dq * dq + dw * dw
        }
        if (den < 1e-12 || num <= 0) return null
        val s = num / den
        val tu = mu - s * mq; val tv = mv + s * mw
        return CharacterFrame(eye, forward, up, right, left = -tu / s, rightEdge = (aspect - tu) / s, bottom = (tv - 1) / s, top = tv / s)
    }
}

/** An orthographic camera at [eye] looking along [forward]: its view spans [left]..[rightEdge] and [bottom]..[top] in its own plane. */
data class CharacterFrame(
    val eye: Vec3, val forward: Vec3, val up: Vec3, val right: Vec3,
    val left: Double, val rightEdge: Double, val bottom: Double, val top: Double,
)

/** A node's local transform, translate x rotate x scale, as the 16 numbers of a column-major 4x4 matrix (glTF's and Filament's order). */
fun trsColumnMajor(t: Vec3, r: Quat, s: Vec3): FloatArray {
    val q = r.normalized()
    val (w, x, y, z) = q
    return floatArrayOf(
        ((1 - 2 * (y * y + z * z)) * s.x).toFloat(), (2 * (x * y + w * z) * s.x).toFloat(), (2 * (x * z - w * y) * s.x).toFloat(), 0f,
        (2 * (x * y - w * z) * s.y).toFloat(), ((1 - 2 * (x * x + z * z)) * s.y).toFloat(), (2 * (y * z + w * x) * s.y).toFloat(), 0f,
        (2 * (x * z + w * y) * s.z).toFloat(), (2 * (y * z - w * x) * s.z).toFloat(), ((1 - 2 * (x * x + y * y)) * s.z).toFloat(), 0f,
        t.x.toFloat(), t.y.toFloat(), t.z.toFloat(), 1f,
    )
}

/** Whose proportions the character's limbs take: its own, an average adult's, or the player's as measured. */
enum class LimbFit { OWN, AVERAGE_ADULT, PLAYER }

/**
 * A character driven frame after frame: poses [rig] from each frame's landmarks, its limbs fitted per [fit]. [LimbFit.PLAYER]
 * learns the player's proportions as it goes ([BoneProportions]), using the average adult until it has seen enough; it is not the
 * default until it has been checked on logs with the detector's 3D points. One per player view.
 */
class CharacterDriver(val rig: CharacterRig, var fit: LimbFit = LimbFit.AVERAGE_ADULT, private val proportions: BoneProportions = BoneProportions()) {
    private val adult = BoneProportions.averageAdult(rig.rest)
    fun pose(landmarks: List<Landmark>, screenUp: Vec3?, front: Boolean): CharacterPose? {
        val (measured, turn) = rig.measure(landmarks, screenUp, front) ?: return null
        proportions.observe(measured)
        val stretch = when (fit) {
            LimbFit.OWN -> emptyMap()
            LimbFit.AVERAGE_ADULT -> adult
            LimbFit.PLAYER -> proportions.stretch(rig.rest).ifEmpty { adult }
        }
        return rig.poseFrom(measured, turn, stretch)
    }
}
