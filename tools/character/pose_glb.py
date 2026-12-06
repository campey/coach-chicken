#!/usr/bin/env python3
"""Part of the character pipeline (docs/CHARACTERS.md): writes a pose from RigPoseExport.exportACharacterPose into a copy of a
character's .glb, as the app's renderer does (each named node's rotation; the root node moved by the offset). Standard library only.

    python3 -I tools/character/pose_glb.py character.glb pose.txt posed.glb
"""
import json
import struct
import sys

glb, pose_file, out = sys.argv[1:4]
data = open(glb, "rb").read()
n = struct.unpack("<I", data[12:16])[0]
gltf = json.loads(data[20:20 + n])
rest = data[20 + n:]  # the binary chunk, unchanged

rot, offset, mats = {}, (0.0, 0.0, 0.0), {}
for line in open(pose_file):
    f = line.split()
    if f and f[0] == "matrix":  # a full local matrix (core's CharacterRig.matrices: rotation, limb stretch, grounding)
        mats[f[1]] = list(map(float, f[2:18]))
    elif f and f[0] == "bone":
        w, x, y, z = map(float, f[2:6])
        rot[f[1]] = [x, y, z, w]  # glTF stores x y z w
    elif f and f[0] == "offset":
        offset = tuple(map(float, f[1:4]))

nodes = gltf["nodes"]
if mats:  # glTF takes a node's matrix as is (column-major)
    for node in nodes:
        m = mats.get(node.get("name"))
        if m:
            for k in ("rotation", "translation", "scale"):
                node.pop(k, None)
            node["matrix"] = m
    js = json.dumps(gltf, separators=(",", ":")).encode(); js += b" " * (-len(js) % 4)
    body = struct.pack("<I4s", len(js), b"JSON") + js + rest
    open(out, "wb").write(struct.pack("<4sII", b"glTF", 2, 12 + len(body)) + body)
    print("set", sum(1 for n in nodes if "matrix" in n), "node matrices")
    raise SystemExit(0)
set_count = 0
for node in nodes:
    if node.get("name") in rot:
        node["rotation"] = rot[node["name"]]
        set_count += 1
root = gltf["scenes"][gltf.get("scene", 0)]["nodes"]
skinned_root = next(i for i in root if "mesh" not in nodes[i])
t = nodes[skinned_root].get("translation", [0.0, 0.0, 0.0])
nodes[skinned_root]["translation"] = [a + b for a, b in zip(t, offset)]

js = json.dumps(gltf, separators=(",", ":")).encode()
js += b" " * (-len(js) % 4)
body = struct.pack("<I4s", len(js), b"JSON") + js + rest
open(out, "wb").write(struct.pack("<4sII", b"glTF", 2, 12 + len(body)) + body)
print("posed", set_count, "nodes; root", nodes[skinned_root].get("name"), "moved by", offset)
