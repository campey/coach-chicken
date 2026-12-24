# Data formats

Everything is plain text, on purpose: you can read it, paste it, diff it, and use real recordings as test fixtures. The code that
reads and writes each format is in `core` and has a round-trip test. **Every format has to stay readable by newer versions of the
app**; see [Compatibility](#compatibility).

## On the phone

The app stores three things in its private storage (`filesDir`):

| | |
|---|---|
| `sessions.csv` | One row per plank, finished or not. This is what the calendar and the streak are built from. |
| `planks/<start time in epoch ms>.txt` | The replay of one plank (see below). Written when a plank ends. |
| `options.txt` | The session's options as last left (the cog on the session's start screen): lines of `name=value`, `model=heavy\|lite\|full`, `delegate=gpu\|cpu`, `save_log=true\|false`, `debug_pictures=true\|false` (`core/SessionOptions.kt`). A missing file or line, or one it can't read, leaves that option at the platform's default; a model or place the build can't run goes back to the first it offers. Not in the backup: it belongs to the phone. |

The pose log (below) is **not** stored: it lives in memory, is cleared when a camera session opens, and is gone if the app dies.
Saving it writes `aura-farm-pose-log-<version>-<time>.txt` to the phone's **Downloads/Aura Farm** (iPhone: the app's Documents).

## Session history: `sessions.csv`

```
startedAt,exercise,durationMs,completed
2026-11-19T19:54:44.762727Z,plank,62301,true
2026-11-03T18:39:14.887363Z,plank,6972,false
```

`startedAt` is an ISO-8601 instant in UTC; `completed` is true when the plank reached the goal (60 s). A session is identified by
its start time and exercise. Header, blank and malformed lines are ignored when reading.

## A plank recording: `planks/<ms>.txt`

The data behind the card's replay. One header line, then one row per sample (about 4 a second, from 10 s before the plank starts
to the end).

```
#plank v3 startedAt=2026-12-23T07:50:54.124Z aspect=1.3333 mirror=true goalMs=60000 durationMs=61552 completed=true scene=farm target=0.3756;0.2995;0.9744;0.6360;0.0991;L detector=heavy
-5448,1,0.00,,0.403,0.010,0.98,0.012,-0.561,-0.301,...   <- t_ms, grade, aura, hip flexion, then 33 points x (x, y, visibility, wx, wy, wz)
```

The header's `v3` is the format's version. A file with a version newer than the app knows is not read (rather than misread). Older
versions still load:
- **v2** (0.8.1 to 0.9.2) stored, after the four first columns, only the picture x,y of the 19 logged joints, and **dropped any joint
  seen at under 0.3**; from 0.7.0-3d.8 a block of 88 3D values followed (the feet's picture x,y, then the 21 points' world x,y,z and
  visibility). Its dropped joints load as unseen, so a plank whose legs were rated under 0.3 (heavy rates legs low; a tester's knees
  were past the picture's edge) replays without them. Planks without the 3D block don't replay. (v3 rows of 21 points, the logged
  joints and the toes, written only by the 0.9.3-33.1 test build, also load.)
- **v1** (up to 0.8.0) is v2 with the `hip` column holding the angle at the hip (180 = straight, no direction). It becomes flexion,
  its size 180 minus the angle and its direction measured again from the row's joints; a row without joints counts as extension.

Header keys:

| Key | Meaning |
|---|---|
| `startedAt` | When the plank started (UTC). Also the file's name, in epoch milliseconds. |
| `aspect` | The camera picture's width / height. Landmarks are normalised, so this is needed to measure angles. |
| `mirror` | True for the front camera: the preview is mirrored, so x is flipped for display. |
| `goalMs`, `durationMs`, `completed` | The goal (60 s), how long the plank lasted, and whether it reached the goal. |
| `scene` | The location it happened in. Optional: missing or unknown means `farm`. |
| `target` | The green goal zone when the plank started: `ax;ay;bx;by;halfWidth;side` (two endpoints in normalised image coordinates, the half width in image-height units, and `L` or `R`). Optional. |
| `detector` | The pose model it was graded with (`lite`, `heavy`, ...): the card judges the points with that model's limits, as the session did. Optional (from v3): missing means `lite`. |

Row columns (v3):

| Column | Meaning |
|---|---|
| `t_ms` | Milliseconds relative to the plank start (negative = lead-in). |
| `grade` | 0 `NO_BODY`, 1 `NOT_PLANK`, 2 `OK`, 3 `PERFECT`. |
| `aura` | The glow, 0..1. |
| `hip` | The hip's flexion in degrees from straight: 0 straight, + flexion (hips up), − extension (hips down). Empty if it could not be measured (the knee not seen well enough for the detector's limits). |
| 198 values | For each of the detector's 33 points, in MediaPipe Pose's order (0 nose, 1-6 eyes, 7-8 ears, 9-10 mouth, 11-16 shoulders, elbows, wrists, 17-22 hands, 23-28 hips, knees, ankles, 29-32 heels and toes): picture x, y (normalised), the detector's visibility (0..1), and its world x, y, z (metres, hips at the origin, y down, as MediaPipe gives them; empty if the detector gives none). **Nothing is dropped for being unsure**: the card's replay and the live view judge each point the same way, from the visibility and the detector. |

A frame with no body leaves all 198 empty (whatever the model guessed was noise).

## Backup: `aura-farm-backup-<date>.zip`

A plain zip made through the system file picker: `sessions.csv`, `planks/<ms>.txt` (one per replay), and `about.txt` (a short note
with the app version). **Restoring merges and never overwrites or removes anything on the phone**: sessions are unioned by start
time and exercise, and replays are added only if that file does not exist yet. Entries with unexpected names are ignored, and a
file with neither sessions nor replays is rejected. Backups made by Coach Chicken (v0.5 and earlier) restore into Aura Farm
unchanged.

The zip is read and written by the app's own small zip code (`core/Zip.kt`), the same on Android and iOS, with the platform's zlib
for compression: ordinary deflated entries that any zip tool opens. It reads every backup Android has ever written (Java's
`ZipOutputStream`, with data descriptors); `ZipTest` checks that on every platform against a Java-written fixture, and
`ZipJavaCompatTest` checks that Java reads what the app writes now. Not supported, and never written: ZIP64, encryption.

## The pose log

The **Save log** button (**Save pose log** in the home menu) saves this as a text file in Downloads/Aura Farm (it no longer goes
on the clipboard too). With Save pose log on (the session's options) it is also saved by itself when a plank or pose session ends, as the `.txt`, or
with debug pictures on too (Android), zipped with that
session's debug pictures (the screen and the camera's frame at each debug shot): `aura-farm-pose-log-<version>-<time>.zip`. Attach the file to a Claude Code chat rather than pasting the text: it is a few hundred kilobytes, and a file can be
searched in part. (It was a share sheet first, but that only reaches the Claude app's chat, not Claude Code.) It is how the form checks are tuned from real planks, and how most bugs on
the phone are diagnosed. It holds the last 1000 lines.

```
# Aura Farm pose log v4. Rows: t_ms,phase,grade,type,plank_s,aura,tgt_off,aspect,nose_x,nose_y,...
# camera=front on=true detector=lite delegate=cpu app=0.8.1 (t_ms is the on-screen t= clock)
11720,READY,PERFECT,forearm,0.17,0.02,0.35,1.333,0.209,0.452,0.909,0.584,...
# 13469 PLANK_START
# 13587 VIEW rot=1 up_dev=0.96,0.00,0.29 screen_up=-0.00,0.96,0.29 yaw=0 pitch=0(abs -17) roll=0
```

`VIEW` lines are the phone's orientation, twice a second: `up_dev` is gravity's "up" in the phone's axes and `screen_up` the same in
the screen's (x right, y up, z out of the screen). Older logs printed `screen_up` without z, and on phones whose language
writes decimal commas the numbers ran together (`0,96,0,00`); they are always written with points now.

Each data row is one frame (about 8 a second; 4 before the 3D character) and is **raw camera output** (not mirrored). The columns:

| Column | Meaning |
|---|---|
| `t_ms`, `phase` | Milliseconds since the camera opened (the on-screen `t=` clock shows the same number, so a screen recording lines up), and `READY`, `PLANKING`, or `POSING` (a minute in the Pose mode). |
| `grade` | `NO_BODY`, `NOT_PLANK`, `OK` or `PERFECT`. |
| `type` | The plank's type when the frame is one (`OK` or `PERFECT`): `forearm`, `high`, `knee` or `high-knee` (DESIGN.md, plank types); empty otherwise. Added after 0.8.0-26.17. |
| `plank_s` | The tracker's filtered plank signal, 0..1. The plank starts above 0.7 and a lapse begins below 0.45. |
| `aura`, `tgt_off` | The glow; and the hip's distance from the green zone (1 = the zone's edge). |
| `aspect` | The picture's aspect ratio (width / height). |
| `nose_x … rmou_y` | x, y for the 19 joints (same order as in a recording). |
| `lfoot_x … rfoot_y` | x, y for the toes (MediaPipe's foot index points). Added with the 3D character (issue #14); absent from older logs. |
| `lsho_wx … rmou_wz` | The detector's 3D **world** position (metres from between the hips; x right, y down, z away from the camera) of the 16 points the 3D character is posed from: shoulders, elbows, wrists, hips, knees, ankles, ears, toes; then of the rest of the face (`nose`, `leye`, `reye`, `lmou`, `rmou`), which turns its head. Empty when the detector gave none. Added with issue #14; the face's added after 0.8.0-26.7, absent from older logs. |
| `nose_v … rfoot_v` | Each joint's MediaPipe visibility (0..1), in the order of the joints above then the toes. Added with issue #14; absent from older logs. |
| `nose_p … rfoot_p` | Each joint's MediaPipe *presence* (0..1), in the same order: evidence for telling "something is in the way" from "you got up", not used to judge anything yet. Added in v2. |
| `leyei_x … rheel_p` | The rest of the detector's 33 points, each as x, y, world x, y, z, visibility and presence: the inner and outer eye corners (`leyei`, `leyeo`, `reyei`, `reyeo`), the hands' pinky, index and thumb points (`lpinky` … `rthumb`) and the heels (`lheel`, `rheel`). Logged so the 3D character's heels (then hands and head) can be tuned on real runs. Added in v4. |
| `det_ms` | How long the pose detector took on that frame, milliseconds (Android: MediaPipe's call alone, not the camera or the drawing), to compare models' cost on the phone. Empty where the platform doesn't time it (iOS for now). Added in v3, last in the row (v4's points come before it). |

A row is **raw input and what the app decided**, nothing worked out from the joints: the measures the form checks use (hip flexion,
thigh flexion, the hip's height in 3D and the rest, see [DESIGN.md](DESIGN.md#what-counts-as-a-plank)) are worked out again by
whatever replays the log, under the rules it is testing. Logged ones went stale whenever a rule changed.

**Versions.** The first line names the format: `# Aura Farm pose log v4. Rows: …`. v4 adds the rest of the 33 points before
`det_ms`; v3 adds `det_ms` at the end of the row, and
the meta line names the detector's model (`detector=lite|full|heavy`) and where it runs (`delegate=cpu|gpu`, from 26.24); v2 is
the same without them. A log whose first line has no number is v1
(0.8.0 and before): after `aspect` it also had the derived columns `side`, `lower`, `body_deg`, `hip_deg` (later `hip_flex`),
`knee_deg` (later `thigh_flex`), `elbow_drop`, `elbow_off`, `min_vis` and `min_pres`, and no `_p` columns. Readers look columns up
by name, so both versions replay.

Event lines start with `#` and a time: `MODE plank|pose` (the mode picked), `DETECTOR lite|full|heavy` (a debug build's model
picked before the start), `DELEGATE cpu|gpu` (where it runs, likewise), `DETECTOR_LOADED <model> <cpu|gpu> ms=…` (the model
loaded there, and how long it took; before 26.24 without the delegate), `DETECTOR_FAILED <model> <cpu|gpu> <error>` (it couldn't:
lite on the CPU is loaded instead; with neither, no frame is analysed), `DETECTOR_FAILING <error>: falling back to lite on the cpu` (it
loaded but failed 5 frames in a row), `PLANK_TYPE forearm|high|knee|high-knee` (the plank's steady type changed), `POSE_START`, `POSE_END elapsedMs=…`, `TRACKER_STARTED`, `PLANK_START`, `TRACKER_WARNING`, `TRACKER_RECOVERED`, `TRACKER_PAUSED` and
`TRACKER_RESUMED` (the resume window),
`TRACKER_ENDED`, `PLANK_END completed=… elapsedMs=…`, `FLIP_CAMERA`, `CAMERA_BOUND display_rot=… front=…` (when the camera attached,
and with which display rotation), `CAMERA_FOV h=… v=… focal_mm=… sensor_mm=…` (the lens's field of view, degrees, along the sensor's
long and short sides), `VIEW_REFERENCE heading=… pitch=…` (straight ahead for the 3D view was taken, degrees; from v0.9.2) and `VIEW …` (every half second: the display rotation, gravity in the phone's axes, where "up" is
on the screen, and the yaw, pitch and roll the scene is using; decimal points always, though older logs used the phone's locale).

## Compatibility

- **Never change a column's meaning, and add new columns at the end of a block** where you can. Older rows have fewer values: a
  recording row may carry 26 joint values (before eyes, ears and mouth were recorded), and readers pad the rest.
- New header keys must be optional, with a safe default. `scene` is the model: missing or unknown reads as `farm`.
- A recording that cannot be parsed returns null and is skipped; one bad file must never stop the others loading.
- The backup zip is a promise to the user. Test any change against `BackupTest`, and against a real backup if you have one.
- The real recordings used as test fixtures (`android/core/src/commonTest/resources`, `android/app/src/test/resources/run.txt`) are
  kept in their original form on purpose: they prove old data still loads.
