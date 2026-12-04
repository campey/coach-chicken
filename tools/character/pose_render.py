# Part of the character pipeline: see docs/CHARACTERS.md. Runs inside Blender (bpy).
# Poses the exported character with local rotations from RigPoseExport (poseSkeleton's output) and renders it from the side the
# camera saw (looking along +Y) and from a three-quarter view.
import sys, bpy, math
from mathutils import Quaternion, Vector
glb, pose_file, out_prefix = sys.argv[sys.argv.index("--") + 1:][:3]
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=glb)
arm = next(o for o in bpy.data.objects if o.type == "ARMATURE")
W = arm.matrix_world.to_quaternion()
local = {}
offset = Vector((0, 0, 0))
for line in open(pose_file):
    f = line.split()
    if f[0] == "offset": offset = Vector(tuple(map(float, f[1:4]))); continue
    n, w, x, y, z = f
    local[n] = Quaternion((float(w), float(x), float(y), float(z)))
arm.location = arm.location + offset   # groundOffset: the pose only turns bones; this brings the body down onto the floor
for pb in arm.pose.bones:
    b = pb.bone
    rest = (b.parent.matrix_local.inverted() @ b.matrix_local).to_quaternion() if b.parent else (W @ b.matrix_local.to_quaternion())
    pb.rotation_mode = "QUATERNION"
    pb.rotation_quaternion = rest.inverted() @ local[b.name]   # pose basis = rest local^-1 * posed local
bpy.context.view_layer.update()
pts = []
for pb in arm.pose.bones:
    pts.append(arm.matrix_world @ pb.head); pts.append(arm.matrix_world @ pb.tail)
lo = Vector((min(p.x for p in pts), min(p.y for p in pts), min(p.z for p in pts)))
hi = Vector((max(p.x for p in pts), max(p.y for p in pts), max(p.z for p in pts)))
centre = (lo + hi) / 2
print("posed bounds", tuple(round(c, 2) for c in lo), tuple(round(c, 2) for c in hi))
sc = bpy.context.scene
bpy.ops.mesh.primitive_plane_add(size=6, location=(centre.x, centre.y, 0.0))  # the floor the rest pose stands on  # the floor
floor = bpy.context.active_object
fm = bpy.data.materials.new("floor"); fm.use_nodes = True; fm.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value = (0.25, 0.45, 0.2, 1)
floor.data.materials.append(fm)
sun = bpy.data.objects.new("sun", bpy.data.lights.new("sun", "SUN")); sc.collection.objects.link(sun)
sun.rotation_euler = (math.radians(40), math.radians(15), math.radians(20)); sun.data.energy = 3.5
w = bpy.data.worlds.new("w"); w.use_nodes = True; w.node_tree.nodes["Background"].inputs[0].default_value = (0.45, 0.65, 0.9, 1); sc.world = w
cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam")); sc.collection.objects.link(cam); sc.camera = cam
sc.render.engine = "CYCLES"; sc.cycles.samples = 24; sc.cycles.device = "CPU"
sc.render.resolution_x = 800; sc.render.resolution_y = 450
span = max(hi.x - lo.x, hi.z - lo.z)
for name, offset in (("side", Vector((0, -1, 0.3))), ("three-quarter", Vector((0.6, -0.8, 0.45)))):
    cam.location = centre + offset.normalized() * span * 1.7
    cam.rotation_euler = (centre - cam.location).to_track_quat("-Z", "Y").to_euler()
    sc.render.filepath = f"{out_prefix}-{name}.png"
    bpy.ops.render.render(write_still=True)
    print("saved", sc.render.filepath)
