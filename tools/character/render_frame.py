# Part of the character pipeline: see docs/CHARACTERS.md. Runs inside Blender (bpy).
# Renders a posed .glb (pose_glb.py) through the orthographic camera the app fits (CharacterPose.frameFor, the `frame` line of the
# pose file), at the camera picture's aspect, and marks the detector's 2D points (the `lm` lines) in red: where the app would draw
# the zone and the form dots. The character should lie on the dots.
import sys, bpy
from mathutils import Matrix, Vector
args = sys.argv[sys.argv.index("--") + 1:]
glb, pose_file, out = args[:3]
# options: --transparent (no sky: for compositing into a screen), --no-dots, --tint r g b (sRGB 0..1, as the app's grade
# colour multiplies the base colour), --width N (pixels; the height follows the picture's aspect), --floor Y (a floor at glTF height Y), --no-denoise
# (for Blender builds without OpenImageDenoise, such as Ubuntu's)
transparent, dots = "--transparent" in args, "--no-dots" not in args
tint = tuple(float(v) for v in args[args.index("--tint") + 1:args.index("--tint") + 4]) if "--tint" in args else None
width = int(args[args.index("--width") + 1]) if "--width" in args else 960
frame, aspect, lms = None, 4 / 3, []
for line in open(pose_file):
    f = line.split()
    if f[0] == "frame": frame = list(map(float, f[1:]))
    elif f[0] == "aspect": aspect = float(f[1])
    elif f[0] == "lm": lms.append((float(f[2]), float(f[3])))
g2b = lambda x, y, z: Vector((x, -z, y))  # glTF (Y up) to Blender (Z up), as Blender's glTF importer does
eye, fwd, up, right = (g2b(*frame[i:i + 3]) for i in (0, 3, 6, 9))
left, right_edge, bottom, top = frame[12:16]
# optional: the distance to the body's plane and 1 for a perspective camera (CharacterFrame.focus, .perspective)
focus, persp = (frame[16], frame[17] > 0.5) if len(frame) >= 18 else (10.0, False)

bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=glb)  # rest from the skin's bind matrices, pose from the nodes: as Filament draws it
sc = bpy.context.scene
cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam")); sc.collection.objects.link(cam); sc.camera = cam
cam.data.type = "PERSP" if persp else "ORTHO"
cam.matrix_world = Matrix((
    (right.x, up.x, -fwd.x, eye.x), (right.y, up.y, -fwd.y, eye.y), (right.z, up.z, -fwd.z, eye.z), (0, 0, 0, 1)))
wide, high = right_edge - left, top - bottom
cam.data.ortho_scale = max(wide, high)
cam.data.shift_x = (left + right_edge) / 2 / cam.data.ortho_scale
cam.data.shift_y = (bottom + top) / 2 / cam.data.ortho_scale
cam.data.clip_start, cam.data.clip_end = 0.1, 30
if persp:  # the window left..top lies on the body's plane, focus in front: a lens whose larger side spans it there
    cam.data.sensor_fit = "AUTO"; cam.data.sensor_width = 36
    cam.data.lens = 36 * focus / max(wide, high)
    cam.data.clip_start, cam.data.clip_end = 0.05, 600
if tint:  # multiply every material's base colour, like Filament's baseColorFactor
    lin = tuple(c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in tint)
    for m in bpy.data.materials:
        if not m.use_nodes or m.name != "Character": continue  # only the character takes the grade's colour
        bsdf = next((n for n in m.node_tree.nodes if n.type == "BSDF_PRINCIPLED"), None)
        if not bsdf or not bsdf.inputs["Base Color"].links: continue
        src = bsdf.inputs["Base Color"].links[0].from_socket
        mix = m.node_tree.nodes.new("ShaderNodeMix"); mix.data_type = "RGBA"; mix.blend_type = "MULTIPLY"
        mix.inputs["Factor"].default_value = 1.0
        m.node_tree.links.new(src, mix.inputs[6]); mix.inputs[7].default_value = (*lin, 1.0)
        m.node_tree.links.new(mix.outputs[2], bsdf.inputs["Base Color"])
floor_at = float(args[args.index("--floor") + 1]) if "--floor" in args else None
if floor_at is not None:  # --floor Y: a plain floor at glTF height Y (the floor the front contacts rest on), to judge floating
    bpy.ops.mesh.primitive_plane_add(size=40, location=g2b(0, floor_at, 0))
    fm = bpy.data.materials.new("floor"); fm.diffuse_color = (0.25, 0.35, 0.2, 1); fm.use_nodes = True
    fm.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value = (0.25, 0.35, 0.2, 1)
    bpy.context.active_object.data.materials.append(fm)
sun = bpy.data.objects.new("sun", bpy.data.lights.new("sun", "SUN")); sc.collection.objects.link(sun)
sun.rotation_euler = (0.7, 0.2, 0.4); sun.data.energy = 3.5
w = bpy.data.worlds.new("w"); w.use_nodes = True; w.node_tree.nodes["Background"].inputs[0].default_value = (0.75, 0.8, 0.85, 1); sc.world = w
sc.render.engine = "CYCLES"; sc.cycles.samples = 24
if "--no-denoise" in args: sc.cycles.use_denoising = False  # Blender builds without OpenImageDenoise (Ubuntu's apt package)
sc.render.resolution_x = width; sc.render.resolution_y = round(width / aspect)
sc.render.film_transparent = transparent
sc.render.filepath = out
bpy.ops.render.render(write_still=True)
img = bpy.data.images.load(out)
W, H = img.size
px = list(img.pixels)
for (x, y) in (lms if dots else []):  # red dots where the detector saw each point (picture y runs down; Blender's pixel rows run up)
    cx, cy = int(x * W), int((1 - y) * H)
    for dx in range(-4, 5):
        for dy in range(-4, 5):
            if dx * dx + dy * dy <= 16 and 0 <= cx + dx < W and 0 <= cy + dy < H:
                i = 4 * ((cy + dy) * W + cx + dx); px[i:i + 4] = [1, 0, 0, 1]
img.pixels[:] = px
img.filepath_raw = out; img.file_format = "PNG"; img.save()
print("rendered", out, W, "x", H, "with", len(lms), "points")
