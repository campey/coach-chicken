package com.coachchicken.core

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [fitPlankLimbs] on synthetic planks in the rig's space (metres, y up, the floor at 0, the head towards +x, left at +z). The
 * drawn joints are the held ones here (the same lengths); the fit only needs the drawn body for its lengths, shoulders and hips.
 */
class LimbFitTest {
    private val floorHeight = 0.03 // the ball of the foot's joint above the floor at rest

    /** A clean forearm plank: elbows on the floor, forearms laid forward, the legs sloping down to toes on the floor. */
    private fun plank(): MutableMap<HumanJoint, Vec3> {
        val m = LinkedHashMap<HumanJoint, Vec3>()
        for ((s, z) in listOf("L" to 0.1, "R" to -0.1)) {
            fun j(n: String) = HumanJoint.valueOf("${s}_$n")
            m[j("SHOULDER")] = Vec3(0.0, 0.32, z); m[j("ELBOW")] = Vec3(0.0, PLANK_ELBOW_HEIGHT, z); m[j("WRIST")] = Vec3(0.25, PLANK_WRIST_HEIGHT, z)
            val hip = Vec3(-0.5, 0.30, z); m[j("HIP")] = hip
            val d = Vec3(-sqrt(1 - 0.12 * 0.12), -0.12, 0.0)
            val knee = hip + d * 0.44; val ankle = knee + d * 0.42
            m[j("KNEE")] = knee; m[j("ANKLE")] = ankle; m[j("TOE")] = Vec3(ankle.x - 0.05, floorHeight, z)
            m[j("HEEL")] = ankle + Vec3(0.05, -0.06, 0.0)
        }
        m[HumanJoint.HIPS] = Vec3(-0.5, 0.30, 0.0); m[HumanJoint.CHEST] = Vec3(0.0, 0.32, 0.0)
        return m
    }

    private fun angle(a: Vec3, b: Vec3) = acos((a.normalized() dot b.normalized()).coerceIn(-1.0, 1.0)) * 180 / kotlin.math.PI
    private fun dir(m: Map<HumanJoint, Vec3>, a: HumanJoint, b: HumanJoint) = m.getValue(b) - m.getValue(a)

    @Test fun seenLimbsStayPut() {
        val held = plank()
        val fit = fitPlankLimbs(held, emptySet(), held, floorHeight, Prop.FOREARMS, Base.FEET, LimbFitMemory())
        for ((a, b) in listOf(HumanJoint.L_SHOULDER to HumanJoint.L_ELBOW, HumanJoint.L_HIP to HumanJoint.L_KNEE, HumanJoint.L_KNEE to HumanJoint.L_ANKLE,
            HumanJoint.R_ELBOW to HumanJoint.R_WRIST, HumanJoint.R_ANKLE to HumanJoint.R_TOE)) {
            assertTrue(angle(dir(held, a, b), dir(fit, a, b)) < 1.0, "$a-$b moved ${angle(dir(held, a, b), dir(fit, a, b))}°")
        }
    }

    @Test fun lostLegsReachTheFloor() {
        // the rule's guess for lost legs (rebuildPlankLegs): straight on along the body line, rising a little, the toe hung under the ankle
        val held = plank()
        val lost = setOf(HumanJoint.L_KNEE, HumanJoint.L_ANKLE, HumanJoint.L_TOE, HumanJoint.L_HEEL, HumanJoint.R_KNEE, HumanJoint.R_ANKLE, HumanJoint.R_TOE, HumanJoint.R_HEEL)
        for (s in listOf("L", "R")) {
            fun j(n: String) = HumanJoint.valueOf("${s}_$n")
            val line = Vec3(-0.998, 0.067, 0.0).normalized()
            val knee = held.getValue(j("HIP")) + line * 0.44; val ankle = knee + line * 0.42
            held[j("KNEE")] = knee; held[j("ANKLE")] = ankle; held[j("TOE")] = ankle - Vec3(0.0, 0.167, 0.0); held.remove(j("HEEL"))
        }
        assertTrue(held.getValue(HumanJoint.L_TOE).y - floorHeight > 0.1, "the rule's toe floats")
        val fit = fitPlankLimbs(held, lost, held, floorHeight, Prop.FOREARMS, Base.FEET, LimbFitMemory())
        for (t in listOf(HumanJoint.L_TOE, HumanJoint.R_TOE)) assertEquals(floorHeight, fit.getValue(t).y, 0.01, "$t")
    }

    @Test fun theFloorIsAnchored() {
        // arms seen level with the shoulders (a bad reading): the floor may not rise to them
        val held = plank()
        for (s in listOf("L", "R")) {
            fun j(n: String) = HumanJoint.valueOf("${s}_$n")
            val sh = held.getValue(j("SHOULDER"))
            held[j("ELBOW")] = sh + Vec3(0.3, 0.0, 0.0); held[j("WRIST")] = sh + Vec3(0.55, 0.0, 0.0)
        }
        val fit = fitPlankLimbs(held, emptySet(), held, floorHeight, Prop.FOREARMS, Base.FEET, LimbFitMemory())
        val limit = 0.32 - LIMB_FIT_ANCHOR * 0.3 + PLANK_ELBOW_HEIGHT
        for (e in listOf(HumanJoint.L_ELBOW, HumanJoint.R_ELBOW)) assertTrue(fit.getValue(e).y < limit + 0.02, "$e at ${fit.getValue(e).y}, limit $limit")
    }

    @Test fun aKneePlankKneels() {
        val held = plank()
        for (s in listOf("L", "R")) {
            fun j(n: String) = HumanJoint.valueOf("${s}_$n")
            val hip = held.getValue(j("HIP"))
            val knee = hip + (Vec3(-0.40, -0.19, 0.0).normalized() * 0.44) // 8 cm up: 3 cm over a knee's resting height
            val ankle = knee + Vec3(-0.35, 0.23, 0.0).normalized() * 0.42
            held[j("KNEE")] = knee; held[j("ANKLE")] = ankle; held[j("TOE")] = ankle + Vec3(-0.15, 0.05, 0.0); held.remove(j("HEEL"))
        }
        val fit = fitPlankLimbs(held, emptySet(), held, floorHeight, Prop.FOREARMS, Base.KNEES, LimbFitMemory())
        for (k in listOf(HumanJoint.L_KNEE, HumanJoint.R_KNEE)) assertEquals(PLANK_KNEE_HEIGHT, fit.getValue(k).y, 0.01, "$k")
    }

    @Test fun missingLimbReturnsHeld() {
        val held = plank()
        val drawn = held.filterKeys { it != HumanJoint.L_KNEE }
        assertEquals(held, fitPlankLimbs(held, emptySet(), drawn, floorHeight, Prop.FOREARMS, Base.FEET, LimbFitMemory()))
    }

    @Test fun theHighPlankRestsOnTheHands() {
        val held = plank()
        for (s in listOf("L", "R")) {
            fun j(n: String) = HumanJoint.valueOf("${s}_$n")
            val sh = held.getValue(j("SHOULDER")) + Vec3(0.0, 0.25, 0.0); held[j("SHOULDER")] = sh
            held[j("ELBOW")] = sh + Vec3(0.0, -0.3, 0.0); held[j("WRIST")] = sh + Vec3(0.0, -0.53, 0.0) // 4 cm over a hand's resting height
        }
        val fit = fitPlankLimbs(held, emptySet(), held, floorHeight, Prop.HANDS, Base.FEET, LimbFitMemory())
        val hands = listOf(HumanJoint.L_WRIST, HumanJoint.R_WRIST).map { fit.getValue(it).y - PLANK_WRIST_HEIGHT }
        val toes = listOf(HumanJoint.L_TOE, HumanJoint.R_TOE).map { fit.getValue(it).y - floorHeight }
        assertTrue(abs(hands.min() - toes.min()) < 0.01, "hands' floor ${hands.min()} and toes' ${toes.min()}")
    }

    @Test fun aZeroLengthSegmentDoesNotPoisonTheMemory() {
        val held = plank().also { it[HumanJoint.L_KNEE] = it.getValue(HumanJoint.L_HIP) } // a thigh of no length
        val memory = LimbFitMemory()
        val once = fitPlankLimbs(held, emptySet(), held, floorHeight, Prop.FOREARMS, Base.FEET, memory)
        val clean = plank()
        val next = fitPlankLimbs(clean, emptySet(), clean, floorHeight, Prop.FOREARMS, Base.FEET, memory)
        for (m in listOf(once, next)) for ((j, p) in m) assertTrue(p.x.isFinite() && p.y.isFinite() && p.z.isFinite(), "$j is $p")
    }
}
