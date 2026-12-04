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
}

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
    HEAD(CHEST, HumanJoint.CHEST, HumanJoint.HEAD, HumanJoint.R_SHOULDER, HumanJoint.L_SHOULDER),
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
        out[bone] = if (rs0 != null && rs1 != null && ms0 != null && ms1 != null) {
            Quat.fromToWithTwist(restDir, rs1 - rs0, nowDir, ms1 - ms0)
        } else {
            // a limb: carry the rest direction along with the parent, then the smallest turn onto the measured direction,
            // so its twist follows the parent instead of spinning freely
            Quat.fromTo(parentDelta.rotate(restDir), nowDir) * parentDelta
        }
    }
    return out
}

/**
 * How far to move the whole character along [up] so its lowest posed joint rests on the floor: the pose only turns bones, so the
 * hips stay at standing height and a plank would float. [restHips] is the hips' rest position; the result is added to the rig's
 * root. Uses the driven joints' posed positions (from [rest] turned by [deltas]), which is close enough for contact points
 * (forearms, toes, knees); the mesh hangs a little below its joints, so renderers may add a small margin.
 */
fun groundOffset(rest: Map<HumanJoint, Vec3>, deltas: Map<HumanBone, Quat>, up: Vec3): Vec3 {
    val u = up.normalized()
    val posed = posedJoints(rest, deltas)
    if (posed.isEmpty()) return Vec3.ZERO
    val floor = rest.values.minOf { it dot u } // where the rest pose stands (its feet)
    val lowest = posed.values.minOf { it dot u }
    return u * (floor - lowest)
}

/** Where the joints of [rest] go when the bones turn by [deltas], the hips staying put (before any [groundOffset]). */
fun posedJoints(rest: Map<HumanJoint, Vec3>, deltas: Map<HumanBone, Quat>): Map<HumanJoint, Vec3> {
    val hips = rest[HumanJoint.HIPS] ?: return emptyMap()
    val posed = LinkedHashMap<HumanJoint, Vec3>()
    posed[HumanJoint.HIPS] = hips
    for (bone in HumanBone.entries) { // walk the chain: each bone's end is its start plus its rest vector turned by its delta
        val r0 = rest[bone.from] ?: continue
        val r1 = rest[bone.to] ?: continue
        val start = posed[bone.from] ?: (hips + (deltas[HumanBone.HIPS] ?: Quat.IDENTITY).rotate(r0 - hips)).also { posed[bone.from] = it }
        posed.getOrPut(bone.to) { start + (deltas[bone] ?: Quat.IDENTITY).rotate(r1 - r0) }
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

/** One bone of a rig's skeleton, as the renderer loads it: its bind (rest) local rotation relative to its parent. */
data class RigBone(val name: String, val parent: String?, val bindLocal: Quat)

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
class BoneMap(val names: Map<HumanBone, String>) {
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
    put(HumanJoint.L_ELBOW, p(PoseIdx.L_ELBOW)); put(HumanJoint.L_WRIST, p(PoseIdx.L_WRIST))
    put(HumanJoint.R_ELBOW, p(PoseIdx.R_ELBOW)); put(HumanJoint.R_WRIST, p(PoseIdx.R_WRIST))
    put(HumanJoint.L_KNEE, p(PoseIdx.L_KNEE)); put(HumanJoint.L_ANKLE, p(PoseIdx.L_ANKLE)); put(HumanJoint.L_TOE, p(PoseIdx.L_FOOT_INDEX))
    put(HumanJoint.R_KNEE, p(PoseIdx.R_KNEE)); put(HumanJoint.R_ANKLE, p(PoseIdx.R_ANKLE)); put(HumanJoint.R_TOE, p(PoseIdx.R_FOOT_INDEX))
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
