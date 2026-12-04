# Part of the character pipeline: see docs/CHARACTERS.md. Runs inside Blender (bpy).
# The rig's rest pose, from the exported .glb, for the Kotlin retargeting: bones parent-first with their rest local rotation,
# and the rest positions of the canonical joints. Blender's space (Z up); the measured pose is put in the same space.
import sys, bpy
glb, out = sys.argv[sys.argv.index("--") + 1:][:2]
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=glb)
arm = next(o for o in bpy.data.objects if o.type == "ARMATURE")
W = arm.matrix_world
lines = []
def walk(b):
    rest = (b.parent.matrix_local.inverted() @ b.matrix_local) if b.parent else b.matrix_local
    if not b.parent: rest = W @ rest
    q = rest.to_quaternion()
    lines.append(f"bone {b.name} {b.parent.name if b.parent else '-'} {q.w} {q.x} {q.y} {q.z}")
    for c in b.children: walk(c)
for b in arm.data.bones:
    if b.parent is None: walk(b)
head = lambda n: W @ arm.data.bones[n].head_local
mid = lambda a, b: (a + b) / 2
j = {
    "L_SHOULDER": head("CC_Base_L_Upperarm"), "R_SHOULDER": head("CC_Base_R_Upperarm"),
    "L_ELBOW": head("CC_Base_L_Forearm"), "R_ELBOW": head("CC_Base_R_Forearm"),
    "L_WRIST": head("CC_Base_L_Hand"), "R_WRIST": head("CC_Base_R_Hand"),
    "L_HIP": head("CC_Base_L_Thigh"), "R_HIP": head("CC_Base_R_Thigh"),
    "L_KNEE": head("CC_Base_L_Calf"), "R_KNEE": head("CC_Base_R_Calf"),
    "L_ANKLE": head("CC_Base_L_Foot"), "R_ANKLE": head("CC_Base_R_Foot"),
    "L_TOE": W @ arm.data.bones["CC_Base_L_Foot"].tail_local, "R_TOE": W @ arm.data.bones["CC_Base_R_Foot"].tail_local,  # toe names vary by rig: the foot bone points to the toes
}
j["HIPS"] = mid(j["L_HIP"], j["R_HIP"]); j["CHEST"] = mid(j["L_SHOULDER"], j["R_SHOULDER"])
eyes = [n for n in ("CC_Base_L_Eye", "CC_Base_R_Eye") if n in arm.data.bones]
j["HEAD"] = mid(head(eyes[0]), head(eyes[1])) if len(eyes) == 2 else head("CC_Base_Head")
for k, v in j.items(): lines.append(f"joint {k} {v.x} {v.y} {v.z}")
open(out, "w").write("\n".join(lines) + "\n")
print("bones", sum(1 for l in lines if l.startswith("bone")), "joints", len(j), "facing hint: L_HIP", tuple(round(c, 3) for c in j["L_HIP"]), "HEAD", tuple(round(c, 3) for c in j["HEAD"]))
