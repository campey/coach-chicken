# Body replay tool Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A jvmTest tool that replays pose logs through `CharacterDriver` with the real rig and reports floating, foot roll, contact gap, jitter and unposed frames, locally over a folder and in CI on two committed logs with limits.

**Architecture:** Three small files in `core/src/jvmTest/kotlin/com/coachchicken/core/replay/`: a pose-log reader, the metrics (one replay of one log into per-plank-type summaries), and the tests (a local report, the CI limits, a header allow-list). Two of the maintainer's logs go in `core/src/jvmTest/resources/replay/`. CI's core job fetches the private rig with the existing key.

**Tech Stack:** Kotlin (JVM tests in the KMP `core` module), kotlin.test + JUnit Platform, Gradle 8.14.3, GitHub Actions.

**Spec:** `docs/superpowers/specs/2027-01-01-replay-tool-design.md`

## Global Constraints

- Pose logs may be committed; photos never without explicit permission (CLAUDE.md rule 7, updated in Task 4). Fixture logs are renamed without dates and pass the header allow-list.
- The real rig is private: read from `CHARACTER_RIG` (a path to `rig.txt`); with it unset, the rig tests print `SKIPPED: no CHARACTER_RIG` and pass.
- No change to how the app draws the body. The only production change: `CharacterRig.nodeWorlds` and `CharacterRig.bindWorld` go from `private` to `internal`, so the tests can read the drawn foot's orientation.
- Units in the report: cm (1 decimal), degrees (whole), percent (whole).
- Build with `-Pkotlin.compiler.execution.strategy=in-process` locally (the Kotlin daemon fails in this environment).

## Review Focus

- A v3 log (no heel columns): foot roll is reported as "n/a", every other metric still computed.
- A log whose rows have no `VIEW` line before them: screen-up is null, as the app starts.
- A plank type with no frames (e.g. no high plank): left out of the table, not a divide-by-zero.
- A frame the driver returns null for: counted in unposed, excluded from the other metrics.
- A header line or event kind not on the allow-list in a new fixture: the allow-list test fails, naming the line.

---

### Task 1: Read pose logs

**Files:**
- Create: `android/core/src/jvmTest/kotlin/com/coachchicken/core/replay/PoseLogFile.kt`
- Create: `android/core/src/jvmTest/resources/replay/forearm.txt` (from the 25 Dec 2026 log, `aura-farm-pose-log-0.9.3-34.1-2026-12-25T19-05-01.txt`)
- Create: `android/core/src/jvmTest/resources/replay/forearm-high-forearm.txt` (from the 26 Dec 2026 log, `…-2026-12-26T20-49-18.txt`)
- Test: `android/core/src/jvmTest/kotlin/com/coachchicken/core/replay/PoseLogFileTest.kt`

**Interfaces:**
- Produces:
  - `data class LogFrame(val tMs: Long, val phase: String, val grade: String, val type: String?, val aspect: Float, val landmarks: List<Landmark>, val screenUp: Vec3?)` (landmarks: all 33, `Landmark(0f,0f,0f)` where a column is missing; `world` set where the log has it)
  - `data class PoseLogFile(val name: String, val meta: Map<String, String>, val headerLines: List<String>, val eventLines: List<String>, val frames: List<LogFrame>)` with `val front: Boolean` (meta `camera == "front"`) and `val detector: String` (meta `detector`, default `"lite"`)
  - `fun PoseLogFile.Companion.parse(name: String, text: String): PoseLogFile`
  - `fun PoseLogFile.Companion.fixture(file: String): PoseLogFile` (reads `/replay/<file>` from the classpath)

- [ ] **Step 1:** Copy the two logs into `resources/replay/` under the names above (pose logs only; no pictures).
- [ ] **Step 2: Write the failing test** `PoseLogFileTest`:
  - `readsTheForearmLog`: `fixture("forearm.txt")` has `detector == "heavy"`, `front == true`, at least 400 frames with `phase == "PLANKING"`, and its first PLANKING frame has a non-null `world` for `L_HEEL` and a non-null `screenUp`.
  - `readsAllThirtyThreePoints`: every frame's `landmarks.size == PoseIdx.COUNT`.
  - `aV3LogHasNoHeels`: parsing the forearm log's text with the heel columns removed from the header and rows (built in the test) gives `landmarks[PoseIdx.L_HEEL].world == null` and no exception.
- [ ] **Step 3: Run:** `cd android && gradle :core:jvmTest --tests '*PoseLogFileTest*' -Pkotlin.compiler.execution.strategy=in-process` → FAIL (unresolved `PoseLogFile`).
- [ ] **Step 4: Implement** `PoseLogFile.kt`. Columns are found by name from the `t_ms,` header (names as in `PoseLog`: `nose`, `lsho` … `rmou`, `lfoot`, `rfoot`, then v4's `leyei` … `rheel`, with `_x _y _wx _wy _wz _v _p`). Screen-up is the latest `# <t> VIEW …` line at or before the row's `t_ms` (`screen_up=x,y,z`), as `OverlayReplay` reads it.
- [ ] **Step 5: Run** the test → PASS.
- [ ] **Step 6: Commit** `git add android/core/src/jvmTest && git commit -m "Replay: read pose logs (v3, v4); two fixture logs (#16)"`, push.

### Task 2: Header allow-list

**Files:**
- Test: `android/core/src/jvmTest/kotlin/com/coachchicken/core/replay/FixtureHeadersTest.kt`

**Interfaces:**
- Consumes: `PoseLogFile.fixture`, `headerLines`, `eventLines`, `meta`.

- [ ] **Step 1: Write the test** `everyFixtureHeaderIsKnown`, over every file in `resources/replay/`:
  - header lines (not events) must start with one of: `# Aura Farm pose log v`, `# Landmarks are normalised`, `# camera=`;
  - meta keys must be a subset of `{camera, on, detector, delegate, app, t}`;
  - event kinds (the third space-separated token, before any `=`) must be in `{VIEW, VIEW_SENSOR, VIEW_REFERENCE, DETECTOR_LOADED, DETECTOR_FAILED, DETECTOR_FAILING, CAMERA_BOUND, CAMERA_FOV, TRACKING_LOST, TRACKING_FOUND, TRACKER_STARTED, TRACKER_WARNING, TRACKER_RECOVERED, TRACKER_PAUSED, TRACKER_RESUMED, TRACKER_ENDED, PLANK_START, PLANK_END, PLANK_TYPE, POSE_START, POSE_END, FLIP_CAMERA}`;
  - the failure message names the file and the offending line.
  - A comment says why: logs are not personal data but headers must stay free of anything that could be (names, accounts, device ids, places); extend the list only for app events.
- [ ] **Step 2: Run** → PASS on the two fixtures. Then temporarily add `# 1 ACCOUNT id=x` to a copy in the test's own input (a second test, `anUnknownEventFails`, parsing an in-memory log) → it must fail that check.
- [ ] **Step 3: Commit** `"Replay: fixture logs' headers held to an allow-list (#16)"`, push.

### Task 3: The metrics and the local report

**Files:**
- Modify: `android/core/src/commonMain/kotlin/com/coachchicken/core/CharacterRig.kt` (`nodeWorlds`, `bindWorld`: `private` → `internal`)
- Create: `android/core/src/jvmTest/kotlin/com/coachchicken/core/replay/BodyMetrics.kt`
- Test: `android/core/src/jvmTest/kotlin/com/coachchicken/core/replay/BodyReplayTest.kt`

**Interfaces:**
- Consumes: `PoseLogFile`, `LogFrame`.
- Produces:
  - `data class Summary(val n: Int, val median: Double, val p90: Double, val overShare: Double)` (`overShare`: share of values over the metric's threshold)
  - `data class BodyScores(val frames: Int, val unposed: Double, val floatingCm: Summary, val rollDeg: Summary?, val contactGapCm: Summary, val jitterCm: Summary)` (`rollDeg` null without heels)
  - `fun replayBody(log: PoseLogFile, rig: CharacterRig): Map<String, BodyScores>` keyed by plank type (`forearm`, `high`, `knee`, `high-knee`, `-` for untyped) plus `"all"`
  - `fun formatScores(name: String, scores: Map<String, BodyScores>): String` (one table row per type)

Definitions (per PLANKING frame, fed to a fresh `CharacterDriver(rig)` with `detector = log.detector`, `planking = grade in {OK, PERFECT}`, as the app does; metrics over frames with a pose):
- front contacts: wrists for type `high`/`high-knee`, else elbows; heights from `rig.drawnJoints(pose)` minus `PLANK_WRIST_HEIGHT` / `PLANK_ELBOW_HEIGHT`; toes minus `rig.floorHeight`.
- **floating** = |lower toe − lower front contact| in cm; threshold 5 cm.
- **contact gap** = |left front − right front| in cm; threshold 3 cm.
- **foot roll** (per foot, where the log has that heel): |drawn − seen| roll about ankle→toe, referenced to the knee–ankle–toe plane; drawn "up" = the foot node's world rotation (`nodeWorlds`) applied to `bindWorld` rotation⁻¹ · (0,1,0); seen "up" = ankle − heel (world points via `jointsFromWorldLandmarks`). Degrees; threshold 10°.
- **jitter** = distance the drawn shoulder midpoint and hips midpoint move since the previous posed PLANKING frame (averaged), cm per frame; threshold 2 cm.
- **unposed** = share of PLANKING frames the driver returned null for.

- [ ] **Step 1:** Make `nodeWorlds` and `bindWorld` internal (no other change).
- [ ] **Step 2: Write the test** `BodyReplayTest.reportsAFolder` (runs only with `REPLAY_LOGS` and `CHARACTER_RIG` set; else returns): replays every `*.txt` in the folder and prints `formatScores` for each.
- [ ] **Step 3: Write the test** `scoresTheFixtures` (with `CHARACTER_RIG`; else prints `SKIPPED: no CHARACTER_RIG`): `replayBody(fixture("forearm.txt"), rig)` has `"forearm"` with `unposed == 0.0`, `rollDeg!!.median < 3.0` (the heels fix), and `floatingCm.n > 400`; and prints both fixtures' tables.
- [ ] **Step 4: Run:** `CHARACTER_RIG=/home/user/aura-farm-assets/built/stylized-skeleton/rig.txt gradle :core:jvmTest --tests '*BodyReplayTest*' -i … | grep -A20 "BODY"` → FAIL (unresolved), then implement `BodyMetrics.kt`, then PASS.
- [ ] **Step 5:** Cross-check against the earlier scratch measurements: 25 Dec forearm roll median ≈ 0°, 26 Dec forearm floating median of several cm (12-22 cm in 25-40 s). If far off, the definitions are wrong: fix before going on.
- [ ] **Step 6: Commit** `"Replay: body metrics and the local report (#16)"`, push.

### Task 4: Limits in CI, docs

**Files:**
- Modify: `android/core/src/jvmTest/kotlin/com/coachchicken/core/replay/BodyReplayTest.kt` (add `holdsTheLimits`)
- Modify: `.github/workflows/ci.yml` (the core tests job: fetch the rig, set `CHARACTER_RIG`)
- Modify: `CLAUDE.md` (rule 7), `docs/DEVELOPMENT.md` (how to run the replay), `docs/superpowers/specs/2027-01-01-replay-tool-design.md` (the limits as set)

**Interfaces:**
- Consumes: `replayBody`, `BodyScores`.

- [ ] **Step 1:** Run `scoresTheFixtures` and record each fixture × type's values (median, p90, unposed).
- [ ] **Step 2: Write** `holdsTheLimits`: for each fixture and type present, assert each value ≤ its limit; the limits are the Step 1 values rounded up plus max(10%, 1 cm / 2° / 1 point), as constants in a table in the test with a comment naming the logs and date. Failure message: fixture, type, metric, value, limit ("the body got worse; if it got better, lower the limit").
- [ ] **Step 3: Run** → PASS.
- [ ] **Step 4: CI:** in `ci.yml`'s JVM core tests job, before the tests: if `secrets.AURA_FARM_ASSETS_KEY` is set, `actions/checkout@v4` `campey/aura-farm-assets` into `aura-farm-assets` with that ssh key (as the iOS job does), and set `CHARACTER_RIG: ${{ github.workspace }}/aura-farm-assets/built/stylized-skeleton/rig.txt` for the test step. Without the key, the rig tests skip.
- [ ] **Step 5: Docs:** CLAUDE.md rule 7 → "Never commit signing keys or passwords, backups of anyone's data, or **photos or videos of people (the debug camera pictures included) without the explicit permission of the person in them**. Pose logs are not personal data and may be fixtures; their headers are held to an allow-list (`replay/FixtureHeadersTest`)." Keep the `.gitignore`/`*.csv` sentence and "do not paste any of it into outside services" (for photos). DEVELOPMENT.md: a "Replaying pose logs" section with the local command and what each metric means. The spec: the limits as set.
- [ ] **Step 6: Run** all of `:core:jvmTest` and the shared compile: `gradle :core:jvmTest :core:compileCommonMainKotlinMetadata -Pkotlin.compiler.execution.strategy=in-process` → PASS.
- [ ] **Step 7: Commit** `"Replay: limits in CI on two fixture logs; rule 7: pose logs may be fixtures, photos never without explicit permission (#16)"`, push; check the CI run passes with the rig fetched (the JVM job's log shows the tables, not `SKIPPED`).
