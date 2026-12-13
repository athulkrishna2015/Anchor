# Anchor

The infinite scroll. It's dangerously easy to scroll mindlessly for hours, especially when it comes to social media.
 
So what if we playfully visualised infinite scrolling as a deep sea dive, to help people experience their scrolling habit more tangibly?
 
Anchor is a browser extension which plays on this feeling of sinking. The further down you scroll, the deeper you dive — and you can watch as your screen slowly turns a dark blue, a little fish swims across your screen, and finally, you hit a (literal) rock bottom.

In this version, we have integrated **mindful interventions** right at the front gate, styled with clean vanilla architectures. When you open a target distracting website, Anchor pauses your access, directing your focus back to the real world before habits take over.

All our code is available on [GitHub](https://github.com/athulkrishna2015/Anchor) for you to play with and evolve.
Install on firefox: https://addons.mozilla.org/en-US/firefox/addon/anchor-scroll-reel-blocker/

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
## Screenshots

Captured from local demo builds with fictional data (`example.com`, sample stats) — no personal usage data, usernames, or real feeds are shown.

<img width="1554" alt="Anchor dashboard overview with demo stats" src="screenshots/dashboard.png" />
*Dashboard — prevented-attempt stats shown with demo numbers.*

<img width="1554" alt="Anchor mindful breathing intervention" src="screenshots/intervention.png" />
*Mindful intervention — the breathing pause shown before opening a blocked site (demo content).*

<img width="1554" alt="Anchor sinking depth meter over a feed" src="screenshots/sinking.png" />
*Sinking — the sea darkens and the depth marker climbs as you scroll (demo content).*

<img width="300" alt="Anchor popup with version and quick actions" src="screenshots/popup.png" />
*Popup — attempts today, saved time, quick block/allow toggle, running version.*

## Development

For architecture overview, local testing setup, and compilation instructions, see [DEVELOPMENT.md](DEVELOPMENT.md).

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
