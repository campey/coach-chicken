#!/usr/bin/env python3
"""The rig's rest pose, read from a character's .glb, for the app's retargeting (core/Rig.kt, CharacterRig). Issue #14.

Python standard library only. make_character.py calls it after exporting; it also runs on its own:

    python3 -I tools/character/gltf_rig.py build/characters/stylized-skeleton/character.glb rig.txt

Writes, in glTF's space (Y up, metres), exactly what the renderer loads:
    bone <node name> <parent name | -> w x y z tx ty tz sx sy sz   every node above and in the skin, parents first: its rest
                                                 local rotation, translation and scale
    joint <HumanJoint> x y z                        the rest positions of the canonical joints (core's HumanJoint)
Reading the .glb (not Blender) keeps the numbers the same as the nodes the renderer turns.
"""
import json
import struct
import sys


def read_gltf(path):
    data = open(path, "rb").read()
    if data[:4] != b"glTF":
        raise SystemExit(f"not a .glb: {path}")
    length, kind = struct.unpack("<I4s", data[12:20])
    if kind != b"JSON":
        raise SystemExit("the first chunk of a .glb is its JSON")
    return json.loads(data[20:20 + length])


def qmul(a, b):  # (w, x, y, z)
    aw, ax, ay, az = a
    bw, bx, by, bz = b
    return (aw * bw - ax * bx - ay * by - az * bz, aw * bx + ax * bw + ay * bz - az * by,
            aw * by - ax * bz + ay * bw + az * bx, aw * bz + ax * by - ay * bx + az * bw)


def qrot(q, v):
    w, x, y, z = qmul(qmul(q, (0.0, *v)), (q[0], -q[1], -q[2], -q[3]))
    return (x, y, z)


def rig_lines(gltf):
    nodes = gltf["nodes"]
    joints = set(gltf["skins"][0]["joints"])
    parent = {c: i for i, n in enumerate(nodes) for c in n.get("children", [])}

    def has_joint(i):  # nodes in the skin, or above it
        return i in joints or any(has_joint(c) for c in nodes[i].get("children", []))

    lines, world = [], {}  # world: index -> (rotation, position, scale) in the scene; uniform scale assumed per node

    def walk(i, up):
        n = nodes[i]
        x, y, z, w = n.get("rotation", [0.0, 0.0, 0.0, 1.0])  # glTF stores x y z w
        q = (w, x, y, z)
        t = n.get("translation", [0.0, 0.0, 0.0])
        s = n.get("scale", [1.0, 1.0, 1.0])[0]
        if up is None:
            world[i] = (q, tuple(t), s)
        else:
            pq, pt, ps = world[up]
            world[i] = (qmul(pq, q), tuple(a + b for a, b in zip(pt, qrot(pq, tuple(ps * c for c in t)))), ps * s)
        sv = n.get("scale", [1.0, 1.0, 1.0])
        lines.append(f"bone {n.get('name', f'node{i}')} {nodes[up].get('name', f'node{up}') if up is not None else '-'} {q[0]} {q[1]} {q[2]} {q[3]} "
                     f"{t[0]} {t[1]} {t[2]} {sv[0]} {sv[1]} {sv[2]}")
        for c in n.get("children", []):
            if has_joint(c):
                walk(c, i)

    for root in gltf["scenes"][gltf.get("scene", 0)]["nodes"]:
        if has_joint(root):
            walk(root, None)

    by_name = {nodes[i].get("name"): world[i][1] for i in world}

    def at(*names):
        for name in names:
            if name in by_name:
                return by_name[name]
        raise SystemExit(f"the rig has none of {names}")

    def mid(a, b):
        return tuple((p + q) / 2 for p, q in zip(a, b))

    j = {}
    for side in ("L", "R"):  # the CC/AccuRig names (BoneMap.CC_BASE); other rigs get their own table
        j[f"{side}_SHOULDER"] = at(f"CC_Base_{side}_Upperarm")
        j[f"{side}_ELBOW"] = at(f"CC_Base_{side}_Forearm")
        j[f"{side}_WRIST"] = at(f"CC_Base_{side}_Hand")
        j[f"{side}_HIP"] = at(f"CC_Base_{side}_Thigh")
        j[f"{side}_KNEE"] = at(f"CC_Base_{side}_Calf")
        j[f"{side}_ANKLE"] = at(f"CC_Base_{side}_Foot")
        j[f"{side}_TOE"] = at(f"CC_Base_{side}_ToeBase", f"CC_Base_{side}_ToeBaseShareBone")
    j["HIPS"] = mid(j["L_HIP"], j["R_HIP"])
    j["CHEST"] = mid(j["L_SHOULDER"], j["R_SHOULDER"])
    j["HEAD"] = mid(by_name["CC_Base_L_Eye"], by_name["CC_Base_R_Eye"]) if "CC_Base_L_Eye" in by_name and "CC_Base_R_Eye" in by_name else at("CC_Base_Head")
    lines += [f"joint {k} {v[0]} {v[1]} {v[2]}" for k, v in j.items()]
    return lines


if __name__ == "__main__":
    glb, out = sys.argv[1:3]
    lines = rig_lines(read_gltf(glb))
    open(out, "w").write("\n".join(lines) + "\n")
    print("bones", sum(1 for l in lines if l.startswith("bone ")), "joints", sum(1 for l in lines if l.startswith("joint ")))
