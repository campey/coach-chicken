# Device checklist

The automated tests cannot see the camera, the sensors, screen rotation, sounds or notifications. Run through this on a real phone
before a release (and after any change to the session, the scene or the reminders). It takes about fifteen minutes. Keep a copy of the
pose log (**Save log**: a file in Downloads/Aura Farm) from the plank in step 3: it is the evidence if something looks off.

Record what you tested on at the bottom.

## 1. Installing

- [ ] The new APK installs **over the previous release**, and the calendar, streak and cards are still there.
- [ ] A fresh install asks for camera permission when a session starts; refusing it still lets the session run with the buttons.
- [ ] A fresh install asks for the **notification permission once**, the first time the app opens. Allow it and reminders are on (menu, Daily reminder shows the switch on). Refuse it and reminders are off.
- [ ] A reminder notification's picture on the right is the chicken's **head on purple** (not cropped), with the AF app icon on the left.

## 2. Getting ready

- [ ] The screen turns landscape by itself, in whichever landscape direction the phone is held.
- [ ] The camera frame is pinned to the left, whole (not cropped), with **green corner marks** on its four corners.
- [ ] The **ghost target skeleton** (faint electric blue) is in the frame while no one is found, and **fades** once a plank is seen.
- [ ] The dashed frame and crosshair **disappear** the moment a body is found.
- [ ] **Turn the phone to the other landscape direction** mid-session: the picture and the skeleton are still upright.
- [ ] The controls: red record button, flip, close, "LOG", the mode strip. Flip switches camera; close leaves.
- [ ] Hints: step back so the **head** leaves the frame, and the **feet**: the hint says what to do.

## 3. Planking

- [ ] A **forearm plank** (feet on the floor): the form dots (shoulder, hip, knee) are **green**, the skeleton goes **gold**, a glow builds. A dot the detector is unsure of has a faint disc behind it, wider the less sure (often the far or half-hidden knee).
- [ ] A **forearm plank**, a **high plank** (arms straight) and a **knee plank** (knees down, hips in line) all count. Going up onto the hands, the 3D character follows within a second: hands on the floor, arms straight, elbows up. Dropping to the knees, it kneels within a second (knees on the floor, hips lower). **All fours** and **knees on the floor with hips up** do *not*: dots go orange, the skeleton goes grey.
- [ ] Holding a plank about **1 s** starts the timer by itself. The red record button also starts it.
- [ ] The camera **zooms away smoothly** into the field and the player ends up **centred**, with the green marks around them.
- [ ] Sounds: a quiet cluck loop throughout, a **louder cluck every 10 s**, a **squawk at 60 s**; then the timer counts up in gold.
- [ ] Only the red timer pill and the stop capsule are on screen. They do not cover the player.
- [ ] **Drop your hips** for a couple of seconds: a building **bwaaak** starts about 1 s in and the hint counts down. Get back up and it stops.
- [ ] **Raise one leg** while planking, a little and then a lot: the 3D skeleton lifts that leg straight away, with no snap, and puts it down when you do; the view doesn't zoom out (issue #26).
- [ ] The home screen stays upright when the phone is turned sideways.
- [ ] On the session's start screen in **PLANK**, the record button turns into a red spinner with "Scanning…"; getting into a plank starts it.
- [ ] On the session's start screen, tap **POSE** in the mode strip, then the red button: the field comes in, the skeleton follows you in gold whatever you do (no plank floor, no goal zone), the timer counts a minute down and ends by itself back on the start screen; no plank is saved and the streak is unchanged. Tap **PLANK** to go back.
- [ ] The **cog**, bottom right of the session's start screen (release builds too), opens **Options**, full screen: the settings on the left, each changed with its blue ‹ › arrows, and the one you tapped explained on the right with all its values (tap one to pick it). Pose model (Heavy, Lite; Full greyed "Debug build only" in a release, Vision greyed "iOS only"), Run it on (Graphics chip, Processor), Save pose log, then Debug pictures under it (both off by default in a release, on in a debug build; pictures not on iPhone yet; with Save pose log off, Debug pictures is greyed out, "Needs Save pose log"). In the bottom bar, **RESET** (back to the defaults) and **BACK** (or ✕) to close.
- [ ] Options are remembered: change the model and debug pictures, close the app, reopen it: they're as you left them.
- [ ] Pose model and Run it on: the pose log's meta line says `detector=` and `delegate=` the ones used, a change before the start logs `DETECTOR …` or `DELEGATE …`, and each row ends with the detector's time in ms (`det_ms`). On the graphics chip the log says `DETECTOR_LOADED … gpu`, or `DETECTOR_FAILED … gpu` then a load on the CPU if the phone can't.
- [ ] Save pose log on, Debug pictures off: when a run ends, a message says the pose log was saved, and Downloads/Aura Farm has its `.txt`. Off: nothing is saved.
- [ ] Debug pictures on: when a plank ends, a message says the pose log and pictures were saved, and Downloads/Aura Farm has one `.zip` with the pose log and the screen/camera pictures: 1, 10, 30 and 60 s, a `plank-warn-…` pair when the hips drop for a second, a `plank-pause-…` pair when it pauses, and a camera frame about every 2 s (`plank-t23.4s-camera-…`). Off, a plank saves none.
- [ ] Lie flat with the head on the hands mid-plank: it warns and pauses. Go up onto the hands: within a second or so the green zone moves to the hips, and the high plank can be gold.
- [ ] While planking, **turn your head** towards the camera and away, tilt it, and nod: the 3D head follows (big moves; small ones may not show), and doesn't jitter when you hold still.
- [ ] Through a whole plank the 3D forearms stay on the floor and the feet stay close to it (a few cm of hover is the detector's noise).
- [ ] **Get up and stay up**: the plank ends about 3 s later, and it is back-dated to when you left. Before 60 s it first **pauses**: the clock stops and the hint says "Paused" with a 5 s countdown, then it ends.
- [ ] **The resume window**: before 60 s, cover the camera (or get up) for about 4-6 s, then get straight back into plank. The plank carries on with the clock counting from the original start, the loop comes back, and the log has `TRACKER_PAUSED` then `TRACKER_RESUMED`.
- [ ] Ending before 60 s: logged as incomplete, and you stay in the session to try again. Stop ends it.
- [ ] **The 3D character (issue #14)**: the skeleton appears over you in the camera picture and follows you, lying over your
  body (the form dots sit on or near its joints). It turns gold for a perfect plank, yellow within tolerance, grey otherwise. It
  doesn't flicker or vanish when you briefly leave the picture, and it lies level, not sloping, with the phone propped back. With
  the front camera it mirrors like the preview. The frame rate stays smooth; note how warm the phone gets over a few planks.

## 4. The scene follows the phone *(unverified as of v0.6.0: please check)*

Prop the phone on the floor and start a plank. Then, **slowly**:

- [ ] **Before turning anything:** the 3D view faces you side-on, with the skeleton in the middle, and the debug line reads about `y0` (not `y-60` or `y60`; issue #31). The pose log has one `VIEW_REFERENCE` line per plank.

- [ ] **Turn the phone to the right:** the barn and trees should slide **left** (you are looking right). *(This direction has never been confirmed. If it is the wrong way round, flip the yaw sign in `rememberWorldView`.)*
- [ ] **Tilt the phone up:** the horizon moves **down**. **Tilt it down:** the horizon moves up.
- [ ] **Roll the phone:** the scene tilts the opposite way, and it never goes upside down.
- [ ] Propped and still: nothing jitters, and the horizon is where it started, not shoved off the screen.
- [ ] Propped leaning back, in each landscape direction: the `VIEW` line's `screen_up` (x,y,z) has x near 0 when the phone is level
  side to side, y positive, and z positive (more so the further it leans back). It levels the 3D character (issue #14).
- [ ] The log has `VIEW` lines, a `CAMERA_BOUND` line, and **no gap of a second or more in the frame times** around when the camera fades (a gap means the camera restarted).

## 5. The win

- [ ] After 60 s and getting up: a **golden egg** pops in the field, a **banner** slides in with the time, then the screen **turns to portrait** by itself and the card appears.
- [ ] The app does not crash at any point here. (A crash at exactly this moment has happened before.)
- [ ] **Share** opens the share sheet with a picture of the card. **Done** goes home, and today is on the calendar with the streak updated.

## 6. The card

- [ ] The replay plays, and **restarts** when it scrolls back into view. The scrubber works. The scene behind the skeleton is the farm.
- [ ] The form tile and the hip flexion graph (−30° to +30°, flexion up) look right; an old plank (format v1, recorded before this change) still opens and its graph looks the same way up. The replay stops at the end of the perfect form.
- [ ] Tap a past day on the calendar: its cards show, and several in one day swipe up and down.

## 7. Home, reminders, data

- [ ] The streak number is muted before today's plank and gold after. The calendar fits the screen (try a short phone or split screen).
- [ ] Menu, **Daily reminder**: turning it on asks for the notification permission; the test button delivers a cluck.
- [ ] Reminders arrive at 6:00 and 13:00 **without opening the app**, are not sent once today's plank is done, and the 21:00 streak saver arrives only if you have a streak. They still arrive after restarting the phone.
- [ ] **A reminder that is still showing** (use the test button, or wait for a slot, and don't open it) **disappears when a plank reaches 60 s.**
- [ ] **Back up data**, then on a fresh install (or after clearing storage) **Restore data**: the planks come back. Restoring the same file twice adds nothing.
- [ ] Restoring a file that is not a backup says so.
- [ ] **Save pose log** says where it saved a `.txt` file (Downloads/Aura Farm) named with the version and time, whose first line says `pose log v2`, with the `VIEW` lines.

## 8. Lifecycle

- [ ] Leaving the app mid-plank (home button, an incoming call) winds the session up instead of leaving it running.
- [ ] The screen stays on during a session and goes back to normal after.

## 9. iPhone *(new; nothing below has been seen on a real iPhone yet)*

Install from TestFlight, then run sections 1 to 8 on the iPhone as well. In particular:

- [ ] First launch asks for notifications once; a session asks for the camera once. Refusing either works as on Android.
- [ ] The session turns the screen landscape by itself, and the card comes back upright.
- [ ] The camera preview is upright in **both** landscape directions, and the skeleton sits on the person (if it is mirrored or
      rotated, the frame orientation in `PoseCamera.swift` is wrong).
- [ ] A plank is detected and graded as on Android (the same model; please send a pose log).
- [ ] **The 3D character** behaves as section 3 says for Android. As well: it stays over the player box when the field pans and
      rolls, and with the front camera; the session's buttons still respond everywhere; nothing of it is left on screen after the
      session closes.
- [ ] The field follows the phone: turn right and the barn slides left; tilt and roll as section 4. The pose log has `VIEW ios` lines.
- [ ] Sounds play (and stay silent with the mute switch on).
- [ ] Reminders arrive at 6:00 and 13:00 without opening the app, and not once today's plank is done.
- [ ] **Back up data** saves a zip through the Files sheet; **Restore data** reads one, including a backup made on Android.
- [ ] Share opens the iOS share sheet with the card picture.
- [ ] The pose log starts with `detector=heavy delegate=gpu` and `DETECTOR_LOADED heavy gpu`, and each row ends with the detector's
      time (`det_ms`). If the GPU can't run heavy, `DETECTOR_FAILED heavy gpu` and then `DETECTOR_LOADED lite cpu`.

## Tested on

| Date | Version | Device | Android | Notes |
|---|---|---|---|---|
| 2026-11 | 0.5.x-0.6.0 | Samsung Galaxy S25 | not recorded | Most of the session, card, backup and reminder checks. Not recorded as confirmed: the pan direction in section 4, a portrait session from a distance, and reminders after restarting the phone. |
