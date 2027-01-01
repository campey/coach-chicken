# Roadmap: the road to 1.0

Sizes are rough: **S** is under a day, **M** a few days, **L** a week or more. ROI is what it gives people for the effort: **high**,
**medium** or **low**.

**1.0 means:** in both stores (Google Play and the App Store), push-ups as well as the plank, a first Battle Pass and item store,
a league, Coach Chicken in 3D with his real squeak, a website at aurafarm.af, a privacy statement that is exact, and a 3D body people trust.

## Where it is (v0.9.3)

**Mocap:** MediaPipe Pose on the phone, the heavy model on the GPU by default (lite on the CPU as the fallback). Forearm, high and knee
planks told apart; hip height and knee rules; every detector point kept with its confidence. See [DESIGN.md](DESIGN.md).

**Rendering:** a 3D skeleton (Filament on Android, Metal on iPhone) in a farm field, its ground calibrated as the plank settles and then
held, so a lifted leg shows; feet turned by the heels. Known weak spots: legs outside the picture are guessed, and a foot crossing the
picture's edge can jump (#16). See [CHARACTERS.md](CHARACTERS.md).

**Exercises:** the plank, a 60 s timed hold. A free Pose mode follows you without judging.

**Behavioural:** a card after each plank that replays it in 3D, with a hip chart and form stats; a streak calendar with golden eggs;
reminders three times a day, on by default.

**Distribution:** Android as a signed APK on GitHub releases; iPhone on TestFlight, each upload sent to the external testers (the public
link) automatically.

**Testing:** Options behind a cog (the pose model, where it runs, saving each run's pose log, debug pictures on Android); pose logs and
pictures zipped after each run; a testers' WhatsApp group; "Log an issue" in the app.

## The releases

**#38 (Xcode 27) has a deadline:** Apple requires the iOS 27 SDK for uploads from April 2027, which may come before 0.13. Do it whenever it is
needed, ahead of its release if so.

### 0.10: the engine

Getting the body right, and being able to see why when it isn't.

| Item | Issue | Effort | ROI |
|---|---|---|---|
| A 3D body people trust: a replay tool measuring floating, foot roll and contact error on real logs; then floor contacts, speed limits and blended point sources as constraints (Gauss–Newton, with polynomial filters as the baseline) | [#16](https://github.com/campey/coach-chicken/issues/16) | L | high |
| Debug pictures on iPhone, so iPhone testers' reports can be diagnosed | [#29](https://github.com/campey/coach-chicken/issues/29) | M | medium |

### 0.11: push-ups

Wanted by users (the maintainer included). Decided (Dec 2026): a **push-up counter** that can grow to recognise sets, and a push-up session of
**at least a minute counts for the day's streak**. Still open: whether knee push-ups count, and what ends a set. Reps need a counter, a
different timeline and a different card; the mode strip and `Exercise` are ready for it.

| Item | Issue | Effort | ROI |
|---|---|---|---|
| Push-ups and the exercise chooser on the session start screen | [#6](https://github.com/campey/coach-chicken/issues/6) | L | high |

### 0.12: polish

| Item | Issue | Effort | ROI |
|---|---|---|---|
| Share the card: the 3D player drawn into the shared picture | [#22](https://github.com/campey/coach-chicken/issues/22) | M-L | high |
| Card stats in the session HUD (the HIIT slots are after 1.0) | [#23](https://github.com/campey/coach-chicken/issues/23) | S-M | medium |
| Gold building up with sparkles through the hold | [#24](https://github.com/campey/coach-chicken/issues/24) | M | medium |
| Accessibility basics: screen reader labels, contrast, reduced motion | | M | medium |

### 0.13: the cursed release

All the store and release admin.

| Item | Issue | Effort | ROI |
|---|---|---|---|
| Privacy policy and network audit: find what MediaPipe's telemetry sends, try shipping without `INTERNET`, state it exactly | [#36](https://github.com/campey/coach-chicken/issues/36) | S-M | high |
| The debug readout into Options (on by default until 1.0; decision 2) | [#37](https://github.com/campey/coach-chicken/issues/37) | S | medium |
| The application id: Android to `ws.labs.aurafarm`, or `af.aurafarm` on both (decision 4), with a very clear back up and restore so nobody loses their planks; before the store listings fix it for good | [#11](https://github.com/campey/coach-chicken/issues/11) | M | medium |
| Google Play: internal test, the 12-tester 14-day closed test, a beta track, release, **with the existing signing key** | [#34](https://github.com/campey/coach-chicken/issues/34) | M, plus ~3 weeks of waiting | high |
| The website at aurafarm.af, first pages: home with the download links, the privacy policy (#36), support (both listings need these URLs) | [#44](https://github.com/campey/coach-chicken/issues/44) | S-M | high |
| App Store release: listing, privacy answers, App Review | [#35](https://github.com/campey/coach-chicken/issues/35) | M | high |
| Xcode 27 / the iOS 27 SDK (deadline April 2027, see above) | [#38](https://github.com/campey/coach-chicken/issues/38) | S | required |

Google Play's 14-day closed test is the slow part: it can start before 0.13.

### 0.14: the league

The first social layer, and the first thing that needs accounts and a server of ours. It is also the first data that leaves the phone, so the
privacy policy (#36) and the stores' privacy answers must cover it.

- **The score is planks.** Each completed plank counts 1, **at most 3 a day** ("3xP"), like Duolingo's or Fortnite's dailies: it keeps the
  league about the habit, and clear of the stores' rules on encouraging extreme physical challenges.
- **Boards:** **planks this week** (at most 21) drive the weekly league board; each person's **all-time planks** are their total; the
  **top 3 current streaks** get their own board.
- **Ties go to form.** The weekly board ranks by planks, then by **form score**: the share of that week's plank time graded perfect (the
  card's "perfect" percentage, `CardStats.perfectFraction`), shown beside the count. Plank seconds or reps can come later if needed.
- **One league for everyone** until there are 20 or more regular users; then leagues with promotion and relegation.
- **Needs:** sign-in (Sign in with Apple, and Google), a display name, a small server that receives each completed plank (time, duration,
  grade and form score, never the camera picture or the pose), the boards' screens, and a fair-play stance (planks are graded on the phone,
  so the server trusts the app; it checks the cap and plausible timings, and the card's replay settles disputes).
- **Also likely:** streak repair (forgiving a missed day, [#19](https://github.com/campey/coach-chicken/issues/19)), and light socials such
  as giving aura sparkles for other people's milestones.

| Item | Issue | Effort | ROI |
|---|---|---|---|
| The league and leaderboards (above) | | L | high |
| The website's account deletion page (Google Play requires one for apps with accounts) | [#44](https://github.com/campey/coach-chicken/issues/44) | S | required |
| Streak repair | [#19](https://github.com/campey/coach-chicken/issues/19) | S-M | medium |
| Aura sparkles for others' milestones | | M | medium |

### 0.15: Coach Chicken

The coach gets a real voice and a body. Both are content, kept in the private assets repository (CONTENT.md).

| Item | Issue | Effort | ROI |
|---|---|---|---|
| Record the real rubber chicken's squeaks to replace the synthesised placeholders; bring in the Meshy rubber chicken model as the 3D coach | [#40](https://github.com/campey/coach-chicken/issues/40) | M | medium |

### 0.16: the Battle Pass and the store

The game around the plank, like Fortnite: a lobby, a locker, the item store, the Battle Pass, quests and stats. Items from the Gamerz pack
and the skeleton options, bought through Apple's and Google's in-app purchases (decision 1), with entitlements kept on the phone.

| Item | Issue | Effort | ROI |
|---|---|---|---|
| The first Battle Pass and the item store, with the lobby, locker, store, pass, quest and stats screens, StoreKit 2 and Play Billing, and the content pipeline for the packs | [#41](https://github.com/campey/coach-chicken/issues/41) | L (several times over: split it when it starts) | high |
| The website's terms: terms of use, and the terms for the pass and store items | [#44](https://github.com/campey/coach-chicken/issues/44) | S | required |

### 1.0

| Item | Issue | Effort | ROI |
|---|---|---|---|
| The website complete: press and credits, linked from the app, the listings and the README | [#44](https://github.com/campey/coach-chicken/issues/44) | S | medium |
| The repository renamed to `aura-farm` (decision 3) | | S | low |
| The debug readout off by default (decision 2) | [#37](https://github.com/campey/coach-chicken/issues/37) | S | medium |

## After 1.0

| Item | Issue | Effort | ROI |
|---|---|---|---|
| League growth: leagues with promotion and relegation at 20+ regular users | | M | medium |
| A real-money league, on our own payments rails, after legal advice (decision 1) | | L | high, if it's legal where it runs |
| More exercises after push-ups (squats, side plank, wall sit) | [#6](https://github.com/campey/coach-chicken/issues/6) | M each | high |
| The full Gauss–Newton fit of the skeleton over a window, then a learned pose prior | [#16](https://github.com/campey/coach-chicken/issues/16) | L | high |
| Video loop tests: drive the whole app from a recorded video, on both phones | [#13](https://github.com/campey/coach-chicken/issues/13) | L | medium |
| HIIT workouts: exercise slots in the HUD | [#23](https://github.com/campey/coach-chicken/issues/23) | L | medium |
| A second location and a scene chooser (the scenes are already pluggable and saved per plank) | | M | medium |
| Restyle the remaining screens in the game HUD: past-day cards, the "A chicken?" page, the reminder dialog, the menu | | S-M | medium |
| Confirm on a phone which way the scene pans when it turns ([DEVICE-CHECKLIST.md](DEVICE-CHECKLIST.md)) | | S | low |
| A Gradle wrapper and issue templates | | S | low |


## Later

- **Localisation**, after accessibility.
- **A session that survives leaving the app** (a foreground service).
- **Layouts:** a light theme, tablets and foldables, a portrait session from a distance.
- **Storage housekeeping:** a plank recording with its 3D points is 300-400 KB (Dec 2026), more since v3 keeps all 33 points, so a year of
  daily planks is well over 100 MB, and nothing is pruned. Compress or thin old recordings, or offer an export or archive.
- **Form feedback:** spoken or sounded hints when form slips.
- **Dependency upkeep on a schedule:** MediaPipe, the target SDK (Play requires a recent one each year), Xcode (#38).
- **Optional rename** of the Kotlin package from `com.coachchicken`: cosmetic and invasive.

## Decisions (for discussion with the collective)

1. **Monetisation.** A **Battle Pass and cosmetics** (skins, scenes) through Apple's and Google's in-app purchases, like Fortnite's
   store: decided, with the first pass in 0.16 (#41). Content is licensed separately from the code ([CONTENT.md](../CONTENT.md)). A **real-money
   league** (losers fund winners) is still to be decided: both stores require it to run outside their billing, on our own payments
   rails, and it is gambling-adjacent, so it needs legal advice first (skill-game rules differ by country and US state; South Africa's
   National Gambling Act), likely geo-fencing, age and identity checks, a payments provider, and the stores' approvals.
2. **The debug readout** (`t= y p r` and the camera corners): moves into Options, **on by default until 1.0** (it has been really useful in
   testing), off by default from 1.0 (#37).
3. **The repository's name:** renamed from `coach-chicken` to `aura-farm` for 1.0 (GitHub redirects old links).
4. **The application id** (#11), before the store listings fix it: Android to `ws.labs.aurafarm` to match iOS, or **`af.aurafarm` on both**
   now that the project has **aurafarm.af** (iPhone would then move too: a new App Store Connect record, TestFlight testers re-invited).
   Either way with a very clear back up and restore. aurafarm.af can also host the privacy policy (#36) and the support page (#35).
5. **Testing stays open.** The GitHub APK and the TestFlight public link stay open. Google Play's test tracks are to make installing
   easier; a beta track gets new features earlier than the store release.

## Ideas, not scheduled

Achievements (golden egg tiers), seasonal scenes, extra chicken voice lines, a video of the replay to share, a home-screen widget showing the
streak, backing up to a cloud drive you choose.

## Not planned

Ads and analytics. Accounts and a server only for the league (0.14) and, if decided, a real-money league: the plank itself, the camera
and the pose stay on the phone.
