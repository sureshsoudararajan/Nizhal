# Nizhal — Development Status (`v1.0.1`)

This document tracks the current implementation status, module layout, and release readiness of **Nizhal** (`com.nizhal.gallery`).

---

## Release `1.0.1` Checklist

| Area | Status | Key Implementation Files |
| :--- | :---: | :--- |
| Multi-module Architecture (17 modules) | Complete | [settings.gradle.kts](settings.gradle.kts), [app/build.gradle.kts](app/build.gradle.kts) |
| Offline Zero-Network Guarantee | Complete | [app/src/main/AndroidManifest.xml](app/src/main/AndroidManifest.xml) |
| Timeline, Grid & Multi-Select Vault Actions | Complete | [feature/home](feature/home) |
| Albums, Hidden Folders & Custom Albums | Complete | [feature/albums](feature/albums), [core/database](core/database) |
| Swipeable Media Viewer & ExoPlayer PiP | Complete | [feature/viewer](feature/viewer) |
| Built-In Non-Destructive Media Editor | Complete | [feature/editor](feature/editor) |
| File Manager, SAF External Storage & Utilities | Complete | [feature/manager](feature/manager), [core/media](core/media) |
| `NZL2` & `NZL3` Vault Crypto + Instant Video Streaming | Complete | [core/security/VaultManager.kt](core/security/src/main/java/com/nizhal/gallery/core/security/VaultManager.kt), [core/media/.../VaultStreamDataSource.kt](core/media/src/main/java/com/nizhal/gallery/core/media/VaultStreamDataSource.kt) |
| Swipeable Vault Pager + Restore Decrypt Guard | Complete | [feature/privacy/.../PrivacyScreens.kt](feature/privacy/src/main/java/com/nizhal/gallery/feature/privacy/PrivacyScreens.kt) |
| PIN, Biometric, Security Qs & Recovery Screenshot | Complete | [AppLockManager.kt](core/security/src/main/java/com/nizhal/gallery/core/security/AppLockManager.kt), [PrivacyScreens.kt](feature/privacy/src/main/java/com/nizhal/gallery/feature/privacy/PrivacyScreens.kt) |
| Appearance (18 Presets + Custom HSV Wheel + AMOLED) | Complete | [Theme.kt](core/ui/src/main/java/com/nizhal/gallery/core/ui/theme/Theme.kt), [UserPreferencesRepository.kt](core/datastore/src/main/java/com/nizhal/gallery/core/datastore/UserPreferencesRepository.kt) |
| NavBar Vault Toggle & Clear Storage Warning | Complete | [SettingsScreen.kt](feature/settings/src/main/java/com/nizhal/gallery/feature/settings/SettingsScreen.kt), [StateViews.kt](core/ui/src/main/java/com/nizhal/gallery/core/ui/components/StateViews.kt) |
| Developer Support Section (UPI) & About Screen | Complete | [ProjectMetadata.kt](core/common/src/main/java/com/nizhal/gallery/core/common/ProjectMetadata.kt), [StateViews.kt](core/ui/src/main/java/com/nizhal/gallery/core/ui/components/StateViews.kt), [AboutScreen.kt](feature/about/src/main/java/com/nizhal/gallery/feature/about/AboutScreen.kt) |
| English & Tamil (`values-ta`) Localizations | Complete | [strings_v2.xml](core/ui/src/main/res/values/strings_v2.xml), [values-ta/strings_v2.xml](core/ui/src/main/res/values-ta/strings_v2.xml) |
| Device & Hardware Inspector | Complete | [feature/deviceinfo](feature/deviceinfo) |
| CI & Signed Multi-ABI + Debug Release Workflow | Complete | [android-ci.yml](.github/workflows/android-ci.yml), [release.yml](.github/workflows/release.yml) |

---

## Automated Test Suites (13 Suites)

- **App Module:** `AboutScreenTest`, `MainActivityLaunchTest`, `NavigationTest`
- **Core Modules:** `ExtensionsTest` (`:core:common`), `NizhalDatabaseTest` (`:core:database`), `UserPreferencesRepositoryTest` (`:core:datastore`), `MediaUtilitiesTest` (`:core:media`), `AppLockManagerTest` (`:core:security`), `ThemeTest` (`:core:ui`)
- **Feature Modules:** `DeviceInfoViewModelTest` (`:feature:deviceinfo`), `EditorViewModelTest` (`:feature:editor`), `HomeViewModelTest` (`:feature:home`), `VideoPlayerUtilsTest` (`:feature:viewer`)

---

## Release Build Matrix

When tagged (`v*`), [.github/workflows/release.yml](.github/workflows/release.yml) produces and verifies:
- `nizhal-<tag>-arm64-v8a.apk` (signed v1+v2+v3)
- `nizhal-<tag>-armeabi-v7a.apk` (signed v1+v2+v3)
- `nizhal-<tag>-x86.apk` (signed v1+v2+v3)
- `nizhal-<tag>-x86_64.apk` (signed v1+v2+v3)
- `nizhal-<tag>-universal.apk` (signed v1+v2+v3)
- `nizhal-<tag>-debug.apk` (`.debug` applicationId suffix)
- `SHA256SUMS.txt` + GitHub source archives
