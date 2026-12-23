# Design

What Aura Farm is for, how a session feels, the rules behind the form checks (and the real data they come from), and the
visual and brand language. For how it is built, see [ARCHITECTURE.md](ARCHITECTURE.md).

## The product

A daily plank, made fun enough to actually do. The phone watches you plank from the side, tells you when your form is good with a
gold skeleton and an aura that builds, and counts the day once you hold it for a minute. A streak calendar of golden eggs gives you a reason to
come back tomorrow, and notifications nudge you to.

Principles, as they have shown up in decisions so far:

- **Privacy first.** Pose detection runs on the device, the camera picture is never stored, and the app's own code makes no network requests: nothing
  leaves the phone except what you share yourself (a picture of the card, a backup file). There is one caveat; see [Privacy](#privacy).
- **Generous to the person, strict about the shape.** The thresholds that decide "this still counts" are deliberately loose (a
  loose shirt, a phone propped at an angle, a legs-out-of-frame view); what is strict is the *shape* of the body.
- **Fun is a feature.** The chicken, the aura, the sparkles and the sounds are cheesy on purpose.
- **Tune from real data.** The form checks were tuned on real recordings of real planks, and those recordings are the tests.
- **Text files over opaque ones.** So that a pasted log can be analysed and a backup can be read.

## A session

1. **Home.** Always upright (it isn't laid out for landscape). The streak number (muted until today's plank is in, then gold), a call to action or an affirmation, and the calendar.
2. **Getting ready.** The screen turns landscape. The camera shows as a viewfinder pinned to the left with a ghost skeleton of the target
   position (about 20% opacity electric blue), a dashed frame and crosshair while no one is found, and green corner marks on the camera
   frame's edges. Camera-app controls sit in the strip on the right: flip camera, close, and a mode strip (the exercise: PLANK, or POSE,
   tapped to pick). In PLANK there is nothing to press: the record button's white ring with a red spinner inside and "Scanning…" under it, and the
   plank starts when the camera finds it. The ghost fades once a plank is seen. Hints speak up when something is wrong (head
   out of frame, feet out of frame). In POSE the red button starts a minute of free posing: the field comes in and the gold
   skeleton follows whatever you do, with nothing judged, no goal zone and no plank floor; it ends by itself and nothing is saved or
   counted for the streak. It is for trying moves out. A settings cog, bottom right, opens the
   session's options full screen (the settings on the left, each stepped with ‹ › arrows; the one in focus explained on the right with
   all its values; RESET and BACK in the bottom bar) (in release builds too, as the app is in beta), each explained: the pose model (Heavy, Lite; Full in a debug
   build; models a build can't run shown greyed out with why: "Debug build only", "iOS only"), where it runs (graphics chip or processor), saving each run's pose log when it ends, and debug pictures (screenshots and camera
   frames, zipped with that log, so only with it on; not on iPhone yet, issue #29). Both are off by default in a release, as they
   record the player. They are remembered
   (`options.txt`).
3. **The plank.** Hold a plank for about a second and the timer starts. The camera zooms away and fades, and you are left as a gold
   skeleton in a field, anchored to the ground and moving with the phone's orientation, in the middle of the screen. Only a red timer
   pill and a stop capsule stay on screen. The chicken clucks quietly throughout, loudly every 10 s, and squawks at 60 s. The timer then
   counts up in gold. Press stop, or get up.
4. **Ending.** A lapse has to last **3 s** to end the plank (the readings are low-pass filtered so single bad frames don't matter). About
   1 s into a lapse a long, building *bwaaaak* starts and the hint shows a countdown; get back into position and it cuts off. If the
   grace runs out, the plank ends back-dated to when you left it. 60 s or more counts and earns the egg; ending earlier is logged as incomplete and
   you stay in the session to try again.

   **Lapses don't count.** The clock holds through a lapse (from the last frame that was a plank) and the time of a lapse the plank
   comes back from is left out of the plank's time (`PlankTracker.countedMs`), so it never comes back as a jump. Why: two drops to the
   floor near the end of a plank (6 Dec, 1.4 s and 2 s, each under the grace) counted towards the 60 s. The elbow alone can't catch
   the drop sooner: the down frames read 0.11-0.17 torso lengths of elbow drop, and a loose sleeve on a steady plank reads 0.13.

   **The resume window.** A plank that has not reached 60 s does not end when the grace runs out: it **pauses** for **5 s**. The clock
   stops, the quiet cluck loop stops, and the hint says "Paused. Get back into plank to carry on" with a countdown. Get back into position
   and the plank carries on where the clock stopped (the time away doesn't count). Stay
   away and it ends, back-dated as above. Why: something in front of the camera garbles the pose in a way that looks just like getting up.
   A real run had a cat walk through for about 3.6 s while the plank was held; MediaPipe fitted a confident kneeling body through the cat
   (visibility 0.83-0.90, higher than during the good plank), and the 3 s grace ended the plank 50 ms before good frames came back
   (`core/src/commonTest/resources/cat_run.csv`). The model's confidence scores do not tell the two apart, so the app forgives instead of guessing.
   A plank past 60 s still ends after 3 s, so the win is not delayed.

   **Losing track.** When the player isn't tracked well enough to draw (`TrackingWatch`: no body; no shoulder and hip seen well
   inside the picture; or the detector glitching, the hips jumping more than 1.5 picture heights a second or the torso changing
   length by more than 35%), for **0.4 s**, the session fades back to the camera's picture (the viewfinder, with the 2D skeleton,
   dots and zone) and the plank is treated as lost (the grace and the resume window above apply). Found again for **0.8 s**, the
   field and the 3D player come back. Why: the phone's owner reaching over it to take a screenshot (6 Dec) was drawn as a giant
   through the 3D camera; a plank barely moves, so a jump like that is the detector, not the player. On the logs (4 and 6 Dec, the
   cat run) it never fires during a clean plank, only where no body was seen.
5. **The win.** A golden egg pops in the field and a banner slides in. Then the screen turns portrait and the plank card is shown, with Share
   and Done.

The camera permission can be refused: the session then works with buttons only. A session can also be used without the camera.

## What counts as a plank

The code is `core/PlankPose.kt`; all numbers are in `PlankTolerances`, with the evidence in comments. In words, for the side of the
body the camera sees best. Bends at the hip are given as a clinician would: 0° is straight, flexion is +, extension −.

| Check | Counts (OK) | Perfect | Why |
|---|---|---|---|
| **Hip flexion** (the bend at the hip, shoulder-hip-ankle, or to the knee if the ankle is out of frame, else not judged): 0° straight, flexion (hips up, a pike) +, extension (hips down, a sag) − | flexion up to +50°, extension down to −16° | +20° to −15° | Flexion: a real phone recording wobbled around +25° with dips to +50°. Extension: two planks filmed from low by the head let the hips down to the floor and carried on; on the forearms the shoulders are low, so hips on the floor read only −16° to −24°, while the good holds stayed within −15°. A tutorial video's plank reads +15° to +17° (a slight pike) and still counts: the same bend the other way, which an unsigned angle couldn't tell apart. More extension ends the plank as getting up does (issue #26). |
| **Thigh flexion** (shoulder-hip-**knee**: the thigh against the torso, the hip's own flexion) | within 30° either way | within 30° | The line to the ankle hid all fours and knees-down: the shin trails out behind, so that line stays long. A good plank reads 0-30° in three real runs; knees-down frames read 36-72°; all fours about +90°. A knee plank where the thigh continues the torso passes this check, and counts (see the plank types below). |
| **Arms propping** (the elbow's bend, shoulder-elbow-wrist in the picture) | at least 57° | at least 57° | Lying flat with the head on the hands (14 Dec, 77-88 s) graded OK: the elbows below the shoulders, the body straight, the hips 0.67-0.75 of the shoulders' height. The folded arms gave it away: 33-54°, where every plank frame of the eight 3D runs read 55 or more (almost all 60 and up). |
| **Knee clearance** (landscape pictures: the lower knee's height above the lowest elbow, wrist or toe, as a share of the torso's length) | measured, not judged | | Tells a knee plank apart (below). Landscape only: perspective lowers whatever is nearer the camera, and a portrait run filmed from the feet had a plank's knee below its elbows. Judged at 0.09 for a day, it cut a real plank's start and flipped near the limit while kneeling. |

**How sure of the legs.** A knee, ankle or toe inside the picture is used when the detector rates it at least 0.3 (lite), or 0.1
with heavy (Android's model since 26.26, `PlankTolerances.forDetector`). Heavy rates legs lower for the same accuracy: on 119 camera
frames its knees and ankles under 0.1 sat a median 0.07 torso lengths from lite's sure ones, those over 0.5 0.06. At 0.3, heavy's
legs were dropped in 43% of one run with the whole body in the picture, so a knee plank was judged on the torso alone and logged a
forearm plank (16 Dec 26.24). At 0.1, replayed: that run's knee planks (71-75 s) read as knee planks, knees down with the hips up
(79.5 s) stopped counting, as the photos show; the four other heavy runs barely changed.

**Plank types.** Forearm, high (arms straight, on the hands) and knee planks are all planks (issue #26), told apart in the picture
(`plankType`) and written to the pose log's `type` column:

- **High**: the elbow straight, at least 120° (shoulder-elbow-wrist, `HIGH_PLANK_ELBOW_DEG`). The 14 Dec demonstration's forearm
  plank read 74-86°, its high plank 152-167°.
- **Knee**: the knees on the floor: the knee clearance under 0.14 (`KNEES_DOWN_CLEARANCE`; kneeling read 0.03-0.13 on both 14 Dec
  runs, full planks 0.15 and up) and the knee bent, under 150° hip-knee-ankle (`KNEE_BENT_DEG`; kneeling a median 136-141, while a
  hip drop, whose knees come near the floor too, keeps the legs straight at 150-171). A knee plank's body line runs to the knee, its
  contact: to the lifted ankle its hips read sagging (45 frames of the demonstration's knee plank were NOT_PLANK that way).
- Both make **high-knee**; neither, **forearm**.
- The hip-height check (hips on the floor) is a forearm plank's: a knee plank's hips sit lower against its shoulders by nature (0.56
  in a good knee plank, 14 Dec), and so do a high plank's, up on straight arms. Good high planks read down to 0.45 over every log
  (a good one at 0.61 paused, 16 Dec 26.24), and every high-plank drop under that the hip angle already caught, so it applies to
  forearm planks only.
- Once the steady type is a knee plank, the knee may open to 160 (not 150) before the plank counts as a full one again: a knee
  plank with the shins nearly flat sits at about 150 and flickered across the limit, read in turn as kneeling (hips straight) and as
  a forearm plank sagging 15-19 to the ankle, and warned twice (17 Dec 26.26). Onto the toes the knee opens to 164-172, so that
  still ends it at once; a hip drop in a full plank never starts kneeling, so it is judged against 150 as before. Replayed: that knee
  plank's NOT_PLANK frames fell from 37 to 11, and 26.24's flat-shin knee plank stopped warning; no other log changed.
- The type is held steady for the session (`PlankTypeFilter`: a new type takes over after a second of it). When it changes
  mid-plank the green zone is found again where the hips now are: the 14 Dec high plank never got gold, its hips 1.3-2.1 zones
  above a zone locked in the forearm plank before it. The pose log marks it (`PLANK_TYPE high`).

The checks are the same for all of them. Replayed, the demonstration's knee plank no longer warns, and every earlier hip drop is
still caught. The 3D character rests on its forearms or, in a high plank, on its hands, and in a knee plank on its knees (docs/CHARACTERS.md).
| **Hip height** (in 3D: the hips' height above the floor as a share of the shoulders', the body levelled by the phone's gravity) | at least 0.62 | at least 0.62 | Only judged once the hold has started (that is when the phone's gravity is read) and when the detector gives 3D points. Replaying the two planks with the hips let down: hips on the floor read 0.50-0.62 in their first drops, good holds 0.67 and up. Later drops in one run read 0.64-0.69, which only the extension limit catches, so this adds to the angle checks rather than replacing them: it catches drops with only 15° of extension, and a sag with the legs out of the picture, which no angle can see (issue #26). With the legs measured it fails a plank only alongside at least 6° of sag at the hip: replayed over every 3D log, the height alone failed 160 frames, real drops at 9-16° of sag and straight bodies the 3D read a little low at -7° to +1° (the 17 Dec cat run, whose photos show good planks). 6° released 39 of those and no frame under 0.55. |
| **Body slope** (shoulder to lowest point, against the camera) | at most 28° | not used | It is measured against the camera's horizon, so a phone propped at a tilt reads a straight plank as 12-17°. Perfect is about shape, not tilt. |
| **Forearm propped** (elbow below the shoulder) | at least 0.10 of the torso | at least 0.20 | Tells a plank from lying flat (about 0.0). 0.30 was too strict: a moving sleeve dipped single frames to 0.20-0.29. |
| **Elbow under the shoulder** (sideways offset) | at most 0.9 | at most 0.45 | |
| **In the green zone** | not needed | hip inside it | See below. |

Visibility: a joint below 0.3 is ignored. A leg point *beyond* the frame edge is used only if MediaPipe is at least 0.5 sure and it
is within 0.4 of the edge: MediaPipe extrapolates where a limb must be, which was plausible but noisy on a real run. The picture's aspect ratio is always applied
before measuring an angle.

**The green goal zone.** Once a plank is seen, a corridor (half-width 0.25 of the torso) is locked along the straight line from
the shoulder to the lowest usable leg point (through the hip and on, if the legs are out of frame). It follows you while you settle
and freezes when the timer starts. For a perfect grade the judged hip must be inside it.

**The three form dots** on the skeleton are the shoulder, hip and knee of the judged side, joined by a line: green when the thigh
carries on from the torso, amber as it begins to bend, orange when it is bent as on all fours. Behind each dot a faint disc grows with the detector's doubt about
that point (7 dp when sure, up to 34 dp at none, `uncertaintyRadiusDp`), so a dot drawn from a guess shows it; the knee is drawn
down to the detector's own limit (0.1 with heavy), as the grading uses it.

**Things deliberately not done:** counting a plank by a minimum body slope for *perfect*; trusting the ankle alone for the leg
line; making the checks strict about a person's clothing.

### The aura

Two 0..1 signals (`core/AuraMeter.kt`): the *glow* rises within about 2 s of perfect form and falls in about 0.6 s when it slips; the
*streak* rises slowly (still growing at 60 s) and drains steadily. The glow is the halo around the bones; the streak sets how large it gets
and how many sparkles spawn. Only perfect form feeds them.

## The card

After a plank, and from the calendar, a card shows: the plank's duration; a replay of the skeleton you made (with the scene it
happened in) with a timeline you can scrub; the form at each moment (perfect, good, or not a plank); and a hip flexion graph
(−30° to +30°, flexion up, extension down, with the perfect and OK bands) with its average, range, how much was perfect and the best streak. The replay is smoothed so it does not flicker, and it stops
at the last frame of *perfect* form before you left it. The data is `core/PlankCard.kt` (`CardTrack`): a Gaussian smoothing of
the hip's flexion, grade and aura, a streak filter, and the stop rule. Several planks in a day can be swiped between.

The replay is the session's own 3D drawing fed the points the plank kept: every point the detector gave, unsure ones included, judged
with the plank's detector's limits (`PlankTolerances.sees`, the same rule as the live bones and the grading), so the card shows what
the session showed. There is no 2D replay: planks from before 3D points were kept show the place and a note. When under a third of
a plank's frames have a hip angle (`CardTrack.kneesUnseen`: the hip is measured to the knee, and a tester's knees past the picture's
edge left 16 of 242), the graph says "Knees out of frame"; a lone reading shows as a dot.

## The streak and calendar

The streak counts consecutive days with a completed plank and survives until the end of today. The calendar shows as many weeks as fit
(1 to 5), Sunday first, with a golden egg ring on each day with a completed plank, and a clock mark for the time of day.
Tapping a day opens that day's cards.

The home card's line (`core/StreakMessages.kt`, issue #20): a 0 is an egg 🥚 ("Zero: l'œuf, the egg. Do a plank today to hatch a new
streak!"), a streak still to keep up today asks for today's plank, and once today's plank is in an ordinary day says "Streak extended!".
**Milestone days** get a bigger, gold shout-out: day one hatches the streak 🐣, then 2, 3, 5, 8 and 13 (Fibonacci-ish), every tenth day,
and the days with number lore of their own (3 un dos tres, 8, 13, 16, 21, 22, 33, 42, 67, 69, 100 century, 111 Nelson). Each lore day holds
a list of lines; only the first is used so far.

## Reminders

Three a day: **6:00**, **13:00** and a **21:00 streak saver**. None is sent once today's plank is done (and any still showing is cleared the moment a plank counts); the streak saver is only
sent to someone with a streak to lose. The copy is plucky and cluck-flavoured, varies by day so a line never repeats back to back, and
names the streak when it is at stake. **Reminders are on by default**: the first time the app opens it asks for the notification permission once (refusing turns them off, and they can be turned on again from the menu: Daily reminder, which also has a button to send a test cluck).

## Visual language

There are two deliberate vocabularies:

- **Camera app** (the session, while the camera is on). Controls look like the phone's own camera app so what each does is obvious:
  round grey buttons, a white ring with a red dot to start, a red timer pill, a grey capsule with a white square to stop, the
  mode strip of exercises written sideways at the screen edge. Hints are translucent black rounded pills. The corner marks on the
  camera frame are green.
- **Game HUD** (the home screen, the win beat, the done screen). Slanted tiles at one fixed angle, hard offset shadows, bold italic
  capitals, a deep navy backdrop, a bright yellow for the main action, blue for secondary, hot pink for stop, cyan edges; gold for
  anything to do with the streak. The components are in `app/Hud.kt`; the home menu (`app/HudMenu.kt`) is a HUD panel with an icon tile on every row, drawn in code on a 24-unit grid (no icon library).

The skeleton is drawn as hand-inked bones (wobbly outlines, knobbly ends), in 3D so it can turn, with a skull placed from the
measured ears and nose. Its colour is the grade: **gold** when perfect, **yellow** when within tolerance, **grey** when not a plank. The side
being judged is drawn full size, the far side thinner and dimmer.

Dark navy is the home screen's colour whatever the system theme says. Other screens follow the system theme.

## Brand

The app is **Aura Farm**. The mascot, **Coach Chicken**, is an upright, limp, gangly rubber chicken in a mid-squeak: long neck, small head
turned to the side, an open "O" mouth with squeak rays, and a bow tie. He is the coach. The icon is a white, slanted **AF** (the F
styled after Fortnite's) with an aura glow and sparkles over a barn silhouette on a blue gradient.

The lore (the "A chicken?" page in the menu): inspired by the rubber chicken with a pulley in the middle, first seen in *The Secret of
Monkey Island*, which Guybrush Threepwood was sure would be completely useless until it turned out to have several uses. The real-world
one is a squeaky rubber chicken with a pivoting neck, bought in Malaysia, that served as an exercise squeaker through covid. The
job: a quiet cluck while you hold, a louder one every ten seconds, a squawk at the minute, and a long building bwaaak if form slips.
*This chicken is not useless either: it is helping you train.* Keep to these facts; an earlier line that was invented was removed.
Under the story, in small print, the page shows the app's version ("Aura Farm 0.7.0").

The sounds are synthesised placeholders (`tools/generate_sounds.py`) and are meant to be replaced by recordings.

## Privacy

What is true and checked: the app has no accounts and no server of its own; the pose model is bundled in the APK; the code in this
repository makes no network requests (a search for network classes finds none; the only two links it opens, *Log an issue* and the *Monkey Island* page, go to your browser); the camera picture is processed in memory and never stored (only the joint positions are, in a plank's replay); everything
you keep is in the app's private storage, and the only things that leave are what you choose to share (a card picture, a backup file).

What is **not** simple: the released APK declares the **`INTERNET`** and `ACCESS_NETWORK_STATE` permissions. They do not come from our code. They are merged in from
**Google's DataTransport library** (`transport-backend-cct`), a dependency of MediaPipe's `tasks-core` (`tasks-vision` leads to `tasks-core` leads to DataTransport), which is
Google's component for sending usage telemetry. **We have not audited what, if anything, it sends.** The honest summary is "our code sends nothing, and a Google
library we depend on holds the permission to".

**On the iPhone** the same holds for our code (it makes no network requests; the camera picture is processed in memory and not stored),
and the pose model is MediaPipe's for iOS (the `MediaPipeTasksVision` CocoaPod). **We have not audited what, if anything, that library
sends either.** iOS has no Internet permission to remove, so the honest summary there is the same: our code sends nothing; a Google
library we depend on is in the app. The App Store's privacy questions must be answered with that in mind.

You can see this yourself: `aapt dump permissions app-release.apk`, and the merge report at
`android/app/build/outputs/logs/manifest-merger-release-report.txt` says which library added each permission.

What would make the stronger claim true is **removing the `INTERNET` permission** (a `tools:node="remove"` line in the manifest) and proving that MediaPipe still
works without it. That needs a device test: if the library tries to reach the network without the permission it may throw instead of failing quietly. It is on the
[roadmap](ROADMAP.md). Until then, do not write "no network" or "nothing ever leaves the phone" in the docs, the release notes or the store listing.

## What is not designed yet

Accessibility (TalkBack labels, contrast checks, reduced-motion), localisation, a light theme for the home screen, tablets and foldables,
and a portrait session from a distance (portrait works from about 2 m away but has not been tested on a person). See
[ROADMAP.md](ROADMAP.md).
