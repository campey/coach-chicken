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

## Working on characters without access to the private repository

The default character is free, so anyone can get it from its author instead of from us:

1. Download **Free Stylized Dark Fantasy Skeleton** by Hotstrike Studio: https://hotstrikestudio.itch.io/free-stylized-skeleton/
   ("name your own price"; 0 is fine). It's `Stylized Skeleton.zip`, about 10 MB.
2. Unzip it anywhere outside this repository, for example next to it: `../Stylized Skeleton/` (it holds `Blender/`, `Mesh/`,
   `Textures/` and `AccuRig/`, the same layout as the private copy).
3. Convert it exactly as below, pointing `--asset` at that folder:
   `venv/bin/python tools/make_character.py -- --asset "../Stylized Skeleton" --out build/characters/stylized-skeleton`

By downloading it you accept its licence (see the asset page): use in finished projects, free or paid, is fine; redistributing the
files is not. So don't commit it, attach it to issues or pull requests, or share the converted `.glb` either. `build/` is git-ignored
for that reason. The bought packs (Stylized Skeleton Legion, the gamerz pack) aren't free: they stay in the private repository, and
the app works without them (the free skeleton is the default player).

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

0. Each `Landmark` carries MediaPipe's 3D **world** position (metres, origin between the hips) when the detector gives one, on
   Android and iOS. `mediaPipeWorldToModel` turns its axes (x right, y down, z away) into the rig's (Y up), and
   `jointsFromWorldLandmarks` builds the joints from them. (Not yet in the pose log or the recordings.)
1. `jointsFromLandmarks`: the canonical joints (hips, chest, head, shoulders, elbows, wrists, hips, knees, ankles, toes) from
   MediaPipe's landmarks.
2. `retarget`: each driven bone's rotation away from the rig's rest pose. The trunk and head get their twist from the hip and
   shoulder lines; limbs carry their parent's twist.
3. `BoneMap`: canonical bones to the rig's names (`CC_BASE` for Reallusion CC/AccuRig rigs, as the Stylized Skeleton; the packs
   get their own maps).
3b. `levelToGravity`: the pose turned about the hips so the phone's gravity is straight down (a propped phone tilts the camera, so
   a plank looks like it slopes). Its "up" comes from `WorldView.up` (gravity in the screen's axes, from `screenUpFromDevice`
   for the way the display is turned), then `cameraUpInModel` for the camera in use (the back camera's space is the screen's;
   the front camera's is a half turn about Y, as its frames are not mirrored). Unconfirmed on a phone: DEVICE-CHECKLIST §4.
4. `poseSkeleton`: every bone's local rotation by forward kinematics, for the renderer to set. Bones the pose doesn't drive (the
   CC rig's waist, twist bones, fingers) stay at rest relative to their parent.

### Checking the retargeting on the real rig

Before any engine work, the shared maths can pose the real character with a real recorded plank and Blender renders it:

```
B=venv/bin/python; C=build/characters/stylized-skeleton
$B tools/character/export_rig.py -- $C/character.glb build/rig.txt          # the rig's rest pose (bones, joint positions)
cd android && RIG_FILE=../build/rig.txt POSE_OUT=../build/pose.txt gradle :core:jvmTest --tests '*RigPoseExport*' && cd ..
$B tools/character/pose_render.py -- $C/character.glb build/pose.txt build/plank   # build/plank-side.png, -three-quarter.png
```

`RigPoseExport` (a test that only runs when `RIG_FILE` is set) takes a perfect-plank row of the `cat_run` fixture (`POSE_T` picks
another time), runs `retarget`, `poseSkeleton` and `groundOffset`, and writes each bone's rotation and the root's offset. A 2D log
has no depth, so it puts the body's left side towards spine x down (a plank faces the floor); the app will use MediaPipe's 3D world
landmarks. First result (2026-12-04): a clean forearm plank, both sides placed correctly, resting on the floor; the legs slope up
a little because the phone was propped at a tilt, which levelling with the phone's gravity will fix.

## Rendering

Filament on both Android and iOS (decided in #14): the same renderer, materials and lighting on both phones. Not built yet.

**The 3D character is the only way the player is drawn** (decided in #14). The 2D bones (`BoneArt`) go once it lands, and there is no
2D or stick-figure fallback: a second renderer would have to follow every new look and cosmetic, and drift. So **building the app
needs a character**: CI gets it from the private repository; anyone else downloads the free one (above). Without it the build stops
and says where to get it. It's free, and anyone who likes it can support its creator on the same page.

Consequences:
- **Screenshot tests** (Paparazzi has no GPU) show the player's area empty; the layouts around it are still checked. The 3D player
  itself is checked by the iOS simulator tour (#7), the video loop tests (#13) and on devices.
- **The share picture** can't copy a 3D view from the screen, so Filament renders a still of the character for it (and the card's
  replay uses the same renderer).
- **Pull requests from forks** don't get the secret that reads the private repository, so their CI can't build the apps; they still
  run the shared tests.
