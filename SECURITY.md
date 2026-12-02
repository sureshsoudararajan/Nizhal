# Security Policy

Nizhal is designed as a strictly offline local media gallery and encrypted vault. Because user photos and videos never leave the device, privacy and cryptographic hygiene are core engineering priorities.

---

## Cryptographic Design Overview

1. **Network Isolation:**
   - [AndroidManifest.xml](app/src/main/AndroidManifest.xml) does **not** declare or request `android.permission.INTERNET`, so the app process cannot open network sockets, upload media, or send analytics/telemetry.
   - `android.permission.ACCESS_NETWORK_STATE` is declared solely so the offline Device Inspector (`DeviceInfoViewModel`) can display current local transport status via `ConnectivityManager`.
   - External actions intentionally initiated by the user (such as tapping **Sponsor** in Settings/About) hand off an `Intent.ACTION_VIEW` URL to the device's default browser without performing in-app networking.
   - `android:allowBackup="false"` is enforced on `<application>` (with explicit backup/data-extraction exclusions) to prevent OS/cloud backups of Room databases, preferences, or encrypted files.

2. **Private Vault Storage (`NZL2`, `NZL3` & `NZL4`):**
   - **Master Key:** Hardware-backed AES-256-GCM key stored inside `AndroidKeyStore` under versioned alias `nizhal_vault_aes256_gcm_key_v2` (preserving pre-existing legacy keys under `nizhal_vault_aes256_gcm_key` so older `v1`/`NZL2`/`NZL3` vaults remain decryptable without regeneration).
   - **Key Hardening & Exact Scope:** Newly generated v2 master keys request `setUnlockedDeviceRequired(true)` (API 28+) and attempt StrongBox backing (`setIsStrongBoxBacked(true)`) with automatic fallback to TEE Keystore on `StrongBoxUnavailableException`. This blocks Keystore usage while the device itself is locked and prevents raw key material export. The master key intentionally does **not** set `setUserAuthenticationRequired(true)` or `setInvalidatedByBiometricEnrollment(true)` so non-interactive chunk streaming (`NZL3`/`NZL4`), thumbnail decryption, and PIN/recovery fallback keep working cleanly if device biometrics change.
   - **Per-File Envelope Key:** Each archived file uses a freshly generated 256-bit `SecretKeySpec` wrapped via the AndroidKeyStore master key and stored in the archive header.
   - **`NZL3` & `NZL4` Chunked Streaming Format:** Encrypts payload in `1 MiB` (`1,048,576`-byte) AES/GCM/NoPadding chunks, deriving a unique 96-bit IV per chunk (`baseNonce XOR chunkIndex`) and binding chunk index / authenticated metadata hash as Additional Authenticated Data (AAD). `VaultRandomAccessReader` + [VaultStreamDataSource.kt](feature/viewer/src/main/java/com/nizhal/gallery/feature/viewer/VaultStreamDataSource.kt) decrypts requested byte ranges directly in memory for ExoPlayer with **zero** plaintext video temp files on disk.
   - **`NZL2` & `NZL4` Photo & Thumbnail Handling:**
     - **Encrypted Thumbnails:** Vault grid thumbnails remain AES-256-GCM encrypted on disk inside `filesDir/nizhal_vault/*.thumb` and are decrypted directly into memory by `VaultManager.decryptThumbnailBytes` (consumed by Coil with `CachePolicy.DISABLED`); no plaintext thumbnails are persisted in cache, and any legacy `cacheDir/vault_thumb` entries are purged on lock and cold start.
     - **Photo Previews:** Unlocked full-resolution photo previews are decrypted on demand into private `cacheDir/vault_preview` during an active unlocked session and wiped on every lock transition (`lockVault`, `lockApp`, timeout expiry), `onStop`, and application cold start (alongside clearing Coil's in-memory image cache).

3. **Authentication, Rate Limiting & Recovery Secrets:**
   - Stored in Jetpack Preferences DataStore encrypted with an AndroidKeyStore AES-256-GCM key (with atomic one-time migration and corruption recovery from legacy `EncryptedSharedPreferences`).
   - New PINs (4 or 6 digits; existing 5/7/8-digit legacy PINs keep working), Recovery Codes (12-char alphanumeric), and normalized Security Question answers are hashed with **`PBKDF2WithHmacSHA256`** stored in versioned `v2:iterations:salt:hash` format (`100,000` iterations tuned for sub-second mobile unlock alongside exponential attempt lockout, `256`-bit derived key, per-secret 16-byte random `SecureRandom` salt), with transparent off-main-thread migration from legacy `65,536` / older `600,000` records on successful verification via [AppLockManager.kt](core/security/src/main/java/com/nizhal/gallery/core/security/AppLockManager.kt).
   - Biometric unlock (`BiometricHelper.kt`) enforces `BIOMETRIC_STRONG` bound to an `AndroidKeyStore` AES-256-GCM key (`nizhal_biometric_auth_key_v1` with `setUserAuthenticationRequired(true)` and `setInvalidatedByBiometricEnrollment(true)`) inside `BiometricPrompt.CryptoObject`, verifying sealed random challenges inside `onAuthenticationSucceeded` before granting access.
   - Exponential lockout across PIN, recovery code, and security-question attempts persists across process restarts and device reboots (tracking monotonic elapsed realtime + device boot counter).

4. **UI Window & IPC Hardening:**
   - `FLAG_SECURE` and Android 13+ `setRecentsScreenshotEnabled(false)` protect app-lock, PIN setup, recovery code display, Vault grids, and Vault viewer screens against screenshots and Recents snapshots.
   - `MainActivity` gates external `ACTION_VIEW` intents behind `isAppUnlocked`, validates MIME/scheme, and avoids persisting external permissions; [file_paths.xml](app/src/main/res/xml/file_paths.xml) restricts `FileProvider` strictly to `cacheDir/share/`.

5. **App Storage Data Notice:**
   - Encrypted vault archives (`*.nzl`, `*.thumb`, `*.meta`) live strictly inside Nizhal's private app storage (`filesDir/nizhal_vault`), and items moved to the in-app Recycle Bin are encrypted with `NZLT` AES-256-GCM envelopes inside `filesDir/nizhal_trash` with a `1 GiB` storage quota, immediate secure overwrite on permanent delete, and a 30-day automatic WorkManager purge (`TrashPurgeWorker`).
   - Clearing App Storage in Android System Settings or uninstalling Nizhal permanently destroys un-restored Vault archives and Keystore keys.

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
- **Shoulder-Surfing & Physical Coercion:** Entering a PIN or viewing unlocked Vault media on screen does not protect against nearby observers or forced device unlock.
- **User-Initiated Plaintext Exports or Sharing:** Exporting media out of the Vault back to public storage, exporting recovery codes via SAF, or sharing decrypted copies via external apps leaves those copies outside Nizhal's control.

---

## Supported Versions

| Version | Supported | Notes |
| :---: | :---: | :--- |
| `1.1.x` | Yes | Current release (`v1.1.1`) with active security & cryptographic maintenance |
| `1.0.x` | Security fixes | Upgrade to `v1.1.0` for `NZL4`, `NZLT`, fast `100,000`-iter PBKDF2 & lock hardening |
| `< 1.0.0` | No | Pre-release snapshots; upgrade to `v1.1.0` or newer |

---

## Reporting a Vulnerability

If you discover a security or cryptographic issue in Nizhal:

1. **Please do NOT open a public GitHub issue** with exploit steps or proof-of-concept payloads.
2. Report privately via GitHub's **Security Advisories** tab in the [Nizhal repository](https://github.com/sureshsoudararajan/Nizhal/security/advisories) or contact the maintainer (`Suresh Soundararajan`) directly through GitHub.
3. Include affected module paths (e.g., `core/security/VaultManager.kt`, `AppLockManager.kt`), Android version, and clear reproduction steps.

We aim to acknowledge reports promptly, validate fixes with unit and instrumented tests in `:core:security`, and publish advisory details once patched.
