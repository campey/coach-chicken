#!/usr/bin/env python3
# Part of the character pipeline: see docs/CHARACTERS.md ("The shadow"). Standard library only.
# Adds a soft round shadow to a character .glb: a unit square on the floor (x and z from -0.5 to 0.5, y = 0, facing up) named
# CharacterShadow, black, unlit, its opacity a smooth blob from a small generated texture. It is a scene root, not part of the
# skin: the app places, turns and stretches it every frame under the body's floor contacts (core's shadowMatrix), so the shadow
# lies on the floor the 3D character is seated on and turns with the camera. Running it twice replaces the first one.
#   python3 tools/character/add_shadow.py character.glb [out.glb]
import json, math, struct, sys, zlib

NAME = "CharacterShadow"
OPACITY = 0.5  # at the blob's middle; the app's scene is drawn over the field, so this darkens the grass


def blob_png(size=64):
    """A white RGBA square whose alpha falls smoothly from 1 in the middle to 0 at the inscribed circle."""
    rows = []
    for j in range(size):
        row = bytearray([0])  # filter: none
        for i in range(size):
            x = (i + 0.5) / size * 2 - 1; y = (j + 0.5) / size * 2 - 1
            r = min(1.0, math.hypot(x, y))
            a = (1 - r * r) ** 2  # smooth at the middle and at the edge
            row += bytes((255, 255, 255, int(round(255 * a))))
        rows.append(bytes(row))
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)
    ihdr = struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)  # 8-bit RGBA
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(b"".join(rows), 9)) + chunk(b"IEND", b"")


def read_glb(path):
    data = open(path, "rb").read()
    magic, version, _ = struct.unpack_from("<III", data, 0)
    assert magic == 0x46546C67 and version == 2, "not a glTF 2 binary"
    off, gltf, binary = 12, None, b""
    while off < len(data):
        length, kind = struct.unpack_from("<II", data, off)
        body = data[off + 8:off + 8 + length]
        if kind == 0x4E4F534A: gltf = json.loads(body)
        elif kind == 0x004E4942: binary = body
        off += 8 + length
    return gltf, bytearray(binary)


def write_glb(path, gltf, binary):
    js = json.dumps(gltf, separators=(",", ":")).encode()
    js += b" " * (-len(js) % 4)
    binary = bytes(binary) + b"\0" * (-len(binary) % 4)
    total = 12 + 8 + len(js) + 8 + len(binary)
    with open(path, "wb") as f:
        f.write(struct.pack("<III", 0x46546C67, 2, total))
        f.write(struct.pack("<II", len(js), 0x4E4F534A) + js)
        f.write(struct.pack("<II", len(binary), 0x004E4942) + binary)


def remove_old(gltf):
    """A shadow added before is left in place but unlinked: its node is dropped from the scenes and renamed."""
    for i, n in enumerate(gltf.get("nodes", [])):
        if n.get("name") == NAME:
            n["name"] = NAME + "_old"; n.pop("mesh", None)
            for sc in gltf.get("scenes", []):
                sc["nodes"] = [k for k in sc.get("nodes", []) if k != i]


def add_shadow(gltf, binary):
    remove_old(gltf)
    def view(data, target=None):
        binary.extend(b"\0" * (-len(binary) % 4))
        v = {"buffer": 0, "byteOffset": len(binary), "byteLength": len(data)}
        if target: v["target"] = target
        binary.extend(data)
        gltf.setdefault("bufferViews", []).append(v)
        return len(gltf["bufferViews"]) - 1
    def accessor(view_index, ctype, count, kind, **extra):
        gltf.setdefault("accessors", []).append(dict(bufferView=view_index, componentType=ctype, count=count, type=kind, **extra))
        return len(gltf["accessors"]) - 1
    corners = [(-0.5, 0.0, -0.5), (0.5, 0.0, -0.5), (0.5, 0.0, 0.5), (-0.5, 0.0, 0.5)]
    uvs = [(0, 0), (1, 0), (1, 1), (0, 1)]
    pos = accessor(view(b"".join(struct.pack("<3f", *c) for c in corners), 34962), 5126, 4, "VEC3",
                   min=[-0.5, 0.0, -0.5], max=[0.5, 0.0, 0.5])
    nrm = accessor(view(b"".join(struct.pack("<3f", 0, 1, 0) for _ in corners), 34962), 5126, 4, "VEC3")
    uv = accessor(view(b"".join(struct.pack("<2f", *t) for t in uvs), 34962), 5126, 4, "VEC2")
    idx = accessor(view(struct.pack("<6H", 0, 2, 1, 0, 3, 2), 34963), 5123, 6, "SCALAR")  # counter-clockwise seen from above
    gltf.setdefault("images", []).append({"name": NAME, "mimeType": "image/png", "bufferView": view(blob_png())})
    gltf.setdefault("samplers", []).append({"magFilter": 9729, "minFilter": 9729, "wrapS": 33071, "wrapT": 33071})
    gltf.setdefault("textures", []).append({"source": len(gltf["images"]) - 1, "sampler": len(gltf["samplers"]) - 1})
    gltf.setdefault("materials", []).append({
        "name": NAME, "alphaMode": "BLEND",
        "pbrMetallicRoughness": {"baseColorFactor": [0, 0, 0, OPACITY], "baseColorTexture": {"index": len(gltf["textures"]) - 1},
                                 "metallicFactor": 0, "roughnessFactor": 1},
        "extensions": {"KHR_materials_unlit": {}},
    })
    used = gltf.setdefault("extensionsUsed", [])
    if "KHR_materials_unlit" not in used: used.append("KHR_materials_unlit")
    gltf.setdefault("meshes", []).append({"name": NAME, "primitives": [{
        "attributes": {"POSITION": pos, "NORMAL": nrm, "TEXCOORD_0": uv}, "indices": idx, "material": len(gltf["materials"]) - 1}]})
    gltf.setdefault("nodes", []).append({"name": NAME, "mesh": len(gltf["meshes"]) - 1})
    gltf["scenes"][gltf.get("scene", 0)]["nodes"].append(len(gltf["nodes"]) - 1)
    gltf["buffers"][0]["byteLength"] = len(binary) + (-len(binary) % 4)


if __name__ == "__main__":
    src = sys.argv[1]; out = sys.argv[2] if len(sys.argv) > 2 else src
    gltf, binary = read_glb(src)
    add_shadow(gltf, binary)
    write_glb(out, gltf, binary)
    print(f"added {NAME} to {out}")
