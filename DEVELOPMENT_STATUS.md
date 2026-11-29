# Nizhal — Development Status (`v1.0.1`)

This document tracks the current implementation status, module layout, and verification readiness of **Nizhal** (`com.nizhal.gallery`).

---

## Release Checklist

| Area | Status | Key Implementation Files |
| :--- | :---: | :--- |
| Multi-module Architecture (17 modules) | Complete | [settings.gradle.kts](settings.gradle.kts), [app/build.gradle.kts](app/build.gradle.kts) |
| Offline Zero-Network Guarantee | Complete | [app/src/main/AndroidManifest.xml](app/src/main/AndroidManifest.xml) |
| Paging 3 Timeline, Grid & Multi-Select Vault Actions | Complete | [feature/home](feature/home), [MediaPagingSource.kt](core/media/src/main/java/com/nizhal/gallery/core/media/repository/MediaPagingSource.kt) |
| Albums, Hidden Folders & Custom Albums | Complete | [feature/albums](feature/albums), [core/database](core/database) |
| Swipeable Media Viewer & ExoPlayer PiP | Complete | [feature/viewer](feature/viewer) |
| Built-In Non-Destructive Media Editor | Complete | [feature/editor](feature/editor) |
| File Manager, SAF External Storage & Utilities | Complete | [feature/manager](feature/manager), [MediaUtilitiesManager.kt](core/media/src/main/java/com/nizhal/gallery/core/media/repository/MediaUtilitiesManager.kt) |
| `NZL2`, `NZL3` & `NZL4` Vault Crypto + Stream DataSource | Complete | [VaultManager.kt](core/security/src/main/java/com/nizhal/gallery/core/security/VaultManager.kt), [VaultStreamDataSource.kt](feature/viewer/src/main/java/com/nizhal/gallery/feature/viewer/VaultStreamDataSource.kt) |
| Swipeable Vault Pager + Restore Decrypt Guard | Complete | [PrivacyScreens.kt](feature/privacy/src/main/java/com/nizhal/gallery/feature/privacy/PrivacyScreens.kt) |
| PIN, Biometric, Security Qs & `FLAG_SECURE` Recovery | Complete | [AppLockManager.kt](core/security/src/main/java/com/nizhal/gallery/core/security/AppLockManager.kt), [PrivacyScreens.kt](feature/privacy/src/main/java/com/nizhal/gallery/feature/privacy/PrivacyScreens.kt) |
| Appearance (18 Presets + Custom HSV Wheel + AMOLED) | Complete | [Theme.kt](core/ui/src/main/java/com/nizhal/gallery/core/ui/theme/Theme.kt), [UserPreferencesRepository.kt](core/datastore/src/main/java/com/nizhal/gallery/core/datastore/UserPreferencesRepository.kt) |
| NavBar Vault Toggle & Clear Storage Warning | Complete | [SettingsScreen.kt](feature/settings/src/main/java/com/nizhal/gallery/feature/settings/SettingsScreen.kt), [StateViews.kt](core/ui/src/main/java/com/nizhal/gallery/core/ui/components/StateViews.kt) |
| Configurable Developer Support & About Screen | Complete | [ProjectMetadata.kt](core/common/src/main/java/com/nizhal/gallery/core/common/ProjectMetadata.kt), [StateViews.kt](core/ui/src/main/java/com/nizhal/gallery/core/ui/components/StateViews.kt), [AboutScreen.kt](feature/about/src/main/java/com/nizhal/gallery/feature/about/AboutScreen.kt) |
| English & Tamil (`values-ta`) Localizations + i18n CI Check | Complete | [strings_v2.xml](core/ui/src/main/res/values/strings_v2.xml), [values-ta/strings_v2.xml](core/ui/src/main/res/values-ta/strings_v2.xml), [check_i18n.py](scripts/check_i18n.py) |
| Device & Hardware Inspector | Complete | [feature/deviceinfo](feature/deviceinfo) |
| Hardened CI, CodeQL, Dependabot, R8 & Release Pipeline | Complete | [android-ci.yml](.github/workflows/android-ci.yml), [release.yml](.github/workflows/release.yml), [codeql.yml](.github/workflows/codeql.yml) |

---

## Automated Test Suites

- **App Module:** `AboutScreenTest`, `AccessibilitySemanticsTest`, `ColdStartActivityLockTest`, `ExternalIntentSecurityTest`, `FileProviderScopeTest`, `MainActivityLaunchTest`, `NavigationTest`, `NizhalApplicationTest`, `VaultCoilCacheIsolationTest`
- **Core Modules:** `ExtensionsTest` (`:core:common`), `NizhalDatabaseTest`, `NizhalDatabaseMigrationTest` (`:core:database`), `UserPreferencesRepositoryTest` (`:core:datastore`), `MediaUtilitiesTest`, `MediaRepositoryImplTest`, `MediaRepositoryApi29ScopedStorageTest`, `MediaPagingBenchmarkTest`, `RecoveryExclusionMediaTest`, `TrashStorageAndPurgeTest` (`:core:media`), `AppLockManagerTest`, `AutoLockAndUpgradeSafetyTest`, `ColdStartAppLockTest`, `LockStoreRecoveryTest`, `Nzl4FormatTest`, `PathSanitizationTest`, `VaultCacheCleanupTest`, `VaultCancellationTest`, `VaultFormatAndTamperTest`, `VaultIndexRebuildTest`, `VaultManagerKeyHardeningTest`, `VaultRestoreSafetyTest`, `VaultWriteVerificationTest`, plus `AndroidKeyStoreKeyHardeningTest` (`androidTest`, `:core:security`), `ThemeTest` (`:core:ui`)
- **Feature Modules:** `DeviceInfoViewModelTest` (`:feature:deviceinfo`), `EditorViewModelTest` (`:feature:editor`), `HomeViewModelTest` (`:feature:home`), `PrivacyViewModelTest`, `RecoveryCodeDialogTest`, `SecureWindowFlagTest` (`:feature:privacy`), `VideoPlayerUtilsTest` (`:feature:viewer`)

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
