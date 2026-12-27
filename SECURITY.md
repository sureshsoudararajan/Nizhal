# Security Policy

Nizhal is designed as a privacy-first local media gallery and encrypted vault. Starting in `v1.3.0`, optional HTTPS-only networking is permitted strictly for three user-controlled endpoints (GitHub release checks, SHA-256-verified OCR language packs, and SHA-256-verified unbundled ML models). User photos, videos, Vault contents, OCR text, and face embeddings never leave the device.

---

## Cryptographic Design Overview

1. **Strict Network Boundary (`INTERNET` Scoped to Three Optional HTTPS Uses):**
   - [AndroidManifest.xml](app/src/main/AndroidManifest.xml) declares `INTERNET`, `ACCESS_NETWORK_STATE`, and `POST_NOTIFICATIONS` strictly for: (a) GitHub Release update checks (`Settings > App updates`, WorkManager 24h optional toggle, browser handoff only), (b) SHA-256-verified OCR language pack downloads (`Settings > OCR languages`), and (c) SHA-256-verified unbundled LiteRT ML model downloads (`Settings > ML models`).
   - Cleartext HTTP is disabled app-wide (`android:usesCleartextTraffic="false"` and `network_security_config.xml`), cleartext redirects are rejected in code, and no analytics, tracking SDKs, personal identifiers, or user media ever leave the device. Full endpoint table: [docs/PRIVACY_AND_NETWORK.md](docs/PRIVACY_AND_NETWORK.md).
   - Face embeddings stored in Room (`ml_faces.encryptedEmbedding`) and background OCR search text (`ocr_indexed_text.encryptedText`, Room v4) are encrypted at rest with `AndroidKeyStore` **AES-256-GCM** (`VaultMetadataFieldCipher` with domain-separated column AAD `"ml_faces.embedding"` and `"ocr_indexed_text.text"`). No plaintext OCR files are written to disk, the in-memory OCR search cache is evicted immediately on Vault/App Lock, and Private Vault / Trash / Hidden / Excluded media are excluded from public OCR indexing (Vault items stay excluded from ML indexing unless explicitly opted in while unlocked in `VaultSessionMode.REAL`).
   - `android:allowBackup="false"` is enforced on `<application>` (with explicit backup/data-extraction exclusions) to prevent OS/cloud backups of Room databases, preferences, encrypted ML/OCR tables, or vault archives.

2. **Private Vault Storage (`NZL2`, `NZL3` & `NZL4`):**
   - **Master Key:** Hardware-backed AES-256-GCM key stored inside `AndroidKeyStore` under versioned alias `nizhal_vault_aes256_gcm_key_v2` (preserving pre-existing legacy keys under `nizhal_vault_aes256_gcm_key` so older `v1`/`NZL2`/`NZL3` vaults remain decryptable without regeneration).
   - **Key Hardening & Exact Scope:** Newly generated v2 master keys request `setUnlockedDeviceRequired(true)` (API 28+) and attempt StrongBox backing (`setIsStrongBoxBacked(true)`) with automatic fallback to TEE Keystore on `StrongBoxUnavailableException`. This blocks Keystore usage while the device itself is locked and prevents raw key material export. The master key intentionally does **not** set `setUserAuthenticationRequired(true)` or `setInvalidatedByBiometricEnrollment(true)` so non-interactive chunk streaming (`NZL3`/`NZL4`), thumbnail decryption, and PIN/recovery fallback keep working cleanly if device biometrics change.
   - **Per-File Envelope Key:** Each archived file uses a freshly generated 256-bit `SecretKeySpec` wrapped via the AndroidKeyStore master key and stored in the archive header.
   - **`NZL3` & `NZL4` Chunked Streaming Format:** Encrypts payload in `1 MiB` (`1,048,576`-byte) AES/GCM/NoPadding chunks, deriving a unique 96-bit IV per chunk (`baseNonce XOR chunkIndex`) and binding chunk index / authenticated metadata hash as Additional Authenticated Data (AAD). `VaultRandomAccessReader` + [VaultStreamDataSource.kt](feature/viewer/src/main/java/com/nizhal/gallery/feature/viewer/VaultStreamDataSource.kt) decrypts requested byte ranges directly in memory for ExoPlayer with **zero** plaintext video temp files on disk.
   - **`NZL2` & `NZL4` Photo & Thumbnail Handling:**
     - **Encrypted Thumbnails:** Vault grid thumbnails remain AES-256-GCM encrypted on disk inside `filesDir/nizhal_vault/*.thumb` and are decrypted directly into memory by `VaultManager.decryptThumbnailBytes` (consumed by Coil with `CachePolicy.DISABLED`); no plaintext thumbnails are persisted in cache, and any legacy `cacheDir/vault_thumb` entries are purged on lock and cold start.
     - **Photo Previews:** Unlocked full-resolution photo previews are decrypted on demand into private `cacheDir/vault_preview` during an active unlocked session and wiped on every lock transition (`lockVault`, `lockApp`, timeout expiry), `onStop`, and application cold start (with Coil's in-memory image cache cleared immediately *before* disk preview wiping and once more after).

3. **Authentication, Key Hierarchy, Rate Limiting & Recovery Secrets:**
   - Stored in Jetpack Preferences DataStore (`SecureLockStore`) encrypted with an AndroidKeyStore AES-256-GCM key, distinguishing uninitialized installs (`UNINITIALIZED`) from read/decryption failures (`CORRUPTED_LOCKED`). Decryption errors fail closed via `LockStoreRecoveryScreen` and **never** erase credentials or make an existing vault claimable.
   - Primary credentials support **6-digit PINs by default** (`4–8` digit compatibility preserved) and an optional **Passphrase** mode (`>= 6` characters), derived via `PBKDF2WithHmacSHA256` (`100,000` iterations, `256`-bit key, unique `16`-byte random salt) to unwrap the random 256-bit **Vault Master Key (`VMK`)** alongside separate domain-separated `VMK` wrapping slots for Recovery Code and Security Questions (see [VAULT_CRYPTO_ARCHITECTURE.md](docs/VAULT_CRYPTO_ARCHITECTURE.md)).
   - Optional **Decoy PIN** support opens an isolated empty `VaultSessionMode.DECOY` view without unwrapping the real `VMK`, reading real vault metadata, or permitting destructive vault/settings actions (see [DECOY_PIN_DESIGN.md](docs/DECOY_PIN_DESIGN.md)).
   - Security settings (App Lock, Biometrics, Credential Changes, Vault Backup/Restore, and Decoy PIN) require verified primary PIN/passphrase authentication before modification.
   - Biometric unlock (`BiometricHelper.kt`) enforces `BIOMETRIC_STRONG` bound to an `AndroidKeyStore` AES-256-GCM key (`nizhal_biometric_auth_key_v1` with `setUserAuthenticationRequired(true)` and `setInvalidatedByBiometricEnrollment(true)`) inside `BiometricPrompt.CryptoObject`. `KeyPermanentlyInvalidatedException` clears biometric access cleanly and requires PIN verification plus explicit PIN-gated re-enrollment before binding a new key.
   - Exponential lockout across PIN, decoy PIN, recovery code, and security-question attempts persists across process restarts and device reboots (tracking monotonic elapsed realtime + device boot counter).
   - **Portable Encrypted Backups (`NZLB` v1 via `VaultBackupManager`):** Passphrase-encrypted (`PBKDF2WithHmacSHA256`, `120,000` iterations + random Backup Master Key + 1 MiB chunked AES-256-GCM streaming) vault archives remain restorable across app uninstalls without relying on Android Keystore. Forgot-passphrase backups cannot be decrypted because there is zero key escrow.

4. **UI Window & IPC Hardening:**
   - `FLAG_SECURE` and Android 13+ `setRecentsScreenshotEnabled(false)` protect app-lock, PIN setup, recovery code display, Vault grids, and Vault viewer screens against screenshots and Recents snapshots.
   - `MainActivity` gates external `ACTION_VIEW` intents behind `isAppUnlocked`, validates MIME/scheme, and avoids persisting external permissions; [file_paths.xml](app/src/main/res/xml/file_paths.xml) restricts `FileProvider` strictly to `cacheDir/share/`.

5. **App Storage Data Notice:**
   - Encrypted vault archives (`*.nzl`, `*.thumb`, `*.meta`) live strictly inside Nizhal's private app storage (`filesDir/nizhal_vault`), and items moved to the in-app Recycle Bin are encrypted with streaming `NZLT` v2 (`1 MiB` AES-256-GCM chunks via `TrashCryptoEnvelope`) inside `filesDir/nizhal_trash` with a dynamic storage-aware quota (`25%` of total device storage, clamped `1 GiB–16 GiB`), encrypted `*.nzlt.thumb` video thumbnail sidecars, immediate secure overwrite on permanent delete, and a 30-day automatic WorkManager purge (`TrashPurgeWorker`).
   - Clearing App Storage in Android System Settings or uninstalling Nizhal permanently destroys un-restored Vault archives and Keystore keys unless an encrypted `NZLB` backup was exported first.

---

## Threat Model

### Protected Against
- **Lost or Stolen Locked Device:** AndroidKeyStore `setUnlockedDeviceRequired(true)` keys + strongscreen lock + Nizhal's PBKDF2-protected App Lock prevent Keystore decryption or app access before unlocking the device and app.
- **Unprivileged Other Apps / Casual File Inspection:** Encrypted storage resides in app-private `filesDir/nizhal_vault` and `filesDir/nizhal_trash`; `FileProvider` is confined to `cacheDir/share/`; `allowBackup="false"` excludes vault archives and lock databases from ADB/cloud backups; Coil disk caching is disabled for all vault requests.
- **Off-Device Archive Copying & Tampering:** Copying `.nzl` / `.nzlt` files without the device's `AndroidKeyStore` hardware master key reveals no plaintext, and AES-GCM tags + `NZL4` header/footer AAD reject bit flips, reordering, and truncation.
- **Screenshots & OS Recents Previews:** Sensitive Vault, PIN, and recovery-code screens set `FLAG_SECURE` and disable Recents screenshots when locked.

### Explicitly Not Protected Against
- **Rooted / Compromised OS or Hardware Keystore Exploits:** Root access or a compromised OS/TEE can inspect unlocked process memory, hook APIs, or bypass `FLAG_SECURE`.
- **Live Memory Forensics While Unlocked:** While the user keeps the Vault unlocked, decrypted bitmaps, media buffers, or `cacheDir/vault_preview` photo previews temporarily exist until lock/background cleanup fires.
- **Shoulder-Surfing & Physical Coercion:** Entering a real PIN or viewing unlocked Vault media on screen does not protect against nearby observers or physical coercion when the real credential is provided; enabling Decoy PIN mitigates casual disclosure by opening an empty decoy view.
- **User-Initiated Plaintext Exports or Sharing:** Exporting media out of the Vault back to public storage, exporting recovery codes via SAF, or sharing decrypted copies via external apps leaves those copies outside Nizhal's control.

---

## Supported Versions

| Version | Supported | Notes |
| :---: | :---: | :--- |
| `1.6.x` | Yes | Current release (`v1.6.0`) adding dynamic `1–16 GiB` Recycle Bin quota + encrypted video `.thumb` sidecars, enhanced FOSS face recognition (flip-TTA, quality weighting, safe auto-merge), and upgraded Albums Trash UI |
| `1.5.x` | Security fixes | Upgrade to `v1.6.0` for large-movie Recycle Bin fixes, encrypted video trash sidecars, enhanced face recognition, and Trash UI upgrades |
| `1.4.x` | No | Upgrade to `v1.6.0` for live video scrubbing, immediate lock cache clear, encrypted OCR search, photo editor overhaul, and Recycle Bin/ML upgrades |
| `1.3.x` | No | Upgrade to `v1.6.0` for Smart Grouping tab, Trash grid/preview, FOSS ML/OCR accuracy upgrades, and encrypted OCR search |
| `1.2.x` | No | Upgrade to `v1.6.0` for video player screen-on/scrubbing fixes, unbundled OCR & on-device ML |
| `1.1.x` | No | Upgrade to `v1.6.0` for `VMK` PIN-binding, lock-store fail-closed handling & backup |
| `1.0.x` | No | Upgrade to `v1.6.0` for `NZL4`, streaming `NZLT` v2, and vault security hardening |
| `< 1.0.0` | No | Pre-release snapshots; upgrade to `v1.6.0` or newer |

---

## Reporting a Vulnerability

If you discover a security or cryptographic issue in Nizhal:

1. **Please do NOT open a public GitHub issue** with exploit steps or proof-of-concept payloads.
2. Report privately via GitHub's **Security Advisories** tab in the [Nizhal repository](https://github.com/sureshsoudararajan/Nizhal/security/advisories) or contact the maintainer (`Suresh Soundararajan`) directly through GitHub.
3. Include affected module paths (e.g., `core/security/VaultManager.kt`, `AppLockManager.kt`), Android version, and clear reproduction steps.

We aim to acknowledge reports promptly, validate fixes with unit and instrumented tests in `:core:security`, and publish advisory details once patched.
