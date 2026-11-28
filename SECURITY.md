# Security Policy

Nizhal is designed as a strictly offline local media gallery and encrypted vault. Because user photos and videos never leave the device, privacy and cryptographic hygiene are core engineering priorities.

---

## Cryptographic Design Overview

1. **Network Isolation:**
   - [AndroidManifest.xml](app/src/main/AndroidManifest.xml) does **not** request `android.permission.INTERNET`.
   - `android:allowBackup="false"` is enforced on `<application>` to prevent OS/cloud backups of Room databases, preferences, or encrypted files.
2. **Private Vault Storage (`NZL2` & `NZL3`):**
   - Master Key: Hardware-backed AES-256-GCM key stored inside `AndroidKeyStore` under versioned alias `nizhal_vault_aes256_gcm_key_v2` (preserving pre-existing legacy keys under `nizhal_vault_aes256_gcm_key` so older vaults remain readable without regeneration).
   - **Key Hardening & Exact Scope:** Newly generated v2 master keys request `setUnlockedDeviceRequired(true)` (API 28+) and attempt StrongBox backing (`setIsStrongBoxBacked(true)`) with automatic fallback to TEE Keystore on `StrongBoxUnavailableException`. This prevents raw master key extraction from app storage and blocks Keystore usage while the device itself is locked. The master key intentionally does **not** set `setUserAuthenticationRequired(true)` or `setInvalidatedByBiometricEnrollment(true)` because background thumbnail decryption, `NZL3` ExoPlayer random-access streaming, and PIN/recovery-code fallback without biometric enrollment changes require non-interactive per-chunk decryption; consequently, while the device is unlocked, the Keystore key protects against off-device extraction and other apps' sandboxes, while the in-app PIN/biometric lock gates the app UI and vault session rather than isolating against arbitrary code execution inside Nizhal's own unlocked process.
   - Per-File Envelope Key: Each archived file uses a freshly generated 256-bit `SecretKeySpec` wrapped via the AndroidKeyStore master key and stored in the archive header.
   - **`NZL3` Seekable Video Format:** Encrypts payload in `1 MiB` (`1,048,576`-byte) AES/GCM/NoPadding chunks, deriving a unique 96-bit IV per chunk (`baseNonce XOR chunkIndex`) and binding the big-endian chunk index as Additional Authenticated Data (AAD). `VaultRandomAccessReader` + `VaultStreamDataSource` decrypts requested byte ranges directly in memory for ExoPlayer with zero plaintext temp files on disk.
   - **`NZL2` Envelope Format:** Buffered `AES/GCM/NoPadding` encryption for photos and smaller items. Grid thumbnails are stored as separate encrypted `.thumb` sidecars and decrypted directly into memory (Coil custom keyer/fetcher with `CachePolicy.DISABLED`); full photo previews are decrypted on demand into private app cache (`vault_preview`) only for the unlocked session and are wiped on every lock transition (`lockVault`, `lockApp`, timeout expiry), `onStop`, and application cold start (off the main thread), alongside clearing Coil's in-memory image cache on lock.
3. **Authentication & Recovery Secrets:**
   - Stored in Jetpack Preferences DataStore encrypted with an AndroidKeyStore AES-256-GCM key (with one-time migration and corruption recovery from legacy `EncryptedSharedPreferences`).
   - New PINs (4 or 6 digits; existing 5/7/8-digit PINs keep working), Recovery Codes (12-char alphanumeric), and normalized Security Question answers are hashed with **`PBKDF2WithHmacSHA256`** stored in versioned `v2:iterations:salt:hash` format (`600,000` iterations, `256`-bit derived key, per-secret 16-byte random `SecureRandom` salt), with transparent off-main-thread upgrade from legacy `65,536`-iteration entries on successful verification via [AppLockManager.kt](core/security/src/main/java/com/nizhal/gallery/core/security/AppLockManager.kt).
4. **App Storage Data Notice:**
   - Encrypted vault media lives inside Nizhal's private app storage (`filesDir/nizhal_vault`), and deleted items moved to the in-app Recycle Bin are encrypted with `NZLT` AES-256-GCM envelopes inside `filesDir/nizhal_trash` with a `1 GiB` storage quota, immediate secure wipe on permanent delete, and a 30-day automatic WorkManager purge (`TrashPurgeWorker`). Android accounts both folders under Nizhal's app size in System Settings.
   - Clearing App Storage in Android System Settings or uninstalling Nizhal permanently destroys un-restored Vault archives and keys.

---

## Supported Versions

| Version | Supported | Notes |
| :---: | :---: | :--- |
| `1.0.x` | Yes | Active security patches and cryptographic maintenance |
| `< 1.0.0` | No | Pre-release snapshots; upgrade to `v1.0.0` or newer |

---

## Reporting a Vulnerability

If you discover a security or cryptographic issue in Nizhal:

1. **Please do NOT open a public GitHub issue** with exploit steps or proof-of-concept payloads.
2. Report privately via GitHub's **Security Advisories** tab in the [Nizhal repository](https://github.com/sureshsoudararajan/Nizhal/security/advisories) or contact the maintainer (`Suresh Soundararajan`) directly through GitHub.
3. Include affected module paths (e.g., `core/security/VaultManager.kt`, `AppLockManager.kt`), Android version, and clear reproduction steps.

We aim to acknowledge reports promptly, validate fixes with unit tests in `AppLockManagerTest` / security test suites, and publish advisory details once patched.
