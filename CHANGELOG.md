# Changelog

All notable changes to **Nizhal** are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [1.6.0] - 2026-12-27

### Added
- **Enhanced FOSS Face Recognition Pipeline:**
  - Raised face-detection decode resolution to `1024 px` when face indexing runs (keeping `512 px` for non-face tasks), expanded group-photo capacity from `10` to `24` faces per image, lowered detection threshold slightly to `0.55f`, and filtered tiny degenerate boxes (`< 2.5%`).
  - Added swapped-eye keypoint guarding and eye+mouth vertical proportion blending in `MlTfliteInferenceEngine.computeFaceAlignmentParams` for more consistent `112x112` `MobileFaceNet` crops.
  - Added horizontal-flip Test-Time Augmentation (TTA) when extracting `MobileFaceNet` embeddings (L2-normalized sum of original + flipped crops) to improve invariance to slight head yaw and uneven lighting.
  - Added face quality weighting (`PeopleClusteringEngine.computeFaceQualityWeight`: confidence, face area, frontal nose-to-eye symmetry, and sharpness) plus a post-indexing consolidation pass that safely merges duplicate default `"Person N"` clusters (`>= 0.72` cosine similarity) without ever touching user-renamed or hidden clusters. Bumped `faceCapVersion` to `_e2` so previously indexed libraries refresh automatically.
- **Enhanced Albums Trash UI & Banner Card:**
  - Upgraded `TrashScreen` with a dynamic quota `LinearProgressIndicator` banner (`"X item(s) • Y of Z"`, warning tint at `>= 85%`), `All` / `Photos` / `Videos` filter chips with counts, days-remaining retention badges (error tint at `<= 3d` left), confirmation dialogs before single/batch permanent deletes, clear error-detail states inside the preview dialog, and unified long-press multi-select mode (`Restore` / `Delete forever` bottom action bar + `Select all` + `BackHandler`).
  - Refined the Albums Trash card (`TrashBannerAlbumCard`) with a trailing chevron instead of a duplicate trash icon, inline quota progress bar when populated, and localized search matching (`trash`, `recycle`, `bin`, `recently deleted`, and localized title).
  - Added `TrashDaysRemainingTest` (`63` unit suites / `180` unit tests).

### Fixed
- **Recycle Bin Large-Movie Quota & Encrypted Video Thumbnail Sidecars:**
  - Replaced the fixed `1 GiB` Recycle Bin cap with a storage-aware quota (`25%` of total device storage, clamped `1 GiB–16 GiB`) so large 1080p movies (`2–4 GiB+`) move cleanly into Recycle Bin when free space allows, while scaling the safety free-space buffer (`128 MiB` for `>= 50 MiB` items, `512 KiB` otherwise).
  - Split Recycle Bin quota vs free-space failures into clear, localized English and Tamil messages (`repo_trash_quota_exceeded_detail` with used/limit, `repo_trash_free_space_exceeded` with needed/available) and added a pre-decrypt free-space guard on `decryptTrashToTempFile`.
  - Captured and stored an `NZLT` v2 encrypted JPEG thumbnail sidecar (`*.nzlt.thumb`) for trashed videos before removing the original, preferring the sidecar for instant grid/card covers, refusing full-file decryption for `> 64 MiB` videos lacking a sidecar, and securely wiping sidecars on rollback, restore, permanent delete, and 30-day purge.

### Maintenance & CI
- Merged Dependabot workflow updates `#16` (`gradle/actions/wrapper-validation` `6.5.0`), `#17` (`github/codeql-action` `v4.39.7`), and `#18` (`softprops/action-gh-release` `3.0.6`), and closed superseded Dependabot PRs `#6`–`#9`.

---

## [1.5.1] - 2026-12-26

### Added
- **Live Video Scrubbing (Media3 Scrubbing Mode):**
  - Enabled `@UnstableApi` Media3 scrubbing mode inside `VideoPlayerView`: starting a slider drag captures pre-scrub playing state, sets `SeekParameters.EXACT`, and calls `exoPlayer.setScrubbingModeEnabled(true)`; every `onValueChange` seeks live via `exoPlayer.seekTo(scrubPositionMs)` so the full video updates smoothly behind the controls (forward and backward, no thumbnail popup).
  - Releasing the slider (`onValueChangeFinished`) seeks to the final position, calls `setScrubbingModeEnabled(false)`, restores track state, and persists the final resume position.
  - Cancels scrubbing mode and resets `isScrubbing` cleanly if the page becomes inactive, the app enters the background (`ON_PAUSE`/`ON_STOP`/`ON_DESTROY`), or the player is disposed mid-drag without saving transient mid-drag resume positions.
  - Prevents mid-drag play/pause and audio/subtitle icon flicker, ignores `onIsPlayingChanged` and `STATE_ENDED` persistence while scrubbing, preserves playing-resumes vs paused-stays-paused behavior, and leaves double-tap and ±10s `CLOSEST_SYNC` skips unchanged.
  - Added pure unit tests for scrubbing helpers and real `ExoPlayer` scrubbing mode toggling in `VideoPlayerPlaybackFixTest` (62 unit suites / 176 unit tests).

### Fixed
- **Immediate Vault Lock Memory Cache Eviction:** Updated `NizhalApplication` to clear Coil's in-memory image cache immediately on Vault lock *before* switching to `Dispatchers.IO` to wipe preview files (and once more after the wipe to clear any in-flight decode). Ensures decrypted thumbnails leave RAM synchronously on lock and fixes the `VaultCoilCacheIsolationTest` timing race on busy CI runners.

---

## [1.5.0] - 2026-12-25

### Added
- **Default Offline OCR Indexing & Encrypted Content Search:**
  - Moved Apache-2.0 Tesseract4Android (`OfflineOcrManager` + bundled `eng.traineddata`) into `:core:media` and added incremental background indexing (`OcrSearchIndexer`, `OcrIndexWorker`), enabled by default via `ocrAutoIndexEnabled`.
  - Added Room v4 table `ocr_indexed_text` (`MIGRATION_3_4`, schema `4.json`) encrypted at rest with `AndroidKeyStore` AES-256-GCM and domain-separated AAD (`VaultMetadataFieldCipher.AAD_OCR_TEXT = "ocr_indexed_text.text"`). Zero plaintext OCR files are written outside the app database, and the lowercase in-memory search cache is evicted immediately on Vault/App Lock (`NizhalApplication`).
  - Merged encrypted OCR content matches and Smart ML matches directly into the main Home search grid and `selectAll()` (`MediaPagingSource`, `MediaRepositoryImpl`, `HomeViewModel`).
  - Strictly excludes Private Vault, Trash, Hidden, and Excluded folders from public OCR indexing, immediately deletes OCR rows when media is deleted or hidden, and schedules debounced indexing on new media changes and folder exclusion updates.
  - Added an **Auto-index text for search** toggle, progress indicator, **Re-scan**, and **Clear index** controls in `OcrLanguagesScreen`.
- **Upgraded Pure-Android / FOSS Photo Editor (`:feature:editor`):**
  - Rebuilt the editor with zero proprietary libraries or SDKs across `EditorModels`, `EditorBitmapProcessor`, `EditorViewModel`, `EditorToolPanels`, and `PhotoEditorScreen`.
  - **Interactive Crop & Transform:** Draggable corner/edge/move crop handles with rule-of-thirds grid, 11 aspect ratios (`Free`, `1:1`, `4:5`, `5:4`, `4:3`, `3:4`, `3:2`, `2:3`, `16:9`, `9:16`, `21:9`), straighten, rotate, and flip.
  - **Pro Adjustments & Histogram:** Exposure, Highlights, Shadows, Black/White points, Vibrance, Tint, Fade, Hue, Clarity, deterministic Film Grain, Vignette, O(W·H) sliding-window Blur, Sharpen, Pixelate, **Auto Enhance**, live RGB + Luma Histogram overlay, and two-phase undo/redo transactions.
  - **Filters, Draw & Privacy Redaction:** 21 ColorMatrix filter presets with thumbnail previews and intensity slider; 10 drawing tools (`Pen`, `Highlighter`, `Eraser` via `PorterDuff.Mode.CLEAR` layer, `Line`, `Arrow`, `Rect`, `Circle`, `Blackout`, `Pixelate`, `Blur` privacy redaction) plus undo/clear stroke.
  - **Text, Watermark, Frames & Export:** Draggable styled text overlays (color, backdrop pill, size, bold/italic, rotation, delete), 6 watermark positions (including `Tiled`) with opacity and scale, 6 frame styles (including `Rounded`), aspect-preserving resize, and an Export dialog (`JPEG`, `PNG`, `WebP`, quality slider, estimated file size, preserve EXIF / strip GPS toggle, Save & Share).
- **Scoped Home Search & Dynamic Model Suggestions:**
  - Added search scope pills (**All**, **File name**, **OCR text**, **ML categories**) in `HomeScreen` and `HomeViewModel` (`SearchScope`, `matchIdsOnly` in `MediaPagingSource` / `MediaRepository`) so users can search across all sources or restrict strictly to file names, encrypted OCR text, or on-device ML labels.
  - Replaced hardcoded `beach` / `food` / `document` search chips with dynamic suggestions driven strictly by non-empty model-detected categories (`observeSmartCategoryCounts()`), shown only for **All** and **ML categories** scopes once the model indexes matching photos.

### Fixed
- **EfficientNet-Lite2 Image Classification Label Loading:** Switched TFLite Metadata extraction in `MlTfliteInferenceEngine` from `ZipInputStream` to `ZipFile` because TFLite FlatBuffers prepend binary weights before the appended ZIP archive (previously causing `ZipInputStream.nextEntry` to return `null` and skip classification on every photo). Added preference for `labels_without_background.txt`, leading `"background"` label alignment, `DataType.INT8` input buffer quantization support, expanded ImageNet-1k keyword coverage in `SemanticLabelMapper` (keeping document guards conservative for portraits), and bumped the label heuristic version token (`_d3`) so existing libraries re-evaluate automatically without re-downloading weights.
- **Home Timeline Continuous Refresh Loop & Spinner:** Deduplicated `contentMatchIdsFlow` and `queryConfigFlow` in `HomeViewModel` so background OCR index updates no longer tear down and restart the `Pager` when search is inactive/empty. Debounced `MediaStore` `ContentObserver` refreshes (`800 ms`), removed double `PagingSource` invalidation in `MediaRepositoryImpl.refreshMedia()`, added `.distinctUntilChanged()` to Room visibility invalidations, refreshed on `hasStoragePermission` only on `false -> true` transitions, and scoped `PullToRefreshBox` spinner strictly to user-initiated pull-to-refresh (`HomeScreen`).
- **Update Dialog Raw Markdown Rendering:** Added a zero-dependency Compose `MarkdownText` renderer (`:core:ui`) used by `UpdateAvailableDialog` so GitHub Release changelogs render styled headings, nested bullets, numbered lists, rules, **bold**, *italic*, `` `inline code` ``, and link labels instead of raw `**` markers.
- **Albums "Reset Cover" & Custom Album Fallbacks:** Added `hasCustomCover` to `Album`, stopped `addMediaToCustomAlbum()` from locking in permanent custom covers, validated stale custom cover URIs in `getAlbums()` with fallback to the newest item for both folder and custom albums, emitted confirmation snackbars in `AlbumsViewModel`, and showed **Reset Cover** only when a custom cover is set (`AlbumsScreen`).

---

## [1.4.0] - 2026-12-23

### Added
- **Dedicated Smart Grouping Tab (`SmartHubScreen`):** Added a bottom navigation tab (**Smart**) with a Settings visibility/order toggle (`show_smart_tab`), featuring indexing status/delta reporting, missing-model install prompts, a people avatar carousel, a 2-column category grid with inline gallery filtering, and quick links to Duplicates, Documents, and Blurry photo review.
- **Trash Album Card, Thumbnail Grid & Full-Screen Preview:** Moved Trash into a dedicated card inside the **Albums** grid (with latest decrypted in-memory thumbnail cover, count, and size). Rebuilt `TrashScreen` with a 3-column thumbnail grid (default) + Grid/List toggle, video play overlays, long-press `Restore` / `Delete forever` menu, and a full-screen preview viewer (pinch-zoom/pan for photos and `VideoView` playback for videos) with strict no-disk-cache decryption and immediate secure wipe on close.
- **Automatic External Drive Explorer:** Shows an External Drive Explorer banner on **Albums** automatically only when one or more removable drives are mounted (refreshed on `ON_RESUME`), backed by SAF browsing (`ExternalDriveScreen`).
- **Timeline Grouping Picker Popup:** Replaced the cycling calendar icon next to Search on the Photos home screen with a dropdown popup to choose **Day**, **Month**, or **Year** directly (active option highlighted).
- **On-Demand Per-Algorithm Checksums:** Added `HashAlgorithm` and single-digest streaming `computeFileHash(uri, algorithm)`. `HashVerificationCard` now offers a **Compute checksum…** algorithm picker (`MD5`, `SHA-1`, `SHA-256`, `SHA-512`) to compute only the chosen digest.

### Changed
- **FOSS On-Device ML Model & Pipeline Upgrades (zero proprietary models):**
  - Upgraded face detector to Apache-2.0 **BlazeFace Full-Range** (`blaze_face_full_range.tflite`, 48×48 / 2304 anchors, aspect-ratio letterbox resize/unprojection, weighted NMS, and eye-landmark affine alignment before MobileFaceNet).
  - Upgraded image classifier to Apache-2.0 **EfficientNet-Lite2 INT8** (`efficientnet_lite2_int8.tflite`) with proper tensor `quantizationParams()` dequantization (legacy filenames kept for offline fallback).
  - Retained `mobilefacenet` (BSD-3-Clause) and `mobilenet_v3_small.tflite` (Apache-2.0).
  - Extracted `SmartMediaIndexer` from `SmartMediaRepository` with per-capability incremental signatures (`MlIndexSignature` / `MlTaskPlan`), bulk stale-row pruning (`deleteByMediaKeys`), lazy single-pass `ClusterCentroidIndex` decryption (O(D) incremental updates), unreadable-item tracking (`ERR=1`), EXIF orientation rotation, reusable direct `ByteBuffer`s, 2–4 CPU threads, per-model label caching, `ExistingWorkPolicy.KEEP`, throttled progress updates, and bokeh-resistant 3×3 tiled Laplacian variance.
- **Offline OCR Accuracy (FOSS Tesseract4Android):** Added pure-Kotlin preprocessing in `OfflineOcrManager` (upscaling small text to ~1600 px, 2nd–98th percentile contrast stretch, auto-inversion for dark backgrounds, subtle 3×3 unsharp mask), `OEM_LSTM_ONLY` initialization with fallback, `user_defined_dpi=300`, `preserve_interword_spaces=1`, `PSM_SPARSE_TEXT` retry when `PSM_AUTO` returns blank, and whitespace normalization.
- **About Nizhal Changelog:** Updated `about_release_summary` and added localized EN/TA recent highlights directly inside `AboutScreen`.

### Removed
- **File Manager & Manage Bottom Tab:** Fully removed the `:feature:manager` module, `FileManagerScreen`, `Screen.FileManager`, `BottomNavTab.FILES`, and the Settings Manage-tab toggle (legacy saved tab order values containing `FILES` are ignored cleanly on upgrade). Trash and mounted External Drive Explorer now live under **Albums**.

### Fixed
- **Dynamic Favorite / Unfavorite & Pin / Unpin Selection Toggles:** Tracked `allSelectedFavorites` and `allSelectedPinned` in `HomeViewModel` so selecting favorited or pinned items displays **Unfavorite** / **Unpin** accurately and applies the action cleanly across single and mixed selections.
- **Single Selection Action Menu:** Removed duplicate top-bar action icons during long-press multi-selection in `HomeScreen` and `AlbumDetailScreen` (top bar keeps `Close`, selection count, and `Select all`; all actions live in one unified bottom bar).
- **Human Photos Misclassified as Documents:** Reordered face detection ahead of document tagging using an O(1) zero-decryption `existingFaceKeys` set, added YCbCr skin-tone, colorfulness, and light-margin border guards to `isVisualDocumentCandidate`, added a `people` keyword concept with word-boundary matching and a `0.30f` document confidence minimum in `SemanticLabelMapper`, and bumped the label heuristic token (`_d2`) so previously misclassified portraits re-evaluate automatically.
- **Settings Theme Font Colors:** Applied `MaterialTheme.colorScheme.primary` to Settings navigation card titles (`OCR languages`, `Smart features`, `ML models`, `Appearance`, `Device information`, `About`) and explicit `onSurface` content colors on `extended.cardSurface` cards in `OcrLanguagesScreen`, `SmartFeaturesScreen`, and `MlModelsScreen`.

---

## [1.3.0] - 2026-12-15

### Added
- **GitHub Release Update Checker (`Settings > App updates`):** Manual "Check for updates", 24h network-constrained WorkManager toggle "Check automatically", one-time fresh-install consent dialog, "App updates" notification channel, semantic version comparison, browser download handoff (never auto-installs), and graceful offline / HTTP 403 rate-limit / malformed JSON handling.
- **Downloadable OCR Languages (`Settings > OCR languages`):** Kept Apache-2.0 Tesseract4Android (`tessdata_fast`), unbundled `tam.traineddata` so only English (`eng`) ships inside the APK, preserved Tamil selection automatically for migrating v1.2.0/Tamil users, added 125 downloadable SHA-256-verified language packs with search, multi-language selection, Wi-Fi-only toggle, pause/cancel/resume/retry, and mobile-data confirmation.
- **Reusable Resumable Downloader:** Added shared HTTPS Range downloader in `:core:common` supporting `.part` process-death recovery, SHA-256 verification, low-storage guards, and metered-network prompts (reused for both OCR packs and ML models).
- **On-Device Smart Features (`Settings > Smart features` & `Settings > ML models`):**
  - Integrated Apache-2.0 LiteRT (`1.4.2`) with zero bundled `.tflite` weights; added 4 SHA-256-verified downloadable models (BlazeFace, MobileFaceNet, MobileNetV3, EfficientNet-Lite0) and `"Install model"` prompts when missing.
  - **People & Faces:** On-device face clustering with AES-256-GCM Keystore encrypted embeddings stored in Room v3, plus Rename, Merge, Split, Hide, and strict default Private Vault exclusion (optional opt-in only when real vault is unlocked).
  - **Duplicates:** Combined exact SHA-256, perceptual dHash, and MobileNetV3 embedding similarity with Best-shot selection and user-confirmed deletion.
  - **Smart Search & Review:** Offline semantic labeling & search (`beach`, `food`, `document`, person names), blur detection, document/screenshot suggestions to move manually to Vault, incremental pausable WorkManager indexing, and "Clear ML data".
- **Documentation:** Added `docs/PRIVACY_AND_NETWORK.md` and `docs/RELEASE_AND_FEATURES_GUIDE.md` detailing the three optional HTTPS endpoints, disabling instructions, Vault/embedding safeguards, and GitHub Release publishing steps.

### Fixed
- **Video Player Screen Timeout:** Synced `FLAG_KEEP_SCREEN_ON` and `keepScreenOn` strictly with active playback across rotation, PiP, and audio-only modes, clearing on pause, completion, stop, `onStop`, and `onDestroy`.
- **Video Player Duration & Aspect Modes:** Added persisted live remaining-time toggle (`-mm:ss` / `-h:mm:ss`) when tapping duration and cycling aspect ratio modes (`Fit`, `Fill`, `Crop`, `16:9`, `4:3`, `1:1`, `Original`) with brief indicator overlay.
- **Video Playback Resume Memory:** Persisted non-Vault per-video playback positions across viewer exits, configuration changes, backgrounding, and process death via a 200-entry DataStore LRU map (`video_playback_positions`) and non-cancelable `persistScope`, resetting to start when finished (`STATE_ENDED` / near end) while preventing stale-snapshot fallback before DataStore commits.
- **Smooth Double-Tap ±10s Seek & Animation:** Switched skip seeks to `SeekParameters.CLOSEST_SYNC` (reserving `SeekParameters.EXACT` for fine scrubber release) alongside a transparent `PlayerView` shutter (`TRANSPARENT`) and `setKeepContentOnPlayerReset(true)` so video playback continues smoothly without frame stalls, and upgraded the double-tap feedback overlay (`DoubleTapSeekAnimationOverlay`) with a radial glow wave, three animated chevrons, and cumulative burst delta (`+10s`/`+20s`...).
- **Settings Screen Cleanup:** Removed duplicate top `Smart features` and `ML models` navigation cards in `SettingsScreen`, keeping them grouped cleanly below `OCR languages`.
- **CI Dependencies:** Documented Kotlin `2.4.21` pin due to Hilt metadata and CodeQL CLI 2.27 compatibility, aligned `codeql-action/init` and `analyze` to `v4.39.6`, and merged passing Dependabot bumps.

---

## [1.2.0] - 2026-12-09

Major security-hardening, media compatibility, offline OCR, widget customization, and Vault backup release for **Nizhal** (`com.nizhal.gallery`).

### Added
- **On-Device Offline OCR (English & Tamil via Tesseract4Android `4.9.0`):**
  - Added offline **Extract Text** action inside the photo viewer (`OfflineOcrManager`, `MediaViewerScreen`) bundled with Apache-2.0 `eng.traineddata` and `tam.traineddata` (`assets/tessdata/`) — completely offline with zero network permissions or proprietary ML Kit blobs.
  - Added script selector chips (**Auto (EN+TA)**, **English**, **தமிழ் (Tamil)**) alongside Copy All, selectable text, and system Share actions.
- **Encrypted Vault Backup & Restore (`NZLB` v1 via `VaultBackupManager`):**
  - Added portable, passphrase-protected encrypted vault export and restore via Android Storage Access Framework (`PBKDF2WithHmacSHA256` 120,000 iterations -> random 256-bit Backup Master Key + 1 MiB chunked AES-256-GCM streaming + `NZLB_V1_EOF` authenticated trailer).
  - Completely independent of `AndroidKeyStore`, enabling full vault recovery across app uninstall/reinstall or device migration without losing existing vault items.
- **Six-Digit PIN Default, Optional Passphrase & Decoy PIN Isolation:**
  - Updated default new credential setup to **6-digit PIN** (`DEFAULT_PIN_LENGTH = 6`) alongside an optional longer **Passphrase** authentication mode while preserving legacy 4-digit PIN compatibility.
  - Added isolated **Decoy PIN** support (`VaultSessionMode.DECOY`) that opens an empty vault view without loading, exposing, or risking real vault data or real security settings (`docs/DECOY_PIN_DESIGN.md`).
- **Customizable Home Screen Photo Widget Shapes (`WidgetShapeRenderer`):**
  - Added configurable widget shapes (**Square**, **Circle**, **Rounded Square**, **Pill / Arch**), removed the widget refresh overlay button, and added a rich non-empty `widget_gallery_preview` layout for launcher widget pickers.
- **Expandable Settings Sections (Minimized by Default):**
  - Grouped Settings sections using `ExpandableSettingsCard` (`Browse & Layout`, `Privacy & Security`, `Viewer`, `Language & Cache`, `Home Screen Widget`) persisted across restarts and defaulting to minimized/collapsed.
- **External Video Subtitle Loading:**
  - Added SAF external subtitle loading (`.srt`, `.vtt`, `.ass`, `.ssa`, `.ttml`) with playback position preservation in `VideoPlayerView` and delegating local URI support for both Gallery and Vault `vault://stream/` videos.

### Security
- **PIN-Bound Vault Master Key (`VMK`) Hierarchy (`docs/VAULT_CRYPTO_ARCHITECTURE.md`):**
  - Bound vault access to a cryptographically random 256-bit `VMK` kept in RAM only while unlocked and wrapped independently per verifier (`PIN/Passphrase`, `Recovery Code`, `Security Questions`) with domain-separated AAD (`AppLockManager`, `SecureLockStore`, `VaultManager`).
- **Hardware Biometric Invalidation & Explicit Re-Enrollment:**
  - Handled `KeyPermanentlyInvalidatedException` safely on enrollment changes — failing closed, disabling biometric unlock without granting access to newly enrolled fingerprints, requiring PIN/passphrase verification, and enforcing explicit PIN-gated biometric re-enrollment.
- **Fail-Closed `SecureLockStore` Corruption Handling:**
  - Separated missing (`UNINITIALIZED`) from corrupted (`CORRUPTED_LOCKED`) lock stores so decryption/read errors never clear the PIN, erase vault ownership, or allow vault re-claiming (`LockStoreRecoveryScreen` requires verified recovery or explicit user-confirmed reset).
- **PIN-Gated Security Controls:**
  - Required verified PIN/passphrase authentication before enabling/disabling App Lock, enabling/disabling Biometrics, changing authentication methods, configuring Vault Backups, or managing Decoy PIN.
- **Fixed-Memory Streaming Encrypted Recycle Bin (`NZLT` v2):**
  - Replaced whole-file memory allocations during Recycle Bin encryption with 1 MiB chunked AES-256-GCM streaming (`TrashCryptoEnvelope`), preventing `OutOfMemoryError` on large gallery videos while keeping originals intact on failure or cancellation.

### Fixed
- **MKV & Scoped-Storage Video Discovery:** Updated MediaStore scanning with `MediaStore.Files` fallback for containers whose MIME types are missing or misclassified on Android (`mkv`, `webm`, `avi`, `mov`, etc.), without duplicate entries (`MkvVideoDiscoveryTest`).
- **Video Player Controls & Subtitle Availability Logic:** Refined responsive bottom control spacing/inset handling in portrait, landscape, cutouts, and gesture navigation; stopped highlighting Subtitles or showing subtitle-enable/background toggles when a video has no embedded or external subtitle tracks.
- **Vault Restore Original Directory & Timestamps:** Restored decrypted vault files back into their original relative gallery directory (`DCIM/Camera`, `Pictures`, `Movies`, `Download`, etc. via `MediaStore` / `MediaStore.Files`) instead of `NizhalRestored`, preserving `DATE_TAKEN`, `DATE_MODIFIED`, `DATE_ADDED`, and file modification timestamps.
- **Settings `Export Backup` Availability:** Fixed `Export Backup` remaining greyed out in Settings when the vault is locked.
- **File Manager Cleanup & External Drive Explorer Overhaul:** Removed the `Utilities` tab and utility-only code from `FileManagerScreen` / `FileManagerViewModel`, and upgraded the **External Drive Explorer** with `DocumentsContract` nested subfolder navigation, read-only drive permission fallback, mounted volume quick-`Browse` (`createOpenDocumentTreeIntent`), extension-based media detection for USB/FAT32 drives, loading/disconnect recovery states, tap-to-open external files, and unbounded virtualized scrolling.

---

## [1.1.1] - 2026-12-02

Quality, security, gallery widgets, photo rename, and dependency maintenance release for **Nizhal** (`com.nizhal.gallery`).

### Added
- **Photo, Video & Album Item Rename (`HomeScreen`, `AlbumDetailScreen`, `MediaViewerScreen`):**
  - Added a shared `RenameMediaDialog` component in [NizhalDialogs.kt](core/ui/src/main/java/com/nizhal/gallery/core/ui/components/NizhalDialogs.kt) wired to `MediaRepository.renameMediaItem` (with Android 10 `RecoverableSecurityException` and Android 11+ `createWriteRequest` confirmation handling).
  - Enabled **Rename** for single selected items in the Photos tab (`HomeScreen`), inside Albums (`AlbumDetailScreen`), and inside the full-screen viewer overflow menu (`MediaViewerScreen`).
- **Offline Home Screen Gallery Widget & Settings Options (`GalleryWidgetProvider`, `GalleryWidgetConfigActivity`, `SettingsScreen`):**
  - Added an interactive Home Screen Gallery AppWidget supporting **Recent Photos**, **Favorites**, and **Random Memory** sources, configurable auto-refresh intervals (`Manual`, `1 Hour`, `6 Hours`, `Daily` via WorkManager), photo name captions, next-photo cycling button, deep-link tap-to-open viewer, and **App Lock privacy shielding**.
  - Added a **Home Screen Widget** configuration card in Settings with live widget refresh and one-tap **Add Widget to Home Screen** (`AppWidgetManager.requestPinAppWidget`).

### Security
- **Hardware-Bound Biometric `CryptoObject` Verification (CodeQL `java/android/insecure-local-authentication`):**
  - Hardened [BiometricHelper.kt](core/security/src/main/java/com/nizhal/gallery/core/security/BiometricHelper.kt) to require `BIOMETRIC_STRONG` paired with `BiometricPrompt.CryptoObject` backed by an `AndroidKeyStore` AES-256-GCM key (`nizhal_biometric_auth_key_v1`, `setUserAuthenticationRequired(true)`, `setInvalidatedByBiometricEnrollment(true)`).
  - Sealed random challenges and `onAuthenticationSucceeded` cipher verification ensure biometric unlock requires hardware cryptographic verification, automatically resetting key material if biometrics change.

### Fixed
- **Android 12 External Drive Text Wrapping (`FileManagerScreen`):** Stacked the `External Drive Explorer` header and `Select SAF Folder` button cleanly so long localized button labels never squeeze `"External Drive Explorer"` character-by-character on narrow screens, and marked the storage volume badge `Internal` / `External` as single-line (`softWrap = false`).
- **Build, Test & Dependency Maintenance (Gradle `9.9.3`, Kotlin `2.4.21`):**
  - Fixed async UI synchronization race in `RecoveryCodeDialogTest` and explicit `arrayOf<Any?>` types in `:core:media` cursor tests for Kotlin `2.4.21` compatibility.
  - Upgraded Gradle Wrapper from `9.6.0` to `9.9.3`, Kotlin from `2.2.10` to `2.4.21`, and tuned `org.gradle.jvmargs` (`-Xmx2560m -XX:MaxMetaspaceSize=768m`) so CI builds and Android Lint run cleanly without memory exhaustion.

---

## [1.1.0] - 2026-12-01

Major security, offline UX, performance, and File Manager release for **Nizhal** (`com.nizhal.gallery`).

### Added
- **Redesigned 4-Tab Manage / File Manager (`FileManagerScreen` & `FileManagerViewModel`):**
  - Rebuilt Manage into four structured tabs: **Storage**, **Files**, **Tools**, and **Trash**.
  - **Storage Usage Dashboard:** Segmented internal usage card showing Photos, Videos, Cache & Trash, and System & Other percentages alongside **Media by Format** breakdown chips and **Top Heavy Folders** (tap to open folder).
  - **Per-Volume & External Drive (`SAF`) Explorer:** Per-volume `StatFs` capacity cards, persisted SAF root auto-restoration, nested subfolder breadcrumbs with `Up` navigation, folder creation (`New Folder`), entry renaming, instant search, SHA-256 checksum computation, import to Gallery, selected-item export to SAF, and safe Forget/Delete actions.
  - **Files, Utilities & Trash Upgrades:** List / 3-column Grid toggle with `All` / `Photos` / `Videos` / `Screenshots` / `Large` filters, overflow batch actions, 2-column Utilities grid showing total reclaimable space across offline **Duplicate Finder**, **Large Files**, **Blurry Image Detector** (Laplacian variance), and **Screenshot Manager**, plus a Trash quota & usage banner.
- **Offline UPI Payment QR Code & Configurable Support Card (`QrCodeGenerator`, `SupportDeveloperCard`):**
  - Pure-Kotlin offline ISO/IEC 18004 Byte-mode (Versions 1–10, Error Correction M) QR encoder generating `upi://pay?pa=...&pn=...&cu=INR` directly on-device with zero network permissions.
  - Enabled default UPI ID (`sureshsoundararajan18@ptyes`) in `gradle.properties` (`BuildConfig.DEVELOPER_UPI_ID`, overridable via `-PnizhalDeveloperUpiId=` or `NIZHAL_DEVELOPER_UPI_ID`), displaying the UPI handle, inline copy icon, stacked **Copy UPI ID** + **Sponsor** buttons, and a white quiet-zone scannable QR card with tap-to-enlarge dialog.
- **Vault `NZL4` Format & Encrypted Recycle Bin (`NZLT`):**
  - Added `NZL4` authenticated header, final-chunk marker, and authenticated footer for tamper-evident streamed encryption.
  - Encrypted Recycle Bin copies (`NZLT` AES-256-GCM envelopes under `filesDir/nizhal_trash`) with a `1 GiB` quota, immediate secure overwrite on permanent delete, and 30-day automatic WorkManager purge (`TrashPurgeWorker`).
- **Paging 3 Cursor Windowing:** Added Paging 3 (`MediaPagingSource`) with a 50,000-item timeline benchmark (`MediaPagingBenchmarkTest`).

### Security
- **Hardware Keystore & Cache Isolation:** Upgraded vault master key to `nizhal_vault_aes256_gcm_key_v2` with `setUnlockedDeviceRequired(true)` and StrongBox fallback; enforced Coil `CachePolicy.DISABLED` on all vault previews; wiped decrypted `cacheDir/vault_preview` and legacy caches on lock, `onStop`, timeout, and cold start.
- **Fast Hardened Authentication & Lock Storage:** Replaced blocking `EncryptedSharedPreferences` initialization with recoverable encrypted DataStore storage (`LockStoreRecoveryTest`); stored PBKDF2-HMAC-SHA256 credentials in versioned `v2:iterations:salt:hash` (`100,000` iterations for sub-second mobile unlock alongside shared cross-factor exponential lockout and monotonic `elapsedRealtime` + boot-count tracking), transparently migrating legacy `65,536` and older `600,000` records off the main thread.
- **Recovery Code Protection:** Removed silent public `MediaStore.Images` recovery-code screenshots and excluded legacy `Pictures/Nizhal/nizhal_recovery_*` paths from the media timeline; replaced with a `FLAG_SECURE`-protected dialog and warning-gated SAF (`CreateDocument`) export.
- **Room Metadata Encryption & Write Safety:** Encrypted vault filenames and original paths in Room (`VaultMediaEntity`) with schema export and `vault_index` rebuild; verified encrypted `.nzl` writes and thumbnails before deleting originals, verified staged restores, sanitized media/vault filenames, and enforced minimum strength and uniqueness on security question answers.
- **Window, Intent & FileProvider Hardening:** Added reference-counted `FLAG_SECURE` + Android 13+ `setRecentsScreenshotEnabled(false)`, defaulted cold-start lock state behind the splash gate, validated external `ACTION_VIEW` intents behind `isAppUnlocked`, and scoped `FileProvider` strictly to `cacheDir/share/`.
- **Docs & Threat Model:** Reconciled `README.md`, `SECURITY.md`, and `DEVELOPMENT_STATUS.md` and documented the full Threat Model.

### Fixed
- **Private Vault Unlock Responsiveness & Recovery Save Loop:** Fixed 10+ second vault unlock delay via `100,000`-iteration `v2` PBKDF2 records with immediate `LinearProgressIndicator` unlocking feedback; fixed first-time PIN setup recovery dialog loop by persisting export state across configuration/lifecycle transitions and hiding `Save to File…` once saved so only **Done** appears.
- **Settings Cache Management Layout:** Removed redundant `VaultStorageWarningBanner` from below Cache Management in Settings while retaining it inside Private Vault.
- **Scoped Storage, Coroutines, Safety & Accessibility:** Handled Android 10 `RecoverableSecurityException` across delete, move, and rename (`MediaRepositoryApi29ScopedStorageTest`); propagated coroutine `CancellationException` with PII-free logging; eliminated unsafe `!!` assertions across `*/src/main`; added TalkBack semantics, merged grid states, `48dp` touch targets, and full EN/TA resource extraction (`UiText`).

### CI/CD & Supply Chain
- Expanded unit/UI/`androidTest` suites (**43 unit test suites / 93 tests** + `:core:security` instrumented tests) with enforced `>= 70%` `:core:security` JaCoCo verification (`85.05%` line coverage).
- Added Detekt, ktlint, strict Android Lint security checks, CodeQL, Dependabot, tightened R8/ProGuard rules, pinned GitHub Actions to commit SHAs, collision-free semver `versionCode` derivation (`1010099`), automatic `CHANGELOG.md` release-note extraction, R8 `mapping.txt`, and CycloneDX SBOM (`cyclonedxBom`).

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
  - Updated the Developer Support card in Settings & About alongside a direct **Sponsor** button linking to GitHub Sponsors.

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
  - **Support the Developer Section:** Built-in developer support card in Settings and About (configurable via `BuildConfig`).
  - Offline Hardware & Device Info inspector.
- **CI/CD & Signed Release Artifacts:**
  - GitHub Actions CI ([android-ci.yml](.github/workflows/android-ci.yml)) running unit tests, debug build, and Lint.
  - Signed Release workflow ([release.yml](.github/workflows/release.yml)) outputting signed architecture-specific APKs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`), signed `universal` APK, standalone `debug` APK, `SHA256SUMS.txt`, and source archives.
