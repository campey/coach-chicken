# The posture fit: the body from the picture, then the floor (issue #16)

## Why

The 3D body is the core of the app. It is what the player sees, what the card replays, and what push-ups (0.11) and everything
after will build on. It has to show the form the person actually holds. v0.9.4's limb fit put the body on the floor, but it drew
the hips more bent than they were (forearm plank: 17-20 degrees drawn, against about 5 in the picture). Grading was unaffected,
since it reads the 2D points.

The camera frames in the maintainer's debug zips (one every 2 s on the pose log's clock, 1 Jan 2027) show why:

- **MediaPipe's 2D points are good wherever they are inside the picture, even when it rates them unsure.** On the 26 Dec high
  plank (47.8 s), the knee (0.12), ankle (0.16) and toe (0.30) lie on the person's straight body line. On the 30 Dec forearm plank,
  knees rated 0.03 sit on the real knees.
- **MediaPipe's 3D points add a bend at the hips.** Hip bend, median: in the picture 4.5-8.7 degrees; in MediaPipe's 3D points
  6.9-15.1; as the rules drew it 9-14; as the v0.9.4 fit drew it 17-20. The photos show straight planks, so the picture's few
  degrees come from the camera's angle.
- **In a side view the far arm and leg hide behind the near ones.** MediaPipe puts the far elbow almost on the near one's spot,
  rated unsure (0.26-0.37 against 0.96).
- The old rules and the v0.9.4 fit both start from the 3D shape. The fit then bent the legs at the hip to reach the floor,
  because its torso was fixed and an unseen thigh had nothing holding it to the body line.

## The maintainer's steer (2 Jan 2027)

- Fit the body to a **possible posture, separately from gravity and the floor**, because the floor can be unreliable. Then set that
  body on the floor as a whole.
- The **far arm and leg can mirror the near ones** when the detector is unsure of them.
- Work it out by **comparing the camera frames with MediaPipe's reading**, with more captures (every second, every frame, a range of
  poses) where needed. Get this part solid.

## Goals

### 1. Posture: the skeleton from the picture, no floor

For each new detection, solve the skeleton's pose (core, commonMain) so that the drawn joints, seen through the phone's camera,
land on MediaPipe's 2D points. Least squares (Gauss–Newton, analytic Jacobian, as `LimbFit`), with:

- **The picture.** For every body point inside the picture (with a margin), the error between the drawn joint projected through
  the camera and MediaPipe's 2D point. Each is weighted by a floored visibility (a point rated 0.03 still counts, less than a sure
  one), and points outside the picture drop out.
- **The camera.** A pinhole camera with the lens angle the pose log records (`CAMERA_FOV`, e.g. h 68.3 v 54.0 degrees), on the
  detector's upright picture. The body's place and turn relative to the camera are solved too, starting from MediaPipe's 3D points
  (hip-centred, in the camera's axes) and the skeleton's size.
- **What a body can do.**
  - The skeleton's own bone lengths.
  - Knees and elbows bend one way only, within their range.
  - The torso bends little.
- **Mirroring.** The far arm or leg mirrors the near one across the body's middle when it is the less sure of the pair (by a margin)
  or outside the picture, so a hidden limb copies the seen one instead of being guessed.
- **MediaPipe's 3D points as a weak hint** for what the picture can't show: depth, such as a knee bending toward or away from the
  camera.
- **Time.** The last solution is kept (a fixed memory of one detection), and a redraw reuses the last detection's solution.

The posture stage is not plank-specific. It should pose free posing and push-ups as well.

### 2. Placement: that body set on the floor, whole

Turn and lift the finished posture as one rigid piece so that its contacts rest on the floor: both elbows (or hands, or knees),
and the balls of the feet or the knees. It is a small least-squares fit of a turn and a height (gravity from the phone gives the
floor's direction). **Placement never changes a joint angle.** If the floor reading is poor the body may tilt or sit a little off
the ground, but its form stays right.

### 3. Measuring it

- **The replay gains form measures,** held in CI beside floating, contact gap, foot roll and jitter:
  - the **picture error**: how far the drawn joints, projected through the camera, land from MediaPipe's 2D points;
  - the **drawn hip bend against the picture's** (the v0.9.4 regression).
- **The three-up sheet:** for each debug frame, the photo, MediaPipe's points on it, and the fitted skeleton rendered from the phone
  camera's viewpoint (the app's fitted frame, `render_frame.py`), plus a side-on render. This is the main check: a person looks.
  The photos stay on the maintainer's side and in the working copy's scratch space, never in the repository, an issue or an outside
  service.

### 4. Capturing more

- **A capture rate option** beside Debug pictures (Android; iPhone with #29): camera frames every 2 s (as now), every second, or
  every frame for a short burst. The pose log keeps every frame (not one per 125 ms) whenever the rate is above every 2 s, so
  frame-to-frame jitter can finally be measured. The log's buffer grows to match.
- **A pose protocol** for the maintainer, a short list to record:
  - forearm, high and knee planks;
  - a deliberate sag and a deliberate pike;
  - one leg lifted, and one arm reached forward;
  - a slow move from forearm to high plank;
  - free posing;
  - three camera places: side-on at floor level by the head, by the feet, and from higher up.

## Non-goals

- Changing the grading. It reads the 2D points and stays as it is.
- A learned pose model (a possible later step on #16).
- The lite detector's own quirks, beyond what the same fit handles.

## Constraints

- Core logic in commonMain (no `java.*`), with tests on real data (house rules 1, 2). Pose logs may be fixtures; photos never,
  unless the person in them gives explicit permission (rule 7).
- On-device cost: well under the camera's frame time on a mid-range phone (aim: under 2 ms a detection on the JVM).
- Nothing changes in the app until the sheets and the measures show it better than v0.9.4 on every fixture.
- Never break old data (rule 4): the log's format may gain rows, not lose them.

## Approaches

1. **Two stages: posture by the picture, then rigid placement (chosen, the maintainer's steer).** The 2D reading, which the photos
   show to be good, drives the shape. Placement can't bend it. It is the most work, and the foundation for push-ups.
2. **Correct the 3D shape with the 2D one:** set the hip angle from the picture, straighten lost legs along the 2D line, mirror far
   limbs, then place. Cheaper, but each correction is another rule, the thing #16 set out to replace.
3. **A learned pose prior** (PCA or a small network over joint angles) to complete the body. Needs licensed data. Later, possibly
   as the "what a body can do" term in (1).

## The order of work

1. The capture rate option and the full-rate log, so the maintainer can record the protocol while the rest is built. A small
   release.
2. The evaluation: the form measures in the replay, and the three-up sheet tool (scratch tooling, with the photos kept out of git).
3. The posture stage as a spike, judged on the sheets with the maintainer.
4. Placement.
5. Built properly, drawn in the app in place of the v0.9.4 limb fit, CI baselines set, a release for a phone check.

## Left to the builder

- Each weight and margin, set on the replay and the sheets.
- The parameterisation (joint rotations or bone directions).
- How the first solution is seeded.
- How a side (near or far) is decided: from the 3D points' depth, or from the picture.
