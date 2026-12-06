#!/usr/bin/env python3
"""Convert a rigged character from the private assets repository into what the app's renderer (Filament) loads: a glTF binary
(.glb) with the skinned mesh, the rig and a PBR material, plus one base-colour texture per skin. Issue #14.

Runs inside Blender (headless), which reads .blend and FBX properly:

    python3.11 -m venv venv && venv/bin/pip install "bpy==4.5.*"      # Blender as a Python module (or use Blender itself)
    venv/bin/python tools/make_character.py -- \
        --asset ../aura-farm-assets/skeleton-legion/stylized-skeleton --out build/characters/stylized-skeleton

Writes <out>/character.glb (skin A baked in), <out>/skins/<A..D>.png (the base colours, for swapping at run time),
<out>/rig.txt (the rest pose for the retargeting, read back from the .glb by character/gltf_rig.py) and <out>/character.json
(what the app needs to know: bone map, skins, credit). The output is built, never committed: the assets'
licences don't allow redistributing them (see the assets repository's SOURCE.md files).

Expects the layout of the Stylized Skeleton (Hotstrike Studio): Blender/*.blend with an armature and a skinned mesh named SKM_*,
Textures/T_*_<Skin>_Albedo.png, *_N_OpenGL.png, *_Roughness.png, *_Metallic.png, *_Oclussion.png, *_Emissive.png.
"""
import glob
import json
import os
import shutil
import sys

import bpy

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "character"))
import gltf_rig  # noqa: E402  (stdlib only; reads the rig back from the exported .glb)
import add_shadow  # noqa: E402  (stdlib only; the soft shadow the app lays on the floor under the body)


def arg(name, default=None):
    a = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    return a[a.index(name) + 1] if name in a else default


def one(pattern):
    found = sorted(glob.glob(pattern))
    if not found:
        raise SystemExit(f"missing: {pattern}")
    return found[0]


def mirror_missing_toe_weights(body):
    """The Stylized Skeleton weights its left toes to CC_Base_L_ToeBase but its right toes only to the foot. Mirrors the left
    toes' weights (toe and foot) onto the matching right vertices, so both feet can bend at the ball."""
    from mathutils import kdtree
    names = {g.name for g in body.vertex_groups}
    for have, want, foot_have, foot_want in (("L", "R", "CC_Base_L_Foot", "CC_Base_R_Foot"), ("R", "L", "CC_Base_R_Foot", "CC_Base_L_Foot")):
        src, dst = f"CC_Base_{have}_ToeBase", f"CC_Base_{want}_ToeBase"
        if src not in names or dst in names or foot_want not in names:
            continue
        verts = body.data.vertices
        gi = body.vertex_groups[src].index
        fi = body.vertex_groups[foot_have].index
        toe = [(v, next(g.weight for g in v.groups if g.group == gi)) for v in verts if any(g.group == gi and g.weight > 0 for g in v.groups)]
        if not toe:
            continue
        # the axis that separates the sides: where the toes sit furthest from the middle
        mean = [sum(v.co[a] for v, _ in toe) / len(toe) for a in range(3)]
        axis = max(range(3), key=lambda a: abs(mean[a]))
        tree = kdtree.KDTree(len(verts))
        for v in verts:
            tree.insert(v.co, v.index)
        tree.balance()
        size = max(body.dimensions) / max(max(body.scale), 1e-9)
        dg = body.vertex_groups.new(name=dst)
        fw = body.vertex_groups[foot_want]
        n = 0
        for v, w in toe:
            co = v.co.copy(); co[axis] = -co[axis]
            _, j, dist = tree.find(co)
            if dist > size * 0.005:
                continue
            dg.add([j], w, "REPLACE")
            foot_w = next((g.weight for g in v.groups if g.group == fi), 0.0)
            fw.add([j], foot_w, "REPLACE")
            n += 1
        print("mirrored", src, "->", dst, "on", n, "of", len(toe), "vertices")


def add_missing_toe_bones(armature, body):
    """The Stylized Skeleton's mesh has CC_Base_<side>_ToeBase vertex groups (its toes) but its armature has no such bones, so on
    export the toes would be welded to the foot and could never bend (to lie flat on the floor in a plank). Adds each missing toe
    bone: a child of the foot, from the ball of the foot (the ToeBaseShareBone, or the foot's tail) along the weighted toes."""
    from mathutils import Vector
    groups = {g.name: g.index for g in body.vertex_groups}
    wanted = [s for s in ("L", "R") if f"CC_Base_{s}_ToeBase" in groups and f"CC_Base_{s}_ToeBase" not in armature.data.bones]
    if not wanted:
        return
    to_arm = armature.matrix_world.inverted() @ body.matrix_world
    tips = {}
    for s in wanted:
        gi = groups[f"CC_Base_{s}_ToeBase"]
        pts = [to_arm @ v.co for v in body.data.vertices for g in v.groups if g.group == gi and g.weight > 0.5]
        tips[s] = pts
    bpy.context.view_layer.objects.active = armature
    bpy.ops.object.mode_set(mode="EDIT")
    eb = armature.data.edit_bones
    for s in wanted:
        foot = eb[f"CC_Base_{s}_Foot"]
        share = eb.get(f"CC_Base_{s}_ToeBaseShareBone")
        head = share.head.copy() if share else foot.tail.copy()
        pts = tips[s]
        if not pts:
            continue
        centre = sum(pts, Vector()) / len(pts)
        far = max(pts, key=lambda p: (p - head).length)
        toe = eb.new(f"CC_Base_{s}_ToeBase")
        toe.head = head
        toe.tail = head + (centre - head).normalized() * max((far - head).length, 0.02)
        toe.parent = foot
        toe.use_connect = False
        toe.roll = foot.roll
        print("added", toe.name, "length", round((toe.tail - toe.head).length, 3), "from", len(pts), "toe vertices")
    bpy.ops.object.mode_set(mode="OBJECT")


def main():
    asset = os.path.abspath(arg("--asset") or sys.exit("--asset is required"))
    out = os.path.abspath(arg("--out") or sys.exit("--out is required"))
    os.makedirs(os.path.join(out, "skins"), exist_ok=True)
    tex = os.path.join(asset, "Textures")

    # never run scripts that may be embedded in a downloaded .blend
    bpy.ops.wm.open_mainfile(filepath=one(os.path.join(asset, "Blender", "*.blend")), load_ui=False, use_scripts=False)

    armature = next(o for o in bpy.data.objects if o.type == "ARMATURE")
    body = next(o for o in bpy.data.objects if o.type == "MESH" and o.name.startswith("SKM_") and o.parent == armature)
    for o in list(bpy.data.objects):  # keep only the rig and the skinned mesh
        if o not in (armature, body):
            bpy.data.objects.remove(o, do_unlink=True)

    mirror_missing_toe_weights(body)
    add_missing_toe_bones(armature, body)

    skins = {}
    for path in sorted(glob.glob(os.path.join(tex, "*_Albedo.png"))):
        name = os.path.basename(path).rsplit("_Albedo", 1)[0].rsplit("_", 1)[-1]  # T_Skeleton_Variant_1_A_Albedo -> A
        skins[name] = path
    if not skins:
        raise SystemExit("no *_Albedo.png skins found")
    default_skin = sorted(skins)[0]

    # a clean PBR material: base colour, OpenGL normal map, roughness and metallic (the glTF exporter packs those two into one
    # texture), emission
    mat = bpy.data.materials.new("Character")
    mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()
    out_node = nt.nodes.new("ShaderNodeOutputMaterial")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    nt.links.new(bsdf.outputs["BSDF"], out_node.inputs["Surface"])

    def image(path, colour):
        n = nt.nodes.new("ShaderNodeTexImage")
        n.image = bpy.data.images.load(path)
        n.image.colorspace_settings.name = "sRGB" if colour else "Non-Color"
        return n

    nt.links.new(image(skins[default_skin], True).outputs["Color"], bsdf.inputs["Base Color"])
    normal = nt.nodes.new("ShaderNodeNormalMap")
    nt.links.new(image(one(os.path.join(tex, "*_N_OpenGL.png")), False).outputs["Color"], normal.inputs["Color"])
    nt.links.new(normal.outputs["Normal"], bsdf.inputs["Normal"])
    nt.links.new(image(one(os.path.join(tex, "*_Roughness.png")), False).outputs["Color"], bsdf.inputs["Roughness"])
    nt.links.new(image(one(os.path.join(tex, "*_Metallic.png")), False).outputs["Color"], bsdf.inputs["Metallic"])
    emissive = glob.glob(os.path.join(tex, "*_Emissive.png"))
    if emissive:
        nt.links.new(image(emissive[0], True).outputs["Color"], bsdf.inputs["Emission Color"])
        bsdf.inputs["Emission Strength"].default_value = 1.0
    body.data.materials.clear()
    body.data.materials.append(mat)

    bpy.ops.object.select_all(action="DESELECT")
    armature.select_set(True)
    body.select_set(True)
    bpy.context.view_layer.objects.active = armature
    glb = os.path.join(out, "character.glb")
    bpy.ops.export_scene.gltf(
        filepath=glb, export_format="GLB", use_selection=True,
        export_skins=True, export_animations=False, export_morph=False,
        export_yup=True, export_apply=False, export_image_format="AUTO",
    )
    gltf, binary = add_shadow.read_glb(glb)  # the shadow: a scene root beside the skin, placed by the app every frame
    add_shadow.add_shadow(gltf, binary)
    add_shadow.write_glb(glb, gltf, binary)

    for name, path in skins.items():  # the skins, for swapping the base colour at run time (already PNGs: copied as they are)
        shutil.copyfile(path, os.path.join(out, "skins", f"{name}.png"))

    with open(os.path.join(out, "rig.txt"), "w") as f:
        f.write("\n".join(gltf_rig.rig_lines(gltf_rig.read_gltf(glb))) + "\n")

    bones = [b.name for b in armature.data.bones]
    rig = "CC_BASE" if any(b.startswith("CC_Base_") for b in bones) else "UNKNOWN"
    source = os.path.join(asset, "SOURCE.md")
    json.dump({
        "glb": "character.glb",
        "rigFile": "rig.txt",
        "rig": rig,                      # which BoneMap in core/Rig.kt drives it
        "bones": len(bones),
        "skins": sorted(skins),
        "defaultSkin": default_skin,
        "triangles": sum(len(p.vertices) - 2 for p in body.data.polygons),
        "source": os.path.relpath(source, os.path.dirname(os.path.dirname(asset))) if os.path.exists(source) else None,
    }, open(os.path.join(out, "character.json"), "w"), indent=2)
    print("wrote", glb, os.path.getsize(glb), "bytes;", len(bones), "bones;", rig, "; skins", sorted(skins))


main()
