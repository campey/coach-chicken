# Aura Farm

<img src="docs/images/icon.png" alt="The Aura Farm icon: a white AF over a barn silhouette, with a gold glow and sparkles" width="320" align="right">

An Android and iPhone app that makes a daily plank fun. Prop your phone side-on, get into a plank, and it watches you: it
draws you as a 3D skeleton on a farm that moves as you move, turns it gold and gives you a golden aura for good form, and a
rubber chicken, your coach, clucks at you while you hold. A 60 second plank earns the day a golden egg on your streak calendar.

Everything runs on the phone. Pose detection (MediaPipe Pose) is on-device, the camera picture is not stored or sent by the app's own code,
and there are no accounts. (One honest caveat about the Internet permission is in [docs/DESIGN.md](docs/DESIGN.md#privacy).)

*(Aura Farm was called Coach Chicken until v0.6.0. The chicken is still the coach, and the repository keeps its old name.)*

<img src="docs/images/session-3d-plank.png" alt="Mid-plank: a gold 3D skeleton in a forearm plank on a low-poly farm, the timer at 0:50, the form zone and dots over its shoulder, hip and knee" width="720">

| Home | Getting ready | The plank card |
|---|---|---|
| <img src="docs/images/home.png" width="220"> | <img src="docs/images/session-get-ready.png" width="360"> | <img src="docs/images/plank-card.png" width="220"> |

## Install

Download `aura-farm-vX.Y.Z.apk` from the [latest release](https://github.com/campey/coach-chicken/releases/latest) and open
it on an Android phone (8.0 or newer, 64-bit ARM). Android will ask you to allow installing from your browser or file manager.

**Coming from Coach Chicken (v0.5 and earlier)?** Aura Farm is a different app to Android (new package `com.aurafarm`), so it
installs *next to* the old one rather than over it. To bring your planks with you: in the old app open the menu and tap
**Back up data**, install Aura Farm, open its menu and tap **Restore data**, then uninstall the old app so you don't get
reminders twice. See [docs/RELEASING.md](docs/RELEASING.md#the-package-name-change) for the detail.

**iPhone (iOS 16 or newer):** through TestFlight. Install Apple's TestFlight app, then open the public beta link,
**https://testflight.apple.com/join/wnNdTvkX**, on the phone and tap Accept. *(The iPhone app is new; see issue #7.)*

## What it does

- **A session** switches the phone to landscape and shows the camera as a viewfinder with a ghost target skeleton to get into.
  Hold a plank for about a second and the timer starts by itself. Get up and it ends by itself.
- **Form checks** judge the side the camera sees best: a straight line from shoulder through hip and knee to ankle, forearms
  propped under the shoulders. Hips sagging, piking, or being on all fours or with your knees on the floor do not count.
- **You, as a 3D skeleton.** Once the plank starts, the camera picture fades into a farm and a rigged skeleton takes your
  place, posed from the detector's 3D points every frame: on the floor, levelled by the phone's gravity, the camera slowly
  drifting round it and pulled back to show all of you. The form zone and dots ride on its joints. (The win beat and the card
  still draw the 2D bones.)
- **Gold and aura.** Perfect form turns the skeleton gold and builds a glow and sparkles that grow the longer you hold it.
- **The chicken coaches**: a quiet cluck throughout, a loud one every 10 s, a squawk at 60 s, and a building *bwaaak* if your
  form slips for more than a second (you get 3 s to recover; before the minute is up, the plank then waits another 5 s for you, in case a cat walks past the camera).
- **A card for every plank**: a replay you can scrub, the form at each moment and a hip flexion graph, shown after the plank
  and from the calendar. You can share it as a picture.
- **A streak and a calendar** of golden eggs, with a word from the chicken on day one, at milestones, and to start again
  after a missed day, daily reminders (6:00, 13:00, and a 21:00 streak saver), and backup and restore
  of all of it.

More in [docs/DESIGN.md](docs/DESIGN.md).

## Documentation

| | |
|---|---|
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | How the code is laid out and how a frame travels from the camera to the screen |
| [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) | Building, testing, the headless screenshot tests, tuning the form checks from a pose log |
| [docs/DESIGN.md](docs/DESIGN.md) | The product, the rules the form checks use and why, the visual language, the brand |
| [docs/DATA.md](docs/DATA.md) | Every file format: plank recordings, session history, backups, the pose log |
| [docs/RELEASING.md](docs/RELEASING.md) | Cutting a release, signing, version numbers, the package name change |
| [docs/CHARACTERS.md](docs/CHARACTERS.md) | The 3D player: where the character assets live (privately), the conversion pipeline, driving the rig from the pose |
| [docs/IOS-BUILD.md](docs/IOS-BUILD.md) | The iPhone build: how it works, the CI pipeline, the gotchas, and uploading a TestFlight build from a branch |
| [docs/DEVICE-CHECKLIST.md](docs/DEVICE-CHECKLIST.md) | What the automated tests can't see, to check on a real phone before a release |
| [docs/ROADMAP.md](docs/ROADMAP.md) | What is planned, in what order, and the open decisions |
| [CHANGELOG.md](CHANGELOG.md) | What changed in each release, and [docs/release-notes/](docs/release-notes/) for the full notes |
| [docs/PROTOTYPE.md](docs/PROTOTYPE.md) | The original Python prototype (`coach.py`), kept for reference |
| [CLAUDE.md](CLAUDE.md) | Orientation for AI coding assistants working in this repository |

## Building it

**The 3D character's files are not in this repository** (their licences don't allow redistributing them). Building the app
needs them: download the free skeleton (and, optionally, the farm packs) and convert them as
[docs/CHARACTERS.md](docs/CHARACTERS.md) describes; the build stops with a pointer there if they're missing. The unit and
screenshot tests don't need them.

You need JDK 17 and the Android SDK (`ANDROID_HOME`, or `sdk.dir` in `android/local.properties`). There is no Gradle wrapper
in the repository: use Gradle 8.14.3 (that is what CI uses).

```
cd android
gradle :core:test :app:assembleDebug -PauraFarm.characterDir=<converted skeleton>   # tests, then the debug APK
```

The app is arm64 only (MediaPipe's native libraries are large), so it will not run on an x86 emulator. See
[docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) for the screenshot tests, which render the screens without a phone or emulator.

**The iPhone app** needs a Mac with Xcode, [XcodeGen](https://github.com/yonaskolb/XcodeGen) and CocoaPods:

```
cd ios && xcodegen generate && pod install && open AuraFarm.xcworkspace
```

Xcode's build runs Gradle to build the shared Kotlin framework first. See [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md#the-iphone-app).

## Contributing

Issues and ideas are welcome on the [issue tracker](https://github.com/campey/coach-chicken/issues). Start with
[docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## Licence

The **code** is open source under the [Apache License 2.0](LICENSE). The app's **content** (art, characters, skins, scenes,
sounds, models and store items) is licensed separately and is not open source: see [CONTENT.md](CONTENT.md). "Aura Farm", the
rubber chicken and the app icon are trademarks ([TRADEMARKS.md](TRADEMARKS.md)), so a fork needs its own name and art.
Copyright 2023-2027 David Campey ([NOTICE](NOTICE)).

## Credits

The rubber chicken is inspired by the one with a pulley in the middle from *The Secret of Monkey Island*. The sounds are
synthesised placeholders (`tools/generate_sounds.py`). Pose detection is Google's
[MediaPipe Pose Landmarker](https://ai.google.dev/edge/mediapipe/solutions/vision/pose_landmarker) (the heavy model on the GPU on Android, the lite one on iPhone and as Android's fallback).
The player is the [Free Stylized Dark Fantasy Skeleton](https://hotstrikestudio.itch.io/free-stylized-skeleton/) by Hotstrike
Studio, and the farm is built from Quaternius's [Low Poly Farm Buildings](https://quaternius.itch.io/lowpoly-farm-buildings) and
[Ultimate Nature Pack](https://quaternius.com/packs/ultimatenature.html) (CC0), drawn with Google's
[Filament](https://github.com/google/filament).
