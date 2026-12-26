package com.coachchicken.core

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// Driving a rigged 3D character from the pose (issue #14): pure maths, shared by Android and iOS, so both renderers pose the
// character identically. Model space is right-handed with Y up (the rigs' own convention: glTF, Blender export, CC/AccuRig).

data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Double) = Vec3(x * s, y * s, z * s)
    operator fun unaryMinus() = Vec3(-x, -y, -z)
    infix fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val length: Double get() = sqrt(this dot this)
    fun normalized(): Vec3 = length.let { if (it < 1e-12) this else this * (1.0 / it) }
    /** This vector with its part along the unit vector [n] removed. */
    fun perpendicularTo(n: Vec3): Vec3 = this - n * (this dot n)

    companion object {
        val ZERO = Vec3(0.0, 0.0, 0.0)
        fun midpoint(a: Vec3, b: Vec3) = (a + b) * 0.5
    }
}

/** A unit quaternion: a rotation. [w] is the scalar part. */
data class Quat(val w: Double, val x: Double, val y: Double, val z: Double) {
    /** This rotation after [o] (Hamilton product): (this * o).rotate(v) == this.rotate(o.rotate(v)). */
    operator fun times(o: Quat) = Quat(
        w * o.w - x * o.x - y * o.y - z * o.z,
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
    )

    fun conjugate() = Quat(w, -x, -y, -z)

    fun normalized(): Quat = sqrt(w * w + x * x + y * y + z * z).let { n -> Quat(w / n, x / n, y / n, z / n) }

    fun rotate(v: Vec3): Vec3 {
        val u = Vec3(x, y, z)
        val t = (u cross v) * 2.0
        return v + t * w + (u cross t)
    }

    /** The angle of the rotation from this one to [o], radians, 0..PI. */
    fun angleTo(o: Quat): Double {
        val d = abs(w * o.w + x * o.x + y * o.y + z * o.z).coerceAtMost(1.0)
        return 2 * acos(d)
    }

    /** Spherical interpolation towards [o] by [t] (0..1), along the shorter way. */
    fun slerp(o: Quat, t: Double): Quat {
        var b = o
        var d = w * o.w + x * o.x + y * o.y + z * o.z
        if (d < 0) { b = Quat(-o.w, -o.x, -o.y, -o.z); d = -d }
        if (d > 0.9995) return Quat(w + (b.w - w) * t, x + (b.x - x) * t, y + (b.y - y) * t, z + (b.z - z) * t).normalized()
        val th = acos(d)
        val s = sin(th)
        val a = sin((1 - t) * th) / s
        val c = sin(t * th) / s
        return Quat(w * a + b.w * c, x * a + b.x * c, y * a + b.y * c, z * a + b.z * c)
    }

    companion object {
        val IDENTITY = Quat(1.0, 0.0, 0.0, 0.0)

        fun axisAngle(axis: Vec3, radians: Double): Quat {
            val n = axis.normalized()
            val s = sin(radians / 2)
            return Quat(cos(radians / 2), n.x * s, n.y * s, n.z * s)
        }

        /** The smallest rotation taking direction [from] to direction [to]. */
        fun fromTo(from: Vec3, to: Vec3): Quat {
            val a = from.normalized()
            val b = to.normalized()
            val d = a dot b
            if (d >= 1 - 1e-12) return IDENTITY
            if (d <= -1 + 1e-12) {
                // half a turn about any axis at right angles to [a]
                val axis = (if (abs(a.x) < 0.9) Vec3(1.0, 0.0, 0.0) else Vec3(0.0, 1.0, 0.0)).cross(a).normalized()
                return Quat(0.0, axis.x, axis.y, axis.z)
            }
            val c = a cross b
            return Quat(1 + d, c.x, c.y, c.z).normalized()
        }

        /**
         * The rotation taking [fromDir] to [toDir] and, around that, turning [fromSide] (any vector not along [fromDir]) as close as
         * it can to [toSide]: a whole frame, not just a direction. Without a usable side (it lies along the direction) it is [fromTo].
         */
        fun fromToWithTwist(fromDir: Vec3, fromSide: Vec3, toDir: Vec3, toSide: Vec3): Quat {
            val swing = fromTo(fromDir, toDir)
            val axis = toDir.normalized()
            val have = swing.rotate(fromSide).perpendicularTo(axis)
            val want = toSide.perpendicularTo(axis)
            if (have.length < 1e-9 || want.length < 1e-9) return swing
            val angle = atan2((have cross want) dot axis, have dot want)
            return axisAngle(axis, angle) * swing
        }
    }
}

/** The joints of the canonical humanoid, each made from MediaPipe landmarks (see [jointsFromLandmarks]). */
enum class HumanJoint {
    HIPS, CHEST, HEAD,
    L_SHOULDER, L_ELBOW, L_WRIST, R_SHOULDER, R_ELBOW, R_WRIST,
    L_HIP, L_KNEE, L_ANKLE, L_TOE, R_HIP, R_KNEE, R_ANKLE, R_TOE,
    /**
     * The face's points ([FACE_JOINTS]): no bone runs to them, they turn the head ([retarget]). Optional: a rig has no rest position
     * for them, and nothing else measures on them.
     */
    NOSE, L_EAR, R_EAR,
    /** The heels ([HEEL_JOINTS]): no bone runs to them either; each turns its foot about the ankle-to-toe line ([retarget]). Optional. */
    L_HEEL, R_HEEL,
}

/**
 * The furthest the head turns from the chest, degrees, whatever the face reads: a person's neck turns about 70 either way. On the
 * 26.8 build a face reading folded the head chin to chest all plank (11 Dec screenshots); 50 at first, then 70 when a turn was
 * read larger ([HEAD_TURN_GAIN]).
 */
const val HEAD_TURN_LIMIT_DEG = 70.0

/**
 * How many times over the head's turn about the neck is read: the detector's face points read a turn at a fraction of its size.
 * On the 13 Dec log (26.9) each look over the left shoulder at the phone read +20 to +29 degrees against -5 face down, while the
 * picture showed the face square to the camera then (eyes 0.03-0.04 of the picture apart, ears 0.05-0.07) and in profile face
 * down (0.01, 0.02): a real turn of 70 or more. Nod and tilt are read as they are.
 */
const val HEAD_TURN_GAIN = 2.5

/**
 * How far below the ear line the nose tip lies on a head looking straight ahead, degrees (seen from the side, ears to nose). The
 * 13 Dec log (26.9) read a relaxed plank's head at a median 10 below in its first 15 s, and anatomy puts it near 15; taken as
 * level, it drew every relaxed head tucked chin to chest.
 */
const val NEUTRAL_NOSE_DROP_DEG = 12.0

/** The joints that only turn the head: the nose and the ears. */
val FACE_JOINTS: Set<HumanJoint> = setOf(HumanJoint.NOSE, HumanJoint.L_EAR, HumanJoint.R_EAR)

/** The heels: they only turn the feet, and a rig needs no rest position for them. */
val HEEL_JOINTS: Set<HumanJoint> = setOf(HumanJoint.L_HEEL, HumanJoint.R_HEEL)

/** The joints no bone runs to (the face's points and the heels): optional in a rig, and not part of the body's extent or floor. */
val UNBONED_JOINTS: Set<HumanJoint> = FACE_JOINTS + HEEL_JOINTS

/**
 * The bones the pose drives: each points from [from] to [to], hangs from [parent], and (the trunk and head) gets its twist from the
 * line [sideFrom] -> [sideTo] (right to left). Limbs take their twist from their parent. Bones a rig has but this list hasn't (the
 * CC rig's waist and twist bones, fingers, toes) keep their rest pose.
 */
enum class HumanBone(
    val parent: HumanBone?,
    val from: HumanJoint,
    val to: HumanJoint,
    val sideFrom: HumanJoint? = null,
    val sideTo: HumanJoint? = null,
) {
    HIPS(null, HumanJoint.HIPS, HumanJoint.CHEST, HumanJoint.R_HIP, HumanJoint.L_HIP),
    CHEST(HIPS, HumanJoint.HIPS, HumanJoint.CHEST, HumanJoint.R_SHOULDER, HumanJoint.L_SHOULDER),
    /** Chest to the head (between the ears): carries the head to where it is. Its rig bone is optional ([BoneMap.optional]). */
    NECK(CHEST, HumanJoint.CHEST, HumanJoint.HEAD, HumanJoint.R_SHOULDER, HumanJoint.L_SHOULDER),
    /** The skull, turned as the face is ([headFromFace]); without the face, along the neck. */
    HEAD(NECK, HumanJoint.CHEST, HumanJoint.HEAD, HumanJoint.R_SHOULDER, HumanJoint.L_SHOULDER),
    L_UPPER_ARM(CHEST, HumanJoint.L_SHOULDER, HumanJoint.L_ELBOW),
    L_FOREARM(L_UPPER_ARM, HumanJoint.L_ELBOW, HumanJoint.L_WRIST),
    R_UPPER_ARM(CHEST, HumanJoint.R_SHOULDER, HumanJoint.R_ELBOW),
    R_FOREARM(R_UPPER_ARM, HumanJoint.R_ELBOW, HumanJoint.R_WRIST),
    L_THIGH(HIPS, HumanJoint.L_HIP, HumanJoint.L_KNEE),
    L_CALF(L_THIGH, HumanJoint.L_KNEE, HumanJoint.L_ANKLE),
    L_FOOT(L_CALF, HumanJoint.L_ANKLE, HumanJoint.L_TOE),
    R_THIGH(HIPS, HumanJoint.R_HIP, HumanJoint.R_KNEE),
    R_CALF(R_THIGH, HumanJoint.R_KNEE, HumanJoint.R_ANKLE),
    R_FOOT(R_CALF, HumanJoint.R_ANKLE, HumanJoint.R_TOE),
    ;

    /** The foot's heel, which turns it about its length ([retarget]); null for every other bone. */
    val heel: HumanJoint? get() = when (this) { L_FOOT -> HumanJoint.L_HEEL; R_FOOT -> HumanJoint.R_HEEL; else -> null }
}

/**
 * The rotation of each driven bone away from the rig's rest pose, in model space ("delta": the bone's model-space rotation is
 * `delta * restRotation`). [rest] is where the joints are in the rig's bind pose; [measured] where they are now (same space, same
 * conventions). Missing joints leave their bones (and those hanging from them) following the parent.
 */
fun retarget(rest: Map<HumanJoint, Vec3>, measured: Map<HumanJoint, Vec3>): Map<HumanBone, Quat> {
    val out = LinkedHashMap<HumanBone, Quat>()
    for (bone in HumanBone.entries) { // parents come first in the enum
        val parentDelta = bone.parent?.let { out[it] } ?: Quat.IDENTITY
        val r0 = rest[bone.from]; val r1 = rest[bone.to]
        val m0 = measured[bone.from]; val m1 = measured[bone.to]
        if (r0 == null || r1 == null || m0 == null || m1 == null) { out[bone] = parentDelta; continue }
        val restDir = r1 - r0
        val nowDir = m1 - m0
        val sf = bone.sideFrom; val st = bone.sideTo
        val rs0 = sf?.let { rest[it] }; val rs1 = st?.let { rest[it] }
        val ms0 = sf?.let { measured[it] }; val ms1 = st?.let { measured[it] }
        out[bone] = if (bone == HumanBone.HEAD && headFromFace(rest, measured) != null) {
            // no further than [HEAD_TURN_LIMIT_DEG] from the chest (its parent), however the face reads
            val rel = headFromFace(rest, measured)!! * parentDelta.conjugate()
            val angle = rel.angleTo(Quat.IDENTITY)
            val limit = HEAD_TURN_LIMIT_DEG * kotlin.math.PI / 180
            (if (angle > limit) Quat.IDENTITY.slerp(rel, limit / angle) else rel) * parentDelta
        } else if (rs0 != null && rs1 != null && ms0 != null && ms1 != null) {
            Quat.fromToWithTwist(restDir, rs1 - rs0, nowDir, ms1 - ms0)
        } else if (bone.heel?.let { measured[it] } != null) {
            // a foot with its heel seen: aimed ankle to toe, and turned about that line until up its back (ankle minus heel) is
            // where the heel puts it; at rest the sole is flat, so that is straight up. Carried over from the shin instead, the
            // feet were rolled 27 and 51 degrees off on a forearm plank (25 Dec, FeetTest)
            Quat.fromToWithTwist(restDir, Vec3(0.0, 1.0, 0.0), nowDir, m0 - measured.getValue(bone.heel!!))
        } else {
            // a limb: carry the rest direction along with the parent, then the smallest turn onto the measured direction,
            // so its twist follows the parent instead of spinning freely
            Quat.fromTo(parentDelta.rotate(restDir), nowDir) * parentDelta
        }
    }
    return out
}

/**
 * The head's turn from the face ([measured]'s nose and ears): the ear-to-ear line gives its turn about the neck and its tilt, the
 * nose (in front of the ears) its nod. At rest the head faces the way the body does (from [rest]'s torso: across the shoulders,
 * then up the spine) with the ears level, so a face looking straight ahead turns it by nothing. Null without all three, or with
 * them on top of each other; the head then points along the neck, chest to between the ears, as it always did.
 */
fun headFromFace(rest: Map<HumanJoint, Vec3>, measured: Map<HumanJoint, Vec3>): Quat? {
    val nose = measured[HumanJoint.NOSE] ?: return null
    val le = measured[HumanJoint.L_EAR] ?: return null; val re = measured[HumanJoint.R_EAR] ?: return null
    val ls = rest[HumanJoint.L_SHOULDER] ?: return null; val rs = rest[HumanJoint.R_SHOULDER] ?: return null
    val hips = rest[HumanJoint.HIPS] ?: return null; val chest = rest[HumanJoint.CHEST] ?: return null
    val restSide = ls - rs
    val restUp = (chest - hips).normalized()
    // the nose's direction from the ears on a head looking straight ahead: forward, and a little down ([NEUTRAL_NOSE_DROP_DEG])
    val drop = NEUTRAL_NOSE_DROP_DEG * kotlin.math.PI / 180
    val restForward = (restSide cross restUp).normalized().let { f -> f * kotlin.math.cos(drop) - restUp * kotlin.math.sin(drop) }
    val side = le - re
    if (side.length < 1e-6 || restForward.length < 1e-9) return null
    var forward = (nose - Vec3.midpoint(le, re)).perpendicularTo(side.normalized())
    if (forward.length < 1e-6) return null
    var ears = side
    // the turn about the neck read [HEAD_TURN_GAIN] times over: the face's heading round the body's own up (its spine), from the
    // body's forward, turned on by the rest of the gain, nose and ears together
    val mls = measured[HumanJoint.L_SHOULDER]; val mrs = measured[HumanJoint.R_SHOULDER]
    val mlh = measured[HumanJoint.L_HIP]; val mrh = measured[HumanJoint.R_HIP]
    if (mls != null && mrs != null && mlh != null && mrh != null) {
        val up = Vec3.midpoint(mls, mrs) - Vec3.midpoint(mlh, mrh)
        val bodySide = mls - mrs
        if (up.length > 1e-6 && bodySide.length > 1e-6) {
            val u = up.normalized()
            val bodyForward = (bodySide cross u).normalized()
            val h = forward.perpendicularTo(u)
            if (h.length > 1e-6) {
                val yaw = kotlin.math.atan2((bodyForward cross h) dot u, bodyForward dot h)
                val more = Quat.axisAngle(u, yaw * (HEAD_TURN_GAIN - 1))
                forward = more.rotate(forward); ears = more.rotate(ears)
            }
        }
    }
    return Quat.fromToWithTwist(restForward, restSide, forward, ears)
}

/**
 * How far to move the whole character along [up] so its lowest posed joint rests on the floor: the pose only turns bones, so the
 * hips stay at standing height and a plank would float. [restHips] is the hips' rest position; the result is added to the rig's
 * root. Uses the driven joints' posed positions (from [rest] turned by [deltas]), which is close enough for contact points
 * (forearms, toes, knees); the mesh hangs a little below its joints, so renderers may add a small margin.
 */
fun groundOffset(rest: Map<HumanJoint, Vec3>, deltas: Map<HumanBone, Quat>, up: Vec3, stretch: Map<HumanBone, Double> = emptyMap()): Vec3 {
    val u = up.normalized()
    val posed = posedJoints(rest, deltas, stretch)
    if (posed.isEmpty()) return Vec3.ZERO
    val floor = rest.values.minOf { it dot u } // where the rest pose stands (its feet)
    val lowest = posed.values.minOf { it dot u }
    return u * (floor - lowest)
}

/**
 * Where the joints of [rest] go when the bones turn by [deltas] and the limbs are lengthened by [stretch] (see [BoneProportions]),
 * the hips staying put (before any [groundOffset]).
 */
fun posedJoints(rest: Map<HumanJoint, Vec3>, deltas: Map<HumanBone, Quat>, stretch: Map<HumanBone, Double> = emptyMap()): Map<HumanJoint, Vec3> {
    val hips = rest[HumanJoint.HIPS] ?: return emptyMap()
    val posed = LinkedHashMap<HumanJoint, Vec3>()
    posed[HumanJoint.HIPS] = hips
    for (bone in HumanBone.entries) { // walk the chain: each bone's end is its start plus its rest vector turned by its delta
        val r0 = rest[bone.from] ?: continue
        val r1 = rest[bone.to] ?: continue
        val start = posed[bone.from] ?: (hips + (deltas[HumanBone.HIPS] ?: Quat.IDENTITY).rotate(r0 - hips)).also { posed[bone.from] = it }
        posed.getOrPut(bone.to) { start + (deltas[bone] ?: Quat.IDENTITY).rotate((r1 - r0) * (stretch[bone] ?: 1.0)) }
    }
    return posed
}

/**
 * The pose turned (about the hips) so that [up], the true vertical as the phone's gravity sensor sees it in the same space, becomes
 * +Y. The detector's coordinates follow the camera, so a phone propped at a tilt tips the whole body (a plank looks like it slopes);
 * this undoes that. With no usable [up] the pose is returned as it is.
 */
fun levelToGravity(joints: Map<HumanJoint, Vec3>, up: Vec3): Map<HumanJoint, Vec3> {
    if (up.length < 1e-9) return joints
    val turn = Quat.fromTo(up, Vec3(0.0, 1.0, 0.0))
    val pivot = joints[HumanJoint.HIPS] ?: Vec3.ZERO
    return joints.mapValues { (_, v) -> pivot + turn.rotate(v - pivot) }
}

/**
 * One bone of a rig's skeleton, as the renderer loads it: its bind (rest) local rotation relative to its parent, and its rest
 * translation and scale (for [nodeMatrices]; rigs read from older rig.txt files leave them at none and one).
 */
data class RigBone(
    val name: String,
    val parent: String?,
    val bindLocal: Quat,
    val translation: Vec3 = Vec3.ZERO,
    val scale: Vec3 = Vec3(1.0, 1.0, 1.0),
)

/**
 * The local rotation of every bone of a rig, for the renderer to set: the driven bones turned by their [deltas] (model space, from
 * [retarget], keyed by the rig's bone name via a bone map), the others at rest. [bones] must list parents before children.
 */
fun poseSkeleton(bones: List<RigBone>, deltas: Map<String, Quat>): Map<String, Quat> {
    val bindGlobal = HashMap<String, Quat>()
    val global = HashMap<String, Quat>()
    val local = LinkedHashMap<String, Quat>()
    for (b in bones) {
        val parentBind = b.parent?.let { bindGlobal.getValue(it) } ?: Quat.IDENTITY
        val parentNow = b.parent?.let { global.getValue(it) } ?: Quat.IDENTITY
        val bind = parentBind * b.bindLocal
        bindGlobal[b.name] = bind
        // a driven bone: its rest orientation turned by its delta; otherwise it keeps its rest offset from its (moved) parent
        val now = deltas[b.name]?.let { it * bind } ?: (parentNow * b.bindLocal)
        global[b.name] = now
        local[b.name] = (parentNow.conjugate() * now).normalized()
    }
    return local
}

/** Which bone of a particular rig each [HumanBone] drives. */
class BoneMap(
    val names: Map<HumanBone, String>,
    /** Bones a rig of this kind may lack: it still loads, and they are left at rest (they follow their parent). */
    val optional: Set<HumanBone> = emptySet(),
) {
    fun deltasByName(deltas: Map<HumanBone, Quat>): Map<String, Quat> =
        deltas.mapNotNull { (bone, q) -> names[bone]?.let { it to q } }.toMap()

    companion object {
        /**
         * Reallusion Character Creator / AccuRig rigs (`CC_Base_*`), as in the Stylized Skeleton. The chest drives Spine02, the top of
         * the CC spine (Waist and Spine01 below it keep their rest pose for now; spreading the bend over them is a refinement).
         */
        val CC_BASE = BoneMap(
            mapOf(
                HumanBone.HIPS to "CC_Base_Hip",
                HumanBone.CHEST to "CC_Base_Spine02",
                // the neck: undriven, the Stylized Skeleton's rest neck leans 40 degrees forward, which in a plank points at the floor
                HumanBone.NECK to "CC_Base_NeckTwist01",
                HumanBone.HEAD to "CC_Base_Head",
                HumanBone.L_UPPER_ARM to "CC_Base_L_Upperarm",
                HumanBone.L_FOREARM to "CC_Base_L_Forearm",
                HumanBone.R_UPPER_ARM to "CC_Base_R_Upperarm",
                HumanBone.R_FOREARM to "CC_Base_R_Forearm",
                HumanBone.L_THIGH to "CC_Base_L_Thigh",
                HumanBone.L_CALF to "CC_Base_L_Calf",
                HumanBone.L_FOOT to "CC_Base_L_Foot",
                HumanBone.R_THIGH to "CC_Base_R_Thigh",
                HumanBone.R_CALF to "CC_Base_R_Calf",
                HumanBone.R_FOOT to "CC_Base_R_Foot",
            ),
            optional = setOf(HumanBone.NECK),
        )
    }
}

/**
 * MediaPipe's world coordinates (x right, y down, z away from the camera, metres) in model space (Y up, Z towards the camera):
 * flipping two axes keeps it right-handed, so rotations mean the same. The picture is the camera's own (not mirrored), as the
 * pose detector sees it.
 */
fun mediaPipeWorldToModel(v: Vec3) = Vec3(v.x, -v.y, -v.z)

/** The canonical joints from the landmarks' 3D world positions, in model space; joints without a world position are left out. */
fun jointsFromWorldLandmarks(landmarks: List<Landmark>): Map<HumanJoint, Vec3> =
    jointsFromLandmarks { i -> landmarks.getOrNull(i)?.world?.let(::mediaPipeWorldToModel) }

/**
 * The joints to pose from: [jointsFromWorldLandmarks] without a heel that can't be trusted ([unreliable]: unsure, past the picture's
 * edge, or its foot rebuilt), so that foot is aimed ankle to toe alone rather than turned by a heel that no longer matches it.
 */
fun jointsToPose(landmarks: List<Landmark>, unreliable: Set<HumanJoint>): Map<HumanJoint, Vec3> =
    jointsFromWorldLandmarks(landmarks).filterKeys { it !in HEEL_JOINTS || it !in unreliable }

/**
 * The canonical joints from MediaPipe's 33 landmarks, given as model-space points (see the caller for the conversion from
 * MediaPipe's axes). Joints whose landmarks are missing are left out.
 */
fun jointsFromLandmarks(p: (Int) -> Vec3?): Map<HumanJoint, Vec3> {
    val out = LinkedHashMap<HumanJoint, Vec3>()
    fun put(j: HumanJoint, v: Vec3?) { if (v != null) out[j] = v }
    val ls = p(PoseIdx.L_SHOULDER); val rs = p(PoseIdx.R_SHOULDER)
    val lh = p(PoseIdx.L_HIP); val rh = p(PoseIdx.R_HIP)
    put(HumanJoint.L_SHOULDER, ls); put(HumanJoint.R_SHOULDER, rs)
    put(HumanJoint.L_HIP, lh); put(HumanJoint.R_HIP, rh)
    if (ls != null && rs != null) put(HumanJoint.CHEST, Vec3.midpoint(ls, rs))
    if (lh != null && rh != null) put(HumanJoint.HIPS, Vec3.midpoint(lh, rh))
    val le = p(PoseIdx.L_EAR); val re = p(PoseIdx.R_EAR)
    put(HumanJoint.HEAD, if (le != null && re != null) Vec3.midpoint(le, re) else p(PoseIdx.NOSE))
    put(HumanJoint.NOSE, p(PoseIdx.NOSE)); put(HumanJoint.L_EAR, le); put(HumanJoint.R_EAR, re)
    put(HumanJoint.L_ELBOW, p(PoseIdx.L_ELBOW)); put(HumanJoint.L_WRIST, p(PoseIdx.L_WRIST))
    put(HumanJoint.R_ELBOW, p(PoseIdx.R_ELBOW)); put(HumanJoint.R_WRIST, p(PoseIdx.R_WRIST))
    put(HumanJoint.L_KNEE, p(PoseIdx.L_KNEE)); put(HumanJoint.L_ANKLE, p(PoseIdx.L_ANKLE)); put(HumanJoint.L_TOE, p(PoseIdx.L_FOOT_INDEX))
    put(HumanJoint.R_KNEE, p(PoseIdx.R_KNEE)); put(HumanJoint.R_ANKLE, p(PoseIdx.R_ANKLE)); put(HumanJoint.R_TOE, p(PoseIdx.R_FOOT_INDEX))
    put(HumanJoint.L_HEEL, p(PoseIdx.L_HEEL)); put(HumanJoint.R_HEEL, p(PoseIdx.R_HEEL))
    return out
}

/**
 * "Up" in the screen's axes (x right, y up, z out of the screen) from "up" in the phone's own axes (the same, for the phone held
 * in its natural orientation), for a display turned [quarterTurns] x 90 degrees: Android's Surface.ROTATION_0..270, or on iOS
 * portrait 0, landscapeRight 1, portraitUpsideDown 2, landscapeLeft 3. The camera frames are upright for the screen, so this is
 * the first step to the detector's space. Gravity's "up" is minus the accelerometer's gravity vector.
 */
fun screenUpFromDevice(up: Vec3, quarterTurns: Int): Vec3 = when (((quarterTurns % 4) + 4) % 4) {
    1 -> Vec3(-up.y, up.x, up.z)
    2 -> Vec3(-up.x, -up.y, up.z)
    3 -> Vec3(up.y, -up.x, up.z)
    else -> up
}

/**
 * Screen "up" in the model space of the detector's world landmarks (after [mediaPipeWorldToModel]), ready for [levelToGravity].
 * The back camera looks through the screen like a window, so its space is the screen's. The front camera looks out of the screen
 * at the person and its frames are not mirrored (on either phone): its right is the screen's left and "towards the camera" is into
 * the screen, a half turn about Y.
 */
fun cameraUpInModel(screenUp: Vec3, front: Boolean): Vec3 =
    if (front) Vec3(-screenUp.x, screenUp.y, -screenUp.z) else screenUp


/**
 * The limbs the pose may lengthen to fit the player ([BoneProportions]): the trunk, head and feet keep the character's own.
 */
val STRETCHABLE: List<HumanBone> = listOf(
    HumanBone.L_UPPER_ARM, HumanBone.R_UPPER_ARM, HumanBone.L_FOREARM, HumanBone.R_FOREARM,
    HumanBone.L_THIGH, HumanBone.R_THIGH, HumanBone.L_CALF, HumanBone.R_CALF,
)

/**
 * Fitting the character's limbs to the player: each limb's length against the torso (hips to chest), learned from the frames seen,
 * compared with the character's own. Taken at the 75th percentile, not the median: a limb pointing at the camera looks shorter,
 * never longer, so the higher readings are the truer ones. Left and right share a length. Kept within [MIN]..[MAX], so a bad
 * stretch of frames can't make a monster.
 */
class BoneProportions(private val window: Int = 240, private val minSamples: Int = 20) {
    private val kinds = mapOf(
        "upper" to listOf(HumanJoint.L_SHOULDER to HumanJoint.L_ELBOW, HumanJoint.R_SHOULDER to HumanJoint.R_ELBOW),
        "fore" to listOf(HumanJoint.L_ELBOW to HumanJoint.L_WRIST, HumanJoint.R_ELBOW to HumanJoint.R_WRIST),
        "thigh" to listOf(HumanJoint.L_HIP to HumanJoint.L_KNEE, HumanJoint.R_HIP to HumanJoint.R_KNEE),
        "shin" to listOf(HumanJoint.L_KNEE to HumanJoint.L_ANKLE, HumanJoint.R_KNEE to HumanJoint.R_ANKLE),
    )
    private val ratios = HashMap<String, ArrayDeque<Double>>()

    /** One frame's joints (only the ones really seen: guessed joints would teach the guesses back). */
    fun observe(joints: Map<HumanJoint, Vec3>) {
        val torso = joints[HumanJoint.HIPS]?.let { h -> joints[HumanJoint.CHEST]?.let { (it - h).length } } ?: return
        if (torso < 1e-6) return
        for ((kind, limbs) in kinds) for ((a, b) in limbs) {
            val pa = joints[a] ?: continue; val pb = joints[b] ?: continue
            val q = ratios.getOrPut(kind) { ArrayDeque() }
            q.addLast((pb - pa).length / torso); while (q.size > window) q.removeFirst()
        }
    }

    /** How much to lengthen each limb of a character whose rest joints are [rest]; empty until enough has been seen. */
    fun stretch(rest: Map<HumanJoint, Vec3>): Map<HumanBone, Double> = proportionStretch(rest) { kind ->
        ratios[kind]?.takeIf { it.size >= minSamples }?.sorted()?.let { q -> q[(q.size * 0.75).toInt().coerceAtMost(q.size - 1)] }
    }

    companion object {
        const val MIN = 0.75
        const val MAX = 1.4
        private val KIND = mapOf(
            HumanBone.L_UPPER_ARM to "upper", HumanBone.R_UPPER_ARM to "upper", HumanBone.L_FOREARM to "fore", HumanBone.R_FOREARM to "fore",
            HumanBone.L_THIGH to "thigh", HumanBone.R_THIGH to "thigh", HumanBone.L_CALF to "shin", HumanBone.R_CALF to "shin",
        )

        /**
         * An average adult's limbs against the torso (shoulder midpoint to hip midpoint, about 0.50 m): upper arm 0.33 m, forearm
         * (elbow to wrist) 0.26 m, thigh 0.45 m, shin 0.43 m. Stylised characters stray from it (the Stylized Skeleton's humerus is
         * 0.9x its forearm, an adult's about 1.25x), so this fits a character to a typical body without measuring anyone. Measuring
         * the player ([observe]) needs the detector's 3D points: from a flat 2D log, foreshortening and perspective swamp it (on the
         * 30 Nov log it shrank every limb by about a fifth).
         */
        val AVERAGE_ADULT: Map<String, Double> = mapOf("upper" to 0.66, "fore" to 0.52, "thigh" to 0.90, "shin" to 0.86)

        /** The stretch fitting [rest]'s limbs to the ratios [target] gives (limb kind -> length / torso; null: leave it). */
        fun proportionStretch(rest: Map<HumanJoint, Vec3>, target: (String) -> Double?): Map<HumanBone, Double> {
            val torso = (rest.getValue(HumanJoint.CHEST) - rest.getValue(HumanJoint.HIPS)).length
            val out = HashMap<HumanBone, Double>()
            for ((bone, kind) in KIND) {
                val want = target(kind) ?: continue
                val character = (rest.getValue(bone.to) - rest.getValue(bone.from)).length / torso
                out[bone] = (want / character).coerceIn(MIN, MAX)
            }
            return out
        }

        /** The stretch fitting [rest] to [AVERAGE_ADULT]. */
        fun averageAdult(rest: Map<HumanJoint, Vec3>): Map<HumanBone, Double> = proportionStretch(rest) { AVERAGE_ADULT[it] }
    }
}

/** 4x4 matrices, column-major (glTF's and the renderers' order). */
internal fun mat4Mul(a: DoubleArray, b: DoubleArray): DoubleArray {
    val o = DoubleArray(16)
    for (c in 0..3) for (r in 0..3) { var v = 0.0; for (k in 0..3) v += a[4 * k + r] * b[4 * c + k]; o[4 * c + r] = v }
    return o
}

private fun mat4Trs(t: Vec3, q: Quat, s: Vec3): DoubleArray = trsColumnMajor(t, q, s).map { it.toDouble() }.toDoubleArray()

/** A stretch by [k] along the unit axis [a], nothing across it. */
private fun mat4Stretch(a: Vec3, k: Double): DoubleArray {
    val m = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0)
    val v = doubleArrayOf(a.x, a.y, a.z)
    for (c in 0..2) for (r in 0..2) m[4 * c + r] += (k - 1) * v[r] * v[c]
    return m
}

/**
 * Every node's local matrix for the renderer to set: rest translation (the root also moved by [rootOffset]), the pose's rotation
 * ([locals]), and for a bone in [stretch] a lengthening along its own axis (towards its farthest child, the next joint), so the
 * limb's mesh gets longer, not thicker. The bone at its end undoes that stretch in its own matrix, which still puts it at the
 * stretched end but keeps everything below it unskewed however the joint bends:
 *
 *     local = T(t) * S_parent^-1 * R * S_self * S_rest
 *
 * Twist and helper bones at the bone's start inherit the stretch, as the mesh they carry should.
 */
fun nodeMatrices(bones: List<RigBone>, locals: Map<String, Quat>, stretch: Map<String, Double>, rootOffset: Vec3): Map<String, FloatArray> {
    val children = bones.groupBy { it.parent }
    // each bone's axis and end child: its farthest child, where the next joint is
    val end = bones.associate { b -> b.name to children[b.name]?.maxByOrNull { it.translation.length }?.takeIf { it.translation.length > 1e-6 } }
    val out = LinkedHashMap<String, FloatArray>()
    for (b in bones) {
        val t = if (b.parent == null) b.translation + rootOffset else b.translation
        var m = mat4Trs(t, locals[b.name] ?: b.bindLocal, Vec3(1.0, 1.0, 1.0))
        val parent = b.parent
        val pk = parent?.let { stretch[it] }
        if (parent != null && pk != null && end[parent]?.name == b.name) {
            m = mat4Mul(mat4Trs(t, Quat.IDENTITY, Vec3(1.0, 1.0, 1.0)), mat4Mul(mat4Stretch(b.translation.normalized(), 1 / pk), mat4Trs(Vec3.ZERO, locals[b.name] ?: b.bindLocal, Vec3(1.0, 1.0, 1.0))))
        }
        val k = stretch[b.name]
        val e = end[b.name]
        if (k != null && e != null) m = mat4Mul(m, mat4Stretch(e.translation.normalized(), k))
        m = mat4Mul(m, mat4Trs(Vec3.ZERO, Quat.IDENTITY, b.scale))
        out[b.name] = FloatArray(16) { m[it].toFloat() }
    }
    return out
}

/**
 * In a forearm plank an elbow's joint sits about this far above the floor (the forearm under it), at the rig's scale (m). Measured
 * on the Stylized Skeleton's mesh (6 Dec log, 35 s): with the elbow joints 4 cm up the forearms' undersides were 1.6 and 2.6 cm
 * above the ground, so the forearm is about 2 cm thick under its joint.
 */
const val PLANK_ELBOW_HEIGHT = 0.02
/**
 * How far above the floor the wrist's joint sits in a forearm plank, metres: a fist resting on its little-finger side props it up.
 * Measured the same way: the fist reaches 5 to 6 cm under the wrist's joint (at the elbow's height it sank into the ground; at
 * 9 cm it floated 4.5 cm). The forearm rises gently from the elbow to it.
 */
const val PLANK_WRIST_HEIGHT = 0.06
/**
 * How far above the floor a knee's joint sits in a knee plank, metres: the kneecap and the top of the shin under it. An adult's
 * knee is about 10 cm deep front to back, so about half of that; not yet measured on the Stylized Skeleton's mesh.
 */
const val PLANK_KNEE_HEIGHT = 0.05

/**
 * What a plank rests on at the front: the forearms (the elbows a forearm's thickness over the floor, the fists propping the wrists)
 * or the hands (a high plank: the arms straight, the wrists over flat hands). [left] and [right] are the contacts, [height] how far
 * their joints sit over the floor.
 */
enum class Prop(val left: HumanJoint, val right: HumanJoint, val height: Double) {
    FOREARMS(HumanJoint.L_ELBOW, HumanJoint.R_ELBOW, PLANK_ELBOW_HEIGHT),
    HANDS(HumanJoint.L_WRIST, HumanJoint.R_WRIST, PLANK_WRIST_HEIGHT),
}

/**
 * What a plank rests on at the back: the balls of the feet, or the knees in a knee plank (the picture's type: [PlankType.KNEE],
 * [PlankType.HIGH_KNEE]). [left] and [right] are the contacts.
 */
enum class Base(val left: HumanJoint, val right: HumanJoint) {
    FEET(HumanJoint.L_TOE, HumanJoint.R_TOE),
    KNEES(HumanJoint.L_KNEE, HumanJoint.R_KNEE);

    companion object {
        /** What a plank of [type] rests on at the front and at the back. */
        fun of(type: PlankType): Pair<Prop, Base> = when (type) {
            PlankType.FOREARM -> Prop.FOREARMS to FEET
            PlankType.HIGH -> Prop.HANDS to FEET
            PlankType.KNEE -> Prop.FOREARMS to KNEES
            PlankType.HIGH_KNEE -> Prop.HANDS to KNEES
        }
    }
}

/**
 * The turn, about [root], that brings [contact] to height [targetY] in the vertical plane through them (keeping its heading
 * along the floor), or null when it is already within [tolerance]. Out of reach, it goes as near as the limb allows.
 */
fun swingTo(root: Vec3, contact: Vec3, targetY: Double, tolerance: Double = 0.0): Quat? {
    if (abs(contact.y - targetY) <= tolerance) return null
    val v = contact - root
    val up = Vec3(0.0, 1.0, 0.0)
    val h = v.perpendicularTo(up).takeIf { it.length > 1e-6 }?.normalized() ?: return null
    val sinNew = ((targetY - root.y) / v.length).coerceIn(-1.0, 1.0)
    return Quat.fromTo(v, (h * sqrt(1 - sinNew * sinNew) + up * sinNew) * v.length)
}

/**
 * Kneeling ([m], levelled, changed in place): a shin whose ball of the foot would sink under the floor (a kneecap,
 * [PLANK_KNEE_HEIGHT], under the lower knee) swings up about its knee until it is [ballHeight] over it. The detector's depth keeps
 * a kneeler's legs near straight (14 Dec 26.20 run), so set on its knees the feet would go through the floor.
 */
fun liftShins(m: MutableMap<HumanJoint, Vec3>, ballHeight: Double) {
    val floor = listOfNotNull(m[HumanJoint.L_KNEE], m[HumanJoint.R_KNEE]).minOfOrNull { it.y }?.minus(PLANK_KNEE_HEIGHT) ?: return
    for ((knee, ankle, toe) in listOf(
        Triple(HumanJoint.L_KNEE, HumanJoint.L_ANKLE, HumanJoint.L_TOE), Triple(HumanJoint.R_KNEE, HumanJoint.R_ANKLE, HumanJoint.R_TOE),
    )) {
        val k = m[knee] ?: continue; val t = m[toe] ?: m[ankle] ?: continue
        if (t.y >= floor + ballHeight) continue
        val q = swingTo(k, t, floor + ballHeight) ?: continue
        for (j in listOf(ankle, toe, heelOf(ankle))) m[j]?.let { m[j] = k + q.rotate(it - k) } // the foot swings whole, heel too
    }
}

/** The heel of the foot whose ankle is [ankle]. */
fun heelOf(ankle: HumanJoint): HumanJoint = if (ankle == HumanJoint.L_ANKLE) HumanJoint.L_HEEL else HumanJoint.R_HEEL

/**
 * A forearm plank's floor found from the body itself, for when gravity can't be trusted: the detector's 3D points don't follow the
 * phone's tilt closely, and a camera low and close (the front camera by the head) tilts the body in the picture by perspective
 * (18 degrees on the first 3D log), so levelling by the phone's gravity left one elbow in the air. Instead:
 *
 * 1. Feet past the picture's edge ([unreliable] ankles and toes; knees too) are rebuilt: the leg carries straight on from hip and
 *    knee (or, kneeless, from the body's line), a shin's length past the knee (the rig's, scaled by the person's thigh or torso),
 *    and the ball of the foot sits an ankle's height below the ankle, towards the floor.
 * 2. The floor is the plane that holds the shoulder line (left to right) and touches both elbows (a forearm's thickness below their
 *    centres) and the balls of both feet.
 * 3. The forearms lie flat: the wrists come down to their elbows' height.
 * 4. Everything turns so that floor is level (+Y up), about the elbows.
 *
 * Returns the joints and the turn applied (for the camera, as levelling's), or null when the arms or hips aren't there.
 */
fun groundPlank(
    joints: Map<HumanJoint, Vec3>, unreliable: Set<HumanJoint>, rest: Map<HumanJoint, Vec3>, prop: Prop = Prop.FOREARMS, base: Base = Base.FEET,
): Pair<Map<HumanJoint, Vec3>, Quat>? {
    val m = LinkedHashMap(joints)
    fun need(k: HumanJoint) = m[k]
    val ls = need(HumanJoint.L_SHOULDER) ?: return null; val rs = need(HumanJoint.R_SHOULDER) ?: return null
    val le = need(HumanJoint.L_ELBOW) ?: return null; val re = need(HumanJoint.R_ELBOW) ?: return null
    val lh = need(HumanJoint.L_HIP) ?: return null; val rh = need(HumanJoint.R_HIP) ?: return null
    val chest = Vec3.midpoint(ls, rs); val hips = Vec3.midpoint(lh, rh)
    val restTorso = (rest.getValue(HumanJoint.CHEST) - rest.getValue(HumanJoint.HIPS)).length
    val scale = (chest - hips).length / restTorso
    val ankleHeight = (rest.getValue(HumanJoint.L_ANKLE).y - rest.getValue(HumanJoint.L_TOE).y) * scale
    val side = ((ls - rs) + (lh - rh)).normalized()

    // 1. the legs, rebuilt where the picture lost them
    rebuildPlankLegs(m, unreliable, rest)
    val la = m.getValue(HumanJoint.L_ANKLE); val ra = m.getValue(HumanJoint.R_ANKLE)
    // the front contacts: the elbows, or in a high plank the wrists ([prop])
    val lc = m[prop.left] ?: return null; val rc = m[prop.right] ?: return null
    val elbowMid = Vec3.midpoint(lc, rc); val ankleMid = Vec3.midpoint(la, ra)

    // 2. the floor through the elbows and the balls of the feet, holding the shoulder line; found in two passes, since the balls
    //    sit below the ankles along the floor's normal
    fun normalFor(contactFeet: Vec3, contactElbows: Vec3): Vec3 {
        val along = (contactFeet - contactElbows).perpendicularTo(side).normalized()
        val n = (side cross along).normalized()
        return if (n.dot(chest - elbowMid) >= 0) n else n * -1.0
    }
    // (kneeling, through the elbows and the knees, a kneecap under them)
    val backMid = if (base == Base.KNEES) Vec3.midpoint(m.getValue(HumanJoint.L_KNEE), m.getValue(HumanJoint.R_KNEE)) else ankleMid
    val backHeight = if (base == Base.KNEES) PLANK_KNEE_HEIGHT * scale else ankleHeight
    var n = normalFor(backMid, elbowMid)
    repeat(2) { n = normalFor(backMid - n * backHeight, elbowMid - n * (prop.height * scale)) }

    // the balls of the feet: seen toes are kept; lost ones sit an ankle's height below the ankle
    for ((ankleJ, toeJ) in listOf(HumanJoint.L_ANKLE to HumanJoint.L_TOE, HumanJoint.R_ANKLE to HumanJoint.R_TOE)) {
        if (m[toeJ] == null || toeJ in unreliable || ankleJ in unreliable) m[toeJ] = m.getValue(ankleJ) - n * ankleHeight
    }
    // 3. forearms flat on the floor (in a forearm plank)
    if (prop == Prop.FOREARMS) for ((elbowJ, wristJ) in listOf(HumanJoint.L_ELBOW to HumanJoint.L_WRIST, HumanJoint.R_ELBOW to HumanJoint.R_WRIST)) {
        val w = m[wristJ] ?: continue
        val e = m.getValue(elbowJ)
        m[wristJ] = w - n * ((w - e) dot n)
    }
    // 4. level the floor, about the elbows
    val turn = Quat.fromTo(n, Vec3(0.0, 1.0, 0.0))
    val levelled = LinkedHashMap(m.mapValues { (_, v) -> elbowMid + turn.rotate(v - elbowMid) })
    if (base == Base.KNEES) liftShins(levelled, ankleHeight)
    return levelled to turn
}

/**
 * The legs of a plank ([m], changed in place) rebuilt where the picture lost them ([unreliable]): a lost knee carries on along the
 * body line a thigh's length from the hip (the rest pose's, to the body's scale), a lost ankle along the thigh a shin's length.
 */
fun rebuildPlankLegs(m: MutableMap<HumanJoint, Vec3>, unreliable: Set<HumanJoint>, rest: Map<HumanJoint, Vec3>) {
    val ls = m[HumanJoint.L_SHOULDER] ?: return; val rs = m[HumanJoint.R_SHOULDER] ?: return
    val lh = m[HumanJoint.L_HIP] ?: return; val rh = m[HumanJoint.R_HIP] ?: return
    val chest = Vec3.midpoint(ls, rs); val hips = Vec3.midpoint(lh, rh)
    val scale = (chest - hips).length / (rest.getValue(HumanJoint.CHEST) - rest.getValue(HumanJoint.HIPS)).length
    val restThigh = (rest.getValue(HumanJoint.L_KNEE) - rest.getValue(HumanJoint.L_HIP)).length
    val restShin = (rest.getValue(HumanJoint.L_ANKLE) - rest.getValue(HumanJoint.L_KNEE)).length
    val bodyLine = (hips - chest).normalized()
    for ((hipJ, kneeJ, ankleJ) in listOf(
        Triple(HumanJoint.L_HIP, HumanJoint.L_KNEE, HumanJoint.L_ANKLE), Triple(HumanJoint.R_HIP, HumanJoint.R_KNEE, HumanJoint.R_ANKLE),
    )) {
        val hip = m.getValue(hipJ)
        val kneeOk = m[kneeJ] != null && kneeJ !in unreliable
        val thighLen = if (kneeOk) (m.getValue(kneeJ) - hip).length else restThigh * scale
        if (!kneeOk) m[kneeJ] = hip + bodyLine * thighLen
        if (m[ankleJ] == null || ankleJ in unreliable) {
            val knee = m.getValue(kneeJ)
            m[ankleJ] = knee + (knee - hip).normalized() * (restShin * thighLen / restThigh)
        }
    }
}

/**
 * A plank turned by a ground found earlier ([turn], from the detector's axes to level ground: [plankGroundTurn] of a seated
 * plank) rather than found again on this frame: the legs rebuilt where the picture lost them ([rebuildPlankLegs]), the balls of lost
 * feet an ankle's height under the ankle, the forearms laid on the floor ([layForearms]), and every limb the detector saw left where
 * it saw it, so a foot lifted a few centimetres is drawn lifted. Null without shoulders and hips.
 */
fun heldPlank(
    joints: Map<HumanJoint, Vec3>, unreliable: Set<HumanJoint>, rest: Map<HumanJoint, Vec3>, turn: Quat, prop: Prop = Prop.FOREARMS,
    base: Base = Base.FEET,
    /** Lay the forearms on the floor (false: as seen). */
    lay: Boolean = true,
): Map<HumanJoint, Vec3>? {
    val m = LinkedHashMap(joints)
    val ls = m[HumanJoint.L_SHOULDER] ?: return null; val rs = m[HumanJoint.R_SHOULDER] ?: return null
    val lh = m[HumanJoint.L_HIP] ?: return null; val rh = m[HumanJoint.R_HIP] ?: return null
    if (m[HumanJoint.L_ELBOW] == null || m[HumanJoint.R_ELBOW] == null || m[prop.left] == null || m[prop.right] == null) return null
    rebuildPlankLegs(m, unreliable, rest)
    val scale = (Vec3.midpoint(ls, rs) - Vec3.midpoint(lh, rh)).length / (rest.getValue(HumanJoint.CHEST) - rest.getValue(HumanJoint.HIPS)).length
    val ankleHeight = (rest.getValue(HumanJoint.L_ANKLE).y - rest.getValue(HumanJoint.L_TOE).y) * scale
    val turned = LinkedHashMap(m.mapValues { (_, v) -> turn.rotate(v) })
    for ((ankleJ, toeJ) in listOf(HumanJoint.L_ANKLE to HumanJoint.L_TOE, HumanJoint.R_ANKLE to HumanJoint.R_TOE)) {
        if (turned[toeJ] == null || toeJ in unreliable || ankleJ in unreliable) turned[toeJ] = turned.getValue(ankleJ) - Vec3(0.0, ankleHeight, 0.0)
    }
    if (base == Base.KNEES) liftShins(turned, ankleHeight)
    return if (prop == Prop.FOREARMS && lay) layForearms(turned) else turned
}

/**
 * The turn that takes a plank from the detector's axes ([seen]) to how it was seated ([seated]: the posed joints), read off the
 * torso (hips to chest, and the shoulder and hip lines), which no limb fix moves. Null without shoulders and hips in both.
 */
fun plankGroundTurn(seen: Map<HumanJoint, Vec3>, seated: Map<HumanJoint, Vec3>): Quat? {
    fun frame(m: Map<HumanJoint, Vec3>): Pair<Vec3, Vec3>? {
        val ls = m[HumanJoint.L_SHOULDER] ?: return null; val rs = m[HumanJoint.R_SHOULDER] ?: return null
        val lh = m[HumanJoint.L_HIP] ?: return null; val rh = m[HumanJoint.R_HIP] ?: return null
        return (Vec3.midpoint(ls, rs) - Vec3.midpoint(lh, rh)) to ((ls - rs) + (lh - rh))
    }
    val (fd, fs) = frame(seen) ?: return null; val (td, ts) = frame(seated) ?: return null
    if (fd.length < 1e-9 || td.length < 1e-9) return null
    return Quat.fromToWithTwist(fd, fs, td, ts).normalized()
}

/**
 * [measured] (a plank levelled by [groundPlank]) tipped about the shoulder line, through the elbows, until the *character's* own
 * contacts meet: its elbows a forearm's thickness ([PLANK_ELBOW_HEIGHT]) above the floor and the balls of its feet on it, posed with
 * [rest]'s proportions and [stretch]. The floor was found on the person, whose limbs aren't the character's; posed with the person's
 * angles, the character's toes sank or its elbows lifted (forearms 3 cm in the air on the first 3D log). A bisection on the tip,
 * within 30 degrees either way. The forearms stay flat on the floor, wrist to elbow. Returns the tipped joints and the tip (for
 * the camera).
 */
/**
 * [measured] (a plank) tipped by [angle] about the shoulder line through the elbows (the axis [plankTipAxis] gives), the forearms
 * then laid on the floor: each wrist [PLANK_WRIST_HEIGHT] - [PLANK_ELBOW_HEIGHT] above its elbow, propped by the fist.
 */
fun tipPlank(measured: Map<HumanJoint, Vec3>, angle: Double, prop: Prop = Prop.FOREARMS, base: Base = Base.FEET, ballHeight: Double = 0.0): Map<HumanJoint, Vec3> {
    val (axis, pivot) = plankTipAxis(measured, prop) ?: return measured
    val q = Quat.axisAngle(axis, angle)
    val tipped = LinkedHashMap(measured.mapValues { (_, v) -> pivot + q.rotate(v - pivot) })
    if (base == Base.KNEES) liftShins(tipped, ballHeight)
    return if (prop == Prop.FOREARMS) layForearms(tipped) else tipped
}

/** Each wrist at its elbow's height plus the fist's prop ([PLANK_WRIST_HEIGHT] - [PLANK_ELBOW_HEIGHT]): the forearm on the floor. */
fun layForearms(m: Map<HumanJoint, Vec3>): Map<HumanJoint, Vec3> {
    val out = LinkedHashMap(m)
    for ((e, w) in listOf(HumanJoint.L_ELBOW to HumanJoint.L_WRIST, HumanJoint.R_ELBOW to HumanJoint.R_WRIST)) {
        val ep = out[e] ?: continue; val wp = out[w] ?: continue
        out[w] = Vec3(wp.x, ep.y + PLANK_WRIST_HEIGHT - PLANK_ELBOW_HEIGHT, wp.z)
    }
    return out
}

/** The shoulder line, level, and the point between the front contacts ([prop]): what a plank tips about. Null without them. */
fun plankTipAxis(measured: Map<HumanJoint, Vec3>, prop: Prop = Prop.FOREARMS): Pair<Vec3, Vec3>? {
    val ls = measured[HumanJoint.L_SHOULDER] ?: return null; val rs = measured[HumanJoint.R_SHOULDER] ?: return null
    val le = measured[prop.left] ?: return null; val re = measured[prop.right] ?: return null
    val axis = (ls - rs).perpendicularTo(Vec3(0.0, 1.0, 0.0)).takeIf { it.length > 1e-9 }?.normalized() ?: return null
    return axis to Vec3.midpoint(le, re)
}

/** How far above the floor each joint sits when it is a contact: forearms, fists and knees in a plank, the ball of the foot otherwise. */
fun contactClearance(joint: HumanJoint, ballHeight: Double): Double = when (joint) {
    HumanJoint.L_ELBOW, HumanJoint.R_ELBOW -> PLANK_ELBOW_HEIGHT
    HumanJoint.L_WRIST, HumanJoint.R_WRIST -> PLANK_WRIST_HEIGHT
    HumanJoint.L_KNEE, HumanJoint.R_KNEE -> PLANK_KNEE_HEIGHT
    else -> ballHeight
}

fun seatPlank(
    rest: Map<HumanJoint, Vec3>, measured: Map<HumanJoint, Vec3>, stretch: Map<HumanBone, Double>, prop: Prop = Prop.FOREARMS,
    base: Base = Base.FEET,
): Pair<Map<HumanJoint, Vec3>, Quat> {
    val axis = plankTipAxis(measured, prop)?.first ?: return measured to Quat.IDENTITY
    // the ball of the foot's joint sits this far above the floor in the rest pose (the rig's floor is its lowest joint's level,
    // [groundOffset], and the rest pose stands on the floor at y = 0)
    val ballHeight = listOfNotNull(rest[HumanJoint.L_TOE], rest[HumanJoint.R_TOE]).minOfOrNull { it.y } ?: 0.0
    fun tipped(angle: Double): Map<HumanJoint, Vec3> = tipPlank(measured, angle, prop, base, ballHeight)
    val backHeight = if (base == Base.KNEES) PLANK_KNEE_HEIGHT else ballHeight
    fun gap(angle: Double): Double? {
        val p = posedJoints(rest, retarget(rest, tipped(angle)), stretch)
        val e = listOfNotNull(p[prop.left], p[prop.right]).minOfOrNull { it.y } ?: return null
        val t = listOfNotNull(p[base.left], p[base.right]).minOfOrNull { it.y } ?: return null
        return (e - prop.height) - (t - backHeight) // both contacts' floor levels: under the forearm and under the foot (or knee)
    }
    val limit = 30 * kotlin.math.PI / 180
    var lo = -limit; var hi = limit
    val glo = gap(lo) ?: return measured to Quat.IDENTITY; val ghi = gap(hi) ?: return measured to Quat.IDENTITY
    if (glo * ghi > 0) return measured to Quat.IDENTITY // no tip within reach makes them meet: leave it
    var gLo = glo
    repeat(40) {
        val mid = (lo + hi) / 2
        val g = gap(mid)!!
        if (g * gLo <= 0) hi = mid else { lo = mid; gLo = g }
    }
    val angle = (lo + hi) / 2
    return tipped(angle) to Quat.axisAngle(axis, angle)
}
