# Roadmap: the road to 1.0

**Status: January 2027, at v0.9.3**, for the maintainer to edit. It comes from a triage of the open issues. Sizes are rough: **S** is under
a day, **M** a few days, **L** a week or more. ROI is what it gives people for the effort: **high**, **medium** or **low**.

**1.0 means:** in both stores (Google Play and the App Store, not only a sideloaded APK and TestFlight), nothing on screen that is there
for debugging, a privacy statement that is exact, and a 3D view that people trust.

## Where it is (v0.9.3)

Android (sideloaded from GitHub releases) and iPhone (TestFlight, sent to external testers automatically). A 60 s plank graded from the
camera with MediaPipe's heavy pose model on the GPU; forearm, high and knee planks; a 3D skeleton in a farm field; a card that replays each
plank in 3D with a hip chart; a streak calendar with reminders; Options behind a cog; pose logs and debug pictures for testers.
[CHANGELOG.md](../CHANGELOG.md) has the history.

## Decisions needed

Only the maintainer can make these:

1. **Monetisation.** Content is already licensed separately from the code ([CONTENT.md](../CONTENT.md)). Three parts, each with its own
   rules:
   - **A Battle Pass and cosmetics** (skins, scenes), sold through Apple's and Google's in-app purchases, like Fortnite's store. Needs no
     server of ours while the content ships in the app. After 1.0.
   - **A real-money league** (losers fund winners). Both stores require real-money contests to run outside their billing, on our own
     payments rails. It is gambling-adjacent: it needs legal advice first (skill-game rules differ by country and US state; South Africa's
     National Gambling Act), likely geo-fencing, age and identity checks, a payments provider with payouts, the stores' own approvals for
     real-money contests, and servers and accounts. A separate track, well after 1.0.
   - **A free pass with the league.** Digital content unlocked in the app must be bought through the stores' billing; giving the pass for a
     payment made outside it risks being treated as circumvention, and the whole app being pulled. Outside-payment rules are shifting by
     region (US court rulings, the EU's Digital Markets Act), so check them, region by region, at the time, with advice. Keep the pass always
     buyable in the app.
2. **The debug readout** (`t= y p r` and the camera corners): remove it, or keep it behind the Options screen's debugging section (#37).
3. **The repository's name.** It is still `coach-chicken`; renaming to `aura-farm` keeps old links working (GitHub redirects).
4. **Who may test what:** how testers are found for Google Play's 14-day closed test (#34), and whether external TestFlight testers and
   the public link stay open at 1.0.

Decided: the licence (Jan 2027, #5): the code is Apache-2.0, content is licensed separately, and the name, mascot and icon are
trademarks ([TRADEMARKS.md](../TRADEMARKS.md)).

## Before 1.0

| Item | Issue | Effort | ROI | |
|---|---|---|---|---|
| Privacy policy and network audit: find what MediaPipe's telemetry sends, try shipping without `INTERNET`, state it exactly | [#36](https://github.com/campey/coach-chicken/issues/36) | S-M | high | must |
| Remove the development aids from the session screen | [#37](https://github.com/campey/coach-chicken/issues/37) | S | medium | must |
| Google Play: internal test, the 12-tester 14-day closed test, release, **with the existing signing key** | [#34](https://github.com/campey/coach-chicken/issues/34) | M, plus ~3 weeks of waiting | high | must (start early) |
| App Store release: listing, privacy answers, App Review | [#35](https://github.com/campey/coach-chicken/issues/35) | M | high | must |
| Xcode 27 / the iOS 27 SDK | [#38](https://github.com/campey/coach-chicken/issues/38) | S | required | must, **by April 2027** |
| A 3D body people trust: a replay tool measuring floating, foot roll and contact error on real logs, then floor contacts, speed limits and blended point sources as constraints (the Gauss–Newton direction) | [#16](https://github.com/campey/coach-chicken/issues/16) | L (first steps M) | high | should |
| Share the card: the 3D player drawn into the shared picture | [#22](https://github.com/campey/coach-chicken/issues/22) | M-L | high | should |
| Debug pictures on iPhone, so iPhone testers' reports can be diagnosed | [#29](https://github.com/campey/coach-chicken/issues/29) | M | medium | should |
| The first league: accounts, a small server, planks this week (at most 3 a day, "3xP", ties by form score) on one league board, all-time totals, top-3 streaks (below) | | L | high | should |
| Accessibility basics: screen reader labels, contrast, reduced motion | | M | medium | should |
| Streak repair: forgiving a missed day (a simple rule first) | [#19](https://github.com/campey/coach-chicken/issues/19) | S-M | medium | nice |
| Gold building up with sparkles through the 60 s | [#24](https://github.com/campey/coach-chicken/issues/24) | M | medium | nice |
| Card stats in the session HUD (the HIIT slots are after 1.0) | [#23](https://github.com/campey/coach-chicken/issues/23) | S-M | medium | nice |

**Suggested order:** the quick musts (#36, #37) and starting Google Play (#34), whose 14-day test is the slow part; then #16's first steps and
#22 side by side; then the App Store submission (#35) and 1.0. #38 whenever, before April.

Housekeeping: close the application id change (#11, pull request #12: it would strand everyone's data, rule 5), and decide the ways of
working (#9, pull request #10).

## The first league (accounts and a server, MVP)

A small social layer early on, like Duolingo's leagues. It is the first thing that needs accounts and a server of ours, and the first data
that leaves the phone, so the privacy work (#36) and the stores' privacy answers must cover it.

- **The score is planks.** Each completed plank counts 1, **at most 3 a day** ("3xP"), like Duolingo's or Fortnite's dailies: it keeps the
  league about the habit, and clear of the stores' rules on encouraging extreme physical challenges. No separate XP to explain.
- **Boards:** **planks this week** (at most 21) drive the weekly league board; each person's **all-time planks** are their total; and the
  **top 3 current streaks** get their own board.
- **Ties go to form.** The weekly board ranks by planks, then by **form score**: the share of that week's plank time graded perfect (the
  card's "perfect" percentage, `CardStats.perfectFraction`), shown beside the count. Everyone who planks 3 a day ties at 21, so the form
  score is what separates them, and it rewards holding well rather than holding longer. Plank seconds or reps can come later if needed.
- **One league for everyone** until there are 20 or more regular users; then split into leagues with promotion and relegation.
- **Needs:** sign-in (Sign in with Apple, and Google), a display name, a small server that receives each completed plank (time, duration,
  grade and form score, never the camera picture or the pose), the board's screen, and a fair-play stance (planks are graded on the phone, so the server trusts the
  app; checks such as the cap and plausible timings, and the card's replay for anything disputed).
- **Size:** L. **ROI:** high (the streak calendar already brings people back; a league adds other people). Should, before or soon after 1.0.

## After 1.0

| Item | Issue | Effort | ROI |
|---|---|---|---|
| The in-app store: a Battle Pass and cosmetics through the stores' in-app purchases (decision 1) | | L | high |
| League growth: split into leagues with promotion and relegation at 20+ regular users | | M | medium |
| A real-money league, on our own payments rails, after legal advice (decision 1) | | L | high, if it's legal where it runs |
| A second exercise and the chooser, starting with push-ups (reps need a counter and a different card) | [#6](https://github.com/campey/coach-chicken/issues/6) | L for the first, M for each after | high |
| The full Gauss–Newton fit of the skeleton over a window, then a learned pose prior | [#16](https://github.com/campey/coach-chicken/issues/16) | L | high |
| Video loop tests: drive the whole app from a recorded video, on both phones | [#13](https://github.com/campey/coach-chicken/issues/13) | L | medium |
| HIIT workouts: exercise slots in the HUD | [#23](https://github.com/campey/coach-chicken/issues/23) | L | medium |
| A second location and a scene chooser (the scenes are already pluggable and saved per plank) | | M | medium |
| Real chicken sounds (recordings of the actual squeaky chicken, in the private content repository) | | S | medium |
| Restyle the remaining screens in the game HUD: past-day cards, the "A chicken?" page, the reminder dialog, the menu | | S-M | medium |
| Confirm on a phone which way the scene pans when it turns ([DEVICE-CHECKLIST.md](DEVICE-CHECKLIST.md)) | | S | low |
| A Gradle wrapper and issue templates | | S | low |

## Later

- **Stats and history:** totals, best streak, longest plank, share of perfect form, a trend over time, from the stored recordings.
- **Localisation**, after accessibility.
- **A session that survives leaving the app** (a foreground service).
- **Layouts:** a light theme, tablets and foldables, a portrait session from a distance.
- **Storage housekeeping:** a plank recording with its 3D points is 300-400 KB (Dec 2026), more since v3 keeps all 33 points, so a year of
  daily planks is well over 100 MB, and nothing is pruned. Compress or thin old recordings, or offer an export or archive.
- **Form feedback:** spoken or sounded hints when form slips.
- **Dependency upkeep on a schedule:** MediaPipe, the target SDK (Play requires a recent one each year), Xcode (#38).
- **Optional rename** of the Kotlin package from `com.coachchicken`: cosmetic and invasive.

## Ideas, not scheduled

Achievements (golden egg tiers), seasonal scenes, extra chicken voice lines, a video of the replay to share, a home-screen widget showing the
streak, backing up to a cloud drive you choose.

## Not planned

Ads and analytics. Accounts and a server only for the league (above) and, later, a real-money league (decision 1): the plank itself, the
camera and the pose stay on the phone.
