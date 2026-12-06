# Part of the character pipeline: see docs/CHARACTERS.md ("The ground"). Runs inside Blender (bpy), like make_character.py.
# Lays out a farm from Quaternius's Farm Buildings and Ultimate Nature packs (CC0; kept in the private assets repository) behind the
# player and exports it as one .glb of props: tools/character/add_world.py then puts them in the character's World, on its ground.
#   venv/bin/python tools/make_world.py -- --pack <Farm Buildings folder> --nature <Ultimate Nature folder> --out <dir>
# (each folder holding FBX/)
# The player is at the origin and the phone looks at them from the front (glTF -Z away from it, which is Blender's +Y), so "behind"
# is +Y here. Distances are metres; a turn is degrees about the vertical, 0 leaving the model as it comes (its front towards -Y,
# towards the phone).
import math, os, random, sys
import bpy

args = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
def arg(name):
    return args[args.index(name) + 1]

# (model, x across, y behind, turn): a farmyard across the back, tall things further off, small things near, a fence line in front
LAYOUT = [
    ("BigBarn", -12.0, 30.0, 12.0),
    ("Silo", -21.0, 36.0, 0.0),
    ("Silo_House", -26.0, 33.0, 20.0),
    ("Barn", 9.0, 34.0, -10.0),
    ("WaterTower", 20.0, 27.0, 0.0),
    ("TowerWindmill", 34.0, 52.0, -25.0),
    ("Windmill", -42.0, 60.0, 30.0),
    ("SmallBarn", 28.0, 40.0, -30.0),
    ("OpenBarn", -36.0, 42.0, 35.0),
    ("ChickenCoop", -5.0, 16.0, 15.0),
    ("Well", 6.0, 18.0, 0.0),
] + [("Fence", x, 11.0, 0.0) for x in (-27.0, -21.0, -15.0, -9.0, 9.0, 15.0, 21.0, 27.0)] \
  + [("Fence2", x, 11.0, 0.0) for x in (-3.0, 3.0)]
FARM = {name for name, *_ in LAYOUT}


def nature_layout(seed=11):
    """(model, x, y, turn, scale) from the nature pack: a treeline behind the farm, a few trees between the buildings, bushes and
    rocks along the fence. The pack's trees are 2.5 to 4 m tall; scaled up about 3 times, they stand as tall as real ones and show over the fence."""
    rnd = random.Random(seed)
    trees = ["CommonTree_1", "CommonTree_2", "CommonTree_3", "CommonTree_4", "CommonTree_5", "PineTree_1", "PineTree_2", "PineTree_3",
             "BirchTree_1", "BirchTree_2", "BirchTree_3"]
    out = []
    for i in range(46):  # the treeline, 38 to 65 m back, across 200 m
        out.append((rnd.choice(trees), -100 + 200 * (i + rnd.random()) / 46, 38 + 27 * rnd.random(), rnd.uniform(0, 360), rnd.uniform(2.8, 3.8)))
    for x, y in ((-48, 30), (45, 28), (-2, 44), (16, 50), (-55, 45), (55, 38)):  # among the buildings
        out.append((rnd.choice(trees), x + rnd.uniform(-3, 3), y + rnd.uniform(-3, 3), rnd.uniform(0, 360), rnd.uniform(2.2, 2.8)))
    for i in range(14):  # bushes and the odd rock just past the fence
        model = rnd.choice(["Bush_1", "Bush_2", "BushBerries_1", "Bush_1", "Rock_Moss_2", "Rock_Moss_4"])
        out.append((model, -34 + 68 * (i + rnd.random()) / 14, 12.5 + 3 * rnd.random(), rnd.uniform(0, 360), rnd.uniform(1.0, 1.6)))
    return out


def main():
    pack, out = arg("--pack"), arg("--out")
    nature = arg("--nature") if "--nature" in args else None
    os.makedirs(out, exist_ok=True)
    bpy.ops.wm.read_factory_settings(use_empty=True)
    placed = [(pack, name, x, y, turn, 1.0) for name, x, y, turn in LAYOUT]
    if nature: placed += [(nature, name, x, y, turn, k) for name, x, y, turn, k in nature_layout()]
    for folder, name, x, y, turn, k in placed:
        before = set(bpy.context.scene.objects)
        bpy.ops.import_scene.fbx(filepath=os.path.join(folder, "FBX", f"{name}.fbx"))
        new = [o for o in bpy.context.scene.objects if o not in before]
        root = bpy.data.objects.new(f"Prop_{name}_{len(bpy.context.scene.objects)}", None)
        bpy.context.scene.collection.objects.link(root)
        for o in new:
            if o.parent is None: o.parent = root
        root.location = (x, y, 0.0)
        root.rotation_euler = (0.0, 0.0, math.radians(turn))
        root.scale = (k, k, k)
    for m in bpy.data.materials:  # the pack's FBX materials come in with zero opacity (exported as cut-out, they vanish): opaque
        m.blend_method = "OPAQUE"
        if hasattr(m, "surface_render_method"): m.surface_render_method = "DITHERED"
        if m.use_nodes:
            for n in m.node_tree.nodes:
                if n.type == "BSDF_PRINCIPLED": n.inputs["Alpha"].default_value = 1.0
    for o in bpy.context.scene.objects:  # no cameras or lights from the pack
        if o.type in ("CAMERA", "LIGHT"): bpy.data.objects.remove(o)
    glb = os.path.join(out, "farm_props.glb")
    bpy.ops.export_scene.gltf(filepath=glb, export_format="GLB", export_yup=True, export_apply=True, export_animations=False)
    print("wrote", glb, len(placed), "props")


main()
