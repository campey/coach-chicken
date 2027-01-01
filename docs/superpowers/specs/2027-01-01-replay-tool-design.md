# The body replay tool (issue #16, release 0.10)

## Why

The Gauss–Newton work on #16 has to make the 3D body better without making it worse anywhere. Until now each problem was found by eye on a
phone and measured with a throwaway scratch test. This tool is the yardstick: one command that replays pose logs through the app's own 3D
path and puts a number on each known failure, locally over any folder of logs and in CI on committed logs, so a change that regresses the
body fails its pull request.

## Goals

- Replay a pose log (v3 or v4) through `CharacterDriver` with the real rig, as the app does: the detector from the log's meta line, the
  front camera flag, gravity from the `VIEW` lines, planking from the phase and grade.
- Report, per log and per plank type (and overall):
  - **floating**: the lower drawn toe's height above the floor the front contacts rest on (front contacts: elbows, or wrists in a high
    plank), in cm: median, 90th percentile, share of frames over 5 cm;
  - **foot roll**: each foot's roll about its ankle-to-toe line against its shin, drawn minus seen (the heel's reading), in degrees: median
    and 90th percentile (v4 logs, which have heels);
  - **contact gap**: the two front contacts' height difference (one elbow or hand off the floor), in cm: median and 90th percentile;
  - **jitter**: how far the drawn shoulders and hips move frame to frame while planking, in cm per frame: median;
  - **unposed**: the share of planking frames the driver returned no pose for.
- Run locally: `REPLAY_LOGS=<folder> CHARACTER_RIG=<rig.txt> gradle :core:jvmTest --tests '*BodyReplay*'` prints the table.
- Run in CI on the maintainer's committed logs, with each metric held to a limit (the value measured now, plus a margin), so it can only
  get better or stay.

## Non-goals

- No change to how the body is drawn: this measures it.
- No video or picture comparison (the pictures stay private, and the detector's points are the reference).
- Not the Gauss–Newton fit itself: that comes next, judged by this.

## Constraints

- Pose logs are not personal data and may be committed (maintainer's decision, Jan 2027, on #16); **photos never without the explicit permission of the person in them**. CLAUDE.md
  rule 7 is updated to say so.
- The real rig is private (the assets repository). CI fetches it with the existing `AURA_FARM_ASSETS_KEY`; without it (forks), the check
  skips and says so.
- Test tooling lives in `core/src/jvmTest`, not in the app.

## Approaches

1. **A jvmTest tool plus a CI check, logs as jvmTest resources** (chosen). Follows the existing replays (`OverlayReplay`,
   `HipHeightReplay`), runs the real code, and the same code serves both the local report and the CI limits.
2. A separate command-line program (a Gradle `JavaExec` task). Nicer to run, but a second entry point to maintain, and CI would still need a
   test to hold the limits.
3. Metrics inside the app's shared code (commonMain). Would ship tooling in the app, for no gain.

Logs go in `core/src/jvmTest/resources/replay/`, read as files: the common fixture route compiles files into Kotlin source, too heavy for
750 KB logs.

## Decided

- The two fixture logs: 25 Dec 2026 (a forearm plank, whole body in the picture) and 26 Dec 2026 (forearm, high, forearm; feet at the
  picture's edge), both 0.9.3-34.1, heavy on the GPU. Pose logs only: none of their pictures.
- Limits: each metric's value now, plus a margin (10%, or 1 cm / 2° / 1 point where that's larger; jitter 0.2 cm, as 1 cm on a 0.2 cm
  jitter would hide a sixfold rise), so noise doesn't fail a pull request but a real regression does. Set 1 Jan 2027, on plank types
  with 50 frames or more (median / 90th percentile; all 0% unposed, foot roll 0° / 0°):

  | Fixture, type | floating cm | contact gap cm | jitter cm |
  |---|---|---|---|
  | forearm, forearm (423 frames) | 0.8 / 1.9 | 1.7 / 3.3 | 0.2 |
  | forearm-high-forearm, forearm (355) | 6.2 / 22.4 | 2.9 / 6.6 | 0.4 |
  | forearm-high-forearm, high (82) | 13.5 / 19.1 | 1.7 / 4.6 | 1.4 |

  Seated as the app seats (from the READY frames before the plank); foot roll over the heels the driver trusts (0.1 visibility for
  heavy). CI pins the assets' rig to the commit these were taken on (`ci.yml`, `ref:`); move it only together with them.

  The 26 Dec log's floating (feet past the picture's edge) and the high plank's are the numbers the Gauss–Newton work should bring down.

## Left to the builder

The exact report layout; how the table is printed; the parser's handling of older log versions (v3 is enough for everything but foot roll).
