# Anchor

The infinite scroll. It's dangerously easy to scroll mindlessly for hours, especially when it comes to social media.
 
So what if we playfully visualised infinite scrolling as a deep sea dive, to help people experience their scrolling habit more tangibly?
 
Anchor is a browser extension which plays on this feeling of sinking. The further down you scroll, the deeper you dive — and you can watch as your screen slowly turns a dark blue, a little fish swims across your screen, and finally, you hit a (literal) rock bottom.

In this version, we have integrated **mindful interventions** right at the front gate, styled with clean vanilla architectures. When you open a target distracting website, Anchor pauses your access, directing your focus back to the real world before habits take over.

All our code is available on [GitHub](https://github.com/athulkrishna2015/Anchor) for you to play with and evolve.

## Download

**Browser extension — v4.1.1**

- **Firefox (recommended):** [Install from Firefox Add-ons](https://addons.mozilla.org/en-US/firefox/addon/anchor-scroll-reel-blocker/)
- **Firefox (signed XPI, manual install):** [anchor_scroll_reel_blocker-4.1.1.xpi](https://github.com/athulkrishna2015/Anchor/releases/download/v4.1.1/anchor_scroll_reel_blocker-4.1.1.xpi)
- **Chrome / Chromium (ZIP, load unpacked via `chrome://extensions`):** [anchor_chrome_v4.1.1.zip](https://github.com/athulkrishna2015/Anchor/releases/download/v4.1.1/anchor_chrome_v4.1.1_20261230_135354.zip)
- [Extension release notes](https://github.com/athulkrishna2015/Anchor/releases/tag/v4.1.1)

**Android app — 1.1.5**

- **APK for most phones (arm64-v8a):** [anchor-android-v1.1.5-arm64-v8a-signed.apk](https://github.com/athulkrishna2015/Anchor/releases/download/android-v1.1.5/anchor-android-v1.1.5-arm64-v8a-signed.apk)
- **Universal APK (any CPU):** [anchor-android-v1.1.5-universal-signed.apk](https://github.com/athulkrishna2015/Anchor/releases/download/android-v1.1.5/anchor-android-v1.1.5-universal-signed.apk)
- [All Android builds (armeabi-v7a, x86_64, AAB) and release notes](https://github.com/athulkrishna2015/Anchor/releases/tag/android-v1.1.5)
- **Automatic updates:** tap the badge on your phone to add Anchor Android to [Obtainium](https://github.com/ImranR98/Obtainium). It tracks this repository's Android releases (the link is preconfigured to ignore browser-extension releases), notifies you of new versions, and installs updates, picking the APK for your phone's CPU.

<a href="https://f-droid.org/packages/com.athulkrishna.anchor/"><img src="https://f-droid.org/badge/get-it-on.png" alt="Get it on F-Droid" height="48"></a>
<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.athulkrishna.anchor%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fathulkrishna2015%2FAnchor%22%2C%22author%22%3A%22athulkrishna2015%22%2C%22name%22%3A%22Anchor%20Android%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Afalse%2C%5C%22fallbackToOlderReleases%5C%22%3Atrue%2C%5C%22filterReleaseTitlesByRegEx%5C%22%3A%5C%22Anchor%20Android%5C%22%2C%5C%22sortMethodChoice%5C%22%3A%5C%22date%5C%22%2C%5C%22versionExtractionRegEx%5C%22%3A%5C%22%5C%5C%5C%5Cd%2B%5C%5C%5C%5C.%5C%5C%5C%5Cd%2B%5C%5C%5C%5C.%5C%5C%5C%5Cd%2B%5C%22%2C%5C%22matchGroupToUse%5C%22%3A%5C%22%5C%22%2C%5C%22autoApkFilterByArch%5C%22%3Atrue%7D%22%7D"><img src="android/assets/badge_obtainium.png" alt="Get Anchor Android on Obtainium" height="48"></a>

---

## Core Features

### 1. Sinking Scroll & Reel Blocker
*   **Virtual Sinking:** Watch the screen turn deep blue as you scroll past your buffer zone. A depth marker counts your meters until you hit rock bottom and scrolling blocks.
*   **Short-Form Video Blocker (Reels, Shorts, TikTok):** Automatically detects and tracks swiping on **YouTube Shorts** (`/shorts/`), **Instagram Reels** (`/reels/` or `/reel/`), and **TikTok** (`tiktok.com`). Swiping to a new video increases your watched count and moves the depth meter down. Once you hit your configured limit, downward swiping/scrolling is fully blocked (via mouse wheel, keys, and touchscreen gestures), but you can still swipe back up to previously watched content. On TikTok/Instagram, where swiping may not change the URL, a change of the dominant playing video also counts as a new reel. On feeds that scroll an inner container instead of the window (Reddit, X, Instagram), the depth meter follows the inner scroller.
*   **Performance Profiles:** Toggle animation density (High, Low, or None) to save CPU/battery.

### 2. Mindful Interventions
Anchor intercepts your access immediately upon visiting target websites and prompts you to pause:
*   **Breathing Exercise (Classic):** Guided inhale/exhale cycles showing custom breathing phrases, dynamic typography-based scale transitions, and your 24h attempts statistics.
*   **Breathing Exercise (Minimal):** A quiet, clean, textless circle pulse to calm your attention.
*   **Type Random Text / Math Puzzles:** Focus-deflecting friction tasks that force you to type verification codes or solve math equations. If a mistake is made, it instantly resets and generates a new puzzle.
*   **Healthy Alternatives:** Reminds you to read, stretch, or walk, with a delay timer if you choose to proceed.
*   **State Your Intention:** Forces you to checklist why you are opening the site, giving warning prompts for mindless browsing.
*   **Future Self Letter:** A letter from you in one year, holding today's visit count up against a year of traded evenings.

### 3. SPA Dashboard & Domain-Specific Overrides
A top navigation SPA dashboard (`dashboard.html`) managing everything:
*   **Overview Stats:** Displays prevented attempts, time saved, 24h history, and annualized savings.
*   **Dynamic Websites List:** Interactive list of blocked websites. Includes an enter-to-add search bar.
*   **Domain Details View:** Click any site in the breakdown to view its specific attempts history and toggle **app-specific settings** (such as customizing breathing duration, re-intervention timing, and sinking/reel blocker behavior).

### 4. Timed Visit Slider
*   Completing an intervention opens a full-screen time selector by default. Slide to select exactly how long you need the site, up to the configured re-intervention timer maximum, and Anchor will check back in after that period. The slider shows what those minutes trade away (book pages, walk metres, words learned), counts today's visits, and — on devices with a vibration motor — buzzes once per minute moved, so heavier choices literally feel heavier. Per site, the check-in intervention itself can be chosen separately (e.g. solve a math problem at every check-in). Repeat visits today earn longer pauses and streak reminders, the "mindless scrolling" intention answer must solve an equation to proceed (genuine reasons like work or messaging pass straight through), and hitting rock bottom calls out that the feed has nothing new. Genuine use is always one honest check-in away — the friction targets mindless opening, not intentional use.

### 5. Hourglass Re-Intervention Loops
*   Break infinite scroll loops with automatic re-intervention check-ins, enabled by default for all blocked sites. Anchor uses the timed visit slider duration for the active visit, capped by the configured re-intervention timer, then shows an animated **hourglass SVG screen**. Choose to close the tab or undergo another mindful pause.

### 6. Single-Click Popup Block/Allow Controls
*   The extension popup menu displays the attempts count for the active website in the last 24h. It features a contextual quick-action button at the bottom: **Exclude [domain]** or **Block [domain]** dynamically depending on the current tab location and operating mode.

---
<table>
<tr><td><img src="https://github.com/user-attachments/assets/27e20e8f-3a0c-471c-b4e2-0485f51e4019" alt="Hourglass re-intervention on Instagram — “Do you still need Instagram?”" style="width:100%" /><br /><em>Hourglass re-intervention on Instagram — “Do you still need Instagram?”</em></td><td><img src="https://github.com/user-attachments/assets/be02e883-38de-4dbb-a9d7-51b3515f29f7" alt="Basic Breath intervention — a guided breathing pause (with today's attempt count) before opening a blocked site." style="width:100%" /><br /><em>Basic Breath intervention — a guided breathing pause (with today's attempt count) before opening a blocked site.</em></td><td><img src="https://github.com/user-attachments/assets/faf56d3c-0773-4c01-9171-6527c1d0dd7e" alt="Dashboard Overview — total/last-24h/annualized time saved and the blocked-websites list." style="width:100%" /><br /><em>Dashboard Overview — total/last-24h/annualized time saved and the blocked-websites list.</em></td></tr>
<tr><td><img src="https://github.com/user-attachments/assets/678abdf3-8e0c-4d2b-80bf-ae6fad4a0a6c" alt="Customize tab, sinking settings — depth indicator, virtual depth, scroll buffer, reels limit/buffer, and animation density." style="width:100%" /><br /><em>Customize tab, sinking settings — depth indicator, virtual depth, scroll buffer, reels limit/buffer, and animation density.</em></td><td><img src="https://github.com/user-attachments/assets/7297c0f9-3eb4-44cd-832e-d1ccf62905dd" alt="Per-site details for Instagram — prevented attempts, trigger scope, and app-specific intervention settings." style="width:100%" /><br /><em>Per-site details for Instagram — prevented attempts, trigger scope, and app-specific intervention settings.</em></td><td><img src="https://github.com/user-attachments/assets/78c7d734-bc30-4527-bc6f-a5cb9bbe12d1" alt="Per-site intervention settings modal — pause duration, timed check-ins, and the sinking/reel blocker for one site." style="width:100%" /><br /><em>Per-site intervention settings modal — pause duration, timed check-ins, and the sinking/reel blocker for one site.</em></td></tr>
<tr><td><img src="https://github.com/user-attachments/assets/b86958f4-f262-46d9-84c6-92b0a2203b03" alt="Block tab — allowlist operating mode, target domains, focus schedules, and strict-mode lock." style="width:100%" /><br /><em>Block tab — allowlist operating mode, target domains, focus schedules, and strict-mode lock.</em></td><td><img src="https://github.com/user-attachments/assets/651ccba8-22ed-4cbc-a2cc-71b87cf3ad4c" alt="Customize tab, intervention types — Basic Breath (active), Minimal Breathing, and Type Random Text, with previews." style="width:100%" /><br /><em>Customize tab, intervention types — Basic Breath (active), Minimal Breathing, and Type Random Text, with previews.</em></td><td><img src="https://github.com/user-attachments/assets/d6705143-75da-4842-90cd-11e2d2ee8626" alt="Popup — attempts in the last 24 hours, time saved, dashboard shortcut, and quick block/allow toggle." style="width:100%" /><br /><em>Popup — attempts in the last 24 hours, time saved, dashboard shortcut, and quick block/allow toggle.</em></td></tr>
</table>


## Anchor Android

The same mindful-blocking idea as a native Android app in [`android/`](android/README.md): app/website blocking, breathing/math/hold interventions, Reels & Shorts blocking, focus timer, strict schedules, escalating delay, shared daily pool, daily open cap, notification silencing, and NFC/QR unlock — Material 3 Expressive, no paywalls. Signed APK/AAB releases are published from CI on `android-v*` tags.

<table>
<tr><td><img src="android/app/src/test/screenshots/com.athulkrishna.anchor.screenshot.ScreensScreenshotTest.overview.png" alt="Overview — protection status, setup checklist, time reclaimed" style="width:100%" /><br /><em>Overview — protection status, setup checklist, time reclaimed</em></td><td><img src="android/app/src/test/screenshots/com.athulkrishna.anchor.screenshot.ScreensScreenshotTest.focus.png" alt="Focus — Pomodoro / countdown / stopwatch timer" style="width:100%" /><br /><em>Focus — Pomodoro / countdown / stopwatch timer</em></td><td><img src="android/app/src/test/screenshots/com.athulkrishna.anchor.screenshot.ScreensScreenshotTest.block.png" alt="Block — apps, reels & websites" style="width:100%" /><br /><em>Block — apps, reels & websites</em></td><td><img src="android/app/src/test/screenshots/com.athulkrishna.anchor.screenshot.ScreensScreenshotTest.pause.png" alt="Pause — mindful intervention types" style="width:100%" /><br /><em>Pause — mindful intervention types</em></td><td><img src="android/app/src/test/screenshots/com.athulkrishna.anchor.screenshot.ScreensScreenshotTest.rules.png" alt="Rules — schedules, strict lock & settings" style="width:100%" /><br /><em>Rules — schedules, strict lock & settings</em></td></tr>
</table>

Screenshots are recorded automatically in CI with Roborazzi from a fresh install (demo data only) and regenerate when the Android UI changes.

## Development

For architecture overview, local testing setup, and compilation instructions, see [DEVELOPMENT.md](DEVELOPMENT.md).

---

## Support

Anchor is free and open source, with no ads, trackers, or accounts. If it helps you reclaim your time, you can support its development on Ko-fi — one-time support, no account needed beyond Ko-fi's own checkout.

[![ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/D1D01W6NQT)

---

## Changelog

See the full release history in [CHANGELOG.md](CHANGELOG.md).

---

## Project created by:
*   [Brendan Browne-Adams](https://www.brendanbrownedesigns.com/)
*   [Lahari Goswami](https://laharigoswami.cargo.site)
*   [Miki Chiu](https://www.mikichiu.com)
*   [Tayo Kopfer](https://tayo.co.za)
*   [Twomuch Studio](https://twomuch.studio)

**Maintained & extended by:**
*   [athulkrishna2015](https://github.com/athulkrishna2015)

**Forked from the original by:**
*   [benjchan/Anchor](https://github.com/benjchan/Anchor)
