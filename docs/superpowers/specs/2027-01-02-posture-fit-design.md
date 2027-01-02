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
land on MediaPipe's 2D points. "The picture" here means those 2D points (each joint's x, y in the camera's frame), which MediaPipe
returns with every detection and the app already has. The app never needs the photos: they are only for checking, off the phone. Least squares (Gauss–Newton, analytic Jacobian, as `LimbFit`), with:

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
- **Mirroring, soft (the maintainer's choice).** The far arm or leg is pulled toward the near one's mirror across the body's
  middle, more strongly the less sure MediaPipe is of it. Where the far limb is inside the picture and its 2D points clearly disagree
  with the mirror, the picture wins, so a lifted far leg or a reached far arm still shows. It copies the near limb outright only when
  it is outside the picture or MediaPipe has almost nothing for it.
- **MediaPipe's 3D points as a weak hint** for what the picture can't show: depth, such as a knee bending toward or away from the
  camera.
- **Time.** The last solution is kept (a fixed memory of one detection), and a redraw reuses the last detection's solution.

**Scope: the whole driver (the maintainer's choice).** One path for every detector (heavy and lite) and phase (READY, planking,
free posing), replacing the v0.9.4 limb fit, the held-plank rebuild and the lite path's rules. The existing tests and fixture logs
guard what the old machinery was tuned for: the seating bugs of #26, lifted feet, knee planks and prop switches. Each must pass, or
be changed with its reason on the record.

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

1. The evaluation: the form measures in the replay, the test-set logs as fixtures, and the three-up sheet tool (scratch tooling,
   with the photos kept out of git).
2. The posture stage as a spike, judged on the sheets with the maintainer.
3. Placement.
4. Built properly as the driver's one path, CI baselines set, a release for a phone check.
5. The capture rate option and the full-rate log, when the maintainer can record again.

## Calls made in writing this (the maintainer can overrule any)

- **The camera.** The solved pinhole camera measures the picture error, and the sheets' camera-view render uses it. The app's
  display camera (frameFor, SteadyCamera, FramingPull) keeps framing the view; replacing it is a later step.
- **Proportions, learned from the player (the maintainer's choice).** The thigh, shin, upper arm and forearm against the torso are
  unknowns shared across many detections, solved as the player planks and kept for next time. The average adult's
  (`BoneProportions.AVERAGE_ADULT`) is only the starting guess, and the data pulls away from it. The overall size matters little (it
  trades against distance from the camera). No calibration step. The old `LimbFit.PLAYER` measured the 2D points alone and came out a
  fifth short, foreshortened; with the camera in the fit, that bias goes. MediaPipe's shoulder and hip points aren't the skeleton's
  joint centres; a fixed offset per joint is for the builder, set on the sheets.
- **Placement.**
  - Gravity (the phone's sensor) sets the floor's direction and holds the body's attitude.
  - The contacts only tip the body about the line through them, within a few degrees of gravity's answer.
  - The tip is learned as the plank settles and then follows slowly, as the ground is held today, never snapped each frame (#26).
  - A lifted limb (more than `LIFTED_FOOT` above the others) doesn't count as a contact.
  - Off a plank, the lowest joint rests on the floor.
  - In the replay, gravity comes from the latest `VIEW` line, as now.
- **The data (the maintainer can't record more for now).** Tuned on the two fixture logs and the maintainer's v0.9.4 log (added
  as a fixture; pose log only). Checked on a **test set it is never tuned on**: the maintainer's ten other debug zips from 0.8.0-26.23
  to 0.9.3-34.1. They were recorded in five or more rooms, with forearm and high planks, the camera nearer and farther, the feet in and
  out of the picture, one facing the other way (head to the left) and one with the lite detector; each has about 30 photos. The pose
  logs may become fixtures; the photos stay off git. New camera places and poses (the protocol) come later, as more test data.
- **Acceptance, on the tuning logs, holding on the test set:**
  - the drawn hip bend, seen through the solved camera, within 3 degrees (median) of the picture's;
  - the picture error below today's;
  - floating no worse than 2 cm median and 5 cm for the worst tenth (v0.9.3: 6.2 / 22.4; v0.9.4: 0.4 / 0.6). The floor may give a
    little for the form;
  - one elbow off the floor no worse than 2 / 5 cm;
  - jitter no worse than today;
  - and the sheets judged right by the maintainer.
- **The lens.** The detector's picture is cropped to its `aspect` from the sensor the `CAMERA_FOV` line describes. Its angle follows
  from that, with the 54 / 68.3 degree defaults for logs without the line. If the picture error shows a misfit, the app logs the
  picture's own angle.
- **Capture.**
  - The burst is 10 s of frames, written into the debug zip, capped at 300 frames.
  - The log's buffer grows to 20 000 rows (10 minutes at 30 a second).
  - Releases still happen only when the maintainer asks (rule 6).

## Left to the builder

- Each weight and margin, set on the replay and the sheets.
- The parameterisation (joint rotations or bone directions).
- How the first solution is seeded.
- How a side (near or far) is decided: from the 3D points' depth, or from the picture.
