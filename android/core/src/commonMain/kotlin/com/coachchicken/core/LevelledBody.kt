package com.coachchicken.core

/**
 * The body in 3D the right way up: the detector's 3D points (metres, about the hips) turned so that gravity, from the phone's
 * own sensor, points straight down. Exercises measure positions on it (how high a joint is above the floor, against the body's
 * own size), alongside the joint angles they read from the picture ([plankMetrics]). The floor is under the lowest joint: in a
 * plank, the forearms and the toes.
 *
 * It needs the phone's gravity: without it the camera's axes say nothing about which way is up, and there is no body to
 * measure ([of] gives null). The angle rules then judge alone.
 */
class LevelledBody(val joints: Map<HumanJoint, Vec3>) {
    /** The floor's height: the lowest joint's (of the body's; not the face's points). */
    val floor: Double = joints.filterKeys { it !in UNBONED_JOINTS }.values.minOfOrNull { it.y } ?: 0.0

    /** How far [joint] is above the floor, metres, or null when it wasn't seen. */
    fun height(joint: HumanJoint): Double? = joints[joint]?.let { it.y - floor }

    /** [joint]'s height above the floor as a share of [of]'s (so it doesn't depend on the player's size), or null. */
    fun heightShare(joint: HumanJoint, of: HumanJoint): Double? {
        val h = height(joint) ?: return null
        val o = height(of)?.takeIf { it > MIN_HEIGHT } ?: return null
        return h / o
    }

    companion object {
        /** Below this (metres) a joint is on the floor: nothing to compare a height with. */
        private const val MIN_HEIGHT = 0.02

        /**
         * The body in [landmarks] levelled by [screenUp] (gravity in the screen's axes, see [screenUpFromDevice]; [front]: the
         * front camera's frames), or null without gravity or 3D points.
         */
        fun of(landmarks: List<Landmark>, screenUp: Vec3?, front: Boolean): LevelledBody? {
            val up = screenUp?.let { cameraUpInModel(it, front) }?.takeIf { it.length > 1e-9 } ?: return null
            if (landmarks.size < PoseIdx.COUNT || landmarks.none { it.world != null }) return null
            val joints = jointsFromWorldLandmarks(landmarks)
            if (joints.isEmpty()) return null
            return LevelledBody(levelToGravity(joints, up))
        }
    }
}
