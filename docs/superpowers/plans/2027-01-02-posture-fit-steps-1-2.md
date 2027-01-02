# Posture fit, steps 1-2 (evaluation, then the posture spike) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Measure the drawn body against MediaPipe's 2D points, on the tuning logs and a ten-log test set, with a photo / points /
render sheet to look at. Then a spike that poses the skeleton from the 2D points (no floor), judged by those measures and the
sheets.

**Architecture:**
- A pinhole camera model and a rigid "view" solve (which way the skeleton faces the camera, and how far away it is) go in core
  commonMain (`CameraView.kt`). The measures use it now; the posture stage uses it next.
- The replay gains the form measures and a generic poser, so a spike can be scored without the driver.
- The sheet tool is a jvmTest export plus a Python script. The photos stay in the scratch space.

**Tech Stack:** Kotlin Multiplatform (commonMain, jvmTest), kotlin.test, Python 3 + PIL + Blender 4 (`render_frame.py`) for the sheets.

**Spec:** `docs/superpowers/specs/2027-01-02-posture-fit-design.md`

## Global Constraints

- commonMain code: no `java.*`, no `Math.` (use `kotlin.math`).
- Photos never in git, issues or outside services (rule 7). Pose logs may be fixtures, held to `FixtureHeadersTest`.
- The lens: `CAMERA_FOV h=68.3 v=54.0` on a 4:3 picture (`aspect` 1.333) for every current log. The picture's x runs right
  (0..1 across its width), y down (0..1 down its height). The detector's picture isn't mirrored.
- Tuning logs: `forearm.txt`, `forearm-high-forearm.txt`, and the maintainer's v0.9.4 log. Test set: the ten debug-zip logs listed in
  Task 3, never tuned on.
- Nothing in the app changes in this plan.
- Build with `-Pkotlin.compiler.execution.strategy=in-process`; run the rig tests with
  `CHARACTER_RIG=/home/user/aura-farm-assets/built/stylized-skeleton/rig.txt`.

## Review Focus

- A joint whose 2D point is outside the picture (feet past the edge): left out of the picture error, not counted as a large error.
- A log without a `CAMERA_FOV` line: the lens falls back to 68.3 / 54 degrees.
- A frame where the view solve doesn't converge (too few points inside the picture): the frame is skipped in the measures and
  counted.
- A plank facing the other way (head to the left, z2624-95284b0c): the measures and the spike treat the near and far sides correctly.
- A lite-detector log (z2623): replays and scores like the heavy ones.

---

### Task 1: The camera and the view solve

**Files:** Create `android/core/src/commonMain/kotlin/com/coachchicken/core/CameraView.kt`; Test `android/core/src/commonTest/kotlin/com/coachchicken/core/CameraViewTest.kt`

**Interfaces — Produces:**
- `data class PictureLens(val hFovDeg: Double = 68.3, val vFovDeg: Double = 54.0)` with
  `fun project(p: Vec3): DoubleArray?`: a point in the camera's axes (x right, y down, z forward, metres) to picture `(x, y)`;
  null if `z <= 0.05`.
- `data class CameraView(val turn: Quat, val shift: Vec3)`: the skeleton's space (rig, y up) into the camera's axes:
  `toCamera(p) = turn.rotate(p) + shift`.
- `fun solveView(joints: Map<HumanJoint, Vec3>, picture: Map<HumanJoint, DoubleArray>, lens: PictureLens, weights: Map<HumanJoint, Double> = emptyMap(), start: CameraView? = null): CameraView?`:
  Gauss–Newton over the six numbers (a small turn and the shift) minimising the weighted picture distance. It seeds from `start`, or
  when null from the skeleton turned so its y points down the picture and 3 m away. Null with fewer than 4 joints or if it doesn't
  converge.
- `fun pictureDistance(a: DoubleArray, b: DoubleArray): Double`: the distance in picture heights (x scaled by 4/3).

- [ ] **Tests first:**
  - `projectsTheCentre`: (0,0,2) → (0.5, 0.5).
  - `projectsTheEdge`: a point at the horizontal field's edge → x = 1.0 within 1e-9.
  - `recoversAKnownView`: a synthetic skeleton (14 joints), posed by a known view (turned 30 degrees, 2.5 m away), projected, then
    solved from the default seed: every projected joint within 1e-6.
  - `tooFewPointsIsNull`.
- [ ] Run → unresolved; implement; run → pass. Commit, push.

### Task 2: The form measures in the replay; a generic poser; the lens from the log

**Files:** Modify `replay/PoseLogFile.kt` (`val lens: PictureLens` from the last `CAMERA_FOV` line, else defaults), `replay/BodyMetrics.kt`, `replay/BodyReplayTest.kt`.

**Interfaces:**
- Consumes: `PictureLens`, `CameraView`, `solveView`, `pictureDistance`.
- Produces:
  - `BodyScores` gains `pictureErrPct: Summary` (the mean picture distance over the frame's joints with 2D points inside the picture,
    with a 0.01 margin, in % of the picture's height; threshold 3) and `hipBendDiffDeg: Summary` (|the drawn shoulder–hip–knee bend
    seen through the solved view − the picture's|, on the judged side, i.e. the side with the surer knee; threshold 3), plus
    `viewFailed: Int`.
  - `fun replayBody(log: PoseLogFile, rig: CharacterRig, configure: (CharacterDriver) -> Unit = {}, poser: ((LogFrame) -> CharacterPose?)? = null): Map<String, BodyScores>`:
    with a poser, it is called instead of the driver (the same frames).
  - The joints compared: shoulders, elbows, wrists, hips, knees, ankles and toes (foot index), by `PoseIdx` ↔ `HumanJoint`. The view
    is solved per frame from the drawn joints (`rig.drawnJoints`), weighted by visibility floored at 0.15, seeded from the last frame.
  - `formatScores` gains the columns "picture err % (>3)" and "hip vs picture ° (>3)".

- [ ] **Tests first:**
  - `PoseLogFileTest.readsTheLens`: forearm.txt → (68.3, 54.0).
  - `BodyReplayTest.measuresTheForm`: forearm.txt forearm has `pictureErrPct.n > 300` and `viewFailed == 0`; print both fixtures'
    tables.
  - `outsideThePictureIsLeftOut`: a frame with the toes at x = 1.02 → toes not counted.
- [ ] Run → fail; implement; run → pass. Record today's (v0.9.4) form numbers in the commit message. Commit, push.

### Task 3: The v0.9.4 log and the test set as fixtures

**Files:**
- Create `android/core/src/jvmTest/resources/replay/v094.txt`.
- Create `android/core/src/jvmTest/resources/replay/test-set/{b2623-lite,b2624a-left,b2624b,b2626,b2627,b2627b,b2628,b2630,rc4,b3441c,b3441d}.txt`:
  the pose logs of the scratch zips z2623, z2624-95284b0c, z2624-c31b13b1, z2626, z2627, z2627b, z2628, z2630, zrc4, z3441c and
  z3441d. That is 11 logs: the ten plus z3441c, which has the same build as the tuning logs but was never tuned on.
- Modify `replay/FixtureHeadersTest.kt` (walk `test-set/` too) and `replay/BodyReplayTest.kt`.

**Interfaces — Produces:**
- `fun PoseLogFile.Companion.testSet(): List<PoseLogFile>` (every file in `/replay/test-set/`).
- `BodyReplayTest.scoresTheTestSet`: prints every test-set log's table and a summary row (medians across logs). No limits yet.

- [ ] Copy the logs (pose logs only, no photos) under the names above. Run `FixtureHeadersTest`. If a header line or event kind the
  app wrote in an older build isn't on the list, add it only after checking that it's the app's own (grep the history). Otherwise
  drop that log and note it in the ledger.
- [ ] Run `scoresTheTestSet` → it prints 11 tables with `viewFailed` small. Commit, push.

### Task 4: The sheet

**Files:**
- Modify `replay/RenderFrames.kt`: `CAMERA_VIEW=1` writes, per debug frame time, a pose file framed by the solved view's pinhole
  camera (a perspective `frame` line: the camera's eye, forward, up and right in the skeleton's space; the window at the hips'
  depth).
- Create `tools/character/sheet.py` (needs PIL).
- Modify `docs/DEVELOPMENT.md`.

**Interfaces — Produces:**
- `RENDER_LOG=<log> RENDER_TIMES=<t1,t2,..ms> CAMERA_VIEW=1 RENDER_OUT=<dir>` → `<dir>/<t>-view.txt` and `<t>-side.txt`, plus
  `<dir>/points-<t>.txt` (the frame's 2D points and visibility).
- `python3 -I tools/character/sheet.py <zip-folder> <render-dir> <out.jpg>` → a sheet, one row per debug frame: the photo with
  MediaPipe's points (coloured by confidence, near side solid, far dashed); the camera-view render laid over the photo (transparent
  background); the side render.

- [ ] Check first: the camera-view render of forearm.txt at 25.2 s laid over its photo puts the skeleton's shoulders and hips on the
  person's within a few percent of the picture's height. If not, fix the frame line.
- [ ] Make the sheets of both tuning zips (today's driver). Show them to the maintainer (scratch only, never committed). Commit the
  tool and the docs, push.

### Task 5: The posture spike

**Files:** Create `android/core/src/jvmTest/kotlin/com/coachchicken/core/spike/PostureFit.kt` and `spike/PostureScores.kt`.

**Interfaces:**
- Consumes: `solveView`, `PictureLens`, `replayBody(poser = ...)`, `formatScores`, the sheet tool.
- Produces: `class PostureFit(rig: CharacterRig, lens: PictureLens) { fun pose(f: LogFrame, front: Boolean): CharacterPose? }`.

**The spike's fit.** Per detection, Gauss–Newton. Unknowns:
- the skeleton's 12 segment directions (upper arms, forearms, thighs, shins, feet; the spine, hips to chest; the shoulder line and
  the hip line as the torso's frame);
- the view (a turn and a shift).

Bone lengths are the drawn skeleton's, average adult. Residuals, with the weights as constants to tune:
- each body joint's picture distance, inside the picture only, weighted by visibility floored at 0.15 (weight 1);
- each segment's direction against MediaPipe's 3D direction, turned into the camera's axes (weight 0.2: the depth hint);
- knees and elbows: a one-sided penalty for bending backwards or past 160 degrees;
- soft mirroring: each far segment toward the near one's mirror across the body's middle plane, with weight
  `0.5 * (1 - v_far / max(v_near, 0.01))` clamped to 0..0.5 (near = the surer side of the pair);
- the last detection's solution (weight 0.3).

The solved joints, turned out of the camera's axes by the phone's gravity (`screenUp`), give the pose via `rig.poseFrom`. The spike's
placement is the simplest possible: the lowest contact set on the floor, no tip. Step 3 of the design replaces it.

- [ ] Score on the tuning logs and the test set (`PostureScores`, `SPIKE=posture`): floating, contact gap, foot roll, jitter,
  picture error and hip against the picture, against today's driver.
- [ ] Sheets of both tuning zips and three test-set zips (z2624-95284b0c facing left, z2627 high, z3441d) with the spike. Show them
  to the maintainer.
- [ ] Post the numbers on #16 (no pictures). Commit, push. What is kept comes back through design step 3 (placement) and a pull request.
