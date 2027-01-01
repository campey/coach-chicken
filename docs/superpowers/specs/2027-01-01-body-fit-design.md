# The whole-body fit (issue #16, release 0.10)

## Why

The spikes (issue #16, 1 Jan 2027) showed that fitting the limbs beats rebuilding them by rule. Floating went from 6.2 / 22.4 cm to
0.4 / 0.6 cm with the feet at the picture's edge, and from 13.5 / 19.1 to 0.2 / 0.5 on the high plank. One elbow off the floor went
from 2.9 / 6.6 to 0.6 / 1.1 cm. The seen limbs moved only 1-3° (median) from where the detector saw them. This builds that fit
properly, so the app draws it.

## Goals

- In `core` (commonMain, no `java.*`): the held plank's limbs (upper arms, forearms, thighs, shins, feet) and the floor's height
  fitted by Gauss–Newton least squares each frame, as the spike did:
  - each segment the detector is trusted on points where it was seen;
  - both front contacts (elbows, or wrists in a high plank) and both balls of the feet rest on one floor;
  - last frame's solution is kept (a fixed memory of one frame);
  - a straight knee where a leg isn't seen.
  The torso stays as drawn, and the skeleton's own bone lengths are used.
- **The floor anchored to the body.** The shoulders may not come nearer the floor than the arms allow: an upper arm's length in a
  forearm plank, the whole arm in a high plank (a one-sided residual). The spike left the floor free, and on the 26 Dec log at
  36.99 s it scored 0.7 cm floating by lifting the floor to the torso: the skeleton lay flat, chest down (render sheet, 1 Jan 2027).
- **The foot fitted as a rigid body** (toe and heel together), with the seen heel as data, to win back the foot roll the spike lost
  (0° today, 1-5° median in the spike). Target: a foot roll median under 2°.
- **An analytic Jacobian** (the spike estimated it numerically: about 2 ms a frame on the JVM against 0.4 today). Target: under 1 ms
  a frame on the JVM.
- Drawn in the app on the held-plank path, for the heavy detector (as seen), on both phones.
- The replay's baselines lowered to the new numbers in the same change, so CI holds them.
- **A look before it ships:** side-on renders of the real skeleton (Blender, `tools/character/render_frame.py --floor Y
  --no-denoise`), today's and the fit's, at the worst frame of each plank type in both fixtures (away from a change of type), and
  at a typical one. The maintainer looks, and then it is checked on a phone before the next release. The renders stay out of the
  public repository (the skeleton is licensed content).

## Non-goals

- The lite detector's path (it seats and plants the feet its own way). It stays as it is for now.
- The torso, head and hands: not fitted.
- Smoothing and jitter: the logs keep one frame in four (~7.5 a second), too few to judge frame-to-frame jitter. A full-rate debug
  log comes first (noted on #16).
- Perspective from the camera's lens.

## Approaches (explored as spikes, scored by the replay)

1. Fit the legs only: floating nearly gone, but the seen legs bend more (6.4° median at the edge), and one elbow off the floor is untouched.
2. **Fit the whole body (chosen by the maintainer):** every measure best, and the seen limbs bend least.
3. Smooth the joint paths: no help for floating or contact gap. Inconclusive for jitter on thinned logs, so left as a possible combination later.

## Decided

- The weights are the spike's: data 1, floor 20 per metre, time 0.5, prior 0.3. Each is a constant with a comment giving the
  replay numbers it was set on.
- `rebuildPlankLegs` and `layForearms` still run first on the heavy held path: their guesses are the fit's starting point and its
  weak prior for unseen legs (as built; the fit supersedes them where the detector is trusted). Both are unchanged for the lite path.
- As built: each foot's data are kept relative to the shin (held to the world, the foot rolled 5 degrees median against the leg);
  the normal equations are built from each row's non-zero terms (+0.47 ms a frame on the JVM, against 2.1 dense).
- The spike code (hook, `spike/`) is removed before merge. The solver and the fit move to `core`.

## Left to the builder

- The parameterisation of directions (unit vectors with a norm residual, as the spike did, or two angles).
- The solver's iteration count.
- The anchor's exact margin (a fraction of the arm), set on the replay and the renders.
