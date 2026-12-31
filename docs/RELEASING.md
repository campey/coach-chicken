# Releasing

A release is a GitHub release with one signed APK attached: `aura-farm-vX.Y.Z.apk`. It is built by the **Release** workflow
(`.github/workflows/release.yml`), which runs the unit tests first and publishes only if they pass.

## How a release starts

Either of these starts it:

- **Commit a new version tag into the `RELEASE` file** (for example `v0.7.0`) and push. The workflow runs whenever `RELEASE` changes.
- **Push a git tag** like `v0.7.0`.

**The `RELEASE` trigger fires on a push to *any* branch**, and builds from that commit. So do not edit `RELEASE` on a feature branch to
"get it ready": it would publish from the branch before review. The normal sequence is:

1. Merge the pull request into `main`.
2. In a separate commit on `main`, change `RELEASE` to the new tag (the history shows these as "Release v0.6.0").
3. Watch the workflow. When it finishes, check the release (below).

A release that already exists is left alone ("nothing to do"), so re-pushing is harmless. To redo a version you must delete the
GitHub release and its tag first; it is usually better to cut the next patch version.

## Version numbers

The tag is `vMAJOR.MINOR.PATCH`. The workflow derives Android's version code from it: **`major*10000 + minor*100 + patch`** (v0.6.0 is
600, v1.2.3 is 10203). It always rises with the version, so a newer release installs over an older one. Never reuse or lower a code.
(An earlier scheme used the workflow's run number and produced a release with code 3, below the test builds already on a phone.)

## Signing

An APK installs over an earlier one only if both are signed with the **same key**. Releases are signed with a stable release
key held in four GitHub repository secrets (Settings, Secrets and variables, Actions):

| Secret | |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | The keystore file, base64 encoded (`base64 -w0 release.jks`) |
| `RELEASE_KEYSTORE_PASSWORD` | Its password |
| `RELEASE_KEY_ALIAS` | The key's alias |
| `RELEASE_KEY_PASSWORD` | The key's password |

The release key is the maintainer's own debug keystore, reused, so every test build the maintainer has installed is signed with the
same key as the releases: the certificate's SHA-256 starts `e99254b4…` (you can verify an APK with
`apksigner verify --print-certs file.apk`). **Without those secrets the workflow still works but signs with a throwaway key**, and
that APK will not install over any other build (it says so in the release notes).

**Custody.** The keystore and the passwords are kept outside the repository, in the maintainer's password manager. They must never be
committed (`.gitignore` excludes `*.jks` and `*.keystore`). If the key is lost, every existing install has to be uninstalled before a
new key's release can be installed, which wipes the saved planks, so tell people to **Back up data** first. To rotate it deliberately,
give the app a new application id (see below) instead.

## Checklist for a release

Before:

- [ ] `gradle :core:test` passes (CI will run it too, but find out first).
- [ ] The [device checklist](DEVICE-CHECKLIST.md) has been done on a phone, on a build as close to the release as possible.
- [ ] [CHANGELOG.md](../CHANGELOG.md) has an entry for this version, and `docs/release-notes/vX.Y.Z.md` has the full notes (the
      workflow publishes them as the release text, so they must be in the commit that changes `RELEASE`).
- [ ] If a data format changed, the compatibility tests are green and the release notes say what to do about old data.
- [ ] The README and the docs describe the app as it now is.

After the workflow finishes:

- [ ] The release exists, is not a draft, and has `aura-farm-vX.Y.Z.apk` attached.
- [ ] Download it and check: `aapt dump badging` shows the right package, version name and version code (code = formula above), and
      `apksigner verify --print-certs` shows the release certificate (`e99254b4…`).
- [ ] Installs over the previous release on a phone, and the planks are still there.
- [ ] The release page shows the notes from `docs/release-notes/vX.Y.Z.md` (not the generic text, which means the file was missing).
- [ ] The *iOS TestFlight* run ends with "submitted for beta review" (or "already submitted"); if it stopped at the testers step, see
      [the iPhone app](#the-iphone-app-testflight) for what to do.

## Release notes

Two places, for two readers: [CHANGELOG.md](../CHANGELOG.md) is a short list of what changed, release by release; `docs/release-notes/`
holds the full text for each release as it should appear on the GitHub release page (what's new, how to install or upgrade, known
issues). The Release workflow publishes `docs/release-notes/<tag>.md` as the release's text: without its title line (the release has
its own title), with links to other notes files made absolute (`v0.6.0.md` becomes a link into the repository at that tag). With no
notes file it writes a short generic text instead (install steps and a note about on-device processing). The notes can still be
edited on the release page afterwards (v0.8.0's were pasted by hand, before this).

## The package name change

Up to v0.5.0 the app was **Coach Chicken**, application id `com.coachchicken`. From v0.6.0 it is **Aura Farm**, application id
**`com.aurafarm`**.

Android identifies an app by its application id, so Aura Farm is a *different app* to Android: it installs next to Coach
Chicken instead of replacing it, has its own empty storage, and cannot read the old app's files. The way across is the backup
that already existed:

1. In Coach Chicken: menu, **Back up data**, and save the zip.
2. Install Aura Farm.
3. In Aura Farm: menu, **Restore data**, and choose the zip. It merges and never overwrites.
4. Check the calendar, then uninstall Coach Chicken (otherwise both apps send reminders).

Backups from every earlier version restore (the format did not change). The Kotlin package in the source is still `com.coachchicken`:
the source package is not what Android sees, and renaming every file would be a large change for no user-visible benefit.

**Treat the application id as permanent from here.** Changing it again strands everyone's data behind a manual backup and restore.

## The iPhone app: TestFlight

How the build works, and how to upload a test build from a branch before merging: [IOS-BUILD.md](IOS-BUILD.md).

The **iOS TestFlight** workflow (`.github/workflows/ios-testflight.yml`) builds the iPhone app, signs it and uploads it to
TestFlight. It runs when `RELEASE` changes on `main` (the same commit as the Android release) and can be started by hand
(Actions, iOS TestFlight, Run workflow). The version is the `RELEASE` tag without the `v`; the build number is the workflow's run
number, which always rises, as TestFlight requires.

Signing is Xcode's automatic signing through an **App Store Connect API key**: no certificates or profiles are stored. One-time setup:

1. **Register the bundle ID** `ws.labs.aurafarm` (developer.apple.com: Certificates, Identifiers & Profiles, Identifiers, +, App IDs,
   explicit). No capabilities are needed (the reminders are local notifications).
2. **Create the app record** in App Store Connect (Apps, +, New App, iOS, bundle ID `ws.labs.aurafarm`, name Aura Farm).
3. **Create an API key**: App Store Connect, Users and Access, Integrations, App Store Connect API, +. Give it the **Admin** role
   (**required**: with App Manager or Developer the upload fails with "Cloud signing permission error"; a key's role can't be changed later)
   (automatic signing creates the distribution certificate and profile in the cloud, which App Manager keys may not be allowed to
   do). Download the `.p8` (it can only be downloaded once) and note the Key ID and the Issuer ID.
4. **Add four repository secrets** (Settings, Secrets and variables, Actions):

| Secret | |
|---|---|
| `APPLE_TEAM_ID` | developer.apple.com, Membership: the Team ID |
| `APP_STORE_CONNECT_ISSUER_ID` | the Issuer ID from step 3 |
| `APP_STORE_CONNECT_KEY_ID` | the Key ID from step 3 |
| `APP_STORE_CONNECT_API_KEY` | the `.p8` file: its text as it is (`-----BEGIN PRIVATE KEY-----` ...), or base64 of it (`base64 -i AuthKey_XXXX.p8`); either works |

Without them the workflow says so and stops (it doesn't fail). Keep the `.p8` in the password manager; never commit it.

After the upload the workflow sends the build to the testers outside the team (`tools/testflight_distribute.py`, through the same
API key): it waits for Apple to process it, sets **What to Test** from the release notes' opening line (unless one was already written in App Store Connect, which is kept), adds it to **every external
tester group** (the public link's group among them; to limit it, set the repository variable `TESTFLIGHT_GROUPS` to group names,
comma-separated) and **submits it for beta review**. Internal testers see a build at once; external testers once Apple approves it,
usually within a day. Anyone can join through the **public link**, https://testflight.apple.com/join/wnNdTvkX (in the README and
the release notes).

If that step stops, the upload has still worked; the job says why and what to do:
- **Missing Compliance**: the build waits for its export compliance answer. That's a declaration to Apple, so the workflow doesn't
  make it: answer it in App Store Connect (TestFlight, the build), then run the workflow by hand (Actions, iOS TestFlight, Run
  workflow) with **distribute_only** set to the build number. That skips the build and only sends it to the testers.
- **Still processing** after 30 minutes: the same, once App Store Connect shows the build.
- Each step is safe to repeat: a build already in a group, or already submitted, is left as it is.

## If something goes wrong

- *The workflow failed on the tests:* nothing is published. Fix on a branch, merge, and start again (change `RELEASE` to the same
  tag if no release exists yet, or the next patch version).
- *The APK installs fresh but not over the previous release:* the signing key or the version code differs. Check both with
  `apksigner` and `aapt`. If the secrets were missing, the build used a throwaway key: add them and release the next patch version.
- *A bad release is published:* mark it as a pre-release or delete it from the Releases page and cut the next patch version; do not
  reuse the number.
