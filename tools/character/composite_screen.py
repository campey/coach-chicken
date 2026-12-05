# Part of the character pipeline: see docs/CHARACTERS.md ("Previewing it in the screens").
# Pastes a transparent character render into a screenshot, fitted (a similarity, with the front camera's mirror) so its detector
# points (lm lines of the pose file) land on the screenshot's form dots, found near the given estimates. Runs in Blender's Python.
import sys, bpy, numpy as np
a = sys.argv[sys.argv.index("--") + 1:]
bg_path, char_path, pose_path, out = a[:4]
ids = [int(v) for v in a[4].split(",")]                      # landmark indices of the dots, e.g. 11,23,25
est = [tuple(map(float, p.split(":"))) for p in a[5].split(",")]  # rough screen positions of those dots
def load(p):
    im = bpy.data.images.load(p); w, h = im.size
    return np.array(im.pixels[:], dtype=np.float32).reshape(h, w, 4)[::-1].copy()  # top row first
bg, ch = load(bg_path), load(char_path)
H, W = bg.shape[:2]; h, w = ch.shape[:2]
lm = {}
for line in open(pose_path):
    f = line.split()
    if f[0] == "lm": lm[int(f[1])] = (float(f[2]), float(f[3]))
def centre(x0, y0, r=13):  # the dot's white ring: centroid of near-white pixels around the estimate
    ys, xs = np.mgrid[int(y0) - r:int(y0) + r + 1, int(x0) - r:int(x0) + r + 1]
    px = bg[ys.clip(0, H - 1), xs.clip(0, W - 1)]
    m = (px[..., 0] > 0.85) & (px[..., 1] > 0.85) & (px[..., 2] > 0.85)
    return (xs[m].mean(), ys[m].mean()) if m.any() else (x0, y0)
dst = np.array([centre(*e) for e in est]); src = np.array([(lm[i][0] * w, lm[i][1] * h) for i in ids])
# dst = [[p, q], [q, -p]] src + t  (a similarity that mirrors): linear least squares in p, q, tx, ty
M, b = [], []
for (sx, sy), (dx, dy) in zip(src, dst):
    M += [[sx, sy, 1, 0], [-sy, sx, 0, 1]]; b += [dx, dy]
p, q, tx, ty = np.linalg.lstsq(np.array(M), np.array(b), rcond=None)[0]
A = np.array([[p, q], [q, -p]]); t = np.array([tx, ty])
print("dots", dst.round(1).tolist(), "residual px", np.abs((src @ A.T + t) - dst).max().round(2), "scale", np.sqrt(p * p + q * q).round(3))
Ai = np.linalg.inv(A)
ys, xs = np.mgrid[0:H, 0:W]
sxy = (np.stack([xs - t[0], ys - t[1]], -1) @ Ai.T)
sx, sy = sxy[..., 0], sxy[..., 1]
x0, y0 = np.floor(sx).astype(int), np.floor(sy).astype(int); fx, fy = sx - x0, sy - y0
def at(x, y):
    ok = (x >= 0) & (x < w) & (y >= 0) & (y < h)
    v = ch[y.clip(0, h - 1), x.clip(0, w - 1)]; v[~ok] = 0; return v
c = (at(x0, y0) * ((1 - fx) * (1 - fy))[..., None] + at(x0 + 1, y0) * (fx * (1 - fy))[..., None]
     + at(x0, y0 + 1) * ((1 - fx) * fy)[..., None] + at(x0 + 1, y0 + 1) * (fx * fy)[..., None])
al = c[..., 3:4]
outp = bg.copy(); outp[..., :3] = c[..., :3] + bg[..., :3] * (1 - al)  # Blender's renders are premultiplied
img = bpy.data.images.new("out", W, H, alpha=True); img.pixels[:] = outp[::-1].ravel()
img.filepath_raw = out; img.file_format = "PNG"; img.save(); print("wrote", out)
