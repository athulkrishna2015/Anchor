# Anchor Android

Full feature-parity Android app for mindful app blocking, short-form feed blocking, focus timers, and scheduled strict locks — combining **Anchor** (browser extension), **one sec**, and **Regain** with **Material 3 Expressive** UI and **zero paywalls, subscriptions, ads, or app limits**.

## Download

<a href="https://f-droid.org/packages/com.athulkrishna.anchor/"><img src="https://f-droid.org/badge/get-it-on.png" alt="Get it on F-Droid" height="48"></a>
<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.athulkrishna.anchor%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fathulkrishna2015%2FAnchor%22%2C%22author%22%3A%22athulkrishna2015%22%2C%22name%22%3A%22Anchor%20Android%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Afalse%2C%5C%22fallbackToOlderReleases%5C%22%3Atrue%2C%5C%22filterReleaseTitlesByRegEx%5C%22%3A%5C%22Anchor%20Android%5C%22%2C%5C%22sortMethodChoice%5C%22%3A%5C%22date%5C%22%2C%5C%22versionExtractionRegEx%5C%22%3A%5C%22%5C%5C%5C%5Cd%2B%5C%5C%5C%5C.%5C%5C%5C%5Cd%2B%5C%5C%5C%5C.%5C%5C%5C%5Cd%2B%5C%22%2C%5C%22matchGroupToUse%5C%22%3A%5C%22%5C%22%2C%5C%22autoApkFilterByArch%5C%22%3Atrue%7D%22%7D"><img src="assets/badge_obtainium.png" alt="Get Anchor Android on Obtainium" height="48"></a>

Tap the badge on your phone to add Anchor Android to [Obtainium](https://github.com/ImranR98/Obtainium): it tracks this
repository's Android releases (the link is preconfigured to ignore
browser-extension releases), notifies you of new versions, and installs
updates, picking the APK for your phone's CPU. Or download the signed APK
manually from the
[android-v1.1.5 release](https://github.com/athulkrishna2015/Anchor/releases/tag/android-v1.1.5)
(`arm64-v8a` for most phones, or `universal` for any CPU).

## Features

- **Unlimited App & Website Blocking (100% Free)**: Block any installed app, browser domain, or adult/NSFW domain with no 1-app cap.
- **Full Intervention Suite**:
  - **Breath** (expand/hold/contract breathing orb + animated countdown, pauses when unfocused)
  - **Math Puzzle** (Easy / Medium / Hard arithmetic challenges; wrong answers regenerate a new puzzle)
  - **Hold to Unlock** (press-and-hold tactile challenge)
  - **Type Phrase** (customizable mindful affirmation typing challenge)
  - **State Your Intention** (work/study, quick reply, specific info, or mindless scrolling with extra math friction)
- **Short-Form Feed & Study Modes**:
  - Block **Instagram Reels**, **YouTube Shorts**, **Snapchat Spotlight**, and **Facebook Reels** automatically via Accessibility node inspection.
  - **Reel Limit Mode**: allow a fixed number of reels/shorts before triggering an intervention.
  - **YouTube Study Mode** & **Browser Study Mode**: suppress distracting feeds while keeping search and study content accessible.
- **Timed Re-Intervention & Live Countdown Notification**:
  - Choose an exact time budget (1–60 minutes) with haptic ticks.
  - Ongoing **"Don't Get Lost"** countdown notification showing remaining session minutes, followed by a timed re-intervention check-in when time expires.
- **Focus Timer (Regain-style)**:
  - **Pomodoro** (configurable focus, short break, long break, and cycles), **Countdown**, and **Stopwatch** modes with optional Strict Mode blocking.
- **Strict Schedules & Tamper Protection**:
  - Overnight-safe weekly schedules (correctly handles schedules crossing midnight, e.g. `22:00`–`06:00`).
  - Strict Mode locks settings during active schedules, plus optional anti-uninstall / Settings tamper guard.
- **Local-First Insights**:
  - Daily resists, opens, time saved, streaks, and productive vs. distracted usage stats via `UsageStatsManager`.
- **Material 3 Expressive UI**:
  - Built with Jetpack Compose Material 3 (`1.4.0-alpha15` Expressive APIs: `MaterialExpressiveTheme`, `MotionScheme.expressive()`, `expressiveLightColorScheme()`, `LinearWavyProgressIndicator`, `CircularWavyProgressIndicator`, `ShortNavigationBar`).

## Screenshots

Recorded automatically in CI with [Roborazzi](https://github.com/takahirom/roborazzi) (`.github/workflows/screenshots.yml`) from a fresh install with demo data only — default settings, no attempts or logs. They regenerate whenever the Android UI changes.

<table>
<tr><td><img src="app/src/test/screenshots/com.athulkrishna.anchor.screenshot.ScreensScreenshotTest.overview.png" alt="Overview — protection status, setup checklist, time reclaimed" style="width:100%" /><br /><em>Overview — protection status, setup checklist, time reclaimed</em></td><td><img src="app/src/test/screenshots/com.athulkrishna.anchor.screenshot.ScreensScreenshotTest.focus.png" alt="Focus — Pomodoro / countdown / stopwatch timer" style="width:100%" /><br /><em>Focus — Pomodoro / countdown / stopwatch timer</em></td><td><img src="app/src/test/screenshots/com.athulkrishna.anchor.screenshot.ScreensScreenshotTest.block.png" alt="Block — apps, reels & websites" style="width:100%" /><br /><em>Block — apps, reels & websites</em></td><td><img src="app/src/test/screenshots/com.athulkrishna.anchor.screenshot.ScreensScreenshotTest.pause.png" alt="Pause — mindful intervention types" style="width:100%" /><br /><em>Pause — mindful intervention types</em></td><td><img src="app/src/test/screenshots/com.athulkrishna.anchor.screenshot.ScreensScreenshotTest.rules.png" alt="Rules — schedules, strict lock & settings" style="width:100%" /><br /><em>Rules — schedules, strict lock & settings</em></td></tr>
</table>

## Required Android Permissions

1. **Accessibility Service** (`AnchorAccessibilityService`): Detects foreground app switches, in-app Reels/Shorts/Spotlight surfaces, and browser URLs.
2. **Usage Access** (`PACKAGE_USAGE_STATS`): Powers daily app limits and screen-time insights.
3. **Display Over Other Apps** (`SYSTEM_ALERT_WINDOW`): Launches the full-screen intervention shield reliably from background.
4. **Notifications** (`POST_NOTIFICATIONS`, Android 13+): Powers the ongoing "Don't Get Lost" session countdown timer.

## Support

Anchor is free and open source, with no ads, trackers, or accounts. If it helps you reclaim your time, you can support its development on Ko-fi — one-time support, no account needed beyond Ko-fi's own checkout.

[![ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/D1D01W6NQT)

---

## License

The Anchor Android app is free software licensed under the
[GNU General Public License v3.0 or later](LICENSE) (GPL-3.0-or-later).
This license covers the Android app in this `android/` directory only; the
browser extension in the repository root remains under its original
authors' rights.

## Building Locally

```bash
./gradlew testDebugUnitTest assembleDebug
```

Documentation screenshots are recorded with Roborazzi in CI (see Screenshots above); locally: `./gradlew recordRoborazziDebug` to record, `./gradlew verifyRoborazziDebug` to compare against the committed references in `app/src/test/screenshots/`.

## GitHub Actions CI & Consistent Signing Key

The included workflow `.github/workflows/android-ci-release.yml` runs unit tests and builds Debug APK + Signed Release APK & AAB using the **exact same keystore on every build**, so Android allows seamless in-place updates without uninstalling.

### One-Time Keystore Setup

1. Generate your release keystore once (keep it safe offline and **never commit it**):
   ```bash
   chmod +x scripts/generate-keystore.sh
   ./scripts/generate-keystore.sh anchor-release.keystore anchor-release
   ```
2. Add these 4 Repository Secrets in **GitHub -> Settings -> Secrets and variables -> Actions**:
   - `KEYSTORE_BASE64`: Single-line Base64 output printed by the script
   - `KEYSTORE_PASSWORD`: Your keystore password
   - `KEY_ALIAS`: e.g. `anchor-release`
   - `KEY_PASSWORD`: Your key password (for PKCS12 keystores, match `KEYSTORE_PASSWORD`)
3. Push a version tag (e.g. `git tag v1.0.0 && git push origin v1.0.0`) or trigger the workflow manually in GitHub Actions to publish a signed GitHub Release.

## Reproducible builds (F-Droid)

Anchor Android releases are [reproducibly built](https://f-droid.org/docs/Reproducible_Builds/):
F-Droid rebuilds the app from source using the fdroiddata recipe (draft in
[`../fdroid/com.athulkrishna.anchor.yml`](../fdroid/com.athulkrishna.anchor.yml),
submitted as [fdroiddata MR !65280](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/65280))
and compares the result with the signed universal APK published on GitHub
releases (the recipe's `Binaries:` URL). If they match, F-Droid publishes the
developer-signed APK, so the F-Droid, GitHub and Obtainium builds all share
one signing key and update each other in place. Verified for 1.1.4: the
F-Droid build plus the release signature is byte-identical to
`anchor-android-v1.1.4-universal-signed.apk`
(sha256 `65f0e3a357e0d77ffacc011aaf53ddb649cb1afe8377c5655639c3b22544b388`).

To keep future releases reproducible:

- Keep `dependenciesInfo { includeInApk = false; includeInBundle = false }`
  in `app/build.gradle.kts`. AGP's encrypted dependency-metadata signing
  block makes F-Droid's check-apk job reject the signed APK.
- Keep the universal APK asset name `anchor-android-v<version>-universal-signed.apk`
  under tag `android-v<version>` — the recipe's `Binaries:` URL is built
  from the version name.
- Keep the versionCode scheme (major*10000 + minor*100 + patch) and the
  defaults in `app/build.gradle.kts` in sync with the tag.
- Do not change the signing key. Its certificate SHA-256 is
  `7a94bcaae9c0a571c11f6d57e9d8be4ac4e79a93bb0d0a0471354f80ecb3e15b`
  (the recipe's `AllowedAPKSigningKeys`).
- Avoid timestamps, build paths or filesystem-order-dependent content in
  generated files, and keep AGP/build-tools versions pinned.

Verify a release yourself with
[apksigcopier](https://github.com/obfusk/apksigcopier): copy the signature
from the GitHub APK onto F-Droid's unsigned build and compare hashes.

```bash
apksigcopier copy anchor-android-v<version>-universal-signed.apk fdroid-unsigned.apk copied.apk
sha256sum anchor-android-v<version>-universal-signed.apk copied.apk   # must match
```

If a release ever fails to reproduce, F-Droid skips publishing that version:
fix the cause and ship a new version — never re-upload a different APK under
an existing version.
