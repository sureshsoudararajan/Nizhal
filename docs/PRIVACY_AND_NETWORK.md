# Privacy Policy & Network Usage Transparency

Starting with **v1.3.0**, Nizhal declares Android's `INTERNET` and `POST_NOTIFICATIONS` permissions solely to support **three strictly optional, user-controlled features**. All media browsing, editing, encryption, OCR text extraction, face clustering, duplicate detection, and image labeling run **100% locally on-device**.

> **Zero Telemetry & Zero Cloud Media Uploads**
> Your photos, videos, albums, file paths, Vault contents, OCR extracted text, and face embeddings **never leave your device**.

---

## The Three Optional Internet Uses

All network requests enforce **HTTPS only** (`android:usesCleartextTraffic="false"` and `network_security_config.xml`), and cleartext HTTP redirects are rejected in code.

| Feature | Endpoint | What Is Sent | Personal Data / Media Sent? | Default State | How to Disable |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **App update check** | `https://api.github.com/repos/sureshsoudararajan/Nizhal/releases/latest` | Standard HTTPS `GET` with `Accept: application/vnd.github+json` and `User-Agent: Nizhal/<version>` | **None** | Auto-check OFF until opted in | Turn OFF **Settings > App updates > Check automatically** (or tap **Not now** on initial prompt) |
| **OCR language packs** | `https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/87416418657359cb625c412a48b6e1d6d41c29bd/<code>.traineddata` | Standard HTTPS `GET` (plus HTTP `Range` header when resuming paused `.part` downloads) | **None** | Only English (`eng`) is bundled | Never download extra languages in **Settings > OCR languages**, or enable **Wi-Fi only downloads** |
| **On-device ML models** | Pinned HTTPS URLs (`storage.googleapis.com/mediapipe-models/...` for BlazeFace Full-Range `1.0 MB`, MobileNetV3 `3.9 MB`, and EfficientNet-Lite2 INT8 `6.8 MB`; commit-pinned `raw.githubusercontent.com/MCarlomagno/FaceRecognitionAuth/82372440...` for MobileFaceNet `5.0 MB`) | Standard HTTPS `GET` (plus HTTP `Range` header when resuming) | **None** | Zero models bundled; all Smart features OFF | Leave all toggles OFF in **Settings > Smart features**, or delete weights in **Settings > ML models** |

---

## Integrity, Storage & Privacy Safeguards

- **Checksum Verification:** Every downloaded `.traineddata` pack and `.tflite` model is verified against an expected byte count and pinned **SHA-256 checksum** before moving out of `.part` staging into app-private `noBackupFilesDir`. Corrupted downloads are rejected and deleted automatically.
- **Mobile Data & Offline Safety:** Both OCR and ML model downloads honor a per-category **Wi-Fi only** toggle, show an explicit confirmation dialog before large downloads over metered mobile data, check free disk space before starting, pause safely on cancel/process death without losing `.part` progress, and surface clear offline/rate-limit/storage error messages.
- **No Silent App Installs:** When a newer GitHub Release exists, **Check for updates** only opens the release page (`html_url`) in the user's browser—Nizhal never downloads or installs APKs in the background.
- **Encrypted Biometrics, Encrypted OCR Index & Vault Isolation:**
  - Face embeddings stored in Room (`ml_faces.encryptedEmbedding`) and background OCR search text (`ocr_indexed_text.encryptedText`, Room v4) are encrypted with **AES-256-GCM** using keys backed by **Android Keystore** (`VaultMetadataFieldCipher`). Zero plaintext OCR `.txt` files are created outside the app, the in-memory OCR cache is cleared on lock, and deleting or hiding an image removes its OCR text immediately.
  - **Private Vault exclusion:** Vault, Trash, Hidden, and Excluded items are excluded from public OCR content search. Vault photos are also excluded from ML indexing by default; even if a user opts in via **Settings > Smart features > Include unlocked Vault photos**, indexing accesses Vault thumbnails only while the **real Vault** is actively unlocked—never when locked and never in **Decoy PIN** mode.
  - **Smart Documents & Vault Suggestions:** Document/screenshot classification suggests sensitive files for review and always asks confirmation before encrypting into Private Vault—media is never moved automatically.
  - **Clear ML / OCR data:** Wipes all indexed media metadata, People clusters, encrypted face embeddings, cached face crops, or encrypted OCR search rows cleanly from local SQLite and app storage.
