# Nizhal — Development Status (`v1.2.0`)

This document tracks the current implementation status, module layout, and verification readiness of **Nizhal** (`com.nizhal.gallery`).

---

## Release Checklist

| Area | Status | Key Implementation Files |
| :--- | :---: | :--- |
| Multi-module Architecture (17 modules) | Complete | [settings.gradle.kts](settings.gradle.kts), [app/build.gradle.kts](app/build.gradle.kts) |
| Offline Zero-Network Guarantee | Complete | [app/src/main/AndroidManifest.xml](app/src/main/AndroidManifest.xml) |
| Paging 3 Timeline, MKV Discovery & Batch Actions | Complete | [HomeScreen.kt](feature/home/src/main/java/com/nizhal/gallery/feature/home/HomeScreen.kt), [MediaPagingSource.kt](core/media/src/main/java/com/nizhal/gallery/core/media/repository/MediaPagingSource.kt), [MediaRepositoryImpl.kt](core/media/src/main/java/com/nizhal/gallery/core/media/repository/MediaRepositoryImpl.kt) |
| Albums, Hidden Folders, Item Rename & Custom Albums | Complete | [AlbumDetailScreen.kt](feature/albums/src/main/java/com/nizhal/gallery/feature/albums/AlbumDetailScreen.kt), [core/database](core/database) |
| Swipeable Viewer, Offline EN+TA OCR, External Subtitles & PiP | Complete | [MediaViewerScreen.kt](feature/viewer/src/main/java/com/nizhal/gallery/feature/viewer/MediaViewerScreen.kt), [OfflineOcrManager.kt](feature/viewer/src/main/java/com/nizhal/gallery/feature/viewer/OfflineOcrManager.kt), [VideoPlayerView.kt](feature/viewer/src/main/java/com/nizhal/gallery/feature/viewer/VideoPlayerView.kt) |
| Built-In Non-Destructive Media Editor | Complete | [feature/editor](feature/editor) |
| Shaped Home Screen Photo Widget (`Square`, `Circle`, `Rounded`, `Pill`) | Complete | [GalleryWidgetProvider.kt](app/src/main/java/com/nizhal/gallery/widget/GalleryWidgetProvider.kt), [WidgetShapeRenderer.kt](app/src/main/java/com/nizhal/gallery/widget/WidgetShapeRenderer.kt), [GalleryWidgetConfigActivity.kt](app/src/main/java/com/nizhal/gallery/widget/GalleryWidgetConfigActivity.kt) |
| 3-Tab File Manager, Storage Dashboard, External Drive (`SAF`) Explorer & Trash | Complete | [FileManagerScreen.kt](feature/manager/src/main/java/com/nizhal/gallery/feature/manager/FileManagerScreen.kt), [FileManagerViewModel.kt](feature/manager/src/main/java/com/nizhal/gallery/feature/manager/FileManagerViewModel.kt) |
| PIN-Bound `VMK`, `NZL2`/`NZL3`/`NZL4` Crypto & Original-Dir Restore | Complete | [VaultManager.kt](core/security/src/main/java/com/nizhal/gallery/core/security/VaultManager.kt), [VaultStreamDataSource.kt](feature/viewer/src/main/java/com/nizhal/gallery/feature/viewer/VaultStreamDataSource.kt), [VAULT_CRYPTO_ARCHITECTURE.md](docs/VAULT_CRYPTO_ARCHITECTURE.md) |
| Portable Encrypted Vault Backup & Restore (`NZLB` v1) | Complete | [VaultBackupManager.kt](core/security/src/main/java/com/nizhal/gallery/core/security/VaultBackupManager.kt), [PrivacyScreens.kt](feature/privacy/src/main/java/com/nizhal/gallery/feature/privacy/PrivacyScreens.kt) |
| Streaming Encrypted `NZLT` v2 Recycle Bin (Quota + 30-Day Purge) | Complete | [TrashCryptoEnvelope.kt](core/media/src/main/java/com/nizhal/gallery/core/media/repository/TrashCryptoEnvelope.kt), [TrashPurgeWorker.kt](core/media/src/main/java/com/nizhal/gallery/core/media/repository/TrashPurgeWorker.kt) |
| 6-Digit PIN Default, Passphrase Mode, Biometric Re-Enrollment, Fail-Closed `SecureLockStore` & Decoy PIN | Complete | [AppLockManager.kt](core/security/src/main/java/com/nizhal/gallery/core/security/AppLockManager.kt), [SecureLockStore.kt](core/security/src/main/java/com/nizhal/gallery/core/security/SecureLockStore.kt), [BiometricHelper.kt](core/security/src/main/java/com/nizhal/gallery/core/security/BiometricHelper.kt), [DECOY_PIN_DESIGN.md](docs/DECOY_PIN_DESIGN.md) |
| Expandable Settings Sections (Minimized Default) & 18 Theme Presets | Complete | [SettingsScreen.kt](feature/settings/src/main/java/com/nizhal/gallery/feature/settings/SettingsScreen.kt), [ExpandableSettingsCard.kt](core/ui/src/main/java/com/nizhal/gallery/core/ui/components/ExpandableSettingsCard.kt), [UserPreferencesRepository.kt](core/datastore/src/main/java/com/nizhal/gallery/core/datastore/UserPreferencesRepository.kt) |
| Offline UPI QR Code, Copy UPI & Sponsor Support Card | Complete | [QrCodeGenerator.kt](core/ui/src/main/java/com/nizhal/gallery/core/ui/components/QrCodeGenerator.kt), [StateViews.kt](core/ui/src/main/java/com/nizhal/gallery/core/ui/components/StateViews.kt), [ProjectMetadata.kt](core/common/src/main/java/com/nizhal/gallery/core/common/ProjectMetadata.kt) |
| English & Tamil (`values-ta`) Localizations + `UiText` + i18n CI Check | Complete | [strings_v2.xml](core/ui/src/main/res/values/strings_v2.xml), [values-ta/strings_v2.xml](core/ui/src/main/res/values-ta/strings_v2.xml), [check_i18n.py](scripts/check_i18n.py) |
| Device & Hardware Inspector | Complete | [feature/deviceinfo](feature/deviceinfo) |
| Hardened CI, Detekt, ktlint, CodeQL, Dependabot, R8 & SBOM Pipeline | Complete | [android-ci.yml](.github/workflows/android-ci.yml), [release.yml](.github/workflows/release.yml), [codeql.yml](.github/workflows/codeql.yml) |

---

## Automated Test Suites (51 Unit Suites / 119 Tests + AndroidTest)

- **App Module (10 suites):** `AboutScreenTest`, `AccessibilitySemanticsTest`, `ExternalIntentSecurityTest`, `FileProviderScopeTest`, `GalleryWidgetTest`, `MainActivityLaunchTest`, `NavigationTest`, `NizhalApplicationTest`, `SupportDeveloperCardTest`, `VaultCoilCacheIsolationTest`
- **Core Modules (30 suites + `androidTest`):** `ExtensionsTest` (`:core:common`), `NizhalDatabaseTest`, `NizhalDatabaseMigrationTest` (`:core:database`), `UserPreferencesRepositoryTest` (`:core:datastore`), `MediaUtilitiesTest`, `MediaRepositoryImplTest`, `MediaRepositoryApi29ScopedStorageTest`, `MediaPagingBenchmarkTest`, `MkvVideoDiscoveryTest`, `RecoveryExclusionMediaTest`, `TrashStorageAndPurgeTest` (`:core:media`), `AppLockManagerTest`, `AutoLockAndUpgradeSafetyTest`, `BiometricHelperTest`, `ColdStartAppLockTest`, `DecoyPinIsolationTest`, `LockStoreRecoveryTest`, `Nzl4FormatTest`, `PathSanitizationTest`, `VaultBackupManagerTest`, `VaultCacheCleanupTest`, `VaultCancellationTest`, `VaultFormatAndTamperTest`, `VaultIndexRebuildTest`, `VaultManagerKeyHardeningTest`, `VaultMasterKeyHierarchyTest`, `VaultRestoreSafetyTest`, `VaultWriteVerificationTest` (`:core:security`, plus `AndroidKeyStoreKeyHardeningTest` `androidTest` & `79.84%` line coverage), `ThemeTest`, `QrCodeGeneratorTest` (`:core:ui`)
- **Feature Modules (11 suites):** `DeviceInfoViewModelTest` (`:feature:deviceinfo`), `EditorViewModelTest` (`:feature:editor`), `HomeViewModelTest` (`:feature:home`), `FileManagerViewModelTest` (`:feature:manager`), `PrivacyViewModelTest`, `RecoveryCodeDialogTest`, `SecureWindowFlagTest` (`:feature:privacy`), `SettingsSectionPersistenceTest` (`:feature:settings`), `OfflineOcrManagerTest`, `VaultStreamDataSourceTest`, `VideoPlayerUtilsTest` (`:feature:viewer`)

---

## Release Build Matrix

When tagged (`v*`), [.github/workflows/release.yml](.github/workflows/release.yml) produces and verifies:
- `nizhal-<tag>-arm64-v8a.apk` (signed v1+v2+v3)
- `nizhal-<tag>-armeabi-v7a.apk` (signed v1+v2+v3)
- `nizhal-<tag>-x86_64.apk` (signed v1+v2+v3)
- `nizhal-<tag>-x86.apk` (signed v1+v2+v3)
- `nizhal-<tag>-universal.apk` (signed v1+v2+v3)
- `nizhal-<tag>-debug.apk` (`.debug` applicationId suffix)
- `nizhal-<tag>-mapping.txt` (R8/ProGuard deobfuscation mapping)
- `nizhal-<tag>-sbom.cdx.json` (CycloneDX Software Bill of Materials)
- `SHA256SUMS.txt` + GitHub source archives
