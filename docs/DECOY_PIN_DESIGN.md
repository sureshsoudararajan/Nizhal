# Decoy PIN — Threat Model and Technical Design

## 1. Purpose & Scope

An optional **Decoy PIN** allows a user facing physical coercion ("rubber-hose" or shoulder-surfing unlock demand) to enter an alternate PIN at the lock prompt that opens an isolated empty Private Vault instead of the real Private Vault.

## 2. Threat Model

| ID | Threat / Adversary Goal | Attack Vector | Mitigation in Design |
|---|---|---|---|
| **T1** | **Decrypting real vault items from decoy session** | Triggering `VaultManager` preview/export/restore while unlocked via decoy PIN | `AppLockManager.getActiveVaultMasterKey()` returns `null` whenever `vaultSessionMode != VaultSessionMode.REAL`. Real `VMK` is never unwrapped into RAM during decoy authentication. |
| **T2** | **Leaking real vault metadata (counts, filenames, sizes)** | Observing item count, thumbnails, storage notice, or backup metadata in decoy UI | `PrivacyViewModel` substitutes an empty flow (`emptyList()`) when `vaultSessionMode == DECOY`; real `VaultMediaEntity` rows are never collected into `PrivacyUiState`. `checkCurrentPin()` refuses decoy PINs, so Security Settings and Backup dialogs never accept decoy auth. |
| **T3** | **Destroying or overwriting real vault via decoy actions** | Importing or deleting items in decoy mode or triggering vault wipe | In `DECOY` mode, `VaultManager` write/delete/restore/backup operations are blocked before touching `vaultMediaDao`, `nizhal_vault/`, or gallery files. Confirmed destructive reset stays reachable only on verified `CORRUPTED_LOCKED` lock store failure, never from decoy mode. |
| **T4** | **Discovering that a decoy vault exists** | Visual differences between decoy vault and an empty real vault ("Decoy Mode" badges/banners) | `VaultScreen` renders the identical empty-vault state shown to any user with 0 vault items, with zero decoy branding or banners. |
| **T5** | **Bypassing primary authentication via decoy PIN** | Using decoy PIN to change real PIN, disable App Lock, or enroll biometrics | `checkCurrentPin()` checks ONLY `KEY_PIN_HASH`. Decoy PIN cannot authorize settings changes, PIN changes, biometric enrollment, security questions, or recovery export. |
| **T6** | **Online brute force across real & decoy PINs** | Unlimited guesses or timing side channels | Shared persistent monotonic lockout counter/cooldown (`failedAttempts`, `lockedUntilElapsedMs`, boot-count tracking) throttles guesses across both credentials. |

## 3. Authentication & Data Isolation Architecture

1. **Separate Authentication States (`VaultSessionMode`)**:
   - `LOCKED`: App or vault locked; zero in-memory `VMK`.
   - `REAL`: Verified via real PIN/passphrase, hardware biometric challenge, Recovery Code, or Security Questions. Real `VMK` unwrapped in RAM; full access to real vault & settings.
   - `DECOY`: Verified only via `KEY_DECOY_PIN_HASH` (PBKDF2-HMAC-SHA256, unique 16-byte random salt). No `VMK` slot exists for decoy PIN and real `VMK` stays wiped (`null`).
2. **Isolation Guarantees**:
   - Decoy PIN verification is isolated behind `verifyDecoyPinInternal()` only when primary credential check fails and `!isLockedOut()` and `!isStoreCorrupted()`.
   - Biometric unlock never unwraps decoy state and never triggers decoy mode.
   - `setDecoyPin` and `clearDecoyPin` require real owner authentication (`checkCurrentPin` -> `SecurityVerificationDialog`) and enforce `decoyPin != realPin`.
3. **Setup & Recovery**:
   - **Setup**: Owner navigates to Settings -> Privacy & Security -> Decoy PIN, verifies their **real** PIN/passphrase (or Recovery Code/Security Questions), and saves a distinct 4–8 digit Decoy PIN.
   - **Recovery**: Recovery Code and Security Questions strictly recover the **real** PIN and real `VMK`. An authenticated real owner can update or remove the Decoy PIN at any time in Settings without modifying real vault data.
