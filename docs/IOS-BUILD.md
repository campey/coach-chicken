# The iPhone build

How the iPhone app is built, tested and shipped, what it took to get it working (so nobody has to rediscover it), and how to
upload a test build to TestFlight from a branch. Background: issue [#7](https://github.com/campey/coach-chicken/issues/7). For the
code's layout see [ARCHITECTURE.md](ARCHITECTURE.md#android-and-iphone); for building on a Mac, [DEVELOPMENT.md](DEVELOPMENT.md#the-iphone-app);
for the one-time Apple setup, [RELEASING.md](RELEASING.md#the-iphone-app-testflight).

## The shape of it

```
android/core   Kotlin Multiplatform    rules, formats, backup zip                  -> JVM (Android) + iosArm64 / iosSimulatorArm64
android/ui     Compose Multiplatform   every screen, the session, storage          -> Android library + the AuraFarmUI framework (static)
ios/           Swift + XcodeGen        a thin host, the camera + MediaPipe for iOS  -> AuraFarm.app (bundle ID ws.labs.aurafarm, iOS 16+)
```

- **Kotlin builds the framework, Xcode builds the app.** The Xcode project's first build phase runs
  `gradle :ui:embedAndSignAppleFrameworkForXcode`, which builds `AuraFarmUI` for whatever Xcode is building (simulator or device, Debug
  or Release) into `android/ui/build/xcode-frameworks/<configuration>/<sdk>/`. Xcode links it from there.
- **The Xcode project is generated**, not committed: `ios/project.yml` (XcodeGen) describes it. The sounds (`res/raw/*.wav`) and the pose
  models are taken straight from the Android app, so both apps ship the same files: heavy, the detector (run on the GPU), which the
  Android build downloads and checksums (`gradle -p android :app:downloadPoseModels` before `xcodegen generate`; CI does), and lite
  (`assets/pose_landmarker_lite.task`), the fallback where the GPU can't run heavy.
- **MediaPipe for iOS comes from CocoaPods** (`ios/Podfile`, `MediaPipeTasksVision`). `pod install` makes `AuraFarm.xcworkspace`, which is
  what gets built.
- **Filament comes from CocoaPods too** (`Filament/gltfio_core`), for the 3D character (issue #14): `ios/AuraFarm/CharacterView.mm`
  (ObjC++, Metal) draws it, `CharacterStage.swift` hands it to the shared code. **The character itself** (`character.glb`, `rig.txt`,
  `character.json`) is copied into the app by the last build phase from `AURA_FARM_CHARACTER_DIR`, by default the private assets
  repository checked out next to this one; without it the build stops and says where to get one ([CHARACTERS.md](CHARACTERS.md)).
- **The app icon** is rendered from the Android icon layers (`IosIconTest`, then `tools/make_ios_icon.py`): 1024 px, no alpha channel.

## The pipeline

| When | Workflow | What it does |
|---|---|---|
| Every pull request | `ci.yml`, *Core tests (JVM)* | `:core:test`, `:ui:testDebugUnitTest`, and the **common-metadata compile** (below) |
| Every pull request | `ci.yml`, *iOS (core tests on the simulator, shared UI build)* | the shared tests on the iOS simulator; `ui` compiled for iOS |
| Every pull request | `ci.yml`, *iOS app* | XcodeGen, `pod install`, then **`AppTourUITests`** (`ios/AuraFarmUITests`) on the simulator: it taps through every screen with the buttons (home, a session, an early stop, the menu, the lore page, a full 60 s plank, the win beat, the card, home with today's egg) and screenshots each (artifact `ios-tour-screenshots`; each one also shrunk into the log between `SHOT-BEGIN <name>` and `SHOT-END`). The app is launched with `-uitest`, which keeps Compose's accessibility tree in sync so the test can find the buttons by their labels. |
| A release (`RELEASE` changes on `main`), or by hand | `ios-testflight.yml` | archive, sign for the App Store, upload to TestFlight, then add the build to the external tester groups and submit it for beta review (`tools/testflight_distribute.py`; by hand with `distribute_only` it does only that last part, for a build already uploaded) |

**The 3D character in CI**: the *iOS app* job, TestFlight and the Android release check out `campey/aura-farm-assets` (its `built/`
folder only) with the **`AURA_FARM_ASSETS_KEY`** secret, a read-only deploy key; without it they stop and say so. See
[CHARACTERS.md](CHARACTERS.md#ci).

**TestFlight signing** is Xcode's automatic signing through an App Store Connect API key (`-allowProvisioningUpdates` with
`-authenticationKeyPath/ID/IssuerID`): Xcode creates the distribution certificate and profile in Apple's cloud, so no certificates or
profiles are stored anywhere. The version is the `RELEASE` tag without the `v`; the build number is the workflow's run number. Without the
four secrets the workflow says so and stops.

## Working without a Mac

The cloud sessions this project is often worked from are Linux, and Kotlin 2.0 can't build iOS targets on Linux. So:

- **`gradle :core:compileCommonMainKotlinMetadata :ui:compileCommonMainKotlinMetadata`** compiles the shared code against the pure Kotlin
  standard library. It fails on any `java.*` or Android call in `commonMain`, which the Android build can't catch (it sees the JVM). Run it
  before pushing. (It was proved by planting a `Math.PI`: it failed, as it should.)
- Everything else iOS is found out in CI. Push, then read the failing job's log:
  `gh api repos/campey/coach-chicken/actions/jobs/<job id>/logs`. The iOS jobs take 5 to 10 minutes, plus however long GitHub queues them.

## What it took (the gotchas, in the order they bit)

1. **`macos-14` is retired.** The runner image is no longer supported; use `macos-latest`.
2. **Maven Central rate-limits CI** (HTTP 429). Gradle fetches from Google's mirror of Maven Central first (`settings.gradle.kts`).
3. **`java.lang.Math` in shared code.** `Math.toDegrees/pow/floor/floorDiv` compile for Android but not iOS. Use `kotlin.math`; for degrees,
   multiply by `180.0 / PI`, the same constant Java uses, so Android's numbers don't change.
4. **Objective-C categories are extensions in Kotlin/Native** and need their own import: `popoverPresentationController`,
   `setNeedsUpdateOfSupportedInterfaceOrientations`, `NSData.dataWithContentsOfURL`. "Unresolved reference" on a UIKit/Foundation member
   usually means a missing `import platform.UIKit.<member>`.
5. **Interop needs opt-ins.** `ui/build.gradle.kts` opts every `ios*` source set into `ExperimentalForeignApi` and `BetaInteropApi`.
6. **Compose resources copy fails under Xcode** (`syncComposeResourcesForIos`: "no value available"). The app has no Compose resources
   (the chicken is generated code, `ChickenArt.kt`), so the task is switched off.
7. **No Intel simulator slice.** A "generic simulator" build compiles x86_64 too, and the framework is Apple-silicon only, so Swift can't
   import it. `project.yml` excludes x86_64 for the simulator.
8. **Keep CocoaPods' search paths.** `FRAMEWORK_SEARCH_PATHS` must start with `$(inherited)`, or MediaPipe disappears from the Swift build.
9. **Name clash in Swift.** MediaPipe has its own `Landmark`; Kotlin exports the shared one as **`CoreLandmark`** (module prefix).
10. **macOS runner capacity.** Twice GitHub cancelled the iOS jobs before they started ("not acquired by Runner... capacity constraints").
    That isn't a code failure: rerun the failed jobs (`gh api -X POST repos/campey/coach-chicken/actions/runs/<run id>/rerun-failed-jobs`).
11. **CI hid Xcode's errors** behind `| tail -40`. The build log is saved, and on failure its `error:` lines are printed.
12. **The API key secret's format.** The first upload failed with `keyPathInvalid`: the secret held the `.p8`'s text and the workflow
    base64-decoded it into garbage. It now accepts either form and checks the key with `openssl` before using it.
13. **"Cloud signing permission error" / "No profiles for 'ws.labs.aurafarm'"** at the upload step: the API key's role can't create the
    cloud-managed distribution certificate. Only an **Admin** key can, and a key's role can't be changed: create a new Admin key and
    update `APP_STORE_CONNECT_KEY_ID` and `APP_STORE_CONNECT_API_KEY`.
14. **The detector's frames sideways** (a tester, Dec 2026): a person standing was graded as planking and the skeleton was drawn
    lying down outside the picture. `PoseCamera` turned its frames to the screen's orientation once, when the camera started, and
    the screen only turns to landscape just after: the preview followed (it re-checks at every layout), the detector stayed in
    portrait. The preview view now tells the camera the orientation at every layout and the frames turn with it.

15. **"Your team has no devices from which to generate a provisioning profile"** at the archive (the v0.8.0 release, Xcode 26.6 on
    the runner): automatic signing at the archive wanted a development profile, which Apple only makes for a team with a registered
    device. The archive is now unsigned (`CODE_SIGNING_ALLOWED=NO`) and the export signs it for the App Store, which needs no device.
    Behind it was a second bug: the archive step didn't have `AURA_FARM_CHARACTER_DIR` (it was on the API key step), so the build
    couldn't find the 3D character. Both fixed; 0.8.0 (9) uploaded from a branch trial.

Also worth knowing:
- **The orientation lock**: the shared UI sets `OrientationLock.mask` and asks the scene to rotate; the Swift app delegate returns
  `OrientationLock.shared.maskBits` from `supportedInterfaceOrientationsFor`. Info.plist must list all three orientations.
- **Motion steering** reads "up" from gravity, and checks the CoreMotion attitude matrix's convention against gravity at run time instead of
  assuming it (the Android version once showed the world upside down). It logs `VIEW ios` lines in the pose log.

## Uploading a test build from a branch

The TestFlight workflow normally runs only from `main` (a release), and GitHub only shows *Run workflow* for workflows that are on `main`.
To try an upload from a branch before merging (as for #7):

1. **Add your branch to the existing trigger** in `.github/workflows/ios-testflight.yml`, and the workflow file to its paths, so the
   push that makes this change starts the upload:

   ```yaml
   on:
     push:
       # TEMPORARY: a trial upload from the branch; remove both additions once it has worked
       branches: [main, your-branch-name]
       paths: ["RELEASE", ".github/workflows/ios-testflight.yml"]
     workflow_dispatch:
   ```

   Edit the one `push:` that is there; **don't add a second `push:` key**. YAML parsers on your machine accept the duplicate (the last
   one wins), but GitHub rejects the whole file: the run then shows the file's path as its name, fails at once, and fires on every push.
   (That happened the first time.)

2. **Commit and push** that change. The push itself changes the workflow file, so the upload starts. It builds the version in `RELEASE` on
   your branch with the next run number as the build number. (Only the workflow file needs to change; never edit `RELEASE` on a branch,
   rule 6.)
3. **Watch it** in Actions, *iOS TestFlight*. To run it again, change the workflow file again (a comment will do).
4. **When it has worked, remove the trigger** in a new commit, before the pull request is merged: `main` should only upload on a release.
5. In App Store Connect: Aura Farm, TestFlight. After Apple's processing (usually 5 to 15 minutes) add yourself as an internal tester,
   then install the **TestFlight** app on the iPhone and accept the invitation.

A branch upload is a real TestFlight build: it counts against nothing, but testers will see it. Expire it in App Store Connect if it
shouldn't be installed.

## What hasn't been seen yet

As of the first green build (PR #8): the app launches on the simulator to the home screen. Not yet seen on a real iPhone: the camera and
pose detection, motion steering, sounds, reminders, backup and restore. The checklist is [DEVICE-CHECKLIST.md, section 9](DEVICE-CHECKLIST.md).
The first TestFlight upload (0.7.0, build 6) was made from the branch on 2026-12-03, after fixing the key's format (gotcha 12) and its role (gotcha 13). Apple warned that from April 2027 uploads need the iOS 27 SDK (Xcode 27); CI takes the runner's newest Xcode, so that should follow on its own.
