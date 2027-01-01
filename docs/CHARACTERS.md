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
  quaternius/farm-buildings, ultimate-nature/   Quaternius's farm and nature packs (CC0): the world behind the player
  built/stylized-skeleton/             make_character.py's output for it, with the world added: what the app build bundles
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
4. Build the app with that output: `gradle :app:assembleDebug -PauraFarm.characterDir=$PWD/build/characters/stylized-skeleton`
   (or put `auraFarm.characterDir=<that absolute path>` in `~/.gradle/gradle.properties` once).
5. Optional, the farm behind the player (without it the app draws the 2D field instead of a 3D ground): download Quaternius's
   **Low Poly Farm Buildings** (https://quaternius.itch.io/lowpoly-farm-buildings) and **Ultimate Nature Pack**
   (https://quaternius.com/packs/ultimatenature.html), both CC0 and free. Unzip each outside this repository; each holds an `FBX/`
   folder. Then lay out the farm and add it, with the ground, to the converted character before building:
   `venv/bin/python tools/make_world.py -- --pack "<Farm Buildings folder>" --nature "<Ultimate Nature folder>" --out build/world`
   and `python3 tools/character/add_world.py build/characters/stylized-skeleton/character.glb --props build/world/farm_props.glb`.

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

- `character.glb`: glTF 2.0 binary, the skinned mesh and the rig, skin A baked in, and its shadow (`add_shadow.py`). For the Stylized
  Skeleton: 3.2 MB, 89 joints, 9,402 triangles; about 10 MB once the world (ground and farm, below) is added.
- `skins/A.png`...`D.png`: the base colours, swapped at run time (the first cosmetics).
- `rig.txt`: the rest pose for the retargeting, read back from the `.glb` by `tools/character/gltf_rig.py` (standard library), in
  glTF's space: every node from the scene root through the skin with its rest rotation, translation and scale, and the canonical
  joints' rest positions. (Files from before the limb fit lack translations and scales; the renderers need them now.)
- `character.json`: which bone map drives it (`CC_BASE`), its skins, its default skin, and where its `SOURCE.md` is.

With access to the private repository, copy `character.glb`, `rig.txt` and `character.json` into its `built/<name>/` and commit
them there whenever the asset or the converter changes. The app build bundles them from `auraFarm.characterDir`, by default
`../aura-farm-assets/built/stylized-skeleton` next to this repository's root (`-PauraFarm.characterDir=...` or
`~/.gradle/gradle.properties` for anywhere else, such as from a git worktree), into the app's `assets/character/`. Assembling,
bundling or installing the app without them fails with a pointer to this page; the tests and screenshot tests don't need them.

## Driving it

`core/Rig.kt` (shared, tested) turns the pose into the character's bones:

0. Each `Landmark` carries MediaPipe's 3D **world** position (metres, origin between the hips) when the detector gives one, on
   Android and iOS. `mediaPipeWorldToModel` turns its axes (x right, y down, z away) into the rig's (Y up), and
   `jointsFromWorldLandmarks` builds the joints from them. (Not yet in the pose log or the recordings.)
1. `jointsFromLandmarks`: the canonical joints (hips, chest, head, shoulders, elbows, wrists, hips, knees, ankles, toes) from
   MediaPipe's landmarks, and the face's points (nose, ears: `FACE_JOINTS`), which no bone runs to.
2. `retarget`: each driven bone's rotation away from the rig's rest pose. The trunk gets its twist from the hip and shoulder
   lines; limbs carry their parent's twist. The head is turned as the face is (`headFromFace`): the ear-to-ear line gives its turn
   and tilt, the nose its nod, against a rest head facing the way the body does with the nose tip 12° below the ear line
   (`NEUTRAL_NOSE_DROP_DEG`: taken as level, a relaxed head was drawn tucked chin to chest). The detector reads a turn of the head
   at a fraction of its size (13 Dec log: looks over the shoulder at the phone read +20 to +29°, face down −5°, while the picture
   showed the face square to the camera, then in profile), so the turn about the spine is read 2.5 times over (`HEAD_TURN_GAIN`);
   nod and tilt as they are. The head turns at most 70° from the chest (`HEAD_TURN_LIMIT_DEG`), whatever the face reads. Replayed,
   the looks at the phone draw the head 45-68° round, face down it nods 20-30°. Without the nose and both ears it points along the
   neck (chest to between the ears) with the shoulders' twist, as it did before. The neck itself (`CC_Base_NeckTwist01`, an
   optional bone: rigs without one still load) points from the chest to between the ears: undriven, the Stylized Skeleton's rest
   neck leans about 40-55° forward, which in a plank points at the floor, so the skull hung by the fists while the player's head was
   up level with the shoulders (13 Dec camera frames). Replaying that log, driving it brought the skull's base from 37° off the
   measured head's direction to 17°, and from 10 cm below it to 5 (the ears sit a little above the skull's base).
3. `BoneMap`: canonical bones to the rig's names (`CC_BASE` for Reallusion CC/AccuRig rigs, as the Stylized Skeleton; the packs
   get their own maps).
3b. `levelToGravity`: the pose turned about the hips so the phone's gravity is straight down (a propped phone tilts the camera, so
   a plank looks like it slopes). Its "up" comes from `WorldView.up` (gravity in the screen's axes, from `screenUpFromDevice`
   for the way the display is turned), then `cameraUpInModel` for the camera in use (the back camera's space is the screen's;
   the front camera's is a half turn about Y, as its frames are not mirrored). Unconfirmed on a phone: DEVICE-CHECKLIST §4.
4. `poseSkeleton`: every bone's local rotation by forward kinematics, for the renderer to set. Bones the pose doesn't drive (the
   CC rig's waist, twist bones, fingers) stay at rest relative to their parent.
5. `CharacterRig` (`core/CharacterRig.kt`) puts it together for one character: `parse` reads its `rig.txt`; `pose(landmarks,
   screenUp, front)` gives every node's local rotation, the shift that grounds it (`groundOffset`) and where its joints ended up;
   `CharacterPose.frameFor` fits an orthographic camera that looks the way the phone did and lays the character over the player
   as the detector saw them in the picture (least squares, a scale and a shift), so the zone and form dots, drawn in picture
   coordinates, line up. `withPerspective` then turns it into the phone's own lens (54 degrees across a landscape picture's
   height, 68 in portrait: `pictureVerticalFov`, from the cameras the logs report), moved in so the body's plane keeps exactly its
   place and size, so the ground and the farm recede as they did through the phone. Its tilt comes from gravity (the phone's), not
   from the detector's 3D points, which come tipped (20 degrees on the 6 Dec log: harmless to an orthographic camera, but it put a
   perspective one under the floor); and it never goes below 5 cm over the floor (`CAMERA_MIN_HEIGHT`). Without 3D landmarks there
   is no pose (nothing is drawn).

### Cleaning up the points

`core/Mocap.kt` (tested; **not yet wired into the players**). Tuned on a real session's pose log (30 Nov, 0.6.3, front camera,
389 rows over 105 s, two planks and a cat; a person's log, so kept out of the repository) with `MocapExperiment`:

```
cd android && POSE_LOG=<a pose log> MOCAP_OUT=<dir> gradle :core:jvmTest --tests '*MocapExperiment*' --rerun-tasks
```

What the log showed: the left ankle is outside the picture in 261 of 389 rows (the right in 340), and the detector's guesses
beyond the edge give shins 38% too long (median 0.257 picture heights against 0.186 when seen), so they are ignored. Holding
still, joints jump 2% of the picture per row at the median, 7-10% at the 95th percentile and 30% with the cat in the way. Seen
side on the detector swaps left and right joints (in 8% of rows for the shoulders), which looks like a jump no motion explains.

The pieces, in order:
1. `BodyCoherence`: a frame whose limbs (shoulder-hip, upper arm, forearm, thigh) are off this person's lengths by more than
   30% at the median is not a body; the lengths are medians over the last 120 frames of all frames (limbs foreshorten as the
   person moves, so the reference has to follow). Drops 4 of the 14 cat rows and 2 of the other 375.
2. Holding the plank: while the session is planking, a frame not graded a plank is treated as unseen, so the character holds its
   last good pose through the same blips the session's grace rides out (the cat's frames look like a knees-down body, which
   nothing else can tell from a real one). The cost: after getting up it keeps planking until the session ends (up to its 3 s grace).
3. `PoseFilter`: a constant-velocity Kalman filter per joint (a Gaussian model of the possible transitions), measurement noise
   0.05 picture heights, acceleration 0.25 per s^2, readings beyond 3.5 standard deviations ignored, and swapped left/right twins
   swapped back against their predictions.
4. `LimbCompletion`: missing knees, ankles and toes hang off their parent at the limb's learned length (running median while
   seen), turned by the angle last seen in a believed frame (4 s), or straight on (a plank's legs), toes turned 80 degrees towards
   the floor. Checked by hiding seen ankles: median error 0.28 of a shin with the last-seen angle, 0.43 straight on (the
   detector's own ankle noise is about the former).

Results on that log (jitter: the mean second difference while holding, outside the cat; drift: the trunk's worst distance during
the cat from where it was before, picture heights):

| | jitter | drift with the cat |
|---|---|---|
| detector | 0.041 | 0.50 |
| offline Gaussian, 300 ms (looks ahead: a reference, can't run live) | 0.007 | 0.45 |
| Kalman alone | 0.018 | 0.64 |
| coherence + Kalman + untangling | 0.017 | 0.32 |
| **+ holding the plank** | **0.014** | **0.04** |

The log is written at 4 rows a second, so a live filter has 4 readings a second to work with here and smoothing costs about
a quarter of a second of delay; the camera analyses faster than that, so live it will do better than these numbers. A log written
at the camera's full rate (and with the 3D points, now logged) would settle it.

### The plank's floor

The first log with the detector's 3D points (4 Dec, 0.7.0-3d.2, front camera propped low by the head, leaning back 20 degrees)
showed two faults on the phone: no feet, and an elbow in the air. Both are in its numbers:

- **No feet**: the ankles were past the picture's right edge (x about 1.1), and the 3D view was clipped to the camera frame's box.
  The player now draws over the whole overlay (`pictureView`, `CharacterFrame.over`), at the same scale and place.
- **The elbow**: levelling by the phone's gravity put the left elbow on the floor and the right one 24 cm up (t = 30 s). The
  detector's 3D points barely follow the phone's tilt, and a camera this low and close tilts the body in the picture by
  perspective (the forearms slope about 18 degrees towards the hands), so no gravity correction fits both arms.

While the pose is a plank (graded perfect or OK), `CharacterRig.measure` now finds the floor from the body (`groundPlank`): feet
past the picture's edge (`unreliableJoints`: landmarks outside the picture or barely visible) are rebuilt along the legs (straight
on from hip and knee, a shin's length scaled by the thigh; the ball of the foot an ankle's height below the ankle); the floor is the
plane holding the shoulder line that touches both elbows (a forearm's thickness below their joints) and the balls of both
feet; the forearms lie on it (wrists at their elbows' height, then propped by the fist); and the body turns so that floor is level. On the same frame:
both elbows and both wrists at the same height, toes on the floor. Off the plank, gravity levelling stays.

The floor is found on the person, but the character's limbs aren't theirs (its own proportions, the adult fit): posed with the
person's angles, its toes sat lower and its forearms 3 cm in the air. So `seatPlank` then tips the pose about the shoulder line
(a bisection, within 30 degrees) until the *character's* contacts meet the floor: its elbows' centres a forearm's thickness above
it and the balls of its feet at their rest height above it, the forearms on the floor from wrist to elbow.

**Settling the drawn skeleton.** `seatPlank` seats an approximation of the skeleton (`posedJoints`); the one actually drawn (the
node matrices the renderers set) came out with its feet 4.5 cm up and the back elbow 8 cm up on the 6 Dec log, so the 3D ground
showed it levitating. Nobody planks levitating, so `CharacterRig.poseFrom` settles the drawn one onto its contacts:

- The pose reports the drawn skeleton's joints (`drawnJoints`: each joint carried by its bone's drawn node, from its rest offset),
  so the shadow, the world's floor and the camera all use what is drawn. (An older rig.txt without rest translations has no
  drawn skeleton to read and keeps the approximation.)
- In turn, twice: it **tips** the body about the shoulder line until the drawn elbows and balls of the feet meet one floor, and
  **rolls** it about its length (elbows to feet) until both drawn elbows are down (the back elbow's upper arm was already near
  straight down, so no swing of the arm could lower it). Secants on the drawn gaps, a few poses a frame.
- Then a foot or elbow still higher than its pair swings down about its hip or shoulder, and each wrist is set over its drawn
  elbow. A foot more than 0.25 m (`LIFTED_FOOT`) above the other is lifted on purpose and stays up (issue #26).
- The contacts' clearances were measured on the character's mesh (6 Dec log, 35 s): the elbow's joint 2 cm over the floor
  (`PLANK_ELBOW_HEIGHT`, the forearm under it), the wrist's 6 cm (`PLANK_WRIST_HEIGHT`, propped by the fist on its little-finger
  side), the ball of the foot its rest height. The floor under a body is under its lowest contact by its clearance (`floorUnder`).

**Forearms or hands.** The seating above is written for a forearm plank; a high plank (arms straight, `plankType` HIGH or
HIGH_KNEE in the picture) rests on its hands instead (`Prop`: the front contacts and how far their joints sit over the floor). Its
floor runs through the wrists and the balls of the feet, it tips and rolls until the wrists (6 cm over flat hands) and the feet meet
it, the forearms aren't laid down, and the hands are open, not fists. `CharacterDriver` switches after 6 fresh frames of the other
type (`PROP_SWITCH_FRAMES`) and finds the ground again. Replayed on the 14 Dec demonstration's high plank: the hands 6-9 cm over
the floor, the elbows 29-34 cm up, the arms 143-153 degrees straight, the shoulders 0.61-0.64 m up (0.34-0.41 on the forearms);
about a second to switch each way.

**Knees or feet.** A knee plank (`plankType` KNEE or HIGH_KNEE) rests on its knees at the back instead of the balls of its feet
(`Base`): the floor runs through the front contacts and the knees, a kneecap (`PLANK_KNEE_HEIGHT`, 5 cm, an estimate not yet
measured on the mesh) under the knee joints, and a shin whose foot would go through that floor swings up about its knee
(`liftShins`). The detector's depth never brings a kneeler's knees down: on the 14 Dec 26.20 run its knees stayed 20-25 cm up, as in
a full plank, with the toes on the floor, while the picture showed them on the rug. So the picture's type decides, switched with the
front contacts. Replayed on that run's knee plank (68-90 s): the drawn knees 1-7 cm off the lowest point, the hips 12-19 cm (23-31
before). A knee plank with the shins flat on the floor still reads as a forearm plank in the picture (its knee opens to 153-169
degrees, like a hip drop's) and is drawn on its toes.

**Holding the ground once the plank has settled** (issue #26). Solved afresh every frame, the seating put the feet back on the floor
whatever they did, so a lifted leg showed late and came in with a snap. So `CharacterDriver` solves it, as above, only on the
plank's first 12 fresh detector frames (`PLANK_SEAT_FRAMES`, under a second), reads off the turn it found from the detector's axes
to level ground (`plankGroundTurn`, from the torso), and then holds that turn (`heldPlank`): lost legs are rebuilt and the forearms
laid down as before, but the feet are drawn where the detector sees them and the body isn't tipped, so a lift of a few centimetres
shows on its first frame. The elbows are still rolled and swung down every frame: forearms don't lift in a plank, and without it
the far, barely seen elbow floated 8 cm. The held turn drifted from the body over a minute (the far elbow 1 cm up at first, 11-14
by the end, 9 Dec log), so on frames with both feet within 5 cm of each other (`FEET_LEVEL`) it moves 3% of the way towards the
turn solved afresh (`PLANK_SEAT_FOLLOW`, about 2 s to follow). 15 fresh frames out of a plank (`PLANK_SEAT_RESET_FRAMES`) and it is
found again. On the 9 Dec log the price was the detector's own noise: in the holds the higher toe sat 4 cm up (6 cm in 1 frame of
10), where it had been pinned to the floor; the lifts showed 0.4-0.7 m from their first frame. On the 13 Dec log, with camera
frames, the far foot (at the picture's edge) hung 5 cm up, 11 in 1 frame of 10, while the frames showed both toes on the rug: the
picture's toes were right and the detector's depth wasn't. So, held, the picture decides whether both feet are down
(`feetDownInPicture`: the toes level within 0.12 of the torso's length, `TOES_LEVEL_IN_PICTURE`; holds read a median 0.01-0.08,
lifts 0.35 and up, a 7 cm lift about 0.15), and if they are, a foot drawn higher than the other is swung down onto the floor as a
seated plank's is. Replayed, the higher toe in the holds sits a median 1 cm up (7 in 1 frame of 10) on 13 Dec and 0 on 9 Dec, and
the 9 Dec lifts still show 0.34-0.63 m from their first frames.

**With heavy, drawn as seen.** Android's detector since 26.26 is MediaPipe's heavy model, whose 3D held a sag's bend at the hips as
the picture did (17 Dec 26.28, high plank: 21 and 21 degrees at 56.6 s), where lite's had needed the corrections above. Its legs come
rated low (0.04-0.4), so at lite's 0.5 they were rebuilt straight on from the torso and the feet floated 6-22 cm. So with heavy
(`CharacterDriver.detector`) the ground is calibrated as the plank settles (the first 12 frames, solved as above) and then held
without following, and every frame after is heavy's 3D turned by it and set on the floor: no limb rebuilt (unless out of the picture
or under 0.1), tipped, rolled or swung onto a contact. Replayed on 26.28: the toes 0-9 cm off the floor and the hands 0-6 (6-22 and up
to 32 before), the sags drawn at 22-30 degrees (3-5 before). Heavy's 3D reads a good plank 8-10 degrees bent (the picture 2-5), so a
good plank is drawn a little bent; a neutral bend calibrated with the ground is the next step if it shows. Heavy's depth for forearms on the
floor wobbles (one fist drawn lowest, the elbows 6-19 cm up, changing every frame), and set on its lowest joint the body bounced at
the shoulders (17 Dec 26.30). So the forearms are laid on the floor, and the body's height comes from its contacts (the floor under
both front contacts, averaged with the one under the lower foot or knee), following over a few frames (`CONTACT_HEIGHT_FOLLOW`).
Replayed: the shoulders' jump per frame a median 0.6 cm (1.4 before), the elbows 5-10 cm off the floor (12-16), the toes on it.

On that log at 15, 35 and 60 s the toes' mesh ends within 1.7 cm of the ground, the forearms within 1.4 cm, the fists within 2 cm.

### Fitting the limbs

The Stylized Skeleton's humerus is 0.9x its forearm (0.27 m against 0.30 m); an adult's is about 1.25x, and on screen the arms
look short. `CharacterDriver` (core) stretches the upper arms, forearms, thighs and shins along their own axes to a target's
limb-to-torso ratios, clamped to 0.75-1.4x: by default an average adult's (`BoneProportions.AVERAGE_ADULT`: upper arm 0.66,
forearm 0.52, thigh 0.90, shin 0.86), which gives this skeleton humerus +21%, forearm -14%, thigh +11%, shin +5%. `nodeMatrices`
turns that into each node's local matrix, `T(t) * S_parent^-1 * R * S_self * S_rest`: the bone at a stretched bone's end undoes
the stretch, so nothing below it skews however the joint bends, and the twist bones carrying the limb's mesh inherit it. Both
renderers set these matrices. Measuring the player instead (`LimbFit.PLAYER`, the 75th percentile of each limb against the torso,
since foreshortening only shortens) is there but not the default: from the 30 Nov log's 2D points it shrank every limb by about a
fifth (foreshortening and perspective), so it waits for logs with the detector's 3D points.

### The limbs fitted to the floor (heavy, issue #16)

With the heavy detector, a held plank's limbs are fitted rather than drawn as the rules leave them (`fitPlankLimbs`, core
`LimbFit.kt`; `CharacterDriver.fitLimbs`, on). Each drawn bone points along its held joints' direction with the skeleton's own
length, so a Gauss–Newton least-squares fit solves, each frame, for the upper arms', forearms', thighs' and shins' directions, each
foot's turn (toe and heel together) and the floor's height:

- each segment the detector is trusted on stays where it was seen (the rules' guesses for lost legs are only a weak prior: a
  straight knee, the foot as guessed);
- both front contacts (elbows, or wrists on the hands) and both back ones (the balls of the feet, or the knees) rest on one floor;
- the floor stays at least 0.8 of the arm below the shoulders (left free, it rose to a badly seen torso and laid the skeleton flat);
- each foot keeps its seen angle to the shin, so a turned shin carries the foot with it;
- last frame's solution is kept (a fixed memory of one frame).

On the two fixture logs (the replay, `BodyReplayTest`, 1 Jan 2027), median / 90th percentile: floating 0.8 / 1.9 cm → 0.2 / 0.3
with the whole body seen, 6.2 / 22.4 → 0.4 / 0.6 with the feet past the picture's edge, 13.5 / 19.1 → 0.2 / 0.5 on the hands; one
elbow or hand off the floor 2.9 / 6.6 → 0.5 / 1.1 cm; foot roll 0-1 degrees. It adds 0.1-0.5 ms to each new detection on the JVM
(redraws between detections reuse the fitted joints). The three
approaches tried first (the legs alone, the whole body, smoothing the points' paths) and their numbers are on issue #16. The lite
detector's path is unchanged.

### Hands

The detector doesn't see fingers, so the hands are posed: fists by default (`Hands.FIST`), as a plank is held. Each finger segment
turns on top of its rest pose about the axis across it (its direction crossed with the palm's normal, taken from the rest pose:
across the knuckles crossed with the middle finger, whichever way points down), by 80, 95 and 65 degrees; the thumb turns towards
the palm side of the index finger's middle segment instead, by 40, 30 and 30, so it wraps across rather than jutting out. The
Stylized Skeleton's fingers are long and claw-like, so they are drawn at 0.8 of their length (`FINGER_LENGTH`) with the same
stretch as the limbs. Finger bones are found by their CC/AccuRig names (`_L_Index1` ... `_R_Thumb3`).

In a plank the fists are turned about the hand's length until the palm faces the other hand (`plankFists`), so each rests on its
little-finger side with the thumb up, as people hold them; palm down, the curled fingers sank into the floor (the 6 Dec log).

### Feet: the heels turn them

Each foot bone is aimed ankle to toe (the ball of the foot). That alone leaves how it rolls about that line to the shin it hangs
from, and on 25 Dec (0.9.3-34.1, heavy, a forearm plank on the toes) the feet were drawn rolled 27 (far) and 51 degrees (near)
off what the detector saw, every frame, the near foot twisted onto its side. The detector's heel points fix it: `retarget` turns
each foot about its length until "up its back" (ankle minus heel) points where the heel puts it (at rest the sole is flat, so
that is straight up), as the chest is turned by its shoulders. Replayed through the driver on that log: 0 and 0 degrees (10-90%
within 2). The heels are among the surest leg points (0.94 near, 0.67 far, where that far ankle was 0.27 and the far knee 0.09).

A heel is used only while it counts as the grading counts a leg point (`PlankTolerances.legPointCounts`: inside the picture at
the detector's leg limit, or up to 40% past its edge at 0.5) and its foot is trusted (`unreliableJoints`): not when its ankle or toe
is rebuilt, which no longer matches the heel the detector saw; then the foot is aimed ankle to toe as before. On 26 Dec the feet
were at the picture's left edge: with the driver's own edge rule (2%) the near heel was set aside on 470 of 502 plank frames,
though rated 0.58-0.65 and shaped like heels inside the picture; with the grading's, the near foot's roll in the forearm plank
went from 52 degrees off (median) to 0. Frames whose toes were past the edge too still fall back, as the toes are rebuilt. Wherever a leg is swung whole (a lifted shin, a lifted foot brought down), its heel goes with it. Heels are joints
no bone runs to (`UNBONED_JOINTS`, with the face's points): optional in a rig, and not part of the body's floor in grading.

### Toes

In a plank the ball of the foot carries the weight and the toes bend up so their pads lie flat. Grounding puts the ball (the lowest
joint) on the floor; then `CharacterRig` turns each toe bone (`_L_ToeBase`, along its +Y) that would point into the floor the
shortest way onto it, heading where it already points along the floor or, with the foot near vertical, towards the hips (as on
tiptoe). The Stylized Skeleton as sold has no toe bones: its mesh weights the left toes to a missing `CC_Base_L_ToeBase` and the
right toes only to the foot, so on export the toes were welded to the feet. `make_character.py` mirrors the left toes' weights
to the right (`mirror_missing_toe_weights`) and adds the missing bones from the ball of the foot along the weighted toes
(`add_missing_toe_bones`).

Both feet go down: when one posed toe stands more than 1 cm (`TOE_LEVEL_TOLERANCE`) above the other, which happens when one
foot is barely seen (6 cm on the 6 Dec log), that leg swings about its hip until its toe is as low, and the character is posed
again. Not when it is more than 0.25 m up (`LIFTED_FOOT`): that is a leg raised on purpose, which this hid until the plank's grade
dropped (issue #26). In the 7 and 8 Dec runs, levelled by gravity, the feet of a good hold read at most 0.19 m apart and every
leg lift passed 0.28 m within 0.2 s.

### The ground

The character stands in a 3D world, drawn by the same renderer in the same light: `World`, a root node of the `.glb` whose floor
is y = 0. Every frame core's `worldMatrix` puts that floor under the posed body (the rest pose's ball-of-foot height under its
lowest joint, as for the shadow), centred under the hips. It holds:

- **The ground**: a grass field 600 m across with a tiled texture (a metre a tile, mipmapped), so distance shows through the
  perspective camera. Made by `tools/character/add_world.py` (standard library).
- **The farm**: Quaternius's Farm Buildings and Ultimate Nature packs (CC0; in the private repository's `quaternius/`), laid out by
  `tools/make_world.py` (Blender) behind the player: a fence line 11 m back with bushes along it, barns, silos, a water tower and
  windmills from 16 to 60 m, a treeline 38 to 65 m back. "Behind" is away from the phone, so the farm always fills the view past
  the player. The pack's FBX materials import with zero opacity; `make_world.py` makes them opaque.

**The zone and dots over the 3D view.** The 3D view fills the screen, so the goal zone and form dots, drawn in the picture's
coordinates, go on a layer above it: each picture point is carried onto the body's plane through the fitted camera
(`CharacterFrame.pictureToWorld`) and seen through the drifting, turning one (`project`), so they stay on the player. Then they
are pinned to the skeleton as drawn (`overlayPin`): the shoulders', hips' and ankles' dots go on those joints, and everything else
(the zone) is turned, scaled and shifted by the best fit of the shoulders, hips and knees onto theirs (`ScreenSimilarity`). Through the
camera alone the dots sat 7 to 10% of the picture's height off the joints all plank long, and moved more than the skeleton did (the
6 Dec 3d.12 log, replayed by `OverlayReplay`): the 3D body's proportions never quite match the picture's. The renderers report both
cameras and the drawn joints every frame (`onCamera`). Over the camera's picture (finding the player, or after losing them) the
3D view is hidden, as its ground would cover the viewfinder, and the 2D skeleton, dots and zone are drawn as before.

**Pulling back to the whole player.** Framed like the phone's camera, a plank filmed from close by the head showed a giant skull
and no feet (6 Dec, 3d.12: the ankles were past the picture's edge all plank long). So as the field comes in and the camera starts
to drift, the camera drawn with backs off along its aim, and slides, until the whole skeleton as drawn is in view with 22% of the
view clear all round and its middle in the view's middle (`CharacterFrame.framing`, `dollied`; `FramingPull` smooths it over
0.8 s and keeps the lens above the floor). It keeps the phone's field of view, so the ground still recedes as it did; it never
moves in, and backs off at most 4 m (a frame getting up never fitted at all). The slide is worked out again for each distance
tried: the view is the picture's region on screen, so its middle needn't be where the camera points, and backing off draws
everything towards the camera's axis. Worked out once, close in, it left the body past the margin from far off, the search found
no distance that fitted and backed off the full 4 m at every leg lift (9 Dec log; now 0.9-1.3 m all plank). It is worked out after the drift, which had swung
the feet out of view. The fitted camera, which the zone and dots are carried through, doesn't move; they follow the skeleton
through the camera drawn with. On the 6 Dec log (the phone 0.9 m from the hips) a whole plank needed 0.5 to 0.8 m in the picture's
own frame. `RigPoseExport` takes `PULL=1` and `ORBIT=<yaw>,<pitch>` (degrees) to render it.

**What the phone's camera sees.** Pale L-shaped corners in the 3D view mark the phone camera's picture: its four corners carried
onto the plane through the skeleton's hips that faces the fitted camera (`CharacterFrame.pictureCorners`), then seen through the
camera drawn with (`drawCameraCorners`). Before the drift and pull-back they sit on the green viewfinder corners; after, they show
how far the view has moved from the phone's. A development aid, like the `y p r` readout (ROADMAP decision 5).

**Debug screenshots.** A debug build saves a screenshot of the whole screen, 3D view included (PixelCopy), at 1, 10, 30 and 60 s into
each plank (`DEBUG_SHOT_SECONDS`) and the moments a plank is warned (`plank-warn-<s>s`) and pauses (`plank-pause-<s>s`), with the camera's own frame at the same moment (`DebugCamera`), zipped with the pose log into Downloads/Aura Farm when the plank or pose session ends (not Pictures, to keep them out of the gallery; the camera frames are photos of the player and stay on the phone): taking one by hand meant reaching over the phone, which the
detector saw. Not on iOS yet.

**Holding it steady.** Refitted every frame on the detector's points, the perspective camera shook the whole world, and the world,
anchored to the hips every frame, shook with them (it bounced on the phone, 6 Dec; the card, fed four poses a second and blended,
looked calm). So the camera follows its fit through `SteadyCamera` (place, aim and view drift to each new fit with a 0.25 s time
constant, `STEADY_TAU_SEC`: 0.5 s took most of a second to show a drop to the floor; the replay shows the body moving as much a
frame at either), and the world's floor is held by `GroundAnchor`: still while the hips stay within 60 cm, gliding after them when they go
further, its height the contacts' floor smoothed over 0.4 s; the shadow lies on that same held floor. The camera drifts (the orbit)
about the steadied body's middle. The phone's turn (the 2D field's yaw, pitch and roll) turns the 3D camera at its eye
(`CharacterFrame.panned`) rather than sliding the 3D view: it fills the screen now, and slid it showed its edge (a panel down the
left, 6 Dec). While it
shows, the 2D field draws only its sky (`skyOnly`), its haze carried below its horizon so a disagreement between the two horizons
shows sky. Only the character's material (`Character`) takes the grade's colour.

To rebuild: `venv/bin/python tools/make_world.py -- --pack <assets>/quaternius/farm-buildings --nature
<assets>/quaternius/ultimate-nature --out build/world`, then `python3 tools/character/add_world.py <character.glb> --props
build/world/farm_props.glb` (after `make_character.py`, which adds the shadow).

### The shadow

The character lays its own soft shadow on the floor (`CharacterShadow`): a unit square on the floor in the `.glb`, black and
unlit, its opacity a blob from a small generated texture, added by `tools/character/add_shadow.py` (standard library;
`make_character.py` runs it after exporting). It is a scene root beside the skin. Every frame core's `shadowMatrix` lays it under
the posed body: on the floor (the rest pose's ball-of-foot height under the lowest joint), its long axis along the spread of the
joints on the floor, stretched over them with 18 cm to spare (`SHADOW_MARGIN`); so in a plank it runs from the fists to the toes
and turns with the drifting camera. The renderers set it with the bones (`CharacterRig.nodeNames`) and leave it out of the
grade's tint. It replaced the 2D shadow, which was drawn from the flat points as one horizontal band at the elbows' height: with
the phone low and to the side the floor rises towards the feet in the picture, so the band sat well under the hips and legs and
the body looked as if it floated. A `.glb` without the shadow still loads; the renderers log that the node is missing.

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

### Checking the renderer's path

The same check through the app's own path: `CharacterRig.pose` and `frameFor` on the built `rig.txt`, the rotations written into
the `.glb`'s nodes (what the renderer sets), drawn through the fitted camera with the detector's 2D points marked in red:

```
cd android && CHARACTER_RIG=$PWD/../$C/rig.txt CHARACTER_POSE_OUT=$PWD/../build/char-pose.txt \
  gradle :core:jvmTest --tests '*RigPoseExport*' --rerun-tasks && cd ..
python3 -I tools/character/pose_glb.py $C/character.glb build/char-pose.txt build/posed.glb
$B tools/character/render_frame.py -- build/posed.glb build/char-pose.txt build/frame-check.png
```

First result (2026-12-04, the same plank): a clean forearm plank lying over the player; hips, knees, elbows and wrists within a
few percent of the detector's points, the head and shoulders about a tenth of the frame off (the skeleton's proportions aren't
the person's).

### Previewing it in the screens

The screenshot tests can't draw the character (no GPU), so to see it in a screen without a phone: export a pose from the
recording the session screenshots use, render it on a transparent background with the grade's tint, and paste it onto a
screenshot so its points land on that screen's form dots (judged shoulder, hip and lowest point):

```
cd android && RECORDING=$PWD/app/src/test/resources/run.txt POSE_T=20000 CHARACTER_RIG=$PWD/../$C/rig.txt \
  CHARACTER_POSE_OUT=$PWD/../build/run-pose.txt gradle :core:jvmTest --tests '*RigPoseExport*' --rerun-tasks && cd ..
python3 -I tools/character/pose_glb.py $C/character.glb build/run-pose.txt build/run-posed.glb
$B tools/character/render_frame.py -- build/run-posed.glb build/run-pose.txt build/char.png --transparent --no-dots --tint 1 0.702 0 --width 749
$B tools/character/composite_screen.py -- <screenshot.png> build/char.png build/run-pose.txt build/screen.png 11,23,25 278:345,591:412,791:466
```

The last two arguments are the dots' landmark indices and their rough positions in the screenshot (the script finds each dot's
centre). On the start sequence's final frame the fit lands within a pixel at scale 1.00, which confirms the renderer's box and
camera fit match the 2D drawing's.

## Rendering

Filament on both Android and iOS (decided in #14): the same renderer, materials and lighting on both phones.

- **Android** (`ui/src/androidMain/.../CharacterPlayer.android.kt`): Filament 1.75.1 and gltfio (from 1.76.1 they need compileSdk
  37 and Kotlin 2.4's standard library). One engine per session screen draws into a transparent `TextureView` on the main thread,
  once per display frame: it loads `assets/character/character.glb`, sets each node's local transform from `CharacterRig.pose`
  (rest translation and scale, the pose's rotation; the root also moves by the grounding shift), updates the skin, and looks
  through the camera `frameFor` fitted. A sun and a constant sky-coloured fill light it. The view is the camera frame's box in the
  session's player slot (`PoseOverlay`), mirrored for the front camera and moving with the phone like the field; the 2D bones,
  glow and sparkles are not drawn there. Not yet on a phone: DEVICE-CHECKLIST §3.
- **iPhone** (`ios/AuraFarm/CharacterView.mm`, `CharacterStage.swift`, `ui/src/iosMain/.../CharacterPlayer.ios.kt`): Filament
  1.72.0 (the newest CocoaPod) on Metal, the same model, light and maths; Kotlin poses it through `IosCharacterRenderer`. Compose
  Multiplatform 1.7 puts native views *behind* its canvas and clears the canvas over them (which would blank the field around the
  character), so the character's view sits *above* the whole Compose view and is placed every frame from the player box's corners
  on screen (mirror, roll and pan included). It ignores touches; nothing in the session overlaps the player. A later Compose with
  overlay interop could put it back in the tree. Not yet on a phone: DEVICE-CHECKLIST §9.
- The card's replay is 3D for planks that kept the detector's 3D points (since 0.7.0-3d.8, docs/DATA.md); older planks replay
  with the 2D bones. The card holds the camera still (no drift), and only the card on screen runs a renderer.
- Not yet 3D on either phone: the win beat and the share picture. The share button copies the card from the screen, and the 3D
  view isn't in that copy, so **a shared card of a 3D plank has no player on it** until Filament renders the still (below; #22).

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

### CI

The workflows that build an app (`ci.yml`'s *iOS app*, `ios-testflight.yml`, `release.yml`) check out `campey/aura-farm-assets`'s
`built/` folder with the `AURA_FARM_ASSETS_KEY` secret and point the build at it (`AURA_FARM_CHARACTER_DIR`,
`-PauraFarm.characterDir`). Setting it up, once:

1. Make a key pair with no passphrase: `ssh-keygen -t ed25519 -N "" -C aura-farm-ci -f aura-farm-ci`.
   Without `ssh-keygen` (a phone, a bare container), Python's `cryptography` package makes the same pair:
   `Ed25519PrivateKey.generate()`, the private key as `private_bytes(PEM, OpenSSH, NoEncryption())` and the public one as
   `public_bytes(OpenSSH, OpenSSH)` plus ` aura-farm-ci`. Both settings pages below work in a phone's browser in desktop mode.
2. In `campey/aura-farm-assets` → Settings → Deploy keys → Add deploy key: paste `aura-farm-ci.pub`, **leave "Allow write access"
   off**.
3. In `campey/coach-chicken` → Settings → Secrets and variables → Actions → New repository secret: `AURA_FARM_ASSETS_KEY`, the whole
   private key file `aura-farm-ci` (including its BEGIN and END lines). Then delete both files.
