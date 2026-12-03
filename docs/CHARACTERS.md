# Characters

The player as a rigged 3D character, driven by the pose (issue #14), and the base for cosmetics (skins, characters). This page is
how the pieces fit; the rules for the assets themselves are in the private assets repository's README.

## Where the assets live

The models and textures come from marketplaces, and their licences allow using them **inside** the app but not redistributing the
files. This repository is public, so they live in a **private** repository, `campey/aura-farm-assets`:

```
aura-farm-assets/
  skeleton-legion/stylized-skeleton/   the free Stylized Skeleton (Hotstrike Studio): the default player
  skeleton-legion/...                  the Stylized Skeleton Legion pack, to come
  gamerz-pack/...                      the character pack, to come
```

Each asset has a `SOURCE.md` with its source, licence and credit. **Nothing from that repository is ever committed here**, posted in
an issue, or pasted into an outside service; only the converted files are bundled into the apps.

Credits (shown in the app): Stylized Skeleton by Hotstrike Studio (credit not required by the licence, but appreciated).

## The pipeline

`tools/make_character.py` runs inside Blender (headless; `pip install "bpy==4.5.*"` gives Blender as a Python module, Python 3.11):

```
venv/bin/python tools/make_character.py -- --asset ../aura-farm-assets/skeleton-legion/stylized-skeleton --out build/characters/stylized-skeleton
```

It opens the `.blend` (with its embedded scripts disabled), keeps the armature and the skinned mesh, builds a clean PBR material
(base colour, OpenGL normal map, roughness and metallic, emission) and exports:

- `character.glb`: glTF 2.0 binary, the skinned mesh and the rig, skin A baked in. For the Stylized Skeleton: 3.2 MB, 89 joints,
  9,402 triangles.
- `skins/A.png`...`D.png`: the base colours, swapped at run time (the first cosmetics).
- `character.json`: which bone map drives it (`CC_BASE`), its skins, its default skin, and where its `SOURCE.md` is.

## Driving it

`core/Rig.kt` (shared, tested) turns the pose into the character's bones:

1. `jointsFromLandmarks`: the canonical joints (hips, chest, head, shoulders, elbows, wrists, hips, knees, ankles, toes) from
   MediaPipe's landmarks.
2. `retarget`: each driven bone's rotation away from the rig's rest pose. The trunk and head get their twist from the hip and
   shoulder lines; limbs carry their parent's twist.
3. `BoneMap`: canonical bones to the rig's names (`CC_BASE` for Reallusion CC/AccuRig rigs, as the Stylized Skeleton; the packs
   get their own maps).
4. `poseSkeleton`: every bone's local rotation by forward kinematics, for the renderer to set. Bones the pose doesn't drive (the
   CC rig's waist, twist bones, fingers) stay at rest relative to their parent.

## Rendering

Filament on both Android and iOS (decided in #14): the same renderer, materials and lighting on both phones. Not built yet.
