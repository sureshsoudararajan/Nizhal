# Nizhal (நிழல்)

**An on-device, privacy-first, open-source, Material 3 photo & video gallery for Android — engineered for speed, hardware-backed encryption, zero telemetry, and strictly local media processing (with three optional HTTPS features).**

> **Version `1.6.0`** · **Package:** `com.nizhal.gallery` · **License:** [Apache-2.0](LICENSE) · **Min SDK:** Android 8.0 (API 26) · **Target SDK:** Android 17 (API 37)

[![License: Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![Android Min SDK](https://img.shields.io/badge/Min%20SDK-26%20(Android%208.0)-3DDC84.svg?logo=android)](app/build.gradle.kts)
[![Target SDK](https://img.shields.io/badge/Target%20SDK-37-3DDC84.svg?logo=android)](app/build.gradle.kts)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-7F52FF.svg?logo=kotlin)](gradle/libs.versions.toml)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-2026.12.00-4285F4.svg)](gradle/libs.versions.toml)
[![Network](https://img.shields.io/badge/Network-HTTPS%20Optional%20(3%20Features)-2E7D32.svg)](docs/PRIVACY_AND_NETWORK.md)

---

## Privacy & Network Transparency

Nizhal was originally built 100% offline with zero network permissions. Starting in **v1.3.0**, [AndroidManifest.xml](app/src/main/AndroidManifest.xml) declares `android.permission.INTERNET`, `android.permission.ACCESS_NETWORK_STATE`, and Android 13+ `android.permission.POST_NOTIFICATIONS` strictly for **three optional HTTPS-only features**, while all media browsing, editing, OCR, encrypted OCR content search, face grouping, duplicate detection, and labeling run **100% locally on-device**:

- **Three Optional HTTPS Uses (No Personal Data Sent):**
  1. **GitHub Release Update Check (`Settings > App updates`):** Queries `https://api.github.com/repos/sureshsoudararajan/Nizhal/releases/latest` manually or once every 24 hours via WorkManager (if enabled). Sends only standard HTTP headers (`Accept`, `User-Agent: Nizhal/<version>`). Opens the release page in your browser (`html_url`) and never installs APKs silently. Disable by choosing **Not now** or turning off **Check automatically**.
  2. **OCR Language Pack Downloads (`Settings > OCR languages`):** Downloads optional SHA-256-verified Tesseract `tessdata_fast` `.traineddata` packs (`125` languages total; only **English `eng`** ships in the APK). Disable by skipping extra languages or turning on **Wi-Fi only downloads**.
  3. **On-Device ML Model Downloads (`Settings > ML models`):** Downloads optional SHA-256-verified LiteRT `.tflite` models (`BlazeFace Full-Range`, `MobileFaceNet`, `MobileNetV3`, `EfficientNet-Lite2 INT8`; zero weights bundled in APK). Disable by leaving **Settings > Smart features** off or deleting downloaded models.
- **Media Never Leaves Device & Cleartext Blocked:** Photos, videos, Vault files, encrypted OCR text, and face embeddings never leave the device (`android:usesCleartextTraffic="false"` and `network_security_config.xml`). Full breakdown: [docs/PRIVACY_AND_NETWORK.md](docs/PRIVACY_AND_NETWORK.md).
- **Backup Disabled (`android:allowBackup="false"`):** Local Room indexes (including encrypted `ocr_indexed_text` and `ml_faces`), preferences, and encrypted vault archives are never backed up to external cloud storage.
- **Hardware-Backed Private Vault:** Encrypted vault files use per-file 256-bit keys wrapped by an `AndroidKeyStore` AES-256-GCM master key (`nizhal_vault_aes256_gcm_key_v2`, retaining legacy `nizhal_vault_aes256_gcm_key` read compatibility), and Vault photos stay excluded from public OCR search and ML indexing (ML opt-in only while unlocked in real mode).

---

## Screenshots

| Photos Timeline | Albums & Trash Card | Legacy Explorer Preview | Material 3 Settings |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home-timeline.jpg" alt="Nizhal Photos Timeline" width="210"/> | <img src="docs/screenshots/albums.jpg" alt="Nizhal Albums View" width="210"/> | <img src="docs/screenshots/file-manager.png" alt="Nizhal External Drive Explorer (legacy screenshot)" width="210"/> | <img src="docs/screenshots/settings.png" alt="Nizhal Appearance Settings" width="210"/> |
| Sticky date groups, grouping picker popup, scoped OCR/ML/name search, MKV discovery, and unified bottom-bar multi-select actions | Auto-discovered MediaStore buckets + custom albums, Trash card, automatic External Drive banner when mounted, and hidden folder toggle | SAF External Drive browsing, search, and on-demand checksums (note: standalone File Manager & Manage tab were replaced in v1.4.0) | Expandable Material 3 settings, 18 curated presets + HSV color wheel, OCR/ML controls, security controls, widgets, and localization |

---

## Core Features

### Media Browsing, Viewer & Playback
- **Adaptive Paging 3 Timeline & MKV/Container Discovery:** Cursor-windowed Paging 3 feed (`MediaPagingSource`, benchmarked up to 50,000 items) with `MediaStore.Files` fallback for MKV, WebM, AVI, MOV, and misclassified video MIME types, Day/Month/Year grouping picker popup, customizable grid columns (2–6), thumbnail sizes, date/time formatting (`SYSTEM`, `ISO`, `US`, `EU`, `READABLE`), TalkBack-accessible single-bar multi-selection actions (move to Vault, dynamic Favorite/Unfavorite & Pin/Unpin, rename single item, share, move to Trash, delete permanently), and scoped offline search (**All**, **File name**, **OCR text**, **ML categories**) with dynamic suggestions shown only from model-detected categories.
- **Default Encrypted Offline OCR Search & Viewer Text Extraction:** Powered by Apache-2.0 `Tesseract4Android` (`tessdata_fast`, moved into `:core:media` with `eng` bundled and 124 downloadable languages). By default, `OcrSearchIndexer` / `OcrIndexWorker` indexes public non-hidden non-excluded images in the background and stores extracted text encrypted at rest inside Room v4 (`ocr_indexed_text.encryptedText`, AES-256-GCM + AAD `"ocr_indexed_text.text"` via `VaultMetadataFieldCipher`). Zero plaintext OCR files exist on disk, memory cache is evicted on Vault/App Lock, new images are indexed automatically, and deleting or hiding an image immediately purges its OCR row. Manage **Auto-index text for search**, progress, **Re-scan**, and **Clear index** in **Settings > OCR languages**.
- **ExoPlayer Media3 Video Player (Gallery & Private Vault):** Live Media3 scrubbing mode (`setScrubbingModeEnabled(true)` + `SeekParameters.EXACT` during slider drags so full video frames follow forward/backward without thumbnail popups, icon flicker, or mid-drag resume saves); playback-only `FLAG_KEEP_SCREEN_ON` & `keepScreenOn` wake lock cleared on pause, end, stop, `onStop`, `onDestroy`, and audio-only playback across rotation and PiP ([VIDEO_PLAYER_MANUAL_TESTS.md](docs/VIDEO_PLAYER_MANUAL_TESTS.md)); tappable duration toggling live `-mm:ss` / `-h:mm:ss` remaining countdown; 7-mode aspect cycling (`Fit`, `Fill`, `Crop`, `16:9`, `4:3`, `1:1`, `Original`) with brief indicator overlay; persisted non-Vault per-video playback resume positions across viewer exits and process death (clearing automatically when finished); non-blocking `CLOSEST_SYNC` double-tap ±10s seek with cumulative animated feedback overlay; swipe brightness/volume gestures, external subtitles (`.srt`, `.vtt`, `.ass`, `.ssa`, `.ttml`), and `vault://stream/` encrypted streaming.
- **Albums, Validated Cover Reset, Trash & External Drive Explorer:** System MediaStore folders plus Room-backed custom albums with `hasCustomCover`-aware **Reset Cover** (validated cover URIs with automatic fallback to newest media), hidden albums list, `.nomedia` toggle support, **Trash card** (quota progress bar, chevron, 3-column thumbnail grid + Grid/List toggle, `All` / `Photos` / `Videos` filters, retention badges, long-press multi-select batch restore/delete, confirmation dialogs, and full-screen photo/video preview with no-disk-cache decryption), and **External Drive Explorer (`SAF`)** shown automatically on Albums whenever removable USB OTG / SD drives are mounted. On-demand per-algorithm file checksums (`MD5`, `SHA-1`, `SHA-256`, `SHA-512`) compute only the selected digest.

### Smart Grouping Tab, ML Models, OCR Packs & Updates
- **Dedicated Smart Grouping Tab (`SmartHubScreen`):** Optional bottom navigation tab (**Smart**) with People avatar carousel, 2-column category grid, inline gallery filtering, indexing progress/delta reporting, missing-model install prompts, and quick links to **Duplicates**, **Documents**, and **Blurry** review.
- **Settings & Resumable Downloader:** Dedicated **Settings > App updates**, **Settings > OCR languages**, **Settings > Smart features**, and **Settings > ML models** screens powered by a shared HTTPS `ResumableDownloader` (progress, cancel/pause, HTTP `Range` resume, retry, SHA-256 verification, Wi-Fi-only switch, mobile-data confirmation, and low-storage/offline/process-death recovery). Detailed setup and release publishing steps: [docs/RELEASE_AND_FEATURES_GUIDE.md](docs/RELEASE_AND_FEATURES_GUIDE.md).
- **On-Device People, Duplicates, Labels & Document Review (Zero Proprietary Models):** **BlazeFace Full-Range** (`1.0 MB`, Apache-2.0, `1024 px` decode, up to `24` faces/photo, swapped-eye/mouth alignment) + **MobileFaceNet** (`5.0 MB`, BSD-3-Clause, horizontal-flip TTA, quality-weighted centroids, safe unnamed `"Person N"` auto-merge) clustering with **AES-256-GCM encrypted face embeddings**; **MobileNetV3** (`3.9 MB`, Apache-2.0) + exact SHA-256 + `dHash` duplicate detection; **EfficientNet-Lite2 INT8** (`6.8 MB`, Apache-2.0, `ZipFile` metadata label loader) offline concept labeling & skin-tone/border-guarded document detection; incremental `SmartMediaIndexer` via WorkManager; **Clear ML data**; and default Vault exclusion.
- **GitHub Release Compatibility:** Publish releases by pushing a `vX.Y.Z` tag (e.g., `v1.6.0`) matching `CHANGELOG.md` and `compute_version_code.sh`; **App updates** compares GitHub's latest `tag_name` cleanly via semantic versioning.

### Built-In Pro Photo Editor (100% Pure Android / FOSS)
- **Interactive Crop & Transform:** Draggable corner/edge/move crop handles with rule-of-thirds overlay, 11 aspect ratios (`Free`, `1:1`, `4:5`, `5:4`, `4:3`, `3:4`, `3:2`, `2:3`, `16:9`, `9:16`, `21:9`), straighten, rotate (90°/180°/270°), and flip (horizontal/vertical).
- **Pro Adjustments, Filters & Histogram:** Exposure, Highlights, Shadows, Black/White points, Vibrance, Tint, Fade, Hue, Clarity, deterministic Film Grain, Vignette, O(W·H) sliding-window Blur, Sharpen, Pixelate, **Auto Enhance**, live RGB + Luma **Histogram** overlay, two-phase undo/redo transactions, and **21 ColorMatrix filter presets** with thumbnail previews and intensity slider.
- **Draw, Privacy Redaction, Styled Text, Watermark, Frames & Export:** 10 drawing tools (`Pen`, `Highlighter`, `Eraser`, `Line`, `Arrow`, `Rect`, `Circle`, plus selective `Blackout`, `Pixelate`, and `Blur` privacy redaction), undo/clear stroke, draggable styled text overlays (color, backdrop pill, size, bold/italic, rotation, delete), 6 watermark positions (including `Tiled`) with opacity & scale, 6 frame styles (including `Rounded`), aspect-preserving resize, and Export dialog (`JPEG`, `PNG`, `WebP`, quality, estimated size, preserve EXIF / strip GPS toggle, Save & Share).

### Streaming Encrypted Trash (`NZLT` v2) & External Drive (`SAF`)
- **Encrypted Trash Under Albums:** Fixed-memory 1 MiB chunked AES-256-GCM Recycle Bin encryption (`TrashCryptoEnvelope`, handling large videos without `OutOfMemoryError`) inside `filesDir/nizhal_trash` with a dynamic storage-aware quota (`25%` of total device storage, clamped `1 GiB–16 GiB`), encrypted `*.nzlt.thumb` video thumbnail sidecars, distinct quota vs free-space error messages, thumbnail grid + list toggle, `All` / `Photos` / `Videos` filters, retention countdown badges, long-press multi-select batch restore/delete, full-screen photo/video preview, instant secure delete, and automatic 30-day WorkManager purge.
- **Automatic External Drive (`SAF`) Explorer:** Automatically surfaces on Albums when removable drives are mounted (refreshed on `ON_RESUME`) with `DocumentsContract` nested breadcrumbs, `Up` navigation, read-only drive fallback, disconnect/error recovery UI, folder creation, renaming, instant search, tap-to-open, Share, on-demand per-algorithm checksums, Gallery import, and selected-item export.

### Private Vault, Key Hierarchy, Backup & Decoy PIN
- **PIN-Bound Vault Master Key (`VMK`) & `NZL2`/`NZL3`/`NZL4` Archives (`VAULT_CRYPTO_ARCHITECTURE.md`):**
  - Vault archives use per-file 256-bit Data Encryption Keys wrapped by a random 256-bit **Vault Master Key (`VMK`)** kept strictly in RAM while unlocked and wrapped independently per verifier (`PIN/Passphrase`, `Recovery Code`, `Security Questions`) with domain-separated AAD and `AndroidKeyStore` hardware protection.
  - **`NZL3` & `NZL4` Chunked Streaming Format (Videos & Large Media):** Encrypts files in 1 MiB AES-256-GCM chunks with per-chunk derived nonces and chunk-index/header AAD so ExoPlayer seeks and plays multi-GB movies directly via [VaultStreamDataSource.kt](feature/viewer/src/main/java/com/nizhal/gallery/feature/viewer/VaultStreamDataSource.kt) + `VaultRandomAccessReader` with ~1 MiB RAM and **zero** plaintext video temp files on disk.
  - **Original-Directory & Timestamp Restore:** Restoring vaulted media writes files back into their original relative folder (`DCIM/Camera`, `Pictures`, `Movies`, `Download`, etc.) with preserved capture/modification timestamps instead of forcing a separate `NizhalRestored` directory.
- **Portable Encrypted Vault Backup & Restore (`NZLB` v1):**
  - Export and restore passphrase-encrypted (`PBKDF2WithHmacSHA256` 120k iterations -> random Backup Master Key + 1 MiB chunked AES-256-GCM) vault backups via SAF that survive app uninstall and device changes without relying on `AndroidKeyStore`.
- **Fail-Closed Auth, 6-Digit PIN Default, Passphrase, Biometrics & Decoy PIN:**
  - New setups default to a **6-digit PIN** (`4–8` digits preserved) with an optional longer **Passphrase** mode (`>= 6` characters), monotonic reboot-aware lockout tracking, fail-closed `SecureLockStore` corruption recovery (`LockStoreRecoveryScreen`), `KeyPermanentlyInvalidatedException` detection with mandatory PIN-gated biometric re-enrollment, PIN verification before toggling security settings, and an isolated **Decoy PIN** (`docs/DECOY_PIN_DESIGN.md`) opening a separate empty vault.

### Personalization, Widgets, Localization & Inspector
- **Theming Engine & Collapsible Settings:** `SYSTEM`, `LIGHT`, `DARK`, true-black `AMOLED`, and `CUSTOM` theme modes, **18 presets** (17 curated palettes + Android 12+ Material You Dynamic Color), custom HSV accent color wheel, live font scaling, Reduced Animations accessibility toggle, and persistent expandable/collapsible Settings sections (minimized by default).
- **Shaped Offline Home Screen Gallery Widget:** Resizable Material widget (`GalleryWidgetProvider`, `WidgetShapeRenderer`) with **Square**, **Circle**, **Rounded Square**, and **Pill** shapes, custom preview layout in launcher widget pickers, configurable sources (**Recent Photos**, **Favorites**, **Random Memories**), auto-refresh schedule (`Manual`, `1h`, `6h`, `Daily`), captions, and **App Lock privacy shielding**.
- **Bilingual UI (English & Tamil / தமிழ்):** Complete English and Tamil translations (`values/strings_v2.xml`, `values-ta/strings_v2.xml`) switchable in-app.
- **Device & Storage Inspector:** Offline SoC, ABI, display DPI/refresh rate, memory, and sensor hardware diagnostics screen.

---

## Architecture & Cryptographic Diagrams

### 1. Multi-Module Clean Architecture

```mermaid
flowchart TD
    App[":app\n(MainActivity, NizhalNavHost, Hilt DI Root)"]

    subgraph Features["Feature Modules (Jetpack Compose + ViewModels)"]
        FHome[":feature:home"]
        FAlbums[":feature:albums"]
        FViewer[":feature:viewer"]
        FEditor[":feature:editor"]
        FPrivacy[":feature:privacy"]
        FMeta[":feature:metadata"]
        FSet[":feature:settings"]
        FAbout[":feature:about"]
        FDev[":feature:deviceinfo"]
    end

    subgraph Core["Core Domain & Data Modules"]
        CUI[":core:ui\n(Theme, 18 Presets, Components, EN/TA Strings)"]
        CMedia[":core:media\n(MediaStore Paging 3, SAF, OCR/ML Indexers, Trash)"]
        CSec[":core:security\n(VaultManager, AppLockManager, BiometricHelper)"]
        CDB[":core:database\n(Room v4: VaultMedia, CustomAlbums, Encrypted OCR/ML)"]
        CDS[":core:datastore\n(Preferences DataStore: Theme, Layout, Nav Order)"]
        CCom[":core:common\n(Formatters, Sort Enums, ProjectMetadata, Downloader)"]
    end

    App --> Features
    Features --> CUI
    Features --> CCom
    FHome --> CMedia
    FAlbums --> CMedia
    FViewer --> CMedia
    FViewer --> CSec
    FPrivacy --> CSec
    FPrivacy --> FViewer
    FSet --> CDS
    App --> CDB
    App --> CDS
    App --> CSec
```

### 2. Private Vault Envelope Encryption (`NZL2`, `NZL3` & `NZL4`) & Zero-Temp Video Streaming

```mermaid
flowchart LR
    Plain["Original Media\n(Photo or 5+ GB Video)"] --> WrapKey["Generate Random 256-bit File Key\nWrap with AndroidKeyStore Master Key\n(AES/GCM/NoPadding)"]
    WrapKey -->|Photos & Images| NZL2["NZL2 / NZL4 Archive\nAuthenticated Header + Wrapped Key + AES-256-GCM Payload"]
    WrapKey -->|Videos & Large Media| NZL3["NZL3 / NZL4 Chunked Archive\n1 MiB Chunks + XOR Chunk Nonce + Chunk Index AAD"]

    NZL2 -->|Vault Grid| ThumbMem["Encrypted .thumb Sidecar -> In-Memory Coil Fetcher\nNo Disk Cache; Memory Cache Cleared on Lock"]
    NZL2 -->|Vault Image Pager| Preview["Decrypt to cacheDir/vault_preview on Demand\nWiped on Lock, Timeout, Exit & Cold Start"]
    NZL3 -->|vault://stream/id| Stream["VaultRandomAccessReader + VaultStreamDataSource\nO(1) Chunk Seek in ~1 MiB RAM"]
    Stream --> Exo["AndroidX Media3 ExoPlayer\nZero Plaintext Disk File"]

    Pin["PIN / Recovery Code / Answers"] -->|"PBKDF2WithHmacSHA256<br/>100,000 iters v2 + 16B Salt"| EncPrefs["Encrypted DataStore\nAndroidKeyStore AES-256-GCM"]
```

### 3. CI / Signed Release Pipeline

```mermaid
flowchart LR
    Tag["Git Push Tag v1.6.0"] --> Secrets["Validate 4 Release Secrets\n& Decode PKCS12 Keystore"]
    Secrets --> Tests["./gradlew testDebugUnitTest"]
    Tests --> Release["./gradlew :app:assembleRelease\n(RELEASE_ABI_SPLITS=true)"]
    Release --> Debug["./gradlew :app:assembleDebug"]
    Debug --> Verify["apksigner verify --print-certs\n(All Release APKs Must Be Signed)"]
    Verify --> Assets["Package Release Assets\narm64-v8a · armeabi-v7a · x86 · x86_64 · universal · debug\n+ mapping.txt + sbom.cdx.json + SHA256SUMS.txt"]
```

---

## APK Variants & Installation

Download pre-built binaries from the **[GitHub Releases (`v1.6.0`)](https://github.com/sureshsoudararajan/Nizhal/releases/tag/v1.6.0)** page.

### Release Asset Matrix (`v1.6.0`)

| File Name | ABI / Variant | Recommended For | Signing Status |
| :--- | :--- | :--- | :--- |
| `nizhal-v1.6.0-arm64-v8a.apk` | `arm64-v8a` (64-bit ARM) | Modern phones & tablets (2018+, smallest size) | Signed (v1 + v2 + v3) |
| `nizhal-v1.6.0-armeabi-v7a.apk` | `armeabi-v7a` (32-bit ARM) | Older / entry-level 32-bit Android devices | Signed (v1 + v2 + v3) |
| `nizhal-v1.6.0-x86_64.apk` | `x86_64` | Desktop Android emulators & Chromebooks | Signed (v1 + v2 + v3) |
| `nizhal-v1.6.0-x86.apk` | `x86` | Legacy 32-bit x86 emulators / tablets | Signed (v1 + v2 + v3) |
| `nizhal-v1.6.0-universal.apk` | All ABIs bundled | Any Android 8.0+ device if unsure of CPU ABI | Signed (v1 + v2 + v3) |
| `nizhal-v1.6.0-debug.apk` | Debug (`com.nizhal.gallery.debug`) | Testing alongside release build (`.debug` suffix) | Android Debug Key |
| `nizhal-v1.6.0-mapping.txt` | R8 / ProGuard Mapping | Deobfuscating release stack traces | Build Artifact |
| `nizhal-v1.6.0-sbom.cdx.json` | CycloneDX SBOM | Software Bill of Materials & dependency audit | Build Artifact |
| `SHA256SUMS.txt` | SHA-256 Checksums | Verifying integrity of every release artifact | Checksum Manifest |

### Verify & Install via ADB

```bash
# Verify downloaded APK integrity
sha256sum -c SHA256SUMS.txt

# Install the arm64-v8a release APK onto a connected device
adb install -r nizhal-v1.6.0-arm64-v8a.apk

# Or install the standalone debug APK side-by-side
adb install -r nizhal-v1.6.0-debug.apk
```

> [!CAUTION]
> All Private Vault files and recovery secrets live strictly inside Nizhal's private app storage and Android Keystore. Clearing Android **App Storage / Data** or uninstalling the app permanently destroys Vault contents that have not been restored first.

---

## Project Structure

Nizhal is organized into **16 Gradle modules** defined in [settings.gradle.kts](settings.gradle.kts):

```text
Nizhal/
├── app/                   # Application entry, MainActivity, Navigation graph, ProGuard rules
├── core/
│   ├── common/            # Shared formatters, ProjectMetadata, ResumableDownloader, GitHub update client
│   ├── database/          # Room v4 database, DAOs, Entities (VaultMedia, CustomAlbum, Trash, Encrypted OCR/ML)
│   ├── datastore/         # Typed UserPreferences DataStore & bottom navigation customization
│   ├── media/             # Paging 3 MediaStore & Files queries, SAF helper, streaming Trash, OCR & Smart ML indexers
│   ├── security/          # VaultManager (NZL2-NZL4), VaultBackupManager (NZLB v1), AppLockManager, SecureLockStore, BiometricHelper
│   └── ui/                # Material 3 themes, 18 ColorPresets, custom wheel, expandable settings, EN & TA strings
├── feature/
│   ├── about/             # Version info, open-source licenses, developer support card, GitHub links
│   ├── albums/            # Folders, custom albums, Trash grid/preview, External Drive (SAF) & Smart Grouping hub
│   ├── deviceinfo/        # Offline SoC, display, RAM, ABI, and sensor hardware diagnostics
│   ├── editor/            # Pure-Android pro editor (crop handles, histogram, 21 filters, privacy redact, text, export)
│   ├── home/              # Paged timeline feed, grouping picker popup, encrypted OCR + smart search, batch actions
│   ├── metadata/          # Full EXIF & media metadata viewer
│   ├── privacy/           # Private Vault UI, Decoy PIN isolation, NZLB Backup/Restore, PIN/Passphrase & Biometrics
│   ├── settings/          # Expandable appearance, OCR auto-index/packs, Smart features, ML models, updates & widget controls
│   └── viewer/            # HorizontalPager viewer, OCR extraction dialog, ExoPlayer VideoPlayerView, subtitles & PiP
└── docs/                  # Architecture & Threat Model docs + screenshots embedded in documentation
```

---

## Building From Source

### Prerequisites

| Component | Required Version | Configuration File |
| :--- | :--- | :--- |
| **JDK** | Java 21 (Temurin / OpenJDK 21) | [app/build.gradle.kts](app/build.gradle.kts), [android-ci.yml](.github/workflows/android-ci.yml) |
| **Gradle Wrapper** | `9.9.3` (bundled `./gradlew`) | [gradle-wrapper.properties](gradle/wrapper/gradle-wrapper.properties) |
| **Android Gradle Plugin** | `9.5.3` | [gradle/libs.versions.toml](gradle/libs.versions.toml) |
| **Kotlin / KSP** | Kotlin `2.4.21` · KSP `2.3.14` | [gradle/libs.versions.toml](gradle/libs.versions.toml) |
| **Android SDK** | Compile/Target SDK `37` (`minorApiLevel = 2`) · Min SDK `26` | [app/build.gradle.kts](app/build.gradle.kts) |

### Local Build Commands

```bash
# Clone the repository
git clone git@github.com:sureshsoudararajan/Nizhal.git
cd Nizhal

# Run unit tests across app, core, and feature modules
./gradlew testDebugUnitTest

# Verify :core:security JaCoCo test coverage threshold (>= 70%)
./gradlew :core:security:jacocoTestDebugUnitTestCoverageVerification

# Run Detekt, ktlint, and Android Lint
./gradlew detekt ktlintCheck lint
```

### Signed Release Build Setup

To build locally signed multi-ABI and universal APKs, configure `keystore.properties` (ignored by [.gitignore](.gitignore) — **never commit keystores or passwords**):

```properties
storeFile=nizhal-release.keystore
storePassword=YOUR_KEYSTORE_PASSWORD
keyAlias=YOUR_KEY_ALIAS
keyPassword=YOUR_KEY_PASSWORD
```

Then run:

```bash
./gradlew :app:assembleRelease -PreleaseAbiSplits
```

Generated APKs are placed under `app/build/outputs/apk/release/` (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`, `universal`).

### GitHub Actions CI & Release Secrets

- **CI ([android-ci.yml](.github/workflows/android-ci.yml)):** Runs EN/TA localization parity checks, `testDebugUnitTest`, `:core:security:jacocoTestDebugUnitTestCoverageVerification`, `:app:assembleDebug`, Detekt, ktlint, and `lint` on every push to `main`/`develop` and pull requests targeting `main` (with actions pinned to commit SHAs).
- **Tagged Releases ([release.yml](.github/workflows/release.yml)):** Triggered automatically on `v*` tags (e.g., `v1.0.0`) or manual `workflow_dispatch` with strict tag validation, collision-free `versionCode` derivation, CHANGELOG release-notes extraction, R8 `mapping.txt`, and CycloneDX SBOM generation. Uses four GitHub Repository Secrets:
  - `RELEASE_KEYSTORE_BASE64`
  - `RELEASE_KEYSTORE_PASSWORD`
  - `RELEASE_KEY_ALIAS`
  - `RELEASE_KEY_PASSWORD`

---

## Dependencies & Open-Source Licenses

All library coordinates and exact versions below match [gradle/libs.versions.toml](gradle/libs.versions.toml):

| Category | Dependency / Artifact | Version | Purpose | License |
| :--- | :--- | :---: | :--- | :--- |
| **Build & Language** | `com.android.application` / `com.android.library` (AGP) | `9.5.3` | Android build system & ABI splits | Apache-2.0 |
| **Build & Language** | Kotlin & `org.jetbrains.kotlin.plugin.compose` | `2.4.21` | Kotlin compiler & Compose compiler plugin | Apache-2.0 |
| **Build & Language** | `com.google.devtools.ksp` (KSP) | `2.3.14` | Symbol processing for Room & Hilt | Apache-2.0 |
| **Build & Language** | `org.jetbrains.kotlinx:kotlinx-coroutines-android` | `1.11.0` | Asynchronous coroutines & Flow | Apache-2.0 |
| **UI & Compose** | `androidx.compose:compose-bom` (`ui`, `ui-graphics`, `ui-tooling-preview`, `material3`, `material3-window-size-class`, `material-icons-extended`, `animation`, `foundation`, `runtime`) | `2026.12.00` | Declarative Material 3 UI, Pager & animations | Apache-2.0 |
| **AndroidX Core** | `androidx.core:core-ktx` · `androidx.appcompat:appcompat` | `1.19.1` / `1.8.0` | Compat utilities & in-app per-app locale switching | Apache-2.0 |
| **AndroidX Core** | `androidx.activity:activity-compose` · `androidx.core:core-splashscreen` | `1.13.0` / `1.2.0` | Edge-to-edge activity & Android 12+ splash screen | Apache-2.0 |
| **Lifecycle & Nav** | `androidx.lifecycle:lifecycle-runtime-ktx`, `lifecycle-runtime-compose`, `lifecycle-viewmodel-compose` | `2.11.1` | Lifecycle-aware state collection & ViewModels | Apache-2.0 |
| **Lifecycle & Nav** | `androidx.navigation:navigation-compose` | `2.10.2` | Compose multi-module navigation host | Apache-2.0 |
| **DI** | `com.google.dagger:hilt-android`, `hilt-compiler` | `2.61` | Compile-time dependency injection | Apache-2.0 |
| **DI** | `androidx.hilt:hilt-navigation-compose` | `1.4.0` | Scoping ViewModels to navigation routes | Apache-2.0 |
| **Persistence** | `androidx.room:room-runtime`, `room-ktx`, `room-compiler`, `room-testing` | `2.8.5` | Local SQLite DB (Vault, Custom Albums, Trash, Playback, encrypted ML index) | Apache-2.0 |
| **Persistence** | `androidx.datastore:datastore-preferences` | `1.3.0` | Typed user preferences, OCR/ML & appearance settings | Apache-2.0 |
| **Media & Storage** | `io.coil-kt:coil-compose`, `coil-video` | `2.7.0` | Offline memory/disk image & video thumbnail decoding | Apache-2.0 |
| **Media & Storage** | `androidx.media3:media3-exoplayer`, `media3-ui`, `media3-session` | `1.11.1` | Local & encrypted stream video playback, external subtitles + PiP | Apache-2.0 |
| **Media & Storage** | `androidx.exifinterface:exifinterface` · `androidx.documentfile:documentfile` | `1.4.2` / `1.1.0` | EXIF metadata reading & SAF external SD/USB traversal | Apache-2.0 |
| **Offline OCR** | `cz.adaptech.tesseract4android:tesseract4android-openmp` | `4.9.0` | On-device offline OCR (`eng` bundled + 124 downloadable `tessdata_fast` languages) | Apache-2.0 |
| **On-Device ML** | `com.google.ai.edge.litert:litert` | `1.4.2` | On-device TFLite runtime for unbundled downloadable BlazeFace Full-Range, MobileFaceNet, MobileNetV3 & EfficientNet-Lite2 INT8 models | Apache-2.0 |
| **Background** | `androidx.work:work-runtime-ktx` | `2.12.0` | Background OCR/ML indexing, update checks & trash purge jobs | Apache-2.0 |
| **Security** | `androidx.biometric:biometric` · `androidx.security:security-crypto` | `1.4.0` / `1.1.0` | Fingerprint/face prompt & encrypted SharedPreferences | Apache-2.0 |
| **Testing** | `junit:junit` | `4.13.2` | JVM unit test runner | EPL-1.0 |
| **Testing** | `org.robolectric:robolectric` | `4.18.1` | Android framework & Compose UI Robolectric tests | MIT |
| **Testing** | `androidx.test:core`, `runner` · `androidx.test.ext:junit` · `androidx.test.espresso:espresso-core` · `kotlinx-coroutines-test` | `1.7.0` / `1.3.0` / `3.6.1` / `1.11.0` | Test harness, Compose test rules & coroutine test dispatchers | Apache-2.0 |

---

## Credits & Acknowledgments

Nizhal is built by **[Suresh Soundararajan](https://github.com/sureshsoudararajan)** using open-source software created by these communities:

- **Google / AndroidX & Jetpack Teams** — Jetpack Compose, Material 3, Media3 ExoPlayer, Room, DataStore, WorkManager, Biometric, Security Crypto, ExifInterface, DocumentFile, and Navigation.
- **JetBrains & Open-Source Contributors** — Kotlin, Kotlinx Coroutines, and KSP.
- **Coil Contributors** (`io.coil-kt`) — Fast, lightweight Compose image & video frame loading.
- **Dagger / Google** — Hilt compile-time dependency injection.
- **AdapTech / Tesseract4Android & Tesseract OCR** — FOSS offline text recognition (`eng` bundled + 124 downloadable `tessdata_fast` language packs).
- **JUnit, Robolectric & Espresso Teams** — Offline unit and Android framework verification tooling.

---

## Support the Developer

Nizhal is completely free, ad-free, and open-source. If Nizhal keeps your memories safe and makes your gallery experience better, you can support ongoing development through **GitHub Sponsors** or **UPI** (featuring a **Copy UPI ID** button and an offline scannable **UPI Payment QR Code** inside **Settings** and **About**):

- **Developer:** Suresh Soundararajan
- **GitHub Sponsors:** [https://github.com/sponsors/sureshsoudararajan](https://github.com/sponsors/sureshsoudararajan)
- **Fork / Custom Donation Handle:** Configured via `nizhalDeveloperUpiId` in [gradle.properties](gradle.properties) and overridable at build time via `-PnizhalDeveloperUpiId=<your-upi-id>` or `NIZHAL_DEVELOPER_UPI_ID` (pass an empty value to hide the UPI section on downstream forks).

---

## Contributing, Security & License

- **Contributing:** See [CONTRIBUTING.md](CONTRIBUTING.md) for code conventions, branch guidelines, and localization checklists (including Tamil `values-ta`).
- **Security:** See [SECURITY.md](SECURITY.md) for cryptographic architecture details and vulnerability reporting.
- **Changelog:** See [CHANGELOG.md](CHANGELOG.md) for release notes across `v1.0.0`–`v1.6.0`.
- **Code of Conduct:** See [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
- **License:** Distributed under the **Apache License 2.0**. See [LICENSE](LICENSE) for full terms.
