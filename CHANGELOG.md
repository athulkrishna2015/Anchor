# Changelog

All notable changes to the Anchor extension will be documented in this file.

## [Unreleased]

### Added
- **Support links**: Ko-fi support button and full-width UPI/Bitcoin/Ethereum QR codes in the Android app (Rules tab, native button opening the browser — no remote scripts, QR images bundled), a Support link in the extension dashboard header, README Ko-fi buttons, and `.github/FUNDING.yml` for GitHub's Sponsor button.

## [1.1.5] - 2027-01-01

### Changed
- **Android store metadata**: moved the fastlane listing (texts, icon, screenshots, changelogs) from `android/fastlane/` to `android/app/fastlane/` so F-Droid finds it with the recipe's `subdir: android/app`. No behavior changes.

## [1.1.4] - 2027-01-01

### Changed
- **Android build metadata**: release APKs/AAB no longer embed AGP dependency metadata in the signing block, as required for F-Droid reproducible builds (F-Droid publishes the developer-signed APK after verifying it matches a from-source rebuild). No behavior changes.

## [1.1.3] - 2027-01-01

### Fixed
- **Android accessibility config**: corrected the AccessibilityService meta-data name so Android loads the service config; website blocking, Reels/Shorts detection, and the Settings guard now receive full window content.
- **Android system-app exemptions**: launchers, dialers, enabled keyboards, and Settings are always exempt in Block All Except Exclusions and Strict Focus modes, so Anchor can never lock you out of Home, calls, typing, or Settings.
- **Android Strict Focus persistence**: active focus sessions persist with their wall-clock end time and run a foreground countdown service, so clearing Recents keeps the countdown and sessions always expire cleanly instead of leaving apps stuck blocked.
- **Android notification silencing**: silencing now stops the moment a focus session ends, silenced notifications persist across process death, ongoing notifications are skipped, and the in-app digest shows the actual silenced notifications.
- **Android re-intervention and browser blocking**: re-intervention prompts only appear while you are still in the targeted app and show the real elapsed time; blocked browser pages navigate back so reopening the browser is not stuck on the blocked URL.
- **Android YouTube Shorts detection**: Shorts/Reels are now found by direct view-ID lookup instead of a depth-limited tree walk, so Shorts blocking works during playback and swiping; YouTube Study Mode blocks Shorts even when Reels blocking is off.

### Added
- **Android schedule editing**: focus schedule start and end times are editable with time pickers on each schedule card.
- **Android notification permission**: Anchor requests the notification permission on Android 13+ so focus countdowns are visible.

### Removed
- **Android unwired toggles**: removed the Split-Screen Guard and NFC/QR Unlock switches (and unused NFC permission) that were not wired to any behavior; store text now lists the six implemented interventions.

## [1.1.2] - 2027-01-01

### Changed
- **Android licensing**: the Android app is now licensed under GPL-3.0-or-later, with F-Droid listing metadata added in preparation for official F-Droid publication. No behavior changes.
- **Android versioning**: versionCode is now deterministic (major*10000 + minor*100 + patch), so source builds match release builds.

## [1.1.1] - 2026-12-30

### Changed
- **Android release size**: per-ABI signed APKs (arm64-v8a, armeabi-v7a, x86_64) plus a universal APK and AAB, with locale filtering, packaging excludes, and R8/resource-shrinking optimizations. Universal APK is about 5% smaller; pick the arm64-v8a APK for most phones.

## [4.1.1] - 2026-12-30

### Changed
- **Firefox Add-ons version**: advanced the browser package version to 4.1.1 so AMO accepts the update after rejecting 1.1.0 as older than the approved 4.1.0 release; browser behavior is unchanged.

## [1.1.0] - 2026-12-30

### Fixed
- **Android bypass recovery**: approved app-open bypasses and visit start times now persist across process death, expired bypasses are pruned, and a stale expiry check cannot remove a newly granted bypass.

## [4.1.0] - 2026-12-30

### Added
- **Escalating delay**: pause duration can scale automatically with today's open count (configurable step and maximum).
- **Shared daily distraction pool**: active minutes are tracked combined across all blocked domains, with a hard lock screen once the pool is exhausted — switching sites no longer bypasses the daily budget.
- **Daily open-count cap & productive redirect**: distracting sites hard-lock once the daily open cap is reached, with a sanitized "Go to Productive Destination" button.
- **Feed surgery & YouTube Study Mode**: optionally hides YouTube home recommendations, sidebar related videos, Shorts shelves, comments, and end screens, and replaces infinite timelines on Reddit, X, LinkedIn, and Facebook with a custom Focus Goal banner — even on non-blocked pages.
- **Anchor Android**: new `android/` app in this repo with escalating delay, shared daily pool, daily open cap, notification silencing with batched digest during focus sessions, physical NFC/QR unlock, and device-admin uninstall lock, built and tested by GitHub Actions.

## [4.0.4] - 2026-12-20

### Added
- **Local logs**: Anchor now records interventions, slider choices, navigation, and errors locally (capped at 300 entries, pruned oldest-first). Dashboard → Logs lists them newest-first and can export JSON or clear them — attach an export when reporting a bug so failures can be traced across page reloads and background restarts.

### Changed
- **Faster status checks**: pages that aren't targets no longer load the full attempts history, and per-site intervention overrides now inherit from the matched parent domain (e.g. `youtube.com` settings apply on `music.youtube.com`) unless an exact-domain override exists.
- **Strict focus schedule**: the dashboard strict lock now respects scheduled days, and the popup quick toggle is locked during strict focus hours so settings can't be changed around the lock.

### Fixed
- **Lost writes**: log appends and tab-bypass persistence are serialized, so concurrent tabs or a background-worker restart can no longer drop log entries or resurrect bypasses for closed tabs.
- **Custom pause duration**: the custom seconds field now accepts 1–300 (matching its clamp) instead of silently forcing a 21-second minimum.
- **Slider logging**: choosing a visit time on the slider now records a `slider.set` entry, and log batches the background worker misses are requeued instead of dropped.

## [4.0.3] - 2026-12-19

### Added
- **Update notifications**: after an automatic Chrome/Firefox update, Anchor shows a one-time "What's new in vX.Y.Z" link to the GitHub release the next time you open the popup or dashboard, so you learn about the new release without a forced tab opening. Dismiss it or open the release notes and it won't show again for that version.

## [4.0.2] - 2026-12-18

### Fixed
- Same code as 4.0.1 (post-slider hardening). 4.0.1 reached AMO but its signing workflow hit a transient download failure before attaching the signed XPI to the GitHub Release; 4.0.2 re-ships the identical fix with a complete release.

## [4.0.1] - 2026-12-18

### Fixed
- **Intermittent dead addon after the time slider**: if the background reply to the slider's Continue was lost (MV3 worker asleep/killed mid-message), the overlay never faded and the sink/re-intervention timer never started. Messaging now times out safely and proceeds, completion runs through a single guarded `finishIntervention()` with a sink-recovery retry, `init()` only marks itself initialized after its DOM/listeners succeed (so a one-time failure stays retryable instead of bricking the page), scroll/SPA ticks are error-isolated, Continue disables on first click, and our injected jQuery is captured up front so page-side `$` replacement can't break the sink.

## [4.0.0] - 2026-12-14

### Fixed
- Reel counting on TikTok: the dominant-video picker now always prefers the playing video over larger paused preloads, which previously froze the depth meter at 0m on TikTok's feed.
- Edge cases from a full feature sweep: trailing-dot domains (`youtube.com.`) now match; `localhost` is an accepted blocklist/allowlist entry instead of being silently dropped; TikTok messages/settings/login/upload pages are no longer treated as reel mode; math answers tolerate leading zeros (`042`); delay timers on Alternatives/Future Self stop when their overlay is removed; the time slider takes keyboard focus so arrow keys (with per-minute buzz) work immediately; `runWhenBodyExists` can no longer trap a page under the hide style if `documentElement` is briefly null; dashboard breakdown skips empty-host log rows.
- **Reduced motion**: creature/hourglass/breathing animations are effectively disabled under `prefers-reduced-motion`.

## [3.0.1] - 2026-12-13

### Fixed
- **Mobile layout for all addon UI**: added viewport metas and responsive rules so popup, dashboard, onboarding, and intervention overlays scale to phone widths instead of rendering squeezed desktop pages — dashboard stacks to one column with a wrapping header and scrollable modals, onboarding pads its card, the popup width is capped with `min(300px, 94vw)`, overlay type/breathing bubble are fluid (`clamp`/`min(..., vw)`), depth lines track `dvh`, and coarse pointers get 44px touch targets. Verified at 390px width with no horizontal overflow.

## [3.0.0] - 2026-12-13

Major release: the persuasive redesign (guilt-framed time slider with haptics, streaks, boredom gate, Future Self Letter, per-site check-in interventions) plus short-form and overlay-UI hardening that was staged as 2.2.6/2.2.7. 2.2.7 was never published; this supersedes it.

### Fixed
- **Vibrate console warnings**: `buzz()` now fails closed — it only calls `navigator.vibrate` within 5s of a real gesture inside the frame *and* with transient user activation active, so timer-driven buzzes no longer log "Blocked call to navigator.vibrate" (breath-phase, hourglass-arrival, and delay-complete buzzes were removed entirely; slider drags and typing still buzz from their gesture handlers). Note: 2.2.6 was already uploaded to AMO when this was caught, hence the quick 2.2.7.

## [2.2.6] - 2026-12-13

### Added
- **Time-cost slider**: moving the visit-time slider now shows what the selected minutes trade away (≈ pages of a book, metres of a walk, words of a new language) plus how many times you have already opened the site today.
- **Haptic feedback**: on devices with a vibration motor, each minute stepped on the slider buzzes once (heavier choices buzz more), with subtle buzzes on breath phases, check-in arrival, math answers, and delay completion. Toggle in Dashboard → Customize (`anchorHaptics`, on by default).
- **Future Self Letter intervention**: a letter from you in one year, confronting today's visit count scaled to a year of traded visits, with a delayed "open anyway" path.
- **Session-length guilt at check-ins**: the hourglass screen now states how long this stretch on the site has lasted.
- **Rotating urge lines** on the mindful check-in, sized by today's attempt count.
- **Per-site check-in intervention**: the site settings modal can now choose the re-intervention type per site (including solving a math problem at check-ins) instead of always reusing the global intervention.
- Dashboard cards (with previews) for the previously hidden Emotion, Alternatives, and Future Self interventions; an unknown stored intervention type now falls back to Basic Breath instead of trapping the user on a blank overlay.
- **Streaks & escalation**: consecutive days with a saved (closed-tab) pause are surfaced on the breathing, check-in, and Future Self screens; the pause lengthens with today's attempt count.
- **Boredom gate**: in State Your Intention, choosing "mindless scrolling" requires solving a quick equation before proceeding, while genuine reasons (work, messaging, lookup) pass straight through.
- **Rock-bottom note**: hitting the scroll floor shows "the feed has nothing new down here" at the exact doom-scroll moment.
- **Overlay UI hardening**: host-site CSS can no longer shrink overlay buttons below 44px, clip tall cards on short viewports (scrollable, auto-margin centering), or override Anchor's creature/hourglass keyframes (prefixed names).

## [2.2.5] - 2026-12-13

### Changed
- **Workflow-only releases**: GitHub Releases are created exclusively by GitHub Actions (`.github/workflows/release.yml`) — GitHub Release first, then Firefox Add-ons (AMO) upload, then the signed XPI is attached to the GitHub Release. No local signing/publishing. Same extension code as 2.2.4 (which was published to AMO before this rule); see repo `AGENTS.md`.

## [2.2.4] - 2026-12-11

### Fixed
- **Cross-browser messaging**: content scripts now use a single `extSendMessage` helper (Chrome callback API / Firefox `browser.*` promise API) instead of raw `chrome.runtime.sendMessage` callbacks.
- **Tab bypasses survive background restarts**: per-tab bypasses are mirrored to storage with expiries, so a service-worker restart no longer re-intervenes mid-cooldown or forgets `once`-mode bypasses. `once` mode no longer writes a domain cooldown.
- **Stats logging**: attempts are logged through a serialized queue (concurrent tabs no longer lose increments), actions are validated, and the log is pruned (>1 year / >10k entries) so it cannot grow past the storage quota.
- **Inner-scroller sites**: sinking/depth now also tracks scrolling inside inner feed containers (Reddit/X/Instagram-style feeds), not just window scroll; the site's own scroll handlers are no longer removed (namespaced handler).
- **Hidden-tab depth freeze**: scroll frames fall back to a timer when `requestAnimationFrame` is suspended in background tabs.
- **Duplicate DOM/listeners**: `init()` is now idempotent (no duplicate `.anchor`, `#anchor-blocker`, intervals, or wheel/touch/key listeners), sea creatures add a single whale instead of one per fish, and re-intervention timers/blockers cannot stack or fire over an existing overlay.
- **Form fighting**: rock-bottom and re-intervention scroll/key blockers no longer swallow Space/arrows while typing in page or overlay inputs.
- **Schedule handling**: malformed schedule times fall back safely, and when no weekdays are stored the schedule now applies to all days instead of silently assuming Mon–Fri.
- **NaN settings**: numeric settings (depth, buffers, durations, multipliers) are clamped/validated in the background, popup/dashboard saves, and the timed slider, so an empty or invalid field can no longer poison depth math with `NaN`.
- **Domain matching**: domains are normalized consistently (protocol/`www.` removal, case) in the background, dashboard, popup, and onboarding, so entries like `WWW.YouTube.com` or `https://youtube.com/feed` match correctly; invalid domains are rejected.
- **Reel counting**: TikTok/Instagram swipes that don't change the URL are now counted by dominant-video changes; reel-mode detection uses proper host/path matching (including `instagram.com/reels`).
- **Cancel navigation race**: "close this tab" with `closeTabOnLeave` off no longer redirects to Google if Back navigation succeeded.
- **Release safety**: `--sign` now fails hard without AMO credentials and a signed release refuses to publish an unsigned XPI.
- **Version label**: popup and dashboard header now show the running extension version (`vX.Y.Z`).

### Changed
- Upgraded bundled jQuery 3.2.1 → 3.7.1 (minified) and removed remote Google Fonts links (blocked by MV3 CSP anyway; system font stack fallback remains).
- Added `host_permissions` for the Google favicon service and a manifest `description`.
- Removed dead stub files (`content.js`/`background.js`/`popup.js`/`options.*`/`vendor.js` placeholders) from the package.
- Deduplicated the classic/minimal breathing interventions into one helper; stats log pruning is capped as noted above.

## [2.2.3] - 2026-11-28

### Fixed
- Re-intervention is a pure overlay: no scroll-to-top, no sink re-init, no body scroll lock; site media is paused during the check-in and resumed afterward without restarting.

## [2.2.2] - 2026-11-28

### Fixed
- Scroll depth is preserved after timed re-intervention check-ins (initial restore-based implementation, superseded by 2.2.3).

## [2.2.1] - 2026-11-28

### Changed
- Reverted experimental commits back to the known-good 2.1.7 baseline and re-uploaded to AMO under a new version number.

## [2.1.7] - 2026-10-04

### Changed
- Restored the extension source to the known-good snapshot at `3c6c29f`.
- Kept the reel-depth meter and existing route-based reel counting behavior from that snapshot.
- Bumped the packaged extension version to 2.1.7 for this release.

### Notes
- This release does not include the later experimental recycled-video cursor tracking or active-page timer changes.

## [2.1.0] - 2026-07-13

### Added
- **Custom App-Specific Duration**: Added a "Custom..." option in the app settings customization modal, allowing you to set a custom mindfulness pause duration (from 21 to 300 seconds).
- **Build Clean Flag**: Added a `--clean` flag to `make_extension.py` to delete old zip/xpi build files and keep only the latest generated packages.

### Fixed
- **Duplicated and New Tab Bypass**: Fixed a bug where duplicated tabs or tabs opened in a new tab bypassed the intervention.
- **Tab-Specific Cooldowns**: Enforced that active bypass sessions and cooldowns are tab-specific, ensuring new tabs are always properly intervened.
- **Mobile Breathing Timer & Animation Freeze**: Fixed a bug on touch and mobile devices where switching tab focus back and forth froze or failed to restart the breathing timer.
- **High CPU Usage**: Throttled window scroll listener using `requestAnimationFrame` and cached DOM selections to prevent layout thrashing and high CPU usage.

## [2.0.1] - 2026-06-29

### Fixed
- **Blocker First Load Bypass**: Fixed first load blocker bypass with status query retry loop and adjusted transition trigger delays.
- **Breathing Countdowns & Anti-Cheat**: Added breathing countdowns with anti-cheat reset and target load race condition fixes.
- **Mobile Reels Scroll Block**: Implemented mobile reels scroll block.

## [2.0.0] - 2026-06-28

### Added
- **Favicon Integration**: Shows high-resolution website favicons instead of emojis in the websites breakdown list, details header, and mindful pause overlays.
- **Intervention Type Play Previews**: Clicking the play button beside any card triggers an inline interactive simulation of that specific exercise (Classic Breathing, Minimal Breathing, or Math Puzzles).
- **Blocked Website Trigger Scope**: Configures the trigger scope rules (block domain & subdomains vs. exact hostname only) specifically per website in the details panel.
- **Dynamic Depth Meter on Reels**: Adapts the depth ruler and red marker to move down dynamically as you watch more Reels, Shorts, or TikToks.
- **Configurable Depth Display**: Adds a dashboard option to completely disable the depth indicator ruler and red dot.
- **Per-Site Sinking Controls**: Keeps Anchor Sinking and the Reel Blocker enabled by default for every blocked website, with a per-site override available in app-specific settings.
- **Default Timed Visit Check-Ins**: Removes the global Customize-tab cooldown/re-intervention controls. The timed slider and re-intervention loop are enabled by default for all blocked websites, with the slider maximum controlled by the re-intervention timer.
- **Touchscreen scrolling limits**: Enforces `touch-action: none` rules when limits are reached to fully support touchscreen and mobile scrolling limits.

## [1.5.0]

### Added
- **Top Bar SPA Navigation:** Replaced options pages with a topnav header SPA dashboard matching a premium visual style.
- **Website Details screen:** Added details SPA tab displaying urgereduction stats and app-specific configuration.
- **Domain Overrides:** Supports overriding blocker active state, breathing duration, and scroll check-in periods specifically per domain.
- **Dynamic Cooldown slider:** Integrated custom time selection slider on bypass.
- **Animated Hourglass:** Added flipping SVG hourglass re-interventions.
- **Popup Block Toggles:** Context-sensitive block/allow buttons inside the compact popup.

## [1.4.0]

### Added
- **Options Page:** Separated settings panel into a full-screen, high-quality Options page (`options.html` / `options.js` / `options.css`) to prevent popups from feeling cramped.
- **Premium Interventions Unlocked:** Added 5 mindful intervention styles, including character lengths, custom breathing phrases, and character set complexity options.
- **Focus Scheduling:** Implemented calendar schedules (select active weekdays and time bounds) to pause blocking outside focus hours.
- **Re-Interventions:** Added timer loops that check back in periodically during active browsing.
