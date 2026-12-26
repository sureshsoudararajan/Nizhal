# Nizhal — Development Status (`v1.5.1`)

This document tracks the current implementation status, module layout, and verification readiness of **Nizhal** (`com.nizhal.gallery`, `versionCode 1050199`).

---

## Release Checklist

| Area | Status | Key Implementation Files |
| :--- | :---: | :--- |
| Multi-module Architecture (16 modules) | Complete | [settings.gradle.kts](settings.gradle.kts), [app/build.gradle.kts](app/build.gradle.kts) |
| CI, Kotlin `2.4.21` Pin & CodeQL `v4.39.6` Alignment | Complete | [gradle/libs.versions.toml](gradle/libs.versions.toml), [codeql.yml](.github/workflows/codeql.yml), [dependabot.yml](.github/dependabot.yml) |
| HTTPS-Only Network Boundary (3 Optional Features) & Transparency Docs | Complete | [app/src/main/AndroidManifest.xml](app/src/main/AndroidManifest.xml), [PRIVACY_AND_NETWORK.md](docs/PRIVACY_AND_NETWORK.md) |
| GitHub Release Update Checker (`Settings > App updates`) | Complete | [GitHubUpdateClient.kt](core/common/src/main/java/com/nizhal/gallery/core/common/update/GitHubUpdateClient.kt), [AppUpdateWorker.kt](app/src/main/java/com/nizhal/gallery/update/AppUpdateWorker.kt), [UpdateDialogs.kt](core/ui/src/main/java/com/nizhal/gallery/core/ui/components/UpdateDialogs.kt) |
| Paging 3 Timeline, Grouping Popup, Scoped OCR/ML/Name Search & Single Selection Bar | Complete | [HomeScreen.kt](feature/home/src/main/java/com/nizhal/gallery/feature/home/HomeScreen.kt), [HomeViewModel.kt](feature/home/src/main/java/com/nizhal/gallery/feature/home/HomeViewModel.kt), [MediaPagingSource.kt](core/media/src/main/java/com/nizhal/gallery/core/media/repository/MediaPagingSource.kt) |
| Default Encrypted Offline OCR Search (Room v4 AES-256-GCM) & 125 `tessdata_fast` Packs | Complete | [OfflineOcrManager.kt](core/media/src/main/java/com/nizhal/gallery/core/media/ocr/OfflineOcrManager.kt), [OcrSearchIndexer.kt](core/media/src/main/java/com/nizhal/gallery/core/media/ocr/OcrSearchIndexer.kt), [OcrIndexWorker.kt](core/media/src/main/java/com/nizhal/gallery/core/media/ocr/OcrIndexWorker.kt), [EncryptedOcrTextStore.kt](core/database/src/main/java/com/nizhal/gallery/core/database/security/EncryptedOcrTextStore.kt), [OcrLanguagesScreen.kt](feature/settings/src/main/java/com/nizhal/gallery/feature/settings/OcrLanguagesScreen.kt) |
| Smart Grouping Tab & FOSS On-Device ML (BlazeFace Full-Range, MobileFaceNet, MobileNetV3, EfficientNet-Lite2 INT8) | Complete | [SmartHubScreen.kt](feature/albums/src/main/java/com/nizhal/gallery/feature/albums/smart/SmartHubScreen.kt), [SmartMediaIndexer.kt](core/media/src/main/java/com/nizhal/gallery/core/media/ml/SmartMediaIndexer.kt), [MlModelCatalog.kt](core/media/src/main/java/com/nizhal/gallery/core/media/ml/MlModelCatalog.kt), [EncryptedMlFaceStore.kt](core/database/src/main/java/com/nizhal/gallery/core/database/security/EncryptedMlFaceStore.kt), [SmartFeaturesScreen.kt](feature/settings/src/main/java/com/nizhal/gallery/feature/settings/SmartFeaturesScreen.kt), [MlModelsScreen.kt](feature/settings/src/main/java/com/nizhal/gallery/feature/settings/MlModelsScreen.kt) |
| Albums Validated Reset Cover, Trash Card (Thumbnail Grid/Preview) & Auto External Drive (`SAF`) | Complete | [AlbumsScreen.kt](feature/albums/src/main/java/com/nizhal/gallery/feature/albums/AlbumsScreen.kt), [AlbumsViewModel.kt](feature/albums/src/main/java/com/nizhal/gallery/feature/albums/AlbumsViewModel.kt), [TrashScreen.kt](feature/albums/src/main/java/com/nizhal/gallery/feature/albums/TrashScreen.kt), [ExternalDriveScreen.kt](feature/albums/src/main/java/com/nizhal/gallery/feature/albums/external/ExternalDriveScreen.kt) |
| Video Player Live Scrubbing (Media3), Keep-On Fix, Remaining Time, 7 Aspect Modes, Resume Memory & ±10s Seek | Complete | [VideoPlayerView.kt](feature/viewer/src/main/java/com/nizhal/gallery/feature/viewer/VideoPlayerView.kt), [VIDEO_PLAYER_MANUAL_TESTS.md](docs/VIDEO_PLAYER_MANUAL_TESTS.md) |
| Pro Pure-Android / FOSS Photo Editor (Crop Handles, Histogram, 21 Filters, Privacy Redact, Styled Text, Export) | Complete | [EditorModels.kt](feature/editor/src/main/java/com/nizhal/gallery/feature/editor/EditorModels.kt), [EditorBitmapProcessor.kt](feature/editor/src/main/java/com/nizhal/gallery/feature/editor/EditorBitmapProcessor.kt), [EditorViewModel.kt](feature/editor/src/main/java/com/nizhal/gallery/feature/editor/EditorViewModel.kt), [EditorToolPanels.kt](feature/editor/src/main/java/com/nizhal/gallery/feature/editor/EditorToolPanels.kt), [PhotoEditorScreen.kt](feature/editor/src/main/java/com/nizhal/gallery/feature/editor/PhotoEditorScreen.kt) |
| Shaped Home Screen Photo Widget (`Square`, `Circle`, `Rounded`, `Pill`) | Complete | [GalleryWidgetProvider.kt](app/src/main/java/com/nizhal/gallery/widget/GalleryWidgetProvider.kt), [WidgetShapeRenderer.kt](app/src/main/java/com/nizhal/gallery/widget/WidgetShapeRenderer.kt), [GalleryWidgetConfigActivity.kt](app/src/main/java/com/nizhal/gallery/widget/GalleryWidgetConfigActivity.kt) |
| PIN-Bound `VMK`, `NZL2`/`NZL3`/`NZL4` Crypto, Immediate Lock Cache Clear & Original-Dir Restore | Complete | [VaultManager.kt](core/security/src/main/java/com/nizhal/gallery/core/security/VaultManager.kt), [VaultStreamDataSource.kt](feature/viewer/src/main/java/com/nizhal/gallery/feature/viewer/VaultStreamDataSource.kt), [NizhalApplication.kt](app/src/main/java/com/nizhal/gallery/NizhalApplication.kt), [VAULT_CRYPTO_ARCHITECTURE.md](docs/VAULT_CRYPTO_ARCHITECTURE.md) |
| Portable Encrypted Vault Backup & Restore (`NZLB` v1) | Complete | [VaultBackupManager.kt](core/security/src/main/java/com/nizhal/gallery/core/security/VaultBackupManager.kt), [PrivacyScreens.kt](feature/privacy/src/main/java/com/nizhal/gallery/feature/privacy/PrivacyScreens.kt) |
| Streaming Encrypted `NZLT` v2 Recycle Bin (Quota + 30-Day Purge) | Complete | [TrashCryptoEnvelope.kt](core/media/src/main/java/com/nizhal/gallery/core/media/repository/TrashCryptoEnvelope.kt), [TrashPurgeWorker.kt](core/media/src/main/java/com/nizhal/gallery/core/media/repository/TrashPurgeWorker.kt) |
| 6-Digit PIN Default, Passphrase Mode, Biometric Re-Enrollment, Fail-Closed `SecureLockStore` & Decoy PIN | Complete | [AppLockManager.kt](core/security/src/main/java/com/nizhal/gallery/core/security/AppLockManager.kt), [SecureLockStore.kt](core/security/src/main/java/com/nizhal/gallery/core/security/SecureLockStore.kt), [BiometricHelper.kt](core/security/src/main/java/com/nizhal/gallery/core/security/BiometricHelper.kt), [DECOY_PIN_DESIGN.md](docs/DECOY_PIN_DESIGN.md) |
| Expandable Settings Sections (Minimized Default) & 18 Theme Presets | Complete | [SettingsScreen.kt](feature/settings/src/main/java/com/nizhal/gallery/feature/settings/SettingsScreen.kt), [ExpandableSettingsCard.kt](core/ui/src/main/java/com/nizhal/gallery/core/ui/components/ExpandableSettingsCard.kt), [UserPreferencesRepository.kt](core/datastore/src/main/java/com/nizhal/gallery/core/datastore/UserPreferencesRepository.kt) |
| Offline UPI QR Code, Copy UPI & Sponsor Support Card | Complete | [QrCodeGenerator.kt](core/ui/src/main/java/com/nizhal/gallery/core/ui/components/QrCodeGenerator.kt), [StateViews.kt](core/ui/src/main/java/com/nizhal/gallery/core/ui/components/StateViews.kt), [ProjectMetadata.kt](core/common/src/main/java/com/nizhal/gallery/core/common/ProjectMetadata.kt) |
| English & Tamil (`values-ta`) Localizations + `UiText` + i18n CI Check | Complete | [strings_v2.xml](core/ui/src/main/res/values/strings_v2.xml), [values-ta/strings_v2.xml](core/ui/src/main/res/values-ta/strings_v2.xml), [check_i18n.py](scripts/check_i18n.py) |
| Device & Hardware Inspector | Complete | [feature/deviceinfo](feature/deviceinfo) |
| Hardened CI, Detekt, ktlint, CodeQL, Dependabot, R8 & SBOM Pipeline | Complete | [android-ci.yml](.github/workflows/android-ci.yml), [release.yml](.github/workflows/release.yml), [codeql.yml](.github/workflows/codeql.yml) |

---

## Automated Test Suites (62 Unit Suites / 176 Unit Tests + AndroidTest)

- **App Module:** `AboutScreenTest`, `AccessibilitySemanticsTest`, `AppUpdateFlowTest`, `ExternalIntentSecurityTest`, `FileProviderScopeTest`, `GalleryWidgetTest`, `MainActivityLaunchTest`, `NavigationTest`, `NizhalApplicationTest`, `SupportDeveloperCardTest`, `VaultCoilCacheIsolationTest`
- **Core Modules:** `ExtensionsTest`, `SemanticVersionTest`, `GitHubReleaseParserTest`, `GitHubUpdateClientTest`, `ResumableDownloaderTest` (`:core:common`), `NizhalDatabaseTest`, `NizhalDatabaseMigrationTest` (`:core:database`), `UserPreferencesRepositoryTest`, `MlPreferencesPersistenceTest`, `VideoPlaybackPositionPersistenceTest` (`:core:datastore`), `MediaUtilitiesTest`, `MediaRepositoryImplTest`, `MediaRepositoryApi29ScopedStorageTest`, `MediaPagingBenchmarkTest`, `MkvVideoDiscoveryTest`, `RecoveryExclusionMediaTest`, `TrashStorageAndPurgeTest`, `OcrLanguageManagerTest`, `OfflineOcrManagerTest`, `OfflineOcrMultiLanguageTest`, `SmartMlEngineAndRepositoryTest` (`:core:media`), `AppLockManagerTest`, `AutoLockAndUpgradeSafetyTest`, `BiometricHelperTest`, `ColdStartAppLockTest`, `DecoyPinIsolationTest`, `LockStoreRecoveryTest`, `Nzl4FormatTest`, `PathSanitizationTest`, `VaultBackupManagerTest`, `VaultCacheCleanupTest`, `VaultCancellationTest`, `VaultFormatAndTamperTest`, `VaultIndexRebuildTest`, `VaultManagerKeyHardeningTest`, `VaultMasterKeyHierarchyTest`, `VaultRestoreSafetyTest`, `VaultWriteVerificationTest` (`:core:security`, plus `AndroidKeyStoreKeyHardeningTest` `androidTest` & `>= 70%` JaCoCo verification), `MarkdownTextTest`, `ThemeTest`, `QrCodeGeneratorTest` (`:core:ui`)
- **Feature Modules:** `DeviceInfoViewModelTest`, `EditorViewModelTest`, `HomeViewModelTest`, `PrivacyViewModelTest`, `RecoveryCodeDialogTest`, `SecureWindowFlagTest`, `SettingsSectionPersistenceTest`, `VaultStreamDataSourceTest`, `VideoPlayerUtilsTest`, `VideoPlayerPlaybackFixTest`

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
