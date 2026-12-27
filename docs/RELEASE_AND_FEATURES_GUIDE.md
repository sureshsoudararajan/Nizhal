# Nizhal Feature, Settings & Release Guide (v1.6.0+)

## 1. Settings Screens & How to Install Packs / Models

### App Updates (`Settings > App updates`)
- Displays your installed version (`BuildConfig.VERSION_NAME`) and last checked timestamp.
- Tap **Check for updates** for an immediate HTTPS check against GitHub Releases.
- Toggle **Check automatically** to schedule a network-constrained periodic WorkManager check once every 24 hours and post a notification on channel **App updates** when a newer release exists.
- Fresh installs display a one-time opt-in prompt (**Enable** / **Not now**); the preference persists in DataStore and can be changed anytime.
- Tapping **Download** opens the release's `html_url` in your browser. Offline states, GitHub API rate limits (`HTTP 403`), and malformed JSON responses show dedicated error messages.

### OCR Languages & Encrypted Content Search (`Settings > OCR languages`)
- **Engine decision (`Tesseract4Android` vs Google ML Kit):** Google ML Kit Text Recognition only provides 5 coarse script bundles and pulls proprietary Play Services dependencies without allowing arbitrary individual language downloads. Nizhal keeps Apache-2.0 **Tesseract4Android** (`tessdata_fast` pinned at commit `87416418657359cb625c412a48b6e1d6d41c29bd`) inside `:core:media` so only **English (`eng`, ~3.9 MB)** is bundled inside the APK while **124 additional languages** (including Tamil `tam`) are downloadable on demand.
- **Default Encrypted Background Indexing:** Enabled by default (`ocrAutoIndexEnabled`), `OcrSearchIndexer` / `OcrIndexWorker` extracts text from public images and stores it encrypted with `AndroidKeyStore` AES-256-GCM inside Room v4 (`ocr_indexed_text.encryptedText`). Home search offers scope pills (**All**, **File name**, **OCR text**, **ML categories**) and matches decrypted OCR content in memory (cleared on lock). Vault, Trash, Hidden, and Excluded media are strictly excluded; deleting or hiding an image immediately removes its OCR record.
- **v1.2.0 Tamil Migration:** Existing v1.2.0 users with Tamil already extracted on disk or Tamil (`ta`) app locale retain `tam` in their active OCR selection automatically and see a notice in the viewer OCR dialog until the `tam` pack is downloaded.
- **Managing Languages & Index:** Toggle **Auto-index text for search**, monitor indexing progress, tap **Re-scan** or **Clear index**, search any of the 125 languages by English or native name, toggle **Wi-Fi only downloads**, pause/cancel/resume/retry downloads, delete optional packs (`eng` stays protected), and check multiple installed languages simultaneously (`eng+tam+fra`, etc.).

### Smart Features (`Settings > Smart features`) & ML Models (`Settings > ML models`)
Zero `.tflite` weights are shipped inside the APK. Open **Settings > ML models** (or tap **Install model** prompts inside the **Smart** tab / People / Duplicates / Search) to download models on demand:
1. **BlazeFace Full-Range Detector** (`1.0 MB`, Apache-2.0, `1024 px` decode / up to `24` faces per image) + **MobileFaceNet Embeddings** (`5.0 MB`, BSD-3-Clause, swapped-eye/mouth alignment, horizontal-flip TTA, quality-weighted centroids & safe auto-merge of unnamed `"Person N"` clusters) -> powers **People** face clustering (`rename`, `merge`, `split`, `hide`) with AES-256-GCM encrypted embeddings.
2. **MobileNetV3 Visual Embedder** (`3.9 MB`, Apache-2.0) -> enhances perceptual dHash matching on the **Duplicates** screen (`Keep best` / `Delete selected`).
3. **EfficientNet-Lite2 INT8** (`6.8 MB`, Apache-2.0, `ZipFile`-loaded ImageNet labels) -> powers offline **Image labels & Search** (dynamic category chips shown only from model-detected categories) and **Documents & Screenshots** review.
- Background indexing runs via **WorkManager** (`setRequiresBatteryNotLow(true)`), skips unchanged files incrementally, supports live progress + **Pause / Resume**, excludes Private Vault items unless explicitly opted in while the real Vault is unlocked, and supports **Clear ML data**.

### Upgraded Photo Editor (`:feature:editor`)
- Built 100% with pure Android SDK and Kotlin (zero proprietary SDKs).
- Supports draggable crop handles with rule-of-thirds and 11 aspect ratios, two-phase undo/redo transactions, Exposure/Highlights/Shadows/Black & White points/Vibrance/Tint/Clarity/Grain adjustments, Auto Enhance, live RGB + Luma Histogram, 21 filter presets with thumbnails and intensity slider, O(W·H) sliding-window blur, 10 draw/shape/eraser/privacy-redaction tools (`Blackout`, `Pixelate`, `Blur`), draggable styled text overlays, 6 watermark positions (including `Tiled`), 6 frame styles (including `Rounded`), aspect-preserving resize, and JPEG/PNG/WebP export with quality slider, size estimate, and optional GPS EXIF stripping.

---

## 2. Video Player Updates
- **Live Scrubbing Mode (Media3 `@UnstableApi`):** Dragging the seek slider sets `SeekParameters.EXACT` and calls `exoPlayer.setScrubbingModeEnabled(true)`, updating full video frames live behind the controls on every `onValueChange` (forward and backward, no thumbnail popup). Releasing performs a final seek, calls `setScrubbingModeEnabled(false)`, restores tracks, and saves the resume position. Inactive page, background (`ON_PAUSE`/`ON_STOP`/`ON_DESTROY`), and player disposal cancel scrubbing cleanly without saving transient mid-drag positions. Playing videos resume on release, paused videos stay paused, and the play/pause icon does not flicker.
- **Keep screen on during playback:** Syncs `FLAG_KEEP_SCREEN_ON` and `keepScreenOn` strictly with active playing state (`isPlaying && isPlaybackActive`) and clears the flag on pause, end, stop, `onStop`, `onDestroy`, and audio-only mode. Preserved safely across screen rotation and Picture-in-Picture transitions. See [VIDEO_PLAYER_MANUAL_TESTS.md](./VIDEO_PLAYER_MANUAL_TESTS.md) for physical-device verification steps.
- **Duration / Remaining time toggle:** Default displays total duration (`mm:ss` / `h:mm:ss`). Tapping the duration text toggles live remaining countdown (`-mm:ss` / `-h:mm:ss`) and persists across sessions via DataStore.
- **Aspect Ratio Cycling:** Player aspect button cycles `Fit` (default) -> `Fill` -> `Crop` -> `16:9` -> `4:3` -> `1:1` -> `Original` in portrait, landscape, and fullscreen with a brief confirmation badge on change.
- **Playback Position Memory:** When **Remember playback position** is enabled, non-Vault video timestamps persist in a capped 200-entry DataStore LRU map across viewer exits, configuration changes, backgrounding, and process death, automatically resetting to `0:00` when playback completes.
- **Smooth Double-Tap ±10s Seek:** Uses `SeekParameters.CLOSEST_SYNC` during ±10s double-tap bursts (`EXACT` reserved for scrubbing) with a transparent `PlayerView` shutter so frames keep updating smoothly underneath a translucent radial glow and animated chevron feedback overlay (`+10s` / `+20s`...).

---

## 3. Publishing a GitHub Release (Update Checker Compatibility)
Nizhal's update checker queries:
```text
GET https://api.github.com/repos/sureshsoudararajan/Nizhal/releases/latest
```
To ensure CI builds and in-app update notifications work smoothly:
1. Update `CHANGELOG.md` with a `## [X.Y.Z] - YYYY-MM-DD` heading and bump `versionName`/`versionCode` in `app/build.gradle.kts` (`versionCode` must match `bash scripts/compute_version_code.sh vX.Y.Z`).
2. Tag and push a semver tag matching `vX.Y.Z` (or `vX.Y.Z-rc.N`):
   ```bash
   git tag -a v1.6.0 -m "Release v1.6.0"
   git push origin v1.6.0
   ```
3. `.github/workflows/release.yml` automatically validates `versionCode`, extracts matching notes via `scripts/extract_changelog.py`, builds signed APK/AAB artifacts, and publishes a non-draft GitHub Release whose `tag_name` (`vX.Y.Z`), `body`, and `html_url` are consumed directly by the app's semantic version checker.
