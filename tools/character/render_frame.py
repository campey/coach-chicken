# Part of the character pipeline: see docs/CHARACTERS.md. Runs inside Blender (bpy).
# Renders a posed .glb (pose_glb.py) through the orthographic camera the app fits (CharacterPose.frameFor, the `frame` line of the
# pose file), at the camera picture's aspect, and marks the detector's 2D points (the `lm` lines) in red: where the app would draw
# the zone and the form dots. The character should lie on the dots.
import sys, bpy
from mathutils import Matrix, Vector
glb, pose_file, out = sys.argv[sys.argv.index("--") + 1:][:3]
frame, aspect, lms = None, 4 / 3, []
for line in open(pose_file):
    f = line.split()
    if f[0] == "frame": frame = list(map(float, f[1:]))
    elif f[0] == "aspect": aspect = float(f[1])
    elif f[0] == "lm": lms.append((float(f[2]), float(f[3])))
g2b = lambda x, y, z: Vector((x, -z, y))  # glTF (Y up) to Blender (Z up), as Blender's glTF importer does
eye, fwd, up, right = (g2b(*frame[i:i + 3]) for i in (0, 3, 6, 9))
left, right_edge, bottom, top = frame[12:16]

bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=glb)  # rest from the skin's bind matrices, pose from the nodes: as Filament draws it
sc = bpy.context.scene
cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam")); sc.collection.objects.link(cam); sc.camera = cam
cam.data.type = "ORTHO"
cam.matrix_world = Matrix((
    (right.x, up.x, -fwd.x, eye.x), (right.y, up.y, -fwd.y, eye.y), (right.z, up.z, -fwd.z, eye.z), (0, 0, 0, 1)))
wide, high = right_edge - left, top - bottom
cam.data.ortho_scale = max(wide, high)
cam.data.shift_x = (left + right_edge) / 2 / cam.data.ortho_scale
cam.data.shift_y = (bottom + top) / 2 / cam.data.ortho_scale
cam.data.clip_start, cam.data.clip_end = 0.1, 30
sun = bpy.data.objects.new("sun", bpy.data.lights.new("sun", "SUN")); sc.collection.objects.link(sun)
sun.rotation_euler = (0.7, 0.2, 0.4); sun.data.energy = 3.5
w = bpy.data.worlds.new("w"); w.use_nodes = True; w.node_tree.nodes["Background"].inputs[0].default_value = (0.75, 0.8, 0.85, 1); sc.world = w
sc.render.engine = "CYCLES"; sc.cycles.samples = 24
sc.render.resolution_x = 960; sc.render.resolution_y = round(960 / aspect)
sc.render.filepath = out
bpy.ops.render.render(write_still=True)
img = bpy.data.images.load(out)
W, H = img.size
px = list(img.pixels)
for (x, y) in lms:  # red dots where the detector saw each point (picture y runs down; Blender's pixel rows run up)
    cx, cy = int(x * W), int((1 - y) * H)
    for dx in range(-4, 5):
        for dy in range(-4, 5):
            if dx * dx + dy * dy <= 16 and 0 <= cx + dx < W and 0 <= cy + dy < H:
                i = 4 * ((cy + dy) * W + cx + dx); px[i:i + 4] = [1, 0, 0, 1]
img.pixels[:] = px
img.filepath_raw = out; img.file_format = "PNG"; img.save()
print("rendered", out, W, "x", H, "with", len(lms), "points")
