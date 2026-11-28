# Changelog

All notable changes to **Nizhal** are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [Unreleased]

### Security
- Removed silent `MediaStore.Images` public saving of plaintext vault recovery-code screenshots (`Pictures/Nizhal/nizhal_recovery_*.png`); replaced with a `FLAG_SECURE`-protected dialog and a user-initiated Storage Access Framework (`CreateDocument`) export gated by an explicit security warning.
- Excluded any legacy `Pictures/Nizhal/nizhal_recovery_*` files from the in-app media timeline (`MediaRepositoryImpl`).
- Clarified PIN rules in UI and documentation: new PINs require strictly 4 or 6 digits while existing 5/7/8-digit legacy PINs keep verifying cleanly.
- Upgraded `AppLockManager` PBKDF2-HMAC-SHA256 credential records to versioned `v2:iterations:salt:hash` (`600,000` iterations) with transparent off-main-thread re-hashing of legacy `65,536`-iteration entries on successful verification.

---

## [1.0.1] - 2026-11-28

Maintenance and media-playback release for **Nizhal** (`com.nizhal.gallery`).

### Added
- **Upgraded In-Built Video Player (Gallery, Private Vault & External Intents):**
  - Vertical right-side swipe gestures (down-to-up increases, up-to-down decreases) for media sound level and left-side vertical swipe gestures for screen brightness with live vertical bar HUDs (`VideoPlayerView.kt`).
  - Dedicated `-10s` / `+10s` seek buttons (`Replay10` / `Forward10`) and left/right double-tap 10-second seek support with feedback pill overlays (full support for Private Vault `NZL3` streaming & decrypted playback).
  - Portrait / Landscape screen orientation toggle button inside player controls.
  - Subtitle background style selector inside the player Subtitles menu and Viewer Settings supporting **Transparent** (default, dark outline for readability), **Black**, and **White** backgrounds.
- **Automatic & Clean Picture-in-Picture (PiP):**
  - Automatically enters PiP when minimizing the app during active video playback (`setAutoEnterEnabled` on Android 12+ and `onUserLeaveHint` on Android 8–11).
  - Hides top bar, action icons (`Share`, `Favorite`, `Rotate`, `Info`, `Delete`), and player control bars in PiP mode so only clean video and OS fullscreen controls remain visible.
- **GitHub Sponsors Integration:**
  - Added `.github/FUNDING.yml` enabling the repository Sponsor button for `@sureshsoudararajan`.
  - Updated the Developer Support card in Settings & About to keep **Copy UPI ID** (`sureshsoundararajan18@ptyes`) alongside a direct **Sponsor** button linking to GitHub Sponsors (replacing the direct UPI app launch button).

### Fixed
- **Clean Video Playback Chrome (Portrait & Landscape):** Removed the gallery bottom action bar (`Share`, `Rotate`, `Favorite`, `Info`, `Delete`) and Vault bottom action bar during video playback in both portrait and landscape (moving video actions cleanly to the top-right overflow menu / top bar), and added automatic 2.5s control chrome hiding once playback starts.
- **Appearance Color Presets After Custom Wheel:** Selecting any Color Preset or enabling Dynamic Color after applying a Custom Color Wheel accent now exits `ThemeMode.CUSTOM` back to the user's previous non-custom theme mode (`LIGHT`, `DARK`, `AMOLED`, or `SYSTEM`), immediately applying the selected preset cleanly (`UserPreferencesRepository`, `AppearanceScreen`).

---

## [1.0.0] - 2026-11-28

Initial stable open-source release of **Nizhal** (`com.nizhal.gallery`).

### Added
- **Completely Offline Gallery Architecture (Zero `INTERNET` Permission):**
  - 17-module Jetpack Compose + Material 3 Clean Architecture (`app`, 6 `core` modules, 10 `feature` modules).
  - Full MediaStore photo & video indexing with fast timeline views (Day, Month, Year grouping), customizable grid columns (2–6), thumbnail sizes, date/time formatters (`SYSTEM`, `ISO`, `US`, `EU`, `READABLE`), sorting, Favorites filter, and multi-select batch actions (Move to Vault, Favorite, Share, Move to Trash, Permanent Delete).
- **Media Viewer, Slideshow & Video Player:**
  - `HorizontalPager` full-screen viewer with up to 5x pinch-to-zoom, double-tap zoom, temporary rotation preview, configurable slideshow timer/loop, full EXIF metadata screen, and Home/Lock/Both wallpaper setter.
  - AndroidX Media3 ExoPlayer video player with swipe brightness/volume gestures, Picture-in-Picture (PiP), playback position resume, and start-muted preference.
- **Albums & Non-Destructive Image Editor:**
  - Auto-detected device folders alongside Room-backed custom albums, custom album cover selection, hidden albums view, and `.nomedia` visibility management.
  - On-device editor supporting crop, aspect ratios, rotate, flip, brightness/contrast/saturation/warmth adjustments, presets, and drawing annotations.
- **File Manager & Cleanup Utilities:**
  - Internal device storage overview with separate Photos and Videos storage metrics.
  - External storage browsing via Android **Storage Access Framework (SAF)** for SD cards and USB OTG drives.
  - Offline cleanup utilities: duplicate hash finder, large media locator, blur detector, screenshot manager, and recoverable in-app Recycle Bin (Trash).
- **Private Vault & Local Security:**
  - **Hybrid AES-256-GCM Encryption (`NZL2` & `NZL3`):** Per-file 256-bit keys wrapped by an `AndroidKeyStore` AES-256-GCM master key (`nizhal_vault_aes256_gcm_key`).
  - **Instant Multi-GB Video Streaming (`NZL3`):** 1 MiB chunked authenticated encryption with `VaultRandomAccessReader` + `VaultStreamDataSource` (`vault://stream/`) enabling instant ExoPlayer playback and scrubbing in ~1 MiB RAM without creating plaintext temp files.
  - **Swipeable Encrypted Vault Pager Viewer:** Horizontal swipe navigation across Vault photos & videos with pinch-to-zoom, auto-pausing off-page videos, automatic on-swipe preview decryption, and strict Restore blocking while decryption is in progress.
  - **Local Lock & Recovery:** PBKDF2-HMAC-SHA256 (65,536 iterations) 4–8 digit PIN, Biometric unlock, App Lock, 2 custom Security Questions, and a 12-character Recovery Code with a dedicated **Screenshot Recovery Code** save button.
  - **Stealth & Data Safety Controls:** Show/Hide Vault toggle in the bottom navigation bar, customizable navigation tab order, configurable auto-lock delay, and an explicit App Storage warning banner explaining Vault storage accounting and Clear Data behavior.
- **Personalization & Bilingual Support:**
  - `SYSTEM`, `LIGHT`, `DARK`, OLED `AMOLED`, and `CUSTOM` theme modes, **18 color presets** (17 curated palettes + Android 12+ Material You Dynamic Color), custom HSV accent color wheel, live font scale slider, and Reduced Animations accessibility toggle.
  - Full **English** and **Tamil (தமிழ்)** localizations (`values/strings_v2.xml` & `values-ta/strings_v2.xml`).
  - **Support the Developer Section:** Built-in developer support card in Settings and About (`sureshsoundararajan18@ptyes` UPI copy and quick pay action).
  - Offline Hardware & Device Info inspector.
- **CI/CD & Signed Release Artifacts:**
  - GitHub Actions CI ([android-ci.yml](.github/workflows/android-ci.yml)) running unit tests, debug build, and Lint.
  - Signed Release workflow ([release.yml](.github/workflows/release.yml)) outputting signed architecture-specific APKs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`), signed `universal` APK, standalone `debug` APK, `SHA256SUMS.txt`, and source archives.
