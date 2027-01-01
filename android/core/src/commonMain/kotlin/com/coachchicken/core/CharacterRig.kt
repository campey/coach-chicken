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
    fun measure(
        landmarks: List<Landmark>, screenUp: Vec3?, front: Boolean, planking: Boolean = false, prop: Prop = Prop.FOREARMS, base: Base = Base.FEET,
        /** Under this, a leg point is rebuilt rather than drawn as seen ([unreliableVisibilityFor]). */
        legMinVisibility: Float = UNRELIABLE_VISIBILITY,
    ): Pair<Map<HumanJoint, Vec3>, Quat>? {
        if (landmarks.size < PoseIdx.COUNT || landmarks.none { it.world != null }) return null
        val unsure = unreliableJoints(landmarks, legMinVisibility)
        val seen = jointsToPose(landmarks, unsure)
        if (planking) groundPlank(seen, unsure, rest, prop, base)?.let { return it }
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
        /**
         * In a plank, seat it on the floor: tip the body until its elbows and feet meet it, and swing a foot that stands a little
         * higher than the other down. False when the ground is held ([CharacterDriver]): the feet are left as seen, and only the
         * elbows are still brought down (forearms don't leave the floor in a plank; the far one, barely seen, floated 8 cm).
         */
        seat: Boolean = true,
        /**
         * With the ground held ([seat] false): both feet are down in the picture ([feetDownInPicture]), so a foot drawn higher than
         * the other is swung down onto the floor, as a seated plank's is. The detector's depth put a planted foot 5-11 cm in the air
         * (13 Dec log; the camera frames showed both toes on the rug); a foot lifted in the picture is left as seen.
         */
        plantFeet: Boolean = false,
        /** What a plank rests on at the front: the forearms, or the hands in a high plank. */
        prop: Prop = Prop.FOREARMS,
        /** What it rests on at the back: the balls of the feet, or the knees in a knee plank. */
        base: Base = Base.FEET,
        /**
         * Settle the drawn skeleton onto its contacts (tip, roll, swing a limb down, the wrists onto the fists). False draws [measured]
         * as it is, set on the floor: heavy's points, on a ground calibrated once ([CharacterDriver.detector]).
         */
        settle: Boolean = true,
    ): CharacterPose {
        // in a plank, tip the body until the character's own front contacts and toes meet the floor ([seatPlank])
        val (joints, tip) = if (planking && seat) seatPlank(rest, measured, stretch, prop, base) else measured to Quat.IDENTITY
        var cur = joints
        var pose = poseSeated(cur, tip * turn, stretch, hands, fingerLength, planking)
        if (!planking || !settle) return pose
        // [seatPlank] seats an approximation of the skeleton; the one drawn came out with its feet 4.5 cm up and the back elbow 8 cm
        // up on the 6 Dec log. Nobody planks levitating: settle the drawn one onto its contacts. First tip the body until its
        // elbows and the balls of its feet meet the floor (a secant on the gap between them, from the drawn joints)...
        var angle = 0.0
        repeat(2) { // tip and roll in turn: each disturbs the other a little
        if (seat) repeat(3) {
            val g0 = contactGap(pose.joints, prop, base) ?: return@repeat
            if (abs(g0) < CONTACT_TOLERANCE) return@repeat
            val step = 0.03
            val g1 = contactGap(poseSeated(tipPlank(cur, step, prop, base, floorHeight), tip * turn, stretch, hands, fingerLength, planking).joints, prop, base) ?: return@repeat
            if (abs(g1 - g0) < 1e-9) return@repeat
            val d = (-g0 * step / (g1 - g0)).coerceIn(-0.3, 0.3)
            cur = tipPlank(cur, d, prop, base, floorHeight); angle += d
            pose = poseSeated(cur, tip * turn, stretch, hands, fingerLength, planking)
        }
        // ...then roll it about its length (elbows to feet) until both drawn elbows are down (the back one stood 2 cm up on that log,
        // its upper arm already near straight down, so no swing of the arm could lower it)...
        repeat(3) {
            val g0 = elbowGap(pose.joints, prop) ?: return@repeat
            if (abs(g0) < CONTACT_TOLERANCE / 2) return@repeat
            val step = 0.03
            val g1 = elbowGap(poseSeated(rollPlank(cur, step, prop, base), tip * turn, stretch, hands, fingerLength, planking).joints, prop) ?: return@repeat
            if (abs(g1 - g0) < 1e-9) return@repeat
            cur = rollPlank(cur, (-g0 * step / (g1 - g0)).coerceIn(-0.3, 0.3), prop, base)
            pose = poseSeated(cur, tip * turn, stretch, hands, fingerLength, planking)
        }
        }
        // ...then bring down whichever elbow and whichever foot stands higher than its pair (one barely seen: 6 cm on that log), but
        // not a foot lifted on purpose ([LIFTED_FOOT]), and each wrist as high over its drawn elbow as the fist props it; twice, as
        // the drawn limbs only follow the measured ones
        repeat(2) {
            val feet = if (base == Base.KNEES) lowerHigher(cur, pose.joints, HumanJoint.L_HIP, HumanJoint.R_HIP, listOf("KNEE", "ANKLE", "TOE", "HEEL"), HumanJoint.L_KNEE, HumanJoint.R_KNEE, maxGap = LIFTED_FOOT)
                else if (seat || plantFeet) lowerHigher(cur, pose.joints, HumanJoint.L_HIP, HumanJoint.R_HIP, listOf("KNEE", "ANKLE", "TOE", "HEEL"), HumanJoint.L_TOE, HumanJoint.R_TOE, maxGap = LIFTED_FOOT) else cur
            val arms = lowerHigher(feet, pose.joints, HumanJoint.L_SHOULDER, HumanJoint.R_SHOULDER, listOf("ELBOW", "WRIST"), prop.left, prop.right)
            val wrists = if (prop == Prop.FOREARMS) settleWrists(arms, pose.joints) else arms
            val lowered = if (base == Base.KNEES) liftDrawnShins(wrists, pose.joints) else wrists
            if (lowered != cur) { cur = lowered; pose = poseSeated(cur, tip * turn, stretch, hands, fingerLength, planking) }
        }
        val tipped = plankTipAxis(joints, prop)?.let { Quat.axisAngle(it.first, angle) } ?: Quat.IDENTITY
        return pose.copy(cameraTurn = tipped * pose.cameraTurn)
    }

    /**
     * [measured] with each wrist raised or lowered so the drawn wrist ([posed]) comes to [PLANK_WRIST_HEIGHT] - [PLANK_ELBOW_HEIGHT]
     * over its drawn elbow: the miss, scaled from the drawn forearm's length to the measured one's.
     */
    private fun settleWrists(measured: Map<HumanJoint, Vec3>, posed: Map<HumanJoint, Vec3>): Map<HumanJoint, Vec3> {
        val out = LinkedHashMap(measured)
        for ((e, w) in listOf(HumanJoint.L_ELBOW to HumanJoint.L_WRIST, HumanJoint.R_ELBOW to HumanJoint.R_WRIST)) {
            val pe = posed[e] ?: continue; val pw = posed[w] ?: continue; val me = out[e] ?: continue; val mw = out[w] ?: continue
            val miss = pe.y + PLANK_WRIST_HEIGHT - PLANK_ELBOW_HEIGHT - pw.y
            if (abs(miss) <= CONTACT_TOLERANCE / 2) continue
            val k = (mw - me).length / (pw - pe).length.coerceAtLeast(1e-6)
            out[w] = Vec3(mw.x, mw.y + miss * k, mw.z)
        }
        return out
    }

    /**
     * Kneeling: [measured] with each shin whose drawn ball of the foot ([posed]) sinks under the floor (a kneecap under the lower
     * drawn knee) swung up about its knee, by the angle that lifts the drawn one onto it ([liftShins], on the drawn skeleton).
     */
    private fun liftDrawnShins(measured: Map<HumanJoint, Vec3>, posed: Map<HumanJoint, Vec3>): Map<HumanJoint, Vec3> {
        val floor = listOfNotNull(posed[HumanJoint.L_KNEE], posed[HumanJoint.R_KNEE]).minOfOrNull { it.y }?.minus(PLANK_KNEE_HEIGHT) ?: return measured
        val out = LinkedHashMap(measured)
        for (s in listOf("L_", "R_")) {
            val k = HumanJoint.valueOf(s + "KNEE"); val t = HumanJoint.valueOf(s + "TOE")
            val pk = posed[k] ?: continue; val pt = posed[t] ?: continue; val mk = out[k] ?: continue
            if (pt.y >= floor + floorHeight - CONTACT_TOLERANCE / 2) continue
            val q = swingTo(pk, pt, floor + floorHeight) ?: continue
            for (j in listOf(HumanJoint.valueOf(s + "ANKLE"), t, HumanJoint.valueOf(s + "HEEL"))) out[j]?.let { out[j] = mk + q.rotate(it - mk) }
        }
        return out
    }

    /** The left drawn front contact's height over the right's ([prop]: elbows, or wrists in a high plank). */
    private fun elbowGap(j: Map<HumanJoint, Vec3>, prop: Prop): Double? {
        val l = j[prop.left] ?: return null; val r = j[prop.right] ?: return null
        return l.y - r.y
    }

    /** [measured] rolled by [angle] about its length, the line from between the front contacts to between the back ones ([base]). */
    private fun rollPlank(measured: Map<HumanJoint, Vec3>, angle: Double, prop: Prop, base: Base): Map<HumanJoint, Vec3> {
        val le = measured[prop.left] ?: return measured; val re = measured[prop.right] ?: return measured
        val lt = measured[base.left] ?: return measured; val rt = measured[base.right] ?: return measured
        val a = Vec3.midpoint(le, re); val axis = (Vec3.midpoint(lt, rt) - a).takeIf { it.length > 1e-6 }?.normalized() ?: return measured
        val q = Quat.axisAngle(axis, angle)
        val rolled = measured.mapValues { (_, v) -> a + q.rotate(v - a) }
        return if (prop == Prop.FOREARMS) layForearms(rolled) else rolled
    }

    /** The gap between the floor under the drawn front contacts ([prop]) and the floor under the drawn back ones ([base]). */
    private fun contactGap(j: Map<HumanJoint, Vec3>, prop: Prop, base: Base): Double? {
        val e = listOfNotNull(j[prop.left], j[prop.right]).minOfOrNull { it.y } ?: return null
        val t = listOfNotNull(j[base.left], j[base.right]).minOfOrNull { it.y } ?: return null
        return (e - prop.height) - (t - if (base == Base.KNEES) PLANK_KNEE_HEIGHT else floorHeight)
    }

    /**
     * [measured] with the limb whose contact ([lc] or [rc], drawn in [posed]) stands more than [CONTACT_TOLERANCE] above its pair's
     * turned about its root ([lr] or [rr]: hip or shoulder), in the vertical plane through root and contact, by the angle that
     * brings the drawn contact down to the other's height; [parts] name the limb's joints below the root. [measured] itself if level,
     * or if the gap is more than [maxGap] (a limb lifted on purpose).
     */
    private fun lowerHigher(
        measured: Map<HumanJoint, Vec3>, posed: Map<HumanJoint, Vec3>, lr: HumanJoint, rr: HumanJoint, parts: List<String>, lc: HumanJoint, rc: HumanJoint,
        maxGap: Double = Double.MAX_VALUE,
    ): Map<HumanJoint, Vec3> {
        val l = posed[lc] ?: return measured; val r = posed[rc] ?: return measured
        if (abs(l.y - r.y) <= CONTACT_TOLERANCE || abs(l.y - r.y) > maxGap) return measured
        val left = l.y > r.y
        val root = if (left) lr else rr
        val side = if (left) "L_" else "R_"
        val hip = posed[root] ?: return measured
        val q = swingTo(hip, if (left) l else r, if (left) r.y else l.y) ?: return measured
        val mRoot = measured[root] ?: return measured
        return measured.toMutableMap().also { m ->
            parts.map { HumanJoint.valueOf(side + it) }.forEach { j -> m[j]?.let { m[j] = mRoot + q.rotate(it - mRoot) } }
        }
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
        val pose = CharacterPose(offset, locals, posedJoints(rest, deltas, stretch).mapValues { (_, v) -> v + offset }, turn, byName)
        return pose.copy(joints = drawnJoints(pose)) // where the drawn skeleton's joints are, not the approximation's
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
    internal val bindWorld: Map<String, Pair<Quat, Vec3>> by lazy {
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
    fun matrices(pose: CharacterPose, ground: Vec3? = null): Map<String, FloatArray> =
        nodeMatrices(bones, pose.locals, pose.stretch, pose.offset) + (SHADOW_NODE to shadowMatrix(pose.joints, floorHeight, ground?.y)) +
            (WORLD_NODE to (ground?.let { trsColumnMajor(it, Quat.IDENTITY, Vec3(1.0, 1.0, 1.0)) } ?: worldMatrix(pose.joints, floorHeight)))

    /**
     * [pose]'s joints where the drawn skeleton has them: each driven bone's node (its start joint), the hands' and toes' nodes for the
     * wrists and the balls of the feet; the head's end, which no node starts at, as [pose] has it.
     */
    fun drawnJoints(pose: CharacterPose): Map<HumanJoint, Vec3> {
        if (!hasRestTranslations) return pose.joints // an older rig.txt, without them: there is no drawn skeleton to read
        val world = nodeWorlds(pose)
        val out = LinkedHashMap(pose.joints)
        // a joint where its bone's drawn node carries it: the rest pose's offset from the node, in the node's frame, through the
        // node's world matrix (rotation, stretch and all); the offset is nil where the joint is the node's origin
        fun carry(node: String, joint: HumanJoint) {
            val w = world[node] ?: return; val (bq, bp) = bindWorld[node] ?: return; val r = rest[joint] ?: return
            val o = bq.conjugate().rotate(r - bp)
            out[joint] = Vec3(w[0] * o.x + w[4] * o.y + w[8] * o.z + w[12], w[1] * o.x + w[5] * o.y + w[9] * o.z + w[13], w[2] * o.x + w[6] * o.y + w[10] * o.z + w[14])
        }
        for (b in HumanBone.entries) {
            // the head starts where the neck does (the chest): the neck carries that, as the head turns on its own with the face
            if (b == HumanBone.HEAD && HumanBone.NECK in map.names) continue
            map.names[b]?.let { carry(it, b.from) }
        }
        map.names[HumanBone.HEAD]?.let { carry(it, HumanJoint.HEAD) } // the head's end, which no node starts at
        for (b in bones) {
            val m = Regex("_([LR])_(Hand|ToeBase)$").find(b.name) ?: continue
            carry(b.name, HumanJoint.valueOf("${m.groupValues[1]}_${if (m.groupValues[2] == "Hand") "WRIST" else "TOE"}"))
        }
        return out
    }

    /** Whether the rig.txt gave the bones' rest translations (older ones didn't): without them the drawn skeleton can't be read. */
    private val hasRestTranslations: Boolean by lazy { bones.any { it.translation.length > 1e-9 } }

    /** Where each bone's node ends up for [pose] (glTF space): from the very matrices the renderers set, so what is drawn. */
    fun nodeOrigins(pose: CharacterPose): Map<String, Vec3> = nodeWorlds(pose).mapValues { (_, a) -> Vec3(a[12], a[13], a[14]) }

    /** Each bone's node's world matrix for [pose] (column-major), from the matrices the renderers set. */
    internal fun nodeWorlds(pose: CharacterPose): Map<String, DoubleArray> {
        val m = nodeMatrices(bones, pose.locals, pose.stretch, pose.offset)
        val w = HashMap<String, DoubleArray>()
        for (b in bones) {
            val local = m.getValue(b.name).map { it.toDouble() }.toDoubleArray()
            w[b.name] = b.parent?.let { mat4Mul(w.getValue(it), local) } ?: local
        }
        return w
    }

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
            val missingJoints = HumanJoint.entries.filter { it !in rest && it !in UNBONED_JOINTS }
            require(missingJoints.isEmpty()) { "the rig has no rest position for $missingJoints" }
            val names = bones.map { it.name }.toSet()
            val missingBones = map.names.filter { (b, n) -> n !in names && b !in map.optional }.values
            require(missingBones.isEmpty()) { "the rig has none of the bones $missingBones" }
            // an optional bone the rig lacks is left out of the map: nothing drives or reads it
            return CharacterRig(bones, rest, BoneMap(map.names.filter { (_, n) -> n in names }, map.optional))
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
            landmarks.getOrNull(i)?.takeIf { it.visibility >= 0.5f && inPicture(it.x.toDouble(), it.y.toDouble()) }?.let { Vec3(it.x * aspect, it.y.toDouble(), 0.0) }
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

    /** Where [p] lands in the view: across (0 left, 1 right) and down (0 top, 1 bottom); null behind a perspective camera. */
    fun project(p: Vec3): DoubleArray? {
        val d = p - eye
        val depth = d dot forward
        if (perspective && depth <= 1e-6) return null
        val k = if (perspective) focus / depth else 1.0
        val x = (d dot right) * k; val y = (d dot up) * k
        return doubleArrayOf((x - left) / (rightEdge - left), (top - y) / (top - bottom))
    }

    /**
     * The point on the body's plane (where the view is measured) that a picture point ([u] across in picture heights, [v] down) lies
     * on, for this view laid over the picture region [view] (its left, right, top and bottom edges in picture units, as [over] took
     * them): so what is drawn in picture coordinates (the goal zone, the form dots) can be carried into the 3D scene and seen through
     * another camera (the drifting, turning one) where the body is.
     */
    fun pictureToWorld(u: Double, v: Double, view: DoubleArray): Vec3 {
        val x = left + (u - view[0]) / (view[1] - view[0]) * (rightEdge - left)
        val y = top - (v - view[2]) / (view[3] - view[2]) * (top - bottom)
        return eye + forward * focus + right * x + up * y
    }

    /**
     * The phone camera's picture corners (top left, top right, bottom right, bottom left; the picture [aspect] wide and 1 high) on the
     * plane through [centre] (the player's middle) that faces this camera, for this view laid over the overlay region [view] as in
     * [pictureToWorld]. Seen through another camera (the drifting, pulled-back one) they mark what the phone's camera sees.
     */
    fun pictureCorners(aspect: Double, view: DoubleArray, centre: Vec3): List<Vec3> =
        listOf(0.0 to 0.0, aspect to 0.0, aspect to 1.0, 0.0 to 1.0).map { (u, v) ->
            val onFocus = pictureToWorld(u, v, view)
            val toPlane = (centre - onFocus) dot forward // how far past the focus plane the centre's plane lies
            if (!perspective) onFocus + forward * toPlane
            else (onFocus - eye).let { ray -> eye + ray * (((centre - eye) dot forward) / (ray dot forward)) }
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

    /**
     * The camera turned at its eye as the phone turns ([yawDeg] right, [pitchDeg] up, [rollDeg] clockwise on screen, degrees), so the
     * world moves on screen as the 2D field does, without sliding the 3D view (which, filling the screen, showed its edge). The front
     * camera's view is drawn mirrored, so its turns go the other way across.
     */
    fun panned(yawDeg: Double, pitchDeg: Double, rollDeg: Double, mirror: Boolean): CharacterFrame {
        if (yawDeg == 0.0 && pitchDeg == 0.0 && rollDeg == 0.0) return this
        val k = kotlin.math.PI / 180
        val s = if (mirror) -1.0 else 1.0
        val worldUp = Vec3(0.0, 1.0, 0.0)
        val yaw = Quat.axisAngle(worldUp, -s * yawDeg * k)
        val r1 = yaw.rotate(right); val f1 = yaw.rotate(forward); val u1 = yaw.rotate(up)
        val pitch = Quat.axisAngle(r1, pitchDeg * k)
        val f2 = pitch.rotate(f1); val u2 = pitch.rotate(u1)
        val roll = Quat.axisAngle(f2, -s * rollDeg * k)
        return copy(forward = f2.normalized(), up = roll.rotate(u2).normalized(), right = roll.rotate(r1).normalized())
    }

    /**
     * This perspective camera backed off along its aim by [back] (metres) and slid by [shift], seeing as wide as before: the view's
     * edges are measured on the plane it looked at, which is now further off. An orthographic camera only slides.
     */
    fun dollied(back: Double, shift: Vec3): CharacterFrame {
        if (!perspective) return copy(eye = eye + shift)
        val k = (focus + back) / focus
        return copy(eye = eye + shift - forward * back, focus = focus + back, left = left * k, rightEdge = rightEdge * k, bottom = bottom * k, top = top * k)
    }

    /**
     * How far to back this camera off, and slide it, for all of [points] (the skeleton as drawn) to be in view with [margin] (a
     * fraction of the view) to spare all round, their middle in the view's middle: the back-off and the slide for [dollied]. Never
     * moves in (0 when they already fit once centred).
     */
    fun framing(points: Collection<Vec3>, margin: Double = FRAMING_MARGIN): Pair<Double, Vec3> {
        if (points.isEmpty()) return 0.0 to Vec3(0.0, 0.0, 0.0)
        val depths = points.map { (it - eye) dot forward }.filter { it > 1e-6 }
        if (depths.isEmpty()) return 0.0 to Vec3(0.0, 0.0, 0.0)
        val depth = depths.average()
        // the slide that puts the points' middle in the view's middle, worked out for each distance: the view needn't be centred on
        // where the camera points (it is the picture's region on screen), and backing off draws everything towards the camera's
        // axis, so a slide worked out once, close in, left the body past the margin from far off (9 Dec: the search then found no
        // distance at all and backed off the most it goes at every leg lift). A slide of d moves a point at depth D by
        // d * focus / D in the view's own units, whatever the back-off.
        fun shiftFor(back: Double): Vec3 {
            if (!perspective) {
                val seen = points.mapNotNull { project(it) }
                val mx = (seen.minOf { it[0] } + seen.maxOf { it[0] }) / 2; val my = (seen.minOf { it[1] } + seen.maxOf { it[1] }) / 2
                return right * ((mx - 0.5) * (rightEdge - left)) - up * ((my - 0.5) * (top - bottom))
            }
            var shift = Vec3(0.0, 0.0, 0.0)
            repeat(3) {
                val c = dollied(back, shift)
                val seen = points.mapNotNull { c.project(it) }
                if (seen.isEmpty()) return shift
                val mx = (seen.minOf { it[0] } + seen.maxOf { it[0] }) / 2; val my = (seen.minOf { it[1] } + seen.maxOf { it[1] }) / 2
                val k = (depth + back) / focus
                shift += right * ((mx - 0.5) * (rightEdge - left) * k) - up * ((my - 0.5) * (top - bottom) * k)
            }
            return shift
        }
        fun fits(back: Double, shift: Vec3 = shiftFor(back)) =
            dollied(back, shift).let { c -> points.all { p -> c.project(p)?.let { it[0] in margin..1 - margin && it[1] in margin..1 - margin } ?: false } }
        if (!perspective || fits(0.0)) return 0.0 to shiftFor(0.0)
        if (!fits(FRAMING_MAX_BACK)) return FRAMING_MAX_BACK to shiftFor(FRAMING_MAX_BACK) // getting up, a garbled pose: no further than this
        var lo = 0.0; var hi = FRAMING_MAX_BACK
        repeat(24) { val mid = (lo + hi) / 2; if (fits(mid)) hi = mid else lo = mid }
        return hi to shiftFor(hi)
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
    private var lastLandmarks: List<Landmark>? = null
    // the plank's ground: learned over its first [PLANK_SEAT_FRAMES] fresh frames (the seating solved on each, as before), then held
    private var seatSum: Quat? = null
    private var seatFrames = 0
    private var heldGround: Quat? = null
    private var offPlank = 0
    // what the plank rests on at the front, from its type in the picture; switched after [PROP_SWITCH_FRAMES] fresh frames agree
    private var prop = Prop.FOREARMS
    // and at the back: the feet, or the knees in a knee plank; switched with [prop]
    private var base = Base.FEET
    private var propVotes = 0
    /** Under this, a leg point is rebuilt rather than drawn as seen ([unreliableVisibilityFor]). */
    var legMinVisibility: Float = UNRELIABLE_VISIBILITY
        private set
    // the body drawn as the detector sees it once the ground is held: no limb rebuilt, tipped, rolled or swung onto a contact
    private var asSeen = false
    /**
     * The pose detector ("lite", "heavy", ...). With heavy, a plank's ground is calibrated as it settles (the first
     * [PLANK_SEAT_FRAMES] frames, solved as before) and then held without following; each frame after is heavy's 3D turned by it and
     * set on the floor, so a sag, a lift or a turn shows as heavy sees it. Its 3D bent at the hips as the picture did (17 Dec 26.28,
     * high plank: 21 and 21 degrees at 56.6 s, 25 and 21.5 at 69.7 s), while the corrections drew the body straight and the feet
     * 6-22 cm in the air. Lite keeps the corrections it was tuned with.
     */
    /**
     * Whether a held plank's limbs are fitted ([fitPlankLimbs]: seen limbs kept, contacts on one floor) rather than drawn as the rules
     * left them (the heavy detector's path only; issue #16). On in the app; off to compare with the rules.
     */
    var fitLimbs: Boolean = true
        set(value) { field = value; fitMemory.clear(); fitted = null }
    private val fitMemory = LimbFitMemory()
    // the last new detection's fitted joints: a redraw with the same landmarks reuses them (the screen outpaces the detector)
    private var fitted: Map<HumanJoint, Vec3>? = null

    var detector: String = "lite"
        set(value) { field = value; legMinVisibility = unreliableVisibilityFor(value); asSeen = value == "heavy"; fitMemory.clear(); fitted = null }

    /**
     * The character posed from this frame's [landmarks]. In a plank ([planking]) the seating (the body tipped and rolled until its
     * elbows and feet meet the floor, [CharacterRig.poseFrom]) is solved on the first [PLANK_SEAT_FRAMES] fresh frames, and the
     * ground it found is then held ([heldPlank]): solved afresh every frame it pulled a lifted foot back to the floor, so a lift only
     * showed late, with a snap (issue #26). Held, the limbs are drawn as the detector sees them. [PLANK_SEAT_RESET_FRAMES] fresh frames
     * out of a plank start it again. Called every display frame; a frame is fresh when its landmarks are a new list.
     */
    fun pose(landmarks: List<Landmark>, screenUp: Vec3?, front: Boolean, planking: Boolean = false, aspect: Float = 4f / 3f): CharacterPose? {
        val fresh = landmarks !== lastLandmarks
        lastLandmarks = landmarks
        val stretch = when (fit) {
            LimbFit.OWN -> emptyMap()
            LimbFit.AVERAGE_ADULT -> adult
            LimbFit.PLAYER -> proportions.stretch(rig.rest).ifEmpty { adult }
        }
        proportions.observe(jointsFromWorldLandmarks(landmarks).filterKeys { it !in unreliableJoints(landmarks) }) // only what was seen
        if (!planking) {
            if (fresh && ++offPlank >= PLANK_SEAT_RESET_FRAMES) { heldGround = null; seatSum = null; seatFrames = 0; lift = null; fitMemory.clear(); fitted = null }
        } else if (fresh) offPlank = 0
        if (planking && fresh) {
            val seen = plankMetrics(landmarks, aspect, kneeling = base == Base.KNEES)?.let { Base.of(plankType(it)) }
            if (seen != null && seen != prop to base) {
                // up onto the hands or down onto the forearms, onto the knees or the toes: the contacts change, so the ground is found again
                if (++propVotes >= PROP_SWITCH_FRAMES) { prop = seen.first; base = seen.second; propVotes = 0; heldGround = null; seatSum = null; seatFrames = 0; lift = null; fitMemory.clear(); fitted = null }
            } else propVotes = 0
        }
        val hands = if (prop == Prop.HANDS) Hands.OPEN else Hands.FIST
        if (planking) heldGround?.let { turn ->
            if (landmarks.size < PoseIdx.COUNT || landmarks.none { it.world != null }) return null
            val seen = jointsToPose(landmarks, unreliableJoints(landmarks, legMinVisibility))
            if (asSeen) {
                // the forearms on the floor (heavy's depth for them wobbles: one fist drawn lowest, the elbows 6-19 cm up, 26.30)...
                val bad = unreliableJoints(landmarks, legMinVisibility)
                val held0 = heldPlank(seen, bad, rig.rest, turn, prop, base) ?: return null
                fun poseOf(j: Map<HumanJoint, Vec3>) = rig.poseFrom(j, turn, stretch, hands = hands, planking = true, seat = false, prop = prop, base = base, settle = false)
                val pose = if (!fitLimbs) poseOf(held0) else poseOf(
                    fitted?.takeIf { !fresh } ?: fitPlankLimbs(held0, bad, rig.drawnJoints(poseOf(held0)), rig.floorHeight, prop, base, fitMemory).also { fitted = it })
                return onContacts(pose, fresh)
            }
            val held = heldPlank(seen, unreliableJoints(landmarks), rig.rest, turn, prop, base) ?: return null
            val pose = rig.poseFrom(held, turn, stretch, hands = hands, planking = true, seat = false, plantFeet = feetDownInPicture(landmarks, aspect) == true, prop = prop, base = base)
            // the held ground drifts from the body over a minute (9 Dec log: the far elbow 1 cm up at first, 11-14 by the end), so it
            // follows the ground found afresh, slowly, on frames where both feet are down (not while one is lifted)
            if (fresh && feetLevel(pose.joints)) {
                val solved = rig.measure(landmarks, screenUp, front, true, prop, base, legMinVisibility)?.let { (m, t) -> rig.poseFrom(m, t, stretch, hands = hands, planking = true, prop = prop, base = base) }
                solved?.let { plankGroundTurn(seen, it.joints) }?.let { g -> heldGround = turn.slerp(g, PLANK_SEAT_FOLLOW).normalized() }
            }
            return pose
        }
        val (measured, turn) = rig.measure(landmarks, screenUp, front, planking, prop, base, legMinVisibility) ?: return null
        val pose = rig.poseFrom(measured, turn, stretch, hands = if (planking) hands else Hands.FIST, planking = planking, prop = prop, base = base)
        if (planking && fresh) plankGroundTurn(jointsFromWorldLandmarks(landmarks), pose.joints)?.let { g ->
            val sum = seatSum
            // averaged, each turned to the same side of the sphere as the first
            seatSum = if (sum == null) g else {
                val s = if (sum.w * g.w + sum.x * g.x + sum.y * g.y + sum.z * g.z < 0) -1.0 else 1.0
                Quat(sum.w + g.w * s, sum.x + g.x * s, sum.y + g.y * s, sum.z + g.z * s)
            }
            if (++seatFrames >= PLANK_SEAT_FRAMES) heldGround = seatSum!!.normalized()
        }
        return pose
    }

    /** Both back contacts down: the balls of the feet, or the knees in a knee plank, within [FEET_LEVEL] of each other's height. */
    // how far the as-seen body is lifted onto its contacts, steadied ([onContacts]); null until the ground is held
    private var lift: Double? = null

    /**
     * [pose] (heavy, as seen) set on the floor by its contacts rather than its lowest joint: the floor under both front contacts
     * (their mean) and under the lower back one, averaged, brought to the world's floor, the lift following over a few frames
     * ([CONTACT_HEIGHT_FOLLOW]). Set on its lowest joint, the body rode up and down with whichever fist, elbow or toe the detector
     * put deepest that frame (17 Dec 26.30: the shoulders bounced in the forearm plank).
     */
    private fun onContacts(pose: CharacterPose, fresh: Boolean): CharacterPose {
        val j = pose.joints
        val front = listOfNotNull(j[prop.left], j[prop.right])
        if (front.isEmpty()) return pose
        val frontFloor = front.map { it.y }.average() - prop.height
        val backFloor = listOfNotNull(j[base.left], j[base.right]).minOfOrNull { it.y }?.minus(if (base == Base.KNEES) PLANK_KNEE_HEIGHT else rig.floorHeight)
        val floor = backFloor?.let { (frontFloor + it) / 2 } ?: frontFloor
        val want = -floor
        val now = lift?.let { if (fresh) it + (want - it) * CONTACT_HEIGHT_FOLLOW else it } ?: want
        lift = now
        val dy = Vec3(0.0, now, 0.0)
        return pose.copy(offset = pose.offset + dy, joints = j.mapValues { (_, v) -> v + dy })
    }

    private fun feetLevel(j: Map<HumanJoint, Vec3>): Boolean {
        val l = j[base.left] ?: return false; val r = j[base.right] ?: return false
        return abs(l.y - r.y) < FEET_LEVEL
    }
}

/**
 * The joints whose detector positions can't be trusted: their landmark lies past the picture's edge (the detector guesses where it
 * would be) or is barely visible. Knees, ankles, toes and heels, which is where it happens in a side-on plank; a heel also when its
 * ankle or toe is.
 */
fun unreliableJoints(landmarks: List<Landmark>, minVisibility: Float = UNRELIABLE_VISIBILITY): Set<HumanJoint> {
    val out = HashSet<HumanJoint>()
    fun bad(i: Int) = landmarks.getOrNull(i)?.let { !inPicture(it.x.toDouble(), it.y.toDouble()) || it.visibility < minVisibility } ?: true
    if (bad(PoseIdx.L_KNEE)) out += HumanJoint.L_KNEE
    if (bad(PoseIdx.R_KNEE)) out += HumanJoint.R_KNEE
    if (bad(PoseIdx.L_ANKLE)) { out += HumanJoint.L_ANKLE; out += HumanJoint.L_TOE }
    if (bad(PoseIdx.R_ANKLE)) { out += HumanJoint.R_ANKLE; out += HumanJoint.R_TOE }
    if (bad(PoseIdx.L_FOOT_INDEX)) out += HumanJoint.L_TOE
    if (bad(PoseIdx.R_FOOT_INDEX)) out += HumanJoint.R_TOE
    // a heel turns its foot only while it counts as the grading counts a leg point (a sure one a little past the picture's edge too:
    // on 26 Dec the near heel sat 0-15% past it on 470 of 502 plank frames, rated 0.58-0.65) and its foot is trusted: a rebuilt
    // foot no longer matches the heel the detector saw
    val tol = PlankTolerances()
    fun heelBad(i: Int) = !tol.legPointCounts(landmarks.getOrNull(i), minVisibility)
    if (heelBad(PoseIdx.L_HEEL) || HumanJoint.L_ANKLE in out || HumanJoint.L_TOE in out) out += HumanJoint.L_HEEL
    if (heelBad(PoseIdx.R_HEEL) || HumanJoint.R_ANKLE in out || HumanJoint.R_TOE in out) out += HumanJoint.R_HEEL
    return out
}

/** Under this visibility a leg point is rebuilt rather than drawn as seen ([unreliableJoints]): lite's, tuned on its legs. */
const val UNRELIABLE_VISIBILITY = 0.5f

/**
 * The visibility under which the pose detector [model]'s leg points are rebuilt: lite's 0.5, heavy's 0.1. Heavy rates legs lower
 * for the same accuracy (see PlankTolerances.legMinVisibility): at 0.5 its sagging legs (rated 0.04-0.4) were rebuilt straight on
 * from the torso and the feet floated (17 Dec 26.28).
 */
fun unreliableVisibilityFor(model: String): Float = if (model == "heavy") 0.1f else UNRELIABLE_VISIBILITY

/** The shadow's node in the character's .glb (tools/character/add_shadow.py: a unit square on y = 0, its blob in the middle). */
const val SHADOW_NODE = "CharacterShadow"
/** How far the shadow reaches past the body's outline on the floor, metres, all round. */
const val SHADOW_MARGIN = 0.18
/** How far the drawn contacts may miss each other, metres, before the body is tipped or a limb swung down ([CharacterRig.poseFrom]). */
const val CONTACT_TOLERANCE = 0.01
/**
 * A foot more than this (metres) above the other in a plank is lifted on purpose and is left up; nearer, it is a foot seen a little
 * off and is swung down onto the floor ([CharacterRig.poseFrom]). Issue #26, in the 3D points levelled by gravity: good holds in
 * the 7 and 8 Dec runs read the feet at most 0.19 apart (most under 0.1; the one 6 Dec case swung down was 0.06), and every leg
 * lift passed 0.28 within 0.2 s and reached 0.3-0.65.
 */
const val LIFTED_FOOT = 0.25
/** How many fresh detector frames of a plank the seating is solved on before its ground is held ([CharacterDriver]). */
const val PLANK_SEAT_FRAMES = 12
/** How many fresh detector frames out of a plank before its held ground is let go and found again ([CharacterDriver]). */
const val PLANK_SEAT_RESET_FRAMES = 15
/**
 * How far the held ground moves towards the one found afresh on each fresh frame with the feet level ([FEET_LEVEL]): about 2 s to
 * follow (at the detector's 15-30 frames a second), so a drift is mended while a lift of a second or two still shows.
 */
const val PLANK_SEAT_FOLLOW = 0.03
/** Feet within this (metres) of each other's height are both down: the held ground may follow the fresh one ([CharacterDriver]). */
const val FEET_LEVEL = 0.05

/**
 * How far the as-seen body's height moves towards where its contacts put it on each fresh frame (heavy; [CharacterDriver]): about a
 * sixth of a second to follow at the detector's 20 frames a second, so a sag or a push-up shows while a contact's depth wobble
 * (8 cm from one frame to the next, 26.30) is smoothed out.
 */
const val CONTACT_HEIGHT_FOLLOW = 0.35

/** Fresh frames of a plank whose type puts it on the other contacts (hands or forearms) before the drawn plank switches to them. */
const val PROP_SWITCH_FRAMES = 6

/**
 * Both feet are down when the picture shows their toes (MediaPipe's foot index points) within this share of the torso's length
 * (shoulder to hip, in the picture) of each other's height ([feetDownInPicture]). The picture's toes were truer than the detector's
 * depth: holding still, their gap was a median 0.01-0.08 of the torso (8, 9 and 13 Dec logs; 9 in 10 frames under 0.14), while every
 * leg lift reached 0.35 within its first frames (9 Dec, 8 Dec) and a 7 cm lift reads about 0.15.
 */
const val TOES_LEVEL_IN_PICTURE = 0.12

/**
 * Whether the picture shows both feet down: their toes level within [TOES_LEVEL_IN_PICTURE] of the torso's length. Null without
 * the toes, shoulders and hips. [aspect] is the picture's width over its height.
 */
fun feetDownInPicture(landmarks: List<Landmark>, aspect: Float): Boolean? {
    if (landmarks.size < PoseIdx.COUNT) return null
    val lt = landmarks[PoseIdx.L_FOOT_INDEX]; val rt = landmarks[PoseIdx.R_FOOT_INDEX]
    val ls = landmarks[PoseIdx.L_SHOULDER]; val lh = landmarks[PoseIdx.L_HIP]
    val torso = kotlin.math.hypot(((ls.x - lh.x) * aspect).toDouble(), (ls.y - lh.y).toDouble())
    if (torso < 1e-3) return null
    return kotlin.math.abs(lt.y - rt.y) / torso <= TOES_LEVEL_IN_PICTURE
}

/**
 * The shadow's matrix for a posed body ([joints], glTF space, Y up): laid on the floor under it, [floorHeight] below the lowest
 * joint, stretched over the body's outline on the floor (its long axis along the body's, from the spread of the joints) with
 * [SHADOW_MARGIN] round it. So in a plank it runs from the forearms to the toes, and standing it is a round pool at the feet.
 */
fun shadowMatrix(joints: Map<HumanJoint, Vec3>, floorHeight: Double, floorY: Double? = null): FloatArray {
    if (joints.isEmpty()) return trsColumnMajor(Vec3.ZERO, Quat.IDENTITY, Vec3(0.0, 1.0, 0.0)) // nothing posed: no shadow
    val pts = joints.values
    val floor = floorY ?: floorUnder(joints, floorHeight)!! // on the held ground ([GroundAnchor]) when there is one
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
    val floor = floorUnder(joints, floorHeight)!!
    return trsColumnMajor(Vec3(hips.x, floor, hips.z), Quat.IDENTITY, Vec3(1.0, 1.0, 1.0))
}

/**
 * The floor under a posed body: under its lowest contact, each joint's clearance below it ([contactClearance]: a forearm's
 * thickness under the elbows, the fist under the wrists, [floorHeight], the ball of the foot's, under the rest).
 */
fun floorUnder(joints: Map<HumanJoint, Vec3>, floorHeight: Double): Double? =
    joints.entries.minOfOrNull { (j, v) -> v.y - contactClearance(j, floorHeight) }

/**
 * A camera that follows the fitted one smoothly ([update] once a frame): its place, its aim and its view drift towards each new fit
 * with a time constant of [tauSec] instead of jumping with every frame's noise. Refitted every frame on the detector's points, the
 * perspective camera shook the whole 3D world (it bounced on the phone, 6 Dec); the card, fed four poses a second and blended
 * between them, already looked calm. After a gap of over [resetSec] (no body seen) it starts again from the next fit.
 */
/**
 * The 3D camera's steadying time constant, seconds. 0.5 at first: calm, but a drop to the floor took most of a second to show
 * (6 Dec, 3d.12). See OverlayReplay for the trade with the shake.
 */
const val STEADY_TAU_SEC = 0.25

class SteadyCamera(private val tauSec: Double = STEADY_TAU_SEC, private val resetSec: Double = 1.0) {
    private var last: CharacterFrame? = null
    private var lastT = 0.0

    fun update(fit: CharacterFrame, tSec: Double): CharacterFrame {
        val prev = last
        val dt = tSec - lastT
        lastT = tSec
        if (prev == null || dt > resetSec || dt < 0 || prev.perspective != fit.perspective) { last = fit; return fit }
        val a = 1 - kotlin.math.exp(-dt / tauSec)
        fun mix(p: Vec3, q: Vec3) = p + (q - p) * a
        fun mix(p: Double, q: Double) = p + (q - p) * a
        val forward = mix(prev.forward, fit.forward).normalized()
        val right = (forward cross mix(prev.up, fit.up)).normalized()
        val up = (right cross forward).normalized()
        val next = fit.copy(
            eye = mix(prev.eye, fit.eye), forward = forward, up = up, right = right,
            left = mix(prev.left, fit.left), rightEdge = mix(prev.rightEdge, fit.rightEdge), bottom = mix(prev.bottom, fit.bottom), top = mix(prev.top, fit.top),
            pictureHeight = mix(prev.pictureHeight, fit.pictureHeight), focus = mix(prev.focus, fit.focus),
        )
        last = next
        return next
    }
}

/**
 * How much of the view to leave clear round the whole skeleton once the camera has pulled back ([CharacterFrame.framing]). 0.1, then
 * 0.15, looked cramped on the phone ("pull back further", 6 Dec); 0.3 left a small figure on the horizon.
 */
const val FRAMING_MARGIN = 0.22

/**
 * The furthest the camera backs off, metres. On the 6 Dec log (the phone 0.9 m from the hips) a whole plank took 0.5 to 0.8 m; getting
 * up, a frame never fitted at all.
 */
const val FRAMING_MAX_BACK = 4.0

/**
 * The 3D camera pulled back to show the whole player once they are in the field ([update] once a frame, [amount] 0..1 as the field
 * comes in and the camera starts to drift): framed like the phone's camera, a plank filmed by the head showed a giant skull and
 * no feet (6 Dec, 3d.12: the ankles past the picture's edge all plank long). The back-off and slide are smoothed over [tauSec],
 * so the framing doesn't breathe with every frame's pose, and never move the camera below [CAMERA_MIN_HEIGHT] over [floorY].
 * Only the camera drawn with moves: the overlay is still carried onto the body through the fitted one.
 */
class FramingPull(private val tauSec: Double = 0.8, private val resetSec: Double = 1.0) {
    private var back = 0.0
    private var shift = Vec3(0.0, 0.0, 0.0)
    private var lastT: Double? = null

    fun update(fit: CharacterFrame, points: Collection<Vec3>, amount: Double, tSec: Double, floorY: Double? = null): CharacterFrame {
        val (b, s) = fit.framing(points)
        val tb = b * amount.coerceIn(0.0, 1.0); val ts = s * amount.coerceIn(0.0, 1.0)
        val prev = lastT
        lastT = tSec
        val dt = if (prev == null) Double.MAX_VALUE else tSec - prev
        if (dt > resetSec || dt < 0) { back = tb; shift = ts }
        else {
            val a = 1 - kotlin.math.exp(-dt / tauSec)
            back += (tb - back) * a; shift += (ts - shift) * a
        }
        val out = fit.dollied(back, shift)
        val low = floorY?.let { it + CAMERA_MIN_HEIGHT } ?: return out
        return if (out.eye.y >= low) out else out.copy(eye = Vec3(out.eye.x, low, out.eye.z))
    }
}

/**
 * Where the world's floor is held ([update] once a frame): under the body at first, then kept still while the hips stay within
 * [holdRadius] metres of it (a plank barely moves; anchored to the hips every frame, the farm shook with them), gliding after them
 * ([glideTauSec]) when they go further. Its height follows the floor under the body's contacts, smoothed ([floorTauSec]), as the
 * contacts' few millimetres of noise would lift and drop the ground. After a gap of over [resetSec] it starts again.
 */
class GroundAnchor(
    private val holdRadius: Double = 0.6, private val glideTauSec: Double = 1.0, private val floorTauSec: Double = 0.4, private val resetSec: Double = 1.0,
) {
    private var at: Vec3? = null
    private var lastT = 0.0

    fun update(joints: Map<HumanJoint, Vec3>, floorHeight: Double, tSec: Double): Vec3? {
        val hips = joints[HumanJoint.HIPS] ?: return at
        val floor = floorUnder(joints, floorHeight) ?: return at
        val prev = at
        val dt = tSec - lastT
        lastT = tSec
        if (prev == null || dt > resetSec || dt < 0) return Vec3(hips.x, floor, hips.z).also { at = it }
        val away = Vec3(hips.x - prev.x, 0.0, hips.z - prev.z)
        val glide = if (away.length > holdRadius) (1 - kotlin.math.exp(-dt / glideTauSec)) else 0.0
        val a = 1 - kotlin.math.exp(-dt / floorTauSec)
        return Vec3(prev.x + away.x * glide, prev.y + (floor - prev.y) * a, prev.z + away.z * glide).also { at = it }
    }
}
