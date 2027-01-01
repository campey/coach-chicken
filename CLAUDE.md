# CLAUDE.md

Orientation for AI coding assistants (and a quick read for people). It points at the real documentation; it does not repeat it.

## What this is

**Aura Farm** (formerly Coach Chicken) is an Android and iPhone app that watches you plank with the phone's camera (on-device MediaPipe Pose),
grades your form, times a 60 s hold, draws you as a gold skeleton in a field, and keeps a streak calendar. The mascot, a rubber chicken, is the coach.
Kotlin, Jetpack Compose, CameraX. Start with [README.md](README.md), then [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Layout

- `android/core`: Kotlin Multiplatform (JVM for Android, and iOS). Rules, maths, file formats, the backup zip. **No Android classes.** Unit tests (`gradle :core:test` runs the JVM ones; CI also runs them on the iOS simulator).
- `android/ui`: Compose Multiplatform: every screen, the session logic (`CoachController`) and storage, shared by Android and iOS. No Android APIs in `commonMain`; platform bits are expect/actual or the `CoachPlatform`/`AppHost` interfaces.
- `android/app`: the Android shell: activity, CameraX + MediaPipe, reminders (AlarmManager), file pickers. Screenshot tests (Paparazzi) of the shared screens.
- `ios/`: the iPhone app's thin Swift host, the iOS camera + MediaPipe (`PoseCamera.swift`); XcodeGen `project.yml` + CocoaPods. Built only on macOS (CI).
- `tools/`: Python (stdlib) generators for the icon, mascot and sounds. `docs/`: the documentation. `coach.py`: an old Python prototype, unused.

## Commands

```
cd android
gradle :core:test                                         # unit tests, fast
gradle :core:compileCommonMainKotlinMetadata :ui:compileCommonMainKotlinMetadata  # shared code uses no java.*/Android API (iOS can't)
gradle :app:testDebugUnitTest --tests '*ScreenshotTest*'  # render screens to PNG; see docs/DEVELOPMENT.md
gradle :app:assembleRelease -PversionName=0.7.0 -PversionCode=700
```

There is **no Gradle wrapper**: use `gradle` (8.14.3). The app is **arm64 only**, so it cannot run on an x86 emulator.

## Rules of the house

1. **Decisions go in `core` with a test; drawing, playing, scheduling and storing go in `app`.** If a rule is hard to test, it is in the wrong place.
2. **Test first, on real data.** The form checks were tuned on real recordings; those are fixtures (`android/core/src/commonTest/resources`). Write the failing
   test from real rows, then change the limit, then run all of `:core:test`. Put the data you used in the comment on the threshold.
3. **Every new screen or animation gets a screenshot test that renders its first and zero states.** A zero-radius gradient once crashed a phone
   at the end of every plank while all the tests passed. Do not render CameraX; pull the UI into a composable that takes plain state.
4. **Never break old data.** File formats are in [docs/DATA.md](docs/DATA.md). New fields are optional with a default; old rows keep loading; the
   backup zip is a promise to the user.
5. **Do not change the application id (`com.aurafarm`) casually.** A new id is a new app to Android: installed beside the old one, empty. The one
   planned change (#11: `ws.labs.aurafarm` to match iOS, or `af.aurafarm` on both) goes with a clear back up and restore, before the store listings. The Kotlin
   package `com.coachchicken` is the old name and is not what Android sees; leave it.
6. **Do not edit the `RELEASE` file on a branch**: a change to it on any branch starts a release. Releases are cut from `main` ([docs/RELEASING.md](docs/RELEASING.md)).
7. **Never commit** signing keys or passwords, backups of anyone's data, or **photos or videos of people (the debug camera pictures included) without
   the explicit permission of the person in them**, or anything else personal (names, accounts, places). Pose logs are not personal data and may be fixtures; their headers are held to an allow-list
   (`replay/FixtureHeadersTest`). `.gitignore` excludes `*.csv` except the fixtures. Do not paste photos, videos or backups into outside services.
8. **Keep the docs true.** When behaviour changes, update the matching doc in the same change: a threshold or rule is [DESIGN.md](docs/DESIGN.md); a
   file format is [DATA.md](docs/DATA.md); the release process is [RELEASING.md](docs/RELEASING.md); a user-visible change is [CHANGELOG.md](CHANGELOG.md).
9. **Do not claim "no network" or "nothing leaves the phone"** anywhere. Our code makes no requests, but the APK holds the Internet permission through a MediaPipe dependency ([docs/DESIGN.md](docs/DESIGN.md#privacy)).
10. **Do not invent lore.** The mascot's story is in [docs/DESIGN.md](docs/DESIGN.md#brand); an invented line was removed once.
11. **Limit work in progress: finishing beats starting.** Follow the workflow below: when the work is done, open the pull request and merge it once CI is green.

## Workflow

1. **Finish before starting.** Before new work, bring what is open to an end: merge it, close it, or write down why it waits. Keep one
   branch in progress at a time unless the maintainer asks for more. A branch that won't be merged is closed and deleted, not left.
2. **Issue first.** A GitHub issue says what and why, the plan as a checklist, what is needed from the maintainer, and open questions. Steers
   from the maintainer go into the issue, so it stays the record. (The collective discusses decisions there too.)
3. **A branch in its own worktree**, named `<issue number>-<short-slug>`, from the latest `main`:
   ```
   git fetch origin main
   git worktree add .worktrees/<n>-<slug> -b <n>-<slug> origin/main
   ```
   `.worktrees/` is git-ignored. A new worktree has no `android/local.properties` (git-ignored; it holds `sdk.dir`): copy it from the main
   checkout, or Gradle can't find the Android SDK.
4. **Work in the open:** test first on real data (rule 2), the docs in the same change (rule 8), small commits, **pushed as you go**.
5. **Done:** open the pull request (say what was checked and what wasn't: on a phone, in CI) and merge it when CI is green, then
   carry on with the next piece of work (the maintainer's standing steer, Jan 2027). GitHub deletes the merged branch; remove the
   worktree and the local branch. Releases are cut from `main` (rule 6), and only when the maintainer asks.

## Things that have bitten before, or nearly did

- **Sensor to screen mapping.** The two landscape directions map the rotation sensor to the screen differently; it was wrong once and the world
  showed upside down. It is in `rememberWorldView`; the pose log's `VIEW` lines show the numbers. The pan direction is still unconfirmed on a device.
- **Display rotation changes** (landscape one way to the other) may not change the Compose configuration, so `CameraPreview` watches the display itself (handled; never seen to fail on a device).
- **Moving a composable between two call sites rebuilds it.** A camera drawn in one place until it faded and in another after it restarted the camera.
- **`PlankTolerances` comments are the record** of what each number was tuned on. The thigh-line limit (150°) separates a plank (150-180°) from knees-down (108-144°).
- **Paparazzi cannot run animations, dialogs, the camera or the sensors**: see [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md#screenshot-tests-app).
- **Reminders** use `AlarmManager`, not WorkManager (which delivered late). They are **on by default** (the permission is asked for once, on first launch; refusing it turns them off).

## Where things are

| | |
|---|---|
| Form rules, thresholds | `android/core/.../PlankPose.kt`, `PlankTracker.kt` |
| Session logic | `android/ui/.../CoachController.kt` (Android's `CoachViewModel` only owns it) |
| Screens, scene, HUD | `android/ui/.../SessionScreen.kt`, `FieldWorld.kt`, `PoseScene.kt`, `CameraControls.kt`, `Hud.kt` |
| What the screens need from the phone | `android/ui/.../Platform.kt` (+ `androidMain`, `iosMain`), `AuraFarmApp.kt` (`AppHost`) |
| iOS camera and pose | `ios/AuraFarm/PoseCamera.swift`; the rest of iOS is `android/ui/src/iosMain` |
| The 3D character (issue #14) | `core/Rig.kt`, `core/CharacterRig.kt`; `ui/CharacterPlayer.kt` (+ `androidMain`, `iosMain`), `ios/AuraFarm/CharacterView.mm`; [docs/CHARACTERS.md](docs/CHARACTERS.md) |
| The card | `core/PlankCard.kt`, `ui/PlankCard.kt` |
| Formats | `core/PlankRecording.kt`, `Backup.kt`, `Zip.kt`, `SessionLog.kt`, `PoseLog.kt` |
| Licence | Code: Apache-2.0 ([LICENSE](LICENSE), [NOTICE](NOTICE)). Content (art, sounds, models, characters, store items): separately licensed, not open ([CONTENT.md](CONTENT.md)); new content goes in the private assets repository |
| Roadmap and open decisions | [docs/ROADMAP.md](docs/ROADMAP.md) |
| What to check on a phone | [docs/DEVICE-CHECKLIST.md](docs/DEVICE-CHECKLIST.md) |
