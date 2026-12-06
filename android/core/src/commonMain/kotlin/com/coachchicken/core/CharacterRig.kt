package com.coachchicken.core

import kotlin.math.abs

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
    fun pose(
        landmarks: List<Landmark>, screenUp: Vec3?, front: Boolean, stretch: Map<HumanBone, Double> = emptyMap(), planking: Boolean = false,
    ): CharacterPose? = measure(landmarks, screenUp, front, planking)?.let { (measured, turn) -> poseFrom(measured, turn, stretch, planking = planking) }

    /**
     * The detector's joints in the rig's space, levelled, with the levelling's turn; null without world positions. While
     * [planking], the floor comes from the body ([groundPlank]: elbows and the balls of the feet, feet past the picture's edge
     * rebuilt along the legs) instead of the phone's gravity, which on the first 3D log left one elbow in the air.
     */
    fun measure(landmarks: List<Landmark>, screenUp: Vec3?, front: Boolean, planking: Boolean = false): Pair<Map<HumanJoint, Vec3>, Quat>? {
        if (landmarks.size < PoseIdx.COUNT || landmarks.none { it.world != null }) return null
        val seen = jointsFromWorldLandmarks(landmarks)
        if (planking) groundPlank(seen, unreliableJoints(landmarks), rest)?.let { return it }
        val up = screenUp?.let { cameraUpInModel(it, front) }?.takeIf { it.length > 1e-9 }
        val turn = up?.let { Quat.fromTo(it, Vec3(0.0, 1.0, 0.0)) } ?: Quat.IDENTITY
        return (if (up != null) levelToGravity(seen, up) else seen) to turn
    }

    /**
     * The character posed from [measured] joints (rig space), its limbs lengthened by [stretch], its hands as [hands] (a plank is
     * held on fists or flat palms; the detector doesn't see fingers) and its fingers [fingerLength] times their modelled length.
     */
    fun poseFrom(
        measured: Map<HumanJoint, Vec3>,
        turn: Quat = Quat.IDENTITY,
        stretch: Map<HumanBone, Double> = emptyMap(),
        hands: Hands = Hands.FIST,
        fingerLength: Double = FINGER_LENGTH,
        planking: Boolean = false,
    ): CharacterPose {
        // in a plank, tip the body until the character's own elbows and toes meet the floor ([seatPlank])
        val (joints, tip) = if (planking) seatPlank(rest, measured, stretch) else measured to Quat.IDENTITY
        val first = poseSeated(joints, tip * turn, stretch, hands, fingerLength, planking)
        if (!planking) return first
        // both feet down: a leg whose toe ended up above the other's (one foot barely seen, issue #14: 6 cm on the 6 Dec log) swings
        // about its hip until its toe is as low, and the character is posed again
        val lowered = lowerHighToe(joints, first.joints)
        return if (lowered === joints) first else poseSeated(lowered, tip * turn, stretch, hands, fingerLength, planking)
    }

    /**
     * [measured] with the leg whose posed toe (in [posed]) stands more than [TOE_LEVEL_TOLERANCE] above the other turned about its
     * hip, in the vertical plane through hip and toe, by the angle that brings the posed toe down to the other's height; the
     * posed leg follows the measured directions, so it turns the same. [measured] itself if both are level.
     */
    private fun lowerHighToe(measured: Map<HumanJoint, Vec3>, posed: Map<HumanJoint, Vec3>): Map<HumanJoint, Vec3> {
        val lt = posed[HumanJoint.L_TOE] ?: return measured; val rt = posed[HumanJoint.R_TOE] ?: return measured
        if (abs(lt.y - rt.y) <= TOE_LEVEL_TOLERANCE) return measured
        val left = lt.y > rt.y
        val (hipJ, legJ) = if (left) HumanJoint.L_HIP to listOf(HumanJoint.L_KNEE, HumanJoint.L_ANKLE, HumanJoint.L_TOE)
        else HumanJoint.R_HIP to listOf(HumanJoint.R_KNEE, HumanJoint.R_ANKLE, HumanJoint.R_TOE)
        val hip = posed[hipJ] ?: return measured
        val toe = if (left) lt else rt
        val target = if (left) rt.y else lt.y
        val v = toe - hip
        val up = Vec3(0.0, 1.0, 0.0)
        val h = v.perpendicularTo(up).takeIf { it.length > 1e-6 }?.normalized() ?: return measured
        val sinNew = ((target - hip.y) / v.length).coerceIn(-1.0, 1.0)
        val goal = (h * kotlin.math.sqrt(1 - sinNew * sinNew) + up * sinNew) * v.length
        val q = Quat.fromTo(v, goal)
        val mHip = measured[hipJ] ?: return measured
        return measured.toMutableMap().also { m -> legJ.forEach { j -> m[j]?.let { m[j] = mHip + q.rotate(it - mHip) } } }
    }

    private fun poseSeated(
        measured: Map<HumanJoint, Vec3>, turn: Quat, stretch: Map<HumanBone, Double>, hands: Hands, fingerLength: Double, planking: Boolean = false,
    ): CharacterPose {
        val deltas = retarget(rest, measured)
        val offset = groundOffset(rest, deltas, Vec3(0.0, 1.0, 0.0), stretch)
        val byName = HashMap(stretch.mapNotNull { (b, k) -> map.names[b]?.let { it to k } }.toMap())
        if (fingerLength != 1.0) fingers.keys.forEach { byName[it] = fingerLength }
        var locals = poseSkeleton(bones, map.deltasByName(deltas))
        if (hands == Hands.FIST) locals = locals.mapValues { (n, q) -> fistCurl[n]?.let { (q * it).normalized() } ?: q }
        locals = flattenToes(locals, measured)
        if (planking && hands == Hands.FIST) locals = plankFists(locals, measured)
        return CharacterPose(offset, locals, posedJoints(rest, deltas, stretch).mapValues { (_, v) -> v + offset }, turn, byName)
    }

    /**
     * The toes on the floor: a toe bone (`_L_ToeBase`, along its +Y) that would point down into the floor turns the shortest way
     * onto it, so the toe pads lie flat while the ball of the foot (the lowest joint, set on the floor by [groundOffset]) carries
     * the weight. It heads where it already points along the floor, or, with the foot near vertical as in a plank, towards the
     * hips, as on tiptoe.
     */
    private fun flattenToes(locals: Map<String, Quat>, measured: Map<HumanJoint, Vec3>): Map<String, Quat> {
        val up = Vec3(0.0, 1.0, 0.0)
        val out = LinkedHashMap(locals)
        val global = HashMap<String, Quat>()
        val re = Regex("_([LR])_ToeBase$")
        for (b in bones) {
            val local = out[b.name] ?: b.bindLocal
            val g = b.parent?.let { global.getValue(it) * local } ?: local
            global[b.name] = g
            val side = re.find(b.name)?.groupValues?.get(1) ?: continue
            val v = g.rotate(Vec3(0.0, 1.0, 0.0))
            if (v.y > -0.2) continue // along the floor or above it already
            var h = v.perpendicularTo(up)
            if (h.length < 0.35) {
                val ankle = measured[if (side == "L") HumanJoint.L_ANKLE else HumanJoint.R_ANKLE] ?: continue
                val hips = measured[HumanJoint.HIPS] ?: continue
                h = (hips - ankle).perpendicularTo(up)
            }
            if (h.length < 1e-6) continue
            val turn = Quat.fromTo(v, h)
            out[b.name] = (local * (g.conjugate() * turn * g)).normalized()
            global[b.name] = turn * g
        }
        return out
    }

    /**
     * The fists of a forearm plank: each hand turned about its own length (the forearm's line) until its palm faces the other hand,
     * so the fist rests on its little-finger side with the thumb up, as people hold one, instead of palm down with the curled
     * fingers sinking into the floor (seen on the 6 Dec log). The palm faces the other wrist, or the chest when that isn't posed.
     */
    private fun plankFists(locals: Map<String, Quat>, measured: Map<HumanJoint, Vec3>): Map<String, Quat> {
        val out = LinkedHashMap(locals)
        val global = HashMap<String, Quat>()
        val re = Regex("_([LR])_Hand$")
        for (b in bones) {
            val local = out[b.name] ?: b.bindLocal
            val g = b.parent?.let { global.getValue(it) * local } ?: local
            global[b.name] = g
            val side = re.find(b.name)?.groupValues?.get(1) ?: continue
            val palmLocal = palmInHand[side] ?: continue
            val wrist = measured[if (side == "L") HumanJoint.L_WRIST else HumanJoint.R_WRIST] ?: continue
            val towards = measured[if (side == "L") HumanJoint.R_WRIST else HumanJoint.L_WRIST]?.takeIf { (it - wrist).length > 0.05 }
                ?: measured[HumanJoint.CHEST] ?: continue
            val axis = g.rotate(Vec3(0.0, 1.0, 0.0)).normalized() // the hand's length, down the forearm
            val palm = g.rotate(palmLocal).perpendicularTo(axis)
            val goal = (towards - wrist).perpendicularTo(axis)
            if (palm.length < 1e-6 || goal.length < 1e-6) continue
            val turn = Quat.fromTo(palm.normalized(), goal.normalized())
            out[b.name] = (local * (g.conjugate() * turn * g)).normalized()
            global[b.name] = turn * g
        }
        return out
    }

    /** Each hand's palm normal (the way the fingers curl), in the hand bone's own frame: from the rest pose, as [fistCurl] finds it. */
    private val palmInHand: Map<String, Vec3> by lazy {
        val pos = bindWorld.mapValues { it.value.second }
        val byPart = fingers.entries.associate { (n, f) -> f to n }
        val out = HashMap<String, Vec3>()
        for (side in listOf("L", "R")) {
            fun at(f: String, i: Int) = byPart[Triple(side, f, i)]?.let { pos[it] }
            val m1 = at("Mid", 1); val m2 = at("Mid", 2); val i1 = at("Index", 1); val p1 = at("Pinky", 1)
            val hand = bones.firstOrNull { it.name.endsWith("_${side}_Hand") } ?: continue
            if (m1 == null || m2 == null || i1 == null || p1 == null) continue
            val c = ((m2 - m1) cross (i1 - p1)).normalized()
            val palm = if (c.y <= 0) c else c * -1.0
            out[side] = bindWorld.getValue(hand.name).first.conjugate().rotate(palm)
        }
        out
    }

    /** Every node's rest orientation and position in model space (from the rest rotations and translations). */
    private val bindWorld: Map<String, Pair<Quat, Vec3>> by lazy {
        val out = HashMap<String, Pair<Quat, Vec3>>()
        for (b in bones) {
            val p = b.parent?.let { out[it] }
            out[b.name] = if (p == null) b.bindLocal to b.translation else (p.first * b.bindLocal) to (p.second + p.first.rotate(b.translation))
        }
        out
    }

    /** The finger bones (CC/AccuRig names: `_L_Index1` ... `_R_Thumb3`), each with its side, finger and segment (1-3). */
    private val fingers: Map<String, Triple<String, String, Int>> by lazy {
        val re = Regex("_([LR])_(Thumb|Index|Mid|Ring|Pinky)([123])$")
        bones.mapNotNull { b -> re.find(b.name)?.let { m -> b.name to Triple(m.groupValues[1], m.groupValues[2], m.groupValues[3].toInt()) } }.toMap()
    }

    /**
     * The extra local turn of each finger bone that closes the hand into a fist: about the axis across the finger (its direction
     * crossed with the palm's normal), towards the palm, by [FIST_CURL]; the thumb turns towards the palm side of the index finger
     * instead, by [THUMB_CURL], wrapping across it as in a real fist. The palm's
     * normal comes from the rest pose: across the knuckles (index to little finger) crossed with the middle finger, whichever way
     * points down (a rigged character's palms face down or inwards at rest). Applied on top of the rest pose, so it goes wherever
     * the hand goes.
     */
    private val fistCurl: Map<String, Quat> by lazy {
        val pos = bindWorld.mapValues { it.value.second }
        val byPart = fingers.entries.associate { (n, f) -> f to n }
        val out = HashMap<String, Quat>()
        for (side in listOf("L", "R")) {
            fun at(f: String, i: Int) = byPart[Triple(side, f, i)]?.let { pos[it] }
            val m1 = at("Mid", 1); val m2 = at("Mid", 2); val i1 = at("Index", 1); val p1 = at("Pinky", 1)
            if (m1 == null || m2 == null || i1 == null || p1 == null) continue
            val c = ((m2 - m1) cross (i1 - p1)).normalized()
            val palm = if (c.y <= 0) c else c * -1.0
            // the thumb wraps across the index finger, on its palm side (bent towards the palm like a finger, it sticks out)
            val tuck = (at("Index", 2) ?: continue) + palm * ((m2 - m1).length * 0.6)
            for ((name, part) in fingers) {
                if (part.first != side) continue
                val here = pos.getValue(name)
                val next = at(part.second, part.third + 1)
                val dir = (if (next != null) next - here else here - (at(part.second, part.third - 1) ?: continue)).normalized()
                val axis = (if (part.second == "Thumb") dir cross (tuck - here) else dir cross palm).normalized()
                val angle = (if (part.second == "Thumb") THUMB_CURL else FIST_CURL)[part.third - 1] * kotlin.math.PI / 180
                val local = bindWorld.getValue(name).first.conjugate().rotate(axis) // the axis in the bone's own frame
                out[name] = Quat.axisAngle(local, angle)
            }
        }
        out
    }

    /** Every node's local matrix for [pose] (see [nodeMatrices]), and the shadow's ([shadowMatrix]): what the renderers set. */
    fun matrices(pose: CharacterPose): Map<String, FloatArray> =
        nodeMatrices(bones, pose.locals, pose.stretch, pose.offset) + (SHADOW_NODE to shadowMatrix(pose.joints, floorHeight)) +
            (WORLD_NODE to worldMatrix(pose.joints, floorHeight))

    /** The nodes the renderers set, in a fixed order: the rig's bones, then the shadow (a .glb without one just lacks that node). */
    val nodeNames: List<String> get() = bones.map { it.name } + SHADOW_NODE + WORLD_NODE

    /** How far the lowest joint (the ball of the foot) stands above the floor at rest: the floor is that far under it when posed. */
    val floorHeight: Double by lazy { rest.values.minOf { it.y } }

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
    fun frameFor(landmarks: List<Landmark>, aspect: Double, gravityUp: Vec3? = null): CharacterFrame? {
        val seen = jointsFromLandmarks { i ->
            landmarks.getOrNull(i)?.takeIf { it.visibility >= 0.5f }?.let { Vec3(it.x * aspect, it.y.toDouble(), 0.0) }
        }
        var right = cameraTurn.rotate(Vec3(1.0, 0.0, 0.0))
        var up = cameraTurn.rotate(Vec3(0.0, 1.0, 0.0))
        var forward = cameraTurn.rotate(Vec3(0.0, 0.0, -1.0))
        // the phone's own tilt, from gravity ([gravityUp]: the true up in the camera's axes, cameraUpInModel), rather than the
        // body's: the detector's 3D points come tipped (20 degrees on the 6 Dec log), which an orthographic camera hid but which
        // puts a perspective one under the floor. Looking where the levelled camera looks, around, at the phone's elevation.
        gravityUp?.takeIf { it.length > 1e-9 }?.let { g ->
            val worldUp = Vec3(0.0, 1.0, 0.0)
            val sinE = (Vec3(0.0, 0.0, -1.0) dot g.normalized()).coerceIn(-0.99, 0.99)
            val h = forward.perpendicularTo(worldUp).takeIf { it.length > 1e-6 }?.normalized() ?: return@let
            forward = (h * kotlin.math.sqrt(1 - sinE * sinE) + worldUp * sinE).normalized()
            right = (forward cross worldUp).normalized()
            up = (right cross forward).normalized()
        }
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
        return CharacterFrame(eye, forward, up, right, left = -tu / s, rightEdge = (aspect - tu) / s, bottom = (tv - 1) / s, top = tv / s, pictureHeight = 1 / s)
    }
}

/** An orthographic camera at [eye] looking along [forward]: its view spans [left]..[rightEdge] and [bottom]..[top] in its own plane. */
data class CharacterFrame(
    val eye: Vec3, val forward: Vec3, val up: Vec3, val right: Vec3,
    val left: Double, val rightEdge: Double, val bottom: Double, val top: Double,
    /** The camera picture's height in the camera's units at the body (where [left]..[top] are measured): its scale. */
    val pictureHeight: Double = top - bottom,
    /** How far in front of [eye] the body's plane is, where [left]..[top] are measured (the orthographic camera stands well back). */
    val focus: Double = 10.0,
    /** A perspective camera ([withPerspective]) rather than an orthographic one. */
    val perspective: Boolean = false,
) {
    /**
     * The same view through a perspective camera with the phone camera's vertical field of view [vfov] (radians, for the picture's
     * height): moved in to where a lens that wide sees the picture at the body's size, so the body stays exactly where it was on
     * screen while the floor and whatever stands on it recede as they did in the picture.
     */
    fun withPerspective(vfov: Double, floor: Double? = null, centre: Vec3? = null): CharacterFrame {
        val d = pictureHeight / (2 * kotlin.math.tan(vfov / 2))
        val p = copy(eye = eye + forward * (focus - d), focus = d, perspective = true)
        if (floor == null || centre == null || p.eye.y >= floor + CAMERA_MIN_HEIGHT) return p
        // never under the floor: tip the view about the body's middle until the lens is just above it (it keeps the body in place)
        val dist = (centre - p.eye).length
        val sinE = ((centre.y - floor - CAMERA_MIN_HEIGHT) / dist).coerceIn(-0.99, 0.99)
        val worldUp = Vec3(0.0, 1.0, 0.0)
        val h = p.forward.perpendicularTo(worldUp).takeIf { it.length > 1e-6 }?.normalized() ?: return p
        val q = Quat.fromTo(p.forward, (h * kotlin.math.sqrt(1 - sinE * sinE) + worldUp * sinE).normalized())
        return p.copy(eye = centre + q.rotate(p.eye - centre), forward = q.rotate(p.forward).normalized(), up = q.rotate(p.up).normalized(), right = q.rotate(p.right).normalized())
    }

    /** The view's edges on a plane [near] in front of the eye (left, right, bottom, top): a perspective camera's frustum. */
    fun frustum(near: Double): DoubleArray {
        val k = if (perspective) near / focus else 1.0
        return doubleArrayOf(left * k, rightEdge * k, bottom * k, top * k)
    }

    /**
     * This camera flown around [centre] (the player's middle): turned [yaw] about the vertical through it, then [pitch] about its
     * own right axis. The centre stays where it was on screen, at the same distance, with the same framing; only the view of the
     * body turns.
     */
    /**
     * The same camera, its view widened (or narrowed) from the picture ([aspect] wide, 1 high) to the region [uLeft]..[uRight]
     * across and [vTop]..[vBottom] down, in the picture's units (heights, y down): so a view larger than the camera's frame shows
     * what lies past its edges (the legs and feet of a plank filmed by the head) at the same scale and place.
     */
    fun over(aspect: Double, uLeft: Double, uRight: Double, vTop: Double, vBottom: Double): CharacterFrame {
        val s = aspect / (rightEdge - left) // picture units per camera unit
        val tu = -left * s; val tv = top * s
        return copy(left = (uLeft - tu) / s, rightEdge = (uRight - tu) / s, top = (tv - vTop) / s, bottom = (tv - vBottom) / s)
    }

    fun orbited(centre: Vec3, yaw: Double, pitch: Double): CharacterFrame {
        val q = Quat.axisAngle(Quat.axisAngle(Vec3(0.0, 1.0, 0.0), yaw).rotate(right), pitch) * Quat.axisAngle(Vec3(0.0, 1.0, 0.0), yaw)
        return copy(eye = centre + q.rotate(eye - centre), forward = q.rotate(forward).normalized(), up = q.rotate(up).normalized(), right = q.rotate(right).normalized())
    }
}

/** The camera's drift while the player planks: at most this far around them, degrees, and this far up and down. */
const val ORBIT_YAW_DEG = 10.0
const val ORBIT_PITCH_DEG = 3.0

/**
 * The orbit at [seconds] into the drift: two slow sines of different periods (24 s round, 17 s up and down), so it never quite
 * repeats and never jerks, starting at rest. Returns yaw and pitch, radians.
 */
fun orbitAngles(seconds: Double): Pair<Double, Double> {
    val t = seconds.coerceAtLeast(0.0)
    val ramp = (t / 3.0).coerceAtMost(1.0).let { it * it * (3 - 2 * it) } // eases in over the first 3 s
    val yaw = ORBIT_YAW_DEG * kotlin.math.sin(2 * kotlin.math.PI * t / 24.0)
    val pitch = ORBIT_PITCH_DEG * kotlin.math.sin(2 * kotlin.math.PI * t / 17.0)
    return Pair(yaw * ramp * kotlin.math.PI / 180, pitch * ramp * kotlin.math.PI / 180)
}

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

/** How the character's hands are held (the detector doesn't see fingers). */
enum class Hands { OPEN, FIST }

/** Curl of each finger segment (1, 2, 3) into a fist, degrees; and the thumb's, which tucks across rather than rolling in. */
val FIST_CURL = doubleArrayOf(80.0, 95.0, 65.0)
val THUMB_CURL = doubleArrayOf(40.0, 30.0, 30.0)
/** The Stylized Skeleton's fingers are long and claw-like; drawn at 0.8 of their modelled length. */
const val FINGER_LENGTH = 0.8

/** Whose proportions the character's limbs take: its own, an average adult's, or the player's as measured. */
enum class LimbFit { OWN, AVERAGE_ADULT, PLAYER }

/**
 * A character driven frame after frame: poses [rig] from each frame's landmarks, its limbs fitted per [fit]. [LimbFit.PLAYER]
 * learns the player's proportions as it goes ([BoneProportions]), using the average adult until it has seen enough; it is not the
 * default until it has been checked on logs with the detector's 3D points. One per player view.
 */
class CharacterDriver(val rig: CharacterRig, var fit: LimbFit = LimbFit.AVERAGE_ADULT, private val proportions: BoneProportions = BoneProportions()) {
    private val adult = BoneProportions.averageAdult(rig.rest)
    fun pose(landmarks: List<Landmark>, screenUp: Vec3?, front: Boolean, planking: Boolean = false): CharacterPose? {
        val (measured, turn) = rig.measure(landmarks, screenUp, front, planking) ?: return null
        proportions.observe(jointsFromWorldLandmarks(landmarks).filterKeys { it !in unreliableJoints(landmarks) }) // only what was seen
        val stretch = when (fit) {
            LimbFit.OWN -> emptyMap()
            LimbFit.AVERAGE_ADULT -> adult
            LimbFit.PLAYER -> proportions.stretch(rig.rest).ifEmpty { adult }
        }
        return rig.poseFrom(measured, turn, stretch, planking = planking)
    }
}

/**
 * The joints whose detector positions can't be trusted: their landmark lies past the picture's edge (the detector guesses where it
 * would be) or is barely visible. Knees, ankles and toes, which is where it happens in a side-on plank.
 */
fun unreliableJoints(landmarks: List<Landmark>): Set<HumanJoint> {
    val out = HashSet<HumanJoint>()
    fun bad(i: Int) = landmarks.getOrNull(i)?.let { !inPicture(it.x.toDouble(), it.y.toDouble()) || it.visibility < 0.5f } ?: true
    if (bad(PoseIdx.L_KNEE)) out += HumanJoint.L_KNEE
    if (bad(PoseIdx.R_KNEE)) out += HumanJoint.R_KNEE
    if (bad(PoseIdx.L_ANKLE)) { out += HumanJoint.L_ANKLE; out += HumanJoint.L_TOE }
    if (bad(PoseIdx.R_ANKLE)) { out += HumanJoint.R_ANKLE; out += HumanJoint.R_TOE }
    if (bad(PoseIdx.L_FOOT_INDEX)) out += HumanJoint.L_TOE
    if (bad(PoseIdx.R_FOOT_INDEX)) out += HumanJoint.R_TOE
    return out
}

/** The shadow's node in the character's .glb (tools/character/add_shadow.py: a unit square on y = 0, its blob in the middle). */
const val SHADOW_NODE = "CharacterShadow"
/** How far the shadow reaches past the body's outline on the floor, metres, all round. */
const val SHADOW_MARGIN = 0.18
/** How far apart the two posed toes may stand, metres, before the higher leg is swung down ([CharacterRig.poseFrom]). */
const val TOE_LEVEL_TOLERANCE = 0.01

/**
 * The shadow's matrix for a posed body ([joints], glTF space, Y up): laid on the floor under it, [floorHeight] below the lowest
 * joint, stretched over the body's outline on the floor (its long axis along the body's, from the spread of the joints) with
 * [SHADOW_MARGIN] round it. So in a plank it runs from the forearms to the toes, and standing it is a round pool at the feet.
 */
fun shadowMatrix(joints: Map<HumanJoint, Vec3>, floorHeight: Double): FloatArray {
    if (joints.isEmpty()) return trsColumnMajor(Vec3.ZERO, Quat.IDENTITY, Vec3(0.0, 1.0, 0.0)) // nothing posed: no shadow
    val pts = joints.values
    val floor = pts.minOf { it.y } - floorHeight
    val mx = pts.sumOf { it.x } / pts.size; val mz = pts.sumOf { it.z } / pts.size
    var sxx = 0.0; var sxz = 0.0; var szz = 0.0
    for (p in pts) { val dx = p.x - mx; val dz = p.z - mz; sxx += dx * dx; sxz += dx * dz; szz += dz * dz }
    val theta = 0.5 * kotlin.math.atan2(2 * sxz, sxx - szz) // the long axis on the floor: (cos, sin) in x, z
    val ax = kotlin.math.cos(theta); val az = kotlin.math.sin(theta)
    val along = pts.map { (it.x - mx) * ax + (it.z - mz) * az }; val across = pts.map { -(it.x - mx) * az + (it.z - mz) * ax }
    val (a0, a1) = along.min() to along.max(); val (c0, c1) = across.min() to across.max()
    val centre = Vec3(mx + ax * (a0 + a1) / 2 - az * (c0 + c1) / 2, floor + 0.005, mz + az * (a0 + a1) / 2 + ax * (c0 + c1) / 2) // 5 mm up: drawn over the ground
    val turn = Quat.axisAngle(Vec3(0.0, 1.0, 0.0), -theta) // the square's x onto the long axis (a turn about y by -theta takes x to (cos, 0, sin))
    return trsColumnMajor(centre, turn, Vec3(a1 - a0 + 2 * SHADOW_MARGIN, 1.0, c1 - c0 + 2 * SHADOW_MARGIN))
}

/**
 * The phone camera's vertical field of view for a picture [aspect] wide (radians): the short side's in landscape, the long side's in
 * portrait. From the camera the pose logs report (CAMERA_FOV h=68.3 v=54.0 on the 4 and 6 Dec logs, a 4:3 picture); a phone that
 * says otherwise is a few degrees off, which moves the floor's slant, not the body.
 */
fun pictureVerticalFov(aspect: Double): Double = (if (aspect >= 1) PHONE_FOV_SHORT_DEG else PHONE_FOV_LONG_DEG) * kotlin.math.PI / 180
const val PHONE_FOV_SHORT_DEG = 54.0
const val PHONE_FOV_LONG_DEG = 68.3
/** The perspective camera's depth range, metres: near enough for a phone on the floor by the head, far enough for the horizon. */
const val CAMERA_NEAR = 0.05
/** The lowest the perspective camera goes, metres above the floor ([CharacterFrame.withPerspective]). */
const val CAMERA_MIN_HEIGHT = 0.05
const val CAMERA_FAR = 600.0

/** The world's node in the character's .glb (tools/character/add_world.py): the ground and whatever stands on it, its floor at y = 0. */
const val WORLD_NODE = "World"
/** The character's own material (make_character.py): the only one the grade's colour tints, not the shadow, ground or props. */
const val CHARACTER_MATERIAL = "Character"

/**
 * The world's matrix for a posed body ([joints], glTF space): its floor brought to the body's ([floorHeight] under the lowest joint),
 * centred under the hips, unturned (the scene is levelled, so the world's up is up).
 */
fun worldMatrix(joints: Map<HumanJoint, Vec3>, floorHeight: Double): FloatArray {
    val hips = joints[HumanJoint.HIPS] ?: return trsColumnMajor(Vec3.ZERO, Quat.IDENTITY, Vec3(1.0, 1.0, 1.0))
    val floor = joints.values.minOf { it.y } - floorHeight
    return trsColumnMajor(Vec3(hips.x, floor, hips.z), Quat.IDENTITY, Vec3(1.0, 1.0, 1.0))
}

/** The floor under a posed body: [floorHeight] below its lowest joint (as the shadow and the world have it). */
fun floorUnder(joints: Map<HumanJoint, Vec3>, floorHeight: Double): Double? = joints.values.minOfOrNull { it.y }?.minus(floorHeight)
