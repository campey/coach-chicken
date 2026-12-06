#!/usr/bin/env python3
# Part of the character pipeline: see docs/CHARACTERS.md ("The ground"). Standard library only.
# Adds the world to a character .glb: a root node named World whose floor is y = 0, holding the Ground, a grass field 600 m across
# with a tiled grass texture (a metre a tile, so it recedes visibly through the phone's perspective). The app puts World's floor
# under the posed body every frame (core's worldMatrix). Props that stand in the field (buildings, trees) go in as children of
# World later. Running it twice replaces the first one.
#   python3 tools/character/add_world.py character.glb [out.glb] [--props farm_props.glb]
# --props merges a .glb of props (tools/make_world.py) into World: its scene's roots become World's children, on the ground.
import json, math, os, random, struct, sys, zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from add_shadow import read_glb, write_glb  # noqa: E402

NAME, GROUND = "World", "Ground"
SIZE = 600.0      # metres across: the far edge is near the horizon at any phone tilt we see
TILE = 1.0        # metres per texture tile
GRASS = (0x5E, 0x94, 0x40)  # between the 2D field's near and far grass (FieldWorld)


def png(width, height, rgb_rows):
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)
    raw = b"".join(b"\0" + bytes(r) for r in rgb_rows)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def grass_png(size=128, seed=7):
    """A tileable grass texture: a few octaves of wrapped value noise around GRASS, darker blades flecked in."""
    rnd = random.Random(seed)
    def octave(cells):
        g = [[rnd.random() for _ in range(cells)] for _ in range(cells)]
        def at(x, y):
            fx, fy = x * cells / size, y * cells / size
            x0, y0 = int(fx) % cells, int(fy) % cells; x1, y1 = (x0 + 1) % cells, (y0 + 1) % cells
            tx, ty = fx - int(fx), fy - int(fy)
            tx, ty = tx * tx * (3 - 2 * tx), ty * ty * (3 - 2 * ty)
            a = g[y0][x0] + (g[y0][x1] - g[y0][x0]) * tx; b = g[y1][x0] + (g[y1][x1] - g[y1][x0]) * tx
            return a + (b - a) * ty
        return at
    octs = [(octave(4), 0.5), (octave(16), 0.3), (octave(64), 0.2)]
    rows = []
    for y in range(size):
        row = bytearray()
        for x in range(size):
            n = sum(f(x, y) * w for f, w in octs)  # 0..1, around 0.5
            k = 0.78 + 0.44 * n
            if rnd.random() < 0.06: k *= 0.8  # blades
            row += bytes(min(255, int(c * k)) for c in GRASS)
        rows.append(row)
    return png(size, size, rows)


def unlink_old(gltf):
    for i, n in enumerate(gltf.get("nodes", [])):
        if n.get("name") == NAME:
            n["name"] = NAME + "_old"; n.pop("children", None)
            for sc in gltf.get("scenes", []):
                sc["nodes"] = [k for k in sc.get("nodes", []) if k != i]


def merge_props(gltf, binary, props, props_bin):
    """Appends [props]' meshes, materials, textures and nodes to [gltf] (its binary after [binary]); returns its root nodes' new indices."""
    binary.extend(b"\0" * (-len(binary) % 4))
    base = len(binary); binary.extend(props_bin)
    off = {k: len(gltf.get(k, [])) for k in ("bufferViews", "accessors", "images", "samplers", "textures", "materials", "meshes", "nodes")}
    for v in props.get("bufferViews", []):
        gltf.setdefault("bufferViews", []).append(dict(v, buffer=0, byteOffset=v.get("byteOffset", 0) + base))
    for a in props.get("accessors", []):
        a = dict(a)
        if "bufferView" in a: a["bufferView"] += off["bufferViews"]
        gltf.setdefault("accessors", []).append(a)
    for im in props.get("images", []):
        im = dict(im)
        if "bufferView" in im: im["bufferView"] += off["bufferViews"]
        gltf.setdefault("images", []).append(im)
    gltf.setdefault("samplers", []).extend(props.get("samplers", []))
    for t in props.get("textures", []):
        t = dict(t)
        if "source" in t: t["source"] += off["images"]
        if "sampler" in t: t["sampler"] += off["samplers"]
        gltf.setdefault("textures", []).append(t)
    def retex(info):
        return dict(info, index=info["index"] + off["textures"])
    for m in props.get("materials", []):
        m = json.loads(json.dumps(m))
        pbr = m.get("pbrMetallicRoughness", {})
        for k in ("baseColorTexture", "metallicRoughnessTexture"):
            if k in pbr: pbr[k] = retex(pbr[k])
        for k in ("normalTexture", "occlusionTexture", "emissiveTexture"):
            if k in m: m[k] = retex(m[k])
        gltf.setdefault("materials", []).append(m)
    for mesh in props.get("meshes", []):
        mesh = json.loads(json.dumps(mesh))
        for pr in mesh["primitives"]:
            pr["attributes"] = {k: v + off["accessors"] for k, v in pr["attributes"].items()}
            if "indices" in pr: pr["indices"] += off["accessors"]
            if "material" in pr: pr["material"] += off["materials"]
            pr.pop("targets", None)
        gltf.setdefault("meshes", []).append(mesh)
    for n in props.get("nodes", []):
        n = dict(n)
        if "mesh" in n: n["mesh"] += off["meshes"]
        if "children" in n: n["children"] = [c + off["nodes"] for c in n["children"]]
        for k in ("skin", "camera"): n.pop(k, None)
        gltf.setdefault("nodes", []).append(n)
    for e in props.get("extensionsUsed", []):
        if e not in gltf.setdefault("extensionsUsed", []): gltf["extensionsUsed"].append(e)
    return [r + off["nodes"] for r in props["scenes"][props.get("scene", 0)]["nodes"]]


def add_world(gltf, binary, props=None):
    unlink_old(gltf)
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
    h = SIZE / 2; reps = SIZE / TILE
    corners = [(-h, 0.0, -h), (h, 0.0, -h), (h, 0.0, h), (-h, 0.0, h)]
    uvs = [(0, 0), (reps, 0), (reps, reps), (0, reps)]
    pos = accessor(view(b"".join(struct.pack("<3f", *c) for c in corners), 34962), 5126, 4, "VEC3", min=[-h, 0.0, -h], max=[h, 0.0, h])
    nrm = accessor(view(b"".join(struct.pack("<3f", 0, 1, 0) for _ in corners), 34962), 5126, 4, "VEC3")
    uv = accessor(view(b"".join(struct.pack("<2f", *t) for t in uvs), 34962), 5126, 4, "VEC2")
    idx = accessor(view(struct.pack("<6H", 0, 2, 1, 0, 3, 2), 34963), 5123, 6, "SCALAR")  # facing up
    gltf.setdefault("images", []).append({"name": GROUND, "mimeType": "image/png", "bufferView": view(grass_png())})
    # repeat, with mipmaps (gltfio builds them for a mipmapped filter), so far grass averages out instead of shimmering
    gltf.setdefault("samplers", []).append({"magFilter": 9729, "minFilter": 9987, "wrapS": 10497, "wrapT": 10497})
    gltf.setdefault("textures", []).append({"source": len(gltf["images"]) - 1, "sampler": len(gltf["samplers"]) - 1})
    gltf.setdefault("materials", []).append({
        "name": GROUND,
        "pbrMetallicRoughness": {"baseColorTexture": {"index": len(gltf["textures"]) - 1}, "metallicFactor": 0, "roughnessFactor": 1},
    })
    gltf.setdefault("meshes", []).append({"name": GROUND, "primitives": [{
        "attributes": {"POSITION": pos, "NORMAL": nrm, "TEXCOORD_0": uv}, "indices": idx, "material": len(gltf["materials"]) - 1}]})
    nodes = gltf.setdefault("nodes", [])
    nodes.append({"name": GROUND, "mesh": len(gltf["meshes"]) - 1})
    children = [len(nodes) - 1]
    if props: children += merge_props(gltf, binary, *props)
    nodes = gltf["nodes"]
    nodes.append({"name": NAME, "children": children})
    gltf["scenes"][gltf.get("scene", 0)]["nodes"].append(len(nodes) - 1)
    gltf["buffers"][0]["byteLength"] = len(binary) + (-len(binary) % 4)


if __name__ == "__main__":
    a = sys.argv[1:]
    props = None
    if "--props" in a:
        i = a.index("--props"); props = read_glb(a[i + 1]); a = a[:i] + a[i + 2:]
    src = a[0]; out = a[1] if len(a) > 1 else src
    gltf, binary = read_glb(src)
    add_world(gltf, binary, props)
    write_glb(out, gltf, binary)
    print(f"added {NAME} ({GROUND}, {SIZE:.0f} m) to {out}")
