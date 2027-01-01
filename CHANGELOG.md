# Changelog

What changed in each release, newest first. The full text of each release, as it appears on the GitHub release page, is in
[docs/release-notes/](docs/release-notes/). The format follows [Keep a Changelog](https://keepachangelog.com/). Versions follow
`MAJOR.MINOR.PATCH`; see [docs/RELEASING.md](docs/RELEASING.md).

## [Unreleased]

## [0.9.4] - 2027-01-01

### Changed
- **The 3D body stays on the floor** (with the heavy pose model, the default): its limbs are fitted to what the camera saw, with the
  elbows or hands and the feet or knees on one floor. With the feet past the picture's edge they no longer float (6 cm typical, up
  to 22 cm, on a real log; now under 1 cm), and one elbow no longer hovers. Measured on two real planks replayed in the tests.
- **The roadmap plans the road to 1.0** ([docs/ROADMAP.md](docs/ROADMAP.md)) in releases: 0.10 the engine (a 3D body people trust,
  iPhone debug pictures), 0.11 push-ups, 0.12 polish (sharing the card), 0.13 the stores and privacy, 0.14 a league (planks this week, at
  most 3 a day), 0.15 Coach Chicken (real squeaks, the 3D chicken), 0.16 the Battle Pass and the store, then 1.0 (with the website at aurafarm.af, built up from 0.13).

### Added
- **A licence.** The code is open source under the Apache License 2.0 ([LICENSE](LICENSE), [NOTICE](NOTICE)). The app's content
  (art, characters, skins, scenes, sounds, models and store items) is licensed separately and is not open source
  ([CONTENT.md](CONTENT.md)); the name "Aura Farm", the rubber chicken and the icon are trademarks ([TRADEMARKS.md](TRADEMARKS.md)).

## [0.9.3] - 2026-12-31

### Fixed
- **A plank's card replays it even when the detector was unsure of parts of you.** The card dropped every point rated under 0.3, so
  a tester whose far arm was hidden and knees past the picture's edge got a card with no skeleton and an empty hip chart, though the
  session had drawn him (replayed, 20 of 242 frames could be posed; with every point kept, all 242). Planks now keep every point as the session saw it and the card replays them through the session's own 3D
  drawing, with the same detector's limits.
- The hip chart shows a reading with none either side as a dot, and says "Knees out of frame" when the hip mostly couldn't be measured.
- With the heavy model, the hip line and the live bones count leg points from heavy's own limit, as the grading does.

### Changed
- **The 3D character's feet turn as yours do.** Each foot was aimed ankle to toe and its roll was left to the shin, so in a forearm
  plank the feet were drawn 27-51 degrees rolled, the near one twisted onto its side. The heels the detector sees now turn each
  foot (0 degrees off on the same plank, replayed); a heel that is unsure or past the picture's edge is left out.
- The pose log (Save pose log) records all 33 of the detector's points, hands and heels included (v4), to tune the 3D character's feet.
- **The card no longer replays in 2D.** Planks from before 3D points were kept (before 0.7.0-3d.8) show their chart and stats with no
  replay. Plank files are now version 3 (docs/DATA.md), keeping all 33 of the detector's points; older files still load.

## [0.9.2] - 2026-12-22

### Fixed
- **The 3D view no longer turns to the side for a whole plank on some phones.** On a tester's Android phone it went 60° to one
  side as the plank started and stayed there, so only the skeleton's limbs showed: the first rotation sensor reading was taken as
  straight ahead, and it was wrong. Now the sensor starts when the camera opens, straight ahead is taken once its readings hold
  steady, and the view slowly comes back to centre if it is ever off ([#31](https://github.com/campey/coach-chicken/issues/31)).

## [0.9.1] - 2026-12-18

### Fixed
- **The Android app now carries the heavy pose model.** The v0.9.0 APK was built without it, so it quietly fell back to the
  lite model on the CPU (the iPhone build was not affected). The release build now refuses to publish an APK without it.

## [0.9.0] - 2026-12-18

### Added
- **Options behind a cog** on the session's start screen (release builds too, while the app is in beta), each explained: the
  pose model, where it runs, saving each run's pose log when it ends, and debug pictures (zipped with that log, so only with it).
  Both are off by default in a release. They are remembered.
- **The form dots show how sure the detector is**: a faint disc behind each dot grows as the detector is less sure of that
  point, so a guessed knee shows as a wide halo instead of disappearing.
- **The pose detector's model can be picked** (Heavy, Lite; Full in a debug build), in the session's options, to compare them on
  the phone. The pose log (format v3) names the model and gives each frame the detector's time in ms (`det_ms`), and the debug zip
  keeps a camera frame about every 2 s of a plank, named by the log's clock, to test detectors on afterwards. Another option runs the
  detector on the CPU instead of the GPU, logged as `delegate=`.

### Changed
- **The plank session has no record button**: the camera starts the plank when it finds you, so the record button's ring with a
  red "Scanning…" spinner sits in its place. The Pose mode keeps the record button.
- **The home screen stays upright** when the phone is turned.
- **A sharper pose detector**: MediaPipe's heavy model, run on the phone's graphics chip (GPU), instead of the lite one.
  On a test phone it took 35-37 ms a frame and held the joints steadier and the 3D skeleton truer (forearms of matching length).
  Phones whose GPU can't run it fall back to the lite model, and the APK is about 30 MB larger. Heavy is less sure of legs it
  places as well, so its knees and ankles are used from a confidence of 0.1 (lite's 0.3). The iPhone runs heavy on the
  GPU too, with the same fallback.
- **Hips on the floor no longer count** (issue #26): the hips may extend (sag) at most 16° from straight (15° for a perfect
  plank). Flexion (a pike) stays as tolerant as before, so a plank with the hips a little high still counts. A knee plank counts too (see plank types).
- **The 3D player moves as you do**: the floor is found once as the plank settles, then your body is drawn as the
  detector sees it: a sag bends at the hips and the feet stay down, where before the legs were redrawn straight and the feet floated.
- **A straight body is no longer failed for reading a little low in 3D**: the hips' height fails a plank only alongside some
  sag at the hip (6°), or with the legs out of the picture.
- **The hips must stay up off the floor** (issue #26): once the hold starts, the body is also measured in 3D, the right way up
  from the phone's gravity, and hips lower than 0.62 of the shoulders' height end the plank. It catches shallow drops the angle
  lets through and works with the legs out of the picture.
- **The hip is described as a clinician would:** 0° straight, flexion +, extension −, instead of an angle out of 180°. The card's
  graph shows hip flexion, flexion up and extension down, with the perfect and OK bands; plank recordings store it (format v2;
  older v1 recordings convert as they load, so every past plank still opens).
- **A raised leg shows in 3D at once** (issue #26): the skeleton used to hold both feet on the floor while the plank was good,
  so a lifted leg only appeared once the grade dropped. A foot more than 0.25 m above the other is now left up.
- **The 3D skeleton follows you more closely in a plank** (issue #26): the ground is found in the plank's first second and then
  held, so the feet are drawn where the camera sees them and even a small lift shows at once, instead of being put back on the
  floor every frame. The forearms still rest on the floor, and so do feet the picture shows down (the camera's depth floated them).
- **The 3D head turns, tilts and nods with yours**, from the camera's face points (nose and ears), and the neck now carries it up
  to where your head is; before, it only pointed along the neck, and the character's own forward-leaning neck hung it by the fists. The pose log now also records the face's 3D points.
- **No more zooming out when a leg is lifted** (issue #26): the 3D camera backed off as far as it goes whenever the body
  overflowed the view in a certain way, which a lifted leg set off; it now backs off only as far as it needs to.
- **A Pose mode next to Plank**: pick it in the mode strip (tap PLANK or POSE), tap the red button, and the 3D skeleton follows
  you for a minute with nothing judged: no goal zone, no plank floor, nothing saved and no streak. For trying out moves.
- **Debug pictures save the camera's own frame** with each debug screenshot (1, 10, 30 and 60 s into a plank, and the moments a plank
  is warned and pauses), and when the plank or pose session ends save them all with the pose log as one zip in Downloads/Aura
  Farm, out of the gallery. **Save log** now only saves the file (no clipboard copy).
- **Lying flat no longer counts** (folded arms under the head), and a knee or high plank's naturally lower hips no longer warn. A
  knee plank with the shins nearly flat no longer flickers to a sagging full plank and warns. When the
  plank type changes mid-plank, the green zone moves to where the hips now are.
- **Plank types** (issue #26): forearm, high (arms straight) and knee planks are all planks, told apart from the picture and
  written to the pose log's new `type` column. A knee plank's body line now runs to the knee, so lifted shins no longer read as
  sagging hips. In a high plank the 3D character rests on its hands, arms straight; in a knee plank, on its knees.
- **The pose log is raw data** (format v2, named in its first line): the joints, their visibility and presence, the 3D points, and
  what the app decided (grade, plank signal, aura, green zone). The measures worked out from the joints (`side`, `lower`,
  `body_deg`, `hip_deg`, `knee_deg`, `elbow_drop`, `elbow_off`, `min_vis`, `min_pres`) are gone: they went stale when a rule
  changed, and a replay works them out.

## [0.8.0] - 2026-12-06

### Added
- **An iPhone app** (issue #7), through TestFlight: the same app as on Android, from the same code. The screens, the session,
  the form rules, the card, the calendar, reminders, and backup and restore are shared Kotlin (Compose Multiplatform); the iPhone
  camera, pose detection (MediaPipe for iOS, the same model) and motion steering are native. Bundle ID `ws.labs.aurafarm`, iOS 16+.
- Backups are read and written by the app's own small zip code on both phones. Every backup Android ever wrote still restores.

- **The player is a rigged 3D skeleton** (issue #14): the free Stylized Skeleton by Hotstrike Studio, posed from the pose detector's
  3D points, levelled by the phone's gravity, and drawn by Filament over you in the picture, gold for a perfect plank as before.
  The win beat and the card still use the 2D bones for now.

### Changed
- The 3D view marks the phone camera's frame with pale corners on a plane through the player, to see what the camera sees
  once the view has drifted and pulled back (a development aid).
- The "A chicken?" page shows the app's version at the bottom.
- iPhone: the pose detector's frames turn with the screen. They were set once, before the screen had turned to landscape, so the
  detector saw the picture sideways: standing up was graded as a plank and the skeleton was drawn outside the picture.
- **The pose log is saved as a file** (**Save log**, **Save pose log**): a `.txt` in Downloads/Aura Farm named with the version
  and time, to attach instead of pasting. It still goes on the clipboard too.
- The field follows the phone's turns from the gyroscope alone (the game rotation vector): the compass-corrected reading jumped
  32° just after a plank started with the phone lying still, and the view swung the player off the side of the screen.
- **The 3D character** (issue #14): it lays a soft shadow on the floor under itself, instead of the flat
  band that made it look as if it floated; plank fists rest on their little-finger side; both feet go down when one is barely
  seen. Planks now keep the detector's 3D points, and their cards replay with the 3D character; older planks replay in 2D.
- **A 3D farm** (issue #14): the character lies on 3D grass seen through the phone's own lens, with a fence, barns, silos,
  windmills and a treeline behind (Quaternius's CC0 packs); the painted field is now only the sky behind it.
- The plank clock holds while the form is lost, and time away from a plank you come back from no longer counts towards the 60 s.
- In the field the 3D camera pulls back to show the whole player, head to feet, as it starts to drift.
- In the 3D view the form dots sit on the skeleton's joints and the goal zone moves with it; the 3D camera follows twice as fast.
- Losing track of the player (out of view, or the detector glitching) fades back to the camera's picture and pauses the plank as
  when the form is lost, until they are found again. The goal zone and form dots show over the 3D view again.
- Debug builds save screenshots at 1, 10, 30 and 60 s into a plank (Pictures/Aura Farm debug).
- The 3D farm holds still: the camera is steadied and the ground held under a plank (it bounced), and turning the phone turns the 3D
  camera instead of sliding the view (which showed a panel down the left).
- The 3D character no longer levitates in a plank: its drawn feet, elbows and fists are settled onto the ground (they were seated
  on an approximation of the skeleton, and the drawn one floated: feet 4.5 cm up, the back elbow 8 cm).
- **Streak milestones** (issue #20): day one starts your streak, and Fibonacci-ish days, every tenth day and days with number lore
  (un dos tres, sweet sixteen, the answer, Nelson...) get a big gold shout-out on the home screen. A 0 is now an egg: "Zero: l'œuf,
  the egg. Do a plank today to hatch a new streak!" instead of inviting you to extend a streak of 0 (issue #17).
- Under the hood: `core` is Kotlin Multiplatform, and the screens moved to a shared `ui` module. Android looks and behaves the same
  (the screenshot tests are pixel-identical).
- The pose log's `VIEW` lines always use decimal points (they followed the phone's language) and include how far the phone leans
  back; the pose detector's 3D positions are now read too, for the coming 3D character (issue #14).

## [0.7.0] - 2026-12-02

A resume window for interrupted planks, reminders on by default, a new home menu.

### Added
- **A resume window.** A plank that hasn't reached 60 s no longer ends the moment the 3 s grace runs out: it pauses for 5 s, and if you get back into position it carries on, clock and all. It was added after a cat walked in front of the camera mid-plank and ended it.
- The pose log has a `min_pres` column: MediaPipe's presence score for the judged joints, logged as evidence for telling "something is in the way" from "you got up".
- Project documentation: architecture, data formats, design and form rules, development, releasing, a device checklist and a roadmap.

### Changed
- **The home menu is in the game HUD style** (navy panel, cyan edge, bold italic capitals) with an icon beside every item: clipboard, bell, upload, download, the chicken, and a speech bubble. It was the plain system menu.
- **Reminders are on by default.** The first time the app opens it asks for the notification permission (once); say no and they turn off, and you can turn them on later from the menu. They were off until turned on in 0.6.0.
- **The picture in a reminder notification** is the chicken's head on purple, in a circle. The full-length chicken was being cropped by the notification shade.
- **Reminder notifications are taken down as soon as a plank counts** (you reach 60 s), instead of lingering on the lock screen all day.
- The README describes Aura Farm, not the Python prototype (which moved to `docs/PROTOTYPE.md`).
- Local builds default to version 0.7.0 / code 700, so they install over the released app.
- Build-error logs and a bytecode cache that had been committed are no longer tracked.
- `tools/make_icon.py` generates the launcher icon (and `tools/make_mascot.py` no longer overwrites it).

## [0.6.0] - 2026-11-19

The app is now **Aura Farm**, with a new session, a smarter form check and a new look. The rubber chicken is still the coach.

### Added
- **A new session.** The screen turns landscape on its own. The camera is a viewfinder pinned to the left with green corner marks on
  the frame, a faint blue ghost skeleton to get into, and camera-app controls on the right (a red record button, flip, close and a mode strip).
- **A scene.** When the plank starts, the camera zooms away and you are a gold skeleton in a field with a barn, standing on the ground,
  steered by the phone's orientation, centred on screen. Only a red timer and a stop button stay on screen.
- **A win beat**: a golden egg, a victory banner, then the screen turns portrait for the card. The card shows the scene the plank
  happened in, and each plank remembers its location.
- **Form dots** (shoulder, hip, knee, joined by a line) and a **thigh-line check**: all fours and knees-on-the-floor planks no longer count.
- **Daily reminders** at 6:00, 13:00 and a 21:00 streak saver, delivered by the system alarm so they arrive without opening the app. Off until you turn them on.
- **Back up and restore** of every plank and replay, through the menu.
- **A game-style look** for the home and streak screens, the win beat and the done screen: slanted tiles, bold italic type, a navy backdrop.
- A new **icon**: a white, slanted AF with an aura glow and sparkles over a barn silhouette.
- Pose log: a `knee_deg` column, `VIEW` lines (sensor and scene values), `CAMERA_BOUND` lines, and room for 1000 lines.

### Changed
- **New name, new package: Aura Farm, `com.aurafarm`.** It installs *next to* Coach Chicken. Back up in the old app, restore in the new one, then uninstall the old one. See the release notes.
- The release APK is `aura-farm-vX.Y.Z.apk`, and the version code now comes from the version (`0.6.0` is 600).
- The session is landscape-only while the camera is on.

### Known issues
- Which way the scene pans when you turn the phone has not been confirmed on a device.
- The 150° thigh-line limit is tuned on three runs of one person.
- A portrait session from a distance has not been tested.
- The `y p r` debug numbers still show on the session screen.
- The app holds the Internet permission, merged in from the MediaPipe library's telemetry component (our own code makes no network requests). Not yet audited; removal is on the roadmap.

## [0.5.0] - 2026-11-04

### Added
- **A plank card** for every plank: a replay you can scrub, the form at each moment, and a hip-angle graph, with a 3D skeleton whose skull is placed from
  the measured ears and nose. Shown on a new done screen (the card, Share and a big Done) and from the calendar, where several planks in a day swipe up and down.
- **A streak screen** in the style of a language-learning app: a big streak number, a call to action or an affirmation, then the calendar, which fits as many weeks as the screen allows.
- A title bar with a menu: **Copy pose log**, **A chicken?** (the mascot's lore, with a link to *The Secret of Monkey Island*) and **Log an issue**.
- Headless screenshot tests of the main screens.

### Known issues
- The APK's version code is 3 (a release-workflow quirk), below the 0.4.x test builds, so it will not install over them. Fixed in 0.6.0.

## [0.3.0] - 2026-11-03

The first Android release, named **Coach Chicken**.

### Added
- A plank timer that clucks: a quiet cluck throughout, a loud one every 10 seconds and a squawk at 60 seconds.
- A calendar with a golden egg ring on each day with a completed plank.
- **Camera mode**: on-device pose detection (MediaPipe) that starts and ends the plank by itself, with a 3-second grace and a building *bwaaak* if your form slips.
- The skeleton drawn as hand-inked bones, gold when the form is perfect, yellow when it is within tolerance and grey when it is not a plank; a gold aura and sparkles that build as you hold; a green goal zone for your hips.
- The pose log (**Copy log**) for tuning the form checks.
- The rubber-chicken mascot.
