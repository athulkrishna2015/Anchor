# Anchor Android

Full feature-parity Android app for mindful app blocking, short-form feed blocking, focus timers, and scheduled strict locks — combining **Anchor** (browser extension), **one sec**, and **Regain** with **Material 3 Expressive** UI and **zero paywalls, subscriptions, ads, or app limits**.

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

## Required Android Permissions

1. **Accessibility Service** (`AnchorAccessibilityService`): Detects foreground app switches, in-app Reels/Shorts/Spotlight surfaces, and browser URLs.
2. **Usage Access** (`PACKAGE_USAGE_STATS`): Powers daily app limits and screen-time insights.
3. **Display Over Other Apps** (`SYSTEM_ALERT_WINDOW`): Launches the full-screen intervention shield reliably from background.
4. **Notifications** (`POST_NOTIFICATIONS`, Android 13+): Powers the ongoing "Don't Get Lost" session countdown timer.

## Building Locally

```bash
./gradlew testDebugUnitTest assembleDebug
```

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
