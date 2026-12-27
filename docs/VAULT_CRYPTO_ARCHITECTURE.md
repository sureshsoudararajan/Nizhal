# Nizhal Vault Cryptography & Backup Architecture

## 1. Vault Key Hierarchy (Issues 4, 5, 6, 7 & Feature 6)

- **Vault Master Key (`VMK`)**: A 256-bit cryptographically random AES key generated once on first credential setup (`SecureRandom`), kept in memory strictly while unlocked, and zeroed on vault lock, app lock, timeout, background, or wipe.
- **Credential Slots (`AppLockManager` + `SecureLockStore`)**:
  - **Primary Credential (PIN or Passphrase)**: Derived via `PBKDF2WithHmacSHA256` (100,000 iterations, 16-byte CSPRNG salt). New PIN setups default to 6 digits (`DEFAULT_PIN_LENGTH = 6`); optional Passphrase mode accepts >=6 characters; legacy 4-digit PINs continue to work seamlessly and upgrade cleanly on verify or credential change.
  - **VMK Wrapping**: Each active verifier (PIN/passphrase `vmk_pin_slot`, Recovery Code `vmk_recovery_slot`, Security Questions `vmk_sq_slot`) wraps the exact same `VMK` under AES-256-GCM with domain-separated AAD (`NZL_VMK_PIN_V1`, `NZL_VMK_REC_V1`, `NZL_VMK_SQ_V1`). Rotating credentials re-wraps the `VMK` without re-encrypting vault archives or losing access.
  - **Rate Limiting**: Persists monotonic elapsed realtime (`SystemClock.elapsedRealtime()`) and device boot count to prevent reboot/clock manipulation, enforcing exponential cooldowns starting after 5 failed attempts.
  - **Fail-Closed Lock Store (`SecureLockStore`)**: Distinguishes `UNINITIALIZED` from `CORRUPTED_LOCKED`. Decryption/IO failures NEVER wipe credentials or make an existing vault claimable; user is presented `LockStoreRecoveryScreen` requiring Retry Verification or explicit confirmed destructive reset.
- **Biometric Hardware Binding (`BiometricHelper`)**:
  - Strong biometric Keystore AES-256 key (`setUserAuthenticationRequired(true)`, `AUTH_BIOMETRIC_STRONG`, `setInvalidatedByBiometricEnrollment(true)`).
  - Unlocks use `DECRYPT_MODE` strictly against an enrollment-time sealed challenge + `VMK` envelope. `KeyPermanentlyInvalidatedException` (newly enrolled or removed biometrics) fails closed, disables biometrics, preserves the vault, and requires PIN/passphrase authentication plus explicit PIN-gated re-enrollment before a new key can be generated.
- **Vault File Encryption (`VaultManager`) & Restore**:
  - Format `NZL4`: Random per-file 256-bit Data Encryption Key (`DEK`) wrapped by active `VMK` (with locked-gated migration path for legacy `v1`/`v2` Keystore archives), 1 MiB AES-256-GCM chunked encryption, per-chunk AAD (`headerHash || chunkIndex || isFinal`), and authenticated EOF trailer (`NZLF`).
  - Restoring decrypted media returns files to their original relative directory (e.g., `DCIM/Camera`, `Pictures`, `Movies`, `Download` via `MediaStore` / `MediaStore.Files`) with preserved original timestamps (`DATE_TAKEN`, `DATE_MODIFIED`, `DATE_ADDED`, and file `lastModified`).
- **Recycle Bin Encryption (`TrashCryptoEnvelope`)**:
  - Format `NZLT` v2: Streaming 1 MiB AES-256-GCM chunks protected by hardware-backed/random archive DEK, preventing whole-file heap allocations (`OutOfMemoryError` on large videos) and authenticating truncation/tampering, with a dynamic storage-aware quota (`25%` of total device storage, clamped `1 GiB–16 GiB`) and encrypted `*.nzlt.thumb` JPEG sidecars for instant video thumbnails without decrypting multi-GB movies.

## 2. Encrypted Vault Backup & Restore (`VaultBackupManager`, Feature 4)

- **Format (`NZLB` v1)**: Completely independent of Android Keystore so backups restore after uninstalling/reinstalling or switching devices.
- **Passphrase Key Derivation**: User backup passphrase (>= 8 chars) + unique 16-byte CSPRNG salt -> `PBKDF2WithHmacSHA256` (120,000 iterations) -> AES-256-GCM unwrap of random 256-bit Backup Master Key (`BMK`).
- **Streaming Encryption**: Each entry header (`.meta` + optional `.thumb`) and media payload is encrypted in 1 MiB AES-256-GCM chunks bound by `entryIndex`, `chunkIndex`, `isFinal`, and backup `salt`, ending with an authenticated `NZLB_V1_EOF` trailer.
- **Forgotten Passphrase Behavior**: Because encryption is 100% offline with zero key escrow, cloud upload, or recovery backdoor, **if you forget the backup passphrase, the backup cannot be decrypted or recovered**.
