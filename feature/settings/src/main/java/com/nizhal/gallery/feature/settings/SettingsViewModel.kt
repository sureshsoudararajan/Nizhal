package com.nizhal.gallery.feature.settings

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.DateFormatOption
import com.nizhal.gallery.core.common.GalleryWidgetController
import com.nizhal.gallery.core.common.LayoutType
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.common.SubtitleBackground
import com.nizhal.gallery.core.common.ThumbnailSize
import com.nizhal.gallery.core.common.TimeFormatOption
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.common.update.AppUpdateController
import com.nizhal.gallery.core.common.update.AppUpdateUiState
import com.nizhal.gallery.core.common.update.GitHubReleaseInfo
import com.nizhal.gallery.core.common.update.UpdateCheckResult
import com.nizhal.gallery.core.datastore.BottomNavTab
import com.nizhal.gallery.core.datastore.ColorPreset
import com.nizhal.gallery.core.datastore.GalleryWidgetSource
import com.nizhal.gallery.core.datastore.ThemeMode
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.ml.MlModelCatalog
import com.nizhal.gallery.core.media.ml.MlModelManager
import com.nizhal.gallery.core.media.ml.SmartMediaRepository
import com.nizhal.gallery.core.media.ocr.OcrLanguageCatalog
import com.nizhal.gallery.core.media.ocr.OcrLanguageManager
import com.nizhal.gallery.core.media.repository.MediaUtilitiesManager
import com.nizhal.gallery.core.security.AppLockManager
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val cacheSizeBytes: Long = 0L,
    val statusMessage: UiText? = null,
    val hasPinConfigured: Boolean = false,
    val updateUiState: AppUpdateUiState = AppUpdateUiState(),
    val manualUpdateRelease: GitHubReleaseInfo? = null,
    val updateFeedbackMessage: UiText? = null,
    val ocrInstalledCount: Int = 1,
    val ocrActiveSummary: String = "English",
    val mlInstalledModelCount: Int = 0,
    val mlTotalModelCount: Int = MlModelCatalog.models.size,
    val mlInstalledSizeLabel: String = "0 B",
    val smartIndexedCount: Int = 0
)

private data class SettingsAuxState(
    val cacheSizeBytes: Long,
    val statusMessage: UiText?,
    val hasPinConfigured: Boolean,
    val ocrInstalledCount: Int,
    val ocrActiveSummary: String,
    val mlInstalledModelCount: Int,
    val mlInstalledSizeLabel: String,
    val smartIndexedCount: Int
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: UserPreferencesRepository,
    private val utilitiesManager: MediaUtilitiesManager,
    private val widgetController: GalleryWidgetController,
    private val appLockManager: AppLockManager,
    private val appUpdateController: AppUpdateController,
    ocrLanguageManager: OcrLanguageManager,
    mlModelManager: MlModelManager,
    smartMediaRepository: SmartMediaRepository
) : ViewModel() {

    private val cacheSizeBytes = MutableStateFlow(utilitiesManager.getAppCacheSizeBytes())
    private val statusMessage = MutableStateFlow<UiText?>(null)
    private val manualUpdateRelease = MutableStateFlow<GitHubReleaseInfo?>(null)
    private val updateFeedbackMessage = MutableStateFlow<UiText?>(null)

    private val updateCombinedFlow = combine(
        appUpdateController.updateUiState,
        manualUpdateRelease,
        updateFeedbackMessage
    ) { updateState, manualRelease, feedback ->
        Triple(updateState, manualRelease, feedback)
    }

    private val ocrSummaryFlow = ocrLanguageManager.observeLanguageItems().map { items ->
        val installedCount = items.count { it.isInstalled }
        val activeNames = items.filter { it.isSelected }
            .joinToString(", ") { it.pack.englishName }
        installedCount to activeNames.ifBlank {
            OcrLanguageCatalog.findByCode(OcrLanguageCatalog.BUNDLED_LANGUAGE_CODE)?.englishName ?: "English"
        }
    }

    private val mlSummaryFlow = combine(
        mlModelManager.observeModels(),
        smartMediaRepository.observeIndexedCount()
    ) { models, indexed ->
        val installed = models.filter { it.isInstalled }
        val totalBytes = installed.sumOf { it.spec.sizeBytes }
        Triple(installed.size, totalBytes.formatFileSize(), indexed)
    }

    private val auxFlow = combine(
        cacheSizeBytes,
        statusMessage,
        appLockManager.hasPinConfiguredFlow,
        ocrSummaryFlow,
        mlSummaryFlow
    ) { cacheBytes, msg, hasPin, ocrSummary, mlTriple ->
        SettingsAuxState(
            cacheSizeBytes = cacheBytes,
            statusMessage = msg,
            hasPinConfigured = hasPin,
            ocrInstalledCount = ocrSummary.first,
            ocrActiveSummary = ocrSummary.second,
            mlInstalledModelCount = mlTriple.first,
            mlInstalledSizeLabel = mlTriple.second,
            smartIndexedCount = mlTriple.third
        )
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.userPreferences,
        auxFlow,
        updateCombinedFlow
    ) { prefs, aux, updateTriple ->
        SettingsUiState(
            preferences = prefs,
            cacheSizeBytes = aux.cacheSizeBytes,
            statusMessage = aux.statusMessage,
            hasPinConfigured = aux.hasPinConfigured,
            updateUiState = updateTriple.first,
            manualUpdateRelease = updateTriple.second,
            updateFeedbackMessage = updateTriple.third,
            ocrInstalledCount = aux.ocrInstalledCount,
            ocrActiveSummary = aux.ocrActiveSummary,
            mlInstalledModelCount = aux.mlInstalledModelCount,
            mlInstalledSizeLabel = aux.mlInstalledSizeLabel,
            smartIndexedCount = aux.smartIndexedCount
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(
            cacheSizeBytes = utilitiesManager.getAppCacheSizeBytes(),
            updateUiState = appUpdateController.updateUiState.value
        )
    )

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch {
        preferencesRepository.updateThemeMode(mode)
    }

    fun setColorPreset(preset: ColorPreset) = viewModelScope.launch {
        preferencesRepository.updateColorPreset(preset)
    }

    fun applyCustomColor(argb: Long, darkSurface: Boolean, amoledSurface: Boolean) = viewModelScope.launch {
        preferencesRepository.updateCustomAccentColor(argb, darkSurface, amoledSurface)
        preferencesRepository.updateThemeMode(ThemeMode.CUSTOM)
    }

    fun setDynamicColor(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.updateDynamicColor(enabled)
    }

    fun setGridColumns(columns: Int) = viewModelScope.launch {
        preferencesRepository.updateGridColumns(columns)
    }

    fun setThumbnailSize(size: ThumbnailSize) = viewModelScope.launch {
        preferencesRepository.updateThumbnailSize(size)
    }

    fun setLayoutType(layout: LayoutType) = viewModelScope.launch {
        preferencesRepository.updateLayoutType(layout)
    }

    fun setMediaSortOrder(order: MediaSortOrder) = viewModelScope.launch {
        preferencesRepository.updateMediaSortOrder(order)
    }

    fun setAlbumSortOrder(order: AlbumSortOrder) = viewModelScope.launch {
        preferencesRepository.updateAlbumSortOrder(order)
    }

    fun setDateFormat(format: DateFormatOption) = viewModelScope.launch {
        preferencesRepository.updateDateFormat(format)
    }

    fun setTimeFormat(format: TimeFormatOption) = viewModelScope.launch {
        preferencesRepository.updateTimeFormat(format)
    }

    fun setReduceAnimations(reduce: Boolean) = viewModelScope.launch {
        preferencesRepository.updateReduceAnimations(reduce)
    }

    fun setDoubleTapZoom(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.updateDoubleTapZoom(enabled)
    }

    fun setSwipeNavigate(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.updateSwipeNavigate(enabled)
    }

    fun setShowMediaOverlayInfo(show: Boolean) = viewModelScope.launch {
        preferencesRepository.updateShowMediaOverlayInfo(show)
    }

    fun setViewerPrefs(startMuted: Boolean, resumePosition: Boolean, immersiveOnTap: Boolean) = viewModelScope.launch {
        preferencesRepository.updateViewerPreferences(startMuted, resumePosition, immersiveOnTap)
    }

    fun setSubtitleBackground(style: SubtitleBackground) = viewModelScope.launch {
        preferencesRepository.updateSubtitleBackground(style)
    }

    fun setSlideshowSettings(intervalSec: Int, loop: Boolean) = viewModelScope.launch {
        preferencesRepository.updateSlideshowSettings(intervalSec, loop)
    }

    fun setShowVaultTab(show: Boolean, verified: Boolean = false) = viewModelScope.launch {
        if (appLockManager.hasPinConfigured() && !verified) return@launch
        preferencesRepository.updateShowVaultTab(show)
    }

    fun setShowManageTab(show: Boolean) = viewModelScope.launch {
        preferencesRepository.updateShowManageTab(show)
    }

    fun setShowBottomBar(show: Boolean) = viewModelScope.launch {
        preferencesRepository.updateShowBottomBar(show)
    }

    fun moveNavTabUp(tab: BottomNavTab) = viewModelScope.launch {
        val list = uiState.value.preferences.bottomNavOrder.toMutableList()
        val idx = list.indexOf(tab)
        if (idx > 0) {
            list[idx] = list[idx - 1].also { list[idx - 1] = list[idx] }
            preferencesRepository.updateBottomNavOrder(list)
        }
    }

    fun setLanguage(langCode: String) = viewModelScope.launch {
        preferencesRepository.updateAppLanguage(langCode)
        val localeList = if (langCode == "system") {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(langCode)
        }
        AppCompatDelegate.setApplicationLocales(localeList)
    }

    fun clearCache() {
        utilitiesManager.clearAppCache()
        cacheSizeBytes.value = utilitiesManager.getAppCacheSizeBytes()
        statusMessage.value = UiText.StringResource(UiR.string.cache_cleared)
    }

    fun refreshCacheSize() {
        cacheSizeBytes.value = utilitiesManager.getAppCacheSizeBytes()
    }

    fun setWidgetSource(source: GalleryWidgetSource) = viewModelScope.launch {
        preferencesRepository.updateWidgetSource(source)
        widgetController.refreshWidgets()
    }

    fun setWidgetRefreshHours(hours: Int) = viewModelScope.launch {
        preferencesRepository.updateWidgetRefreshHours(hours)
        widgetController.refreshWidgets()
    }

    fun setWidgetShowCaption(show: Boolean) = viewModelScope.launch {
        preferencesRepository.updateWidgetShowCaption(show)
        widgetController.refreshWidgets()
    }

    fun setWidgetRespectAppLock(respect: Boolean, verified: Boolean = false) = viewModelScope.launch {
        if (appLockManager.hasPinConfigured() && !verified) return@launch
        preferencesRepository.updateWidgetRespectAppLock(respect)
        widgetController.refreshWidgets()
    }

    fun toggleSettingsSection(sectionKey: String) = viewModelScope.launch {
        preferencesRepository.toggleSettingsSectionExpanded(sectionKey)
    }

    fun refreshGalleryWidgets() {
        widgetController.refreshWidgets()
        statusMessage.value = UiText.StringResource(UiR.string.widget_refreshed_msg)
    }

    fun requestPinGalleryWidget() {
        val supported = widgetController.requestPinWidget()
        statusMessage.value = UiText.StringResource(
            if (supported) UiR.string.widget_pin_requested else UiR.string.widget_pin_unsupported
        )
    }

    fun clearMessage() {
        statusMessage.value = null
    }

    fun setAutoUpdateCheckEnabled(enabled: Boolean) = viewModelScope.launch {
        appUpdateController.setAutomaticChecksEnabled(enabled)
    }

    fun checkForUpdates() = viewModelScope.launch {
        updateFeedbackMessage.value = null
        when (val outcome = appUpdateController.checkForUpdates(isBackground = false)) {
            is UpdateCheckResult.UpdateAvailable -> {
                manualUpdateRelease.value = outcome.release
            }
            is UpdateCheckResult.UpToDate -> {
                val msg = UiText.StringResource(UiR.string.update_up_to_date, outcome.currentVersion)
                updateFeedbackMessage.value = msg
                statusMessage.value = msg
            }
            is UpdateCheckResult.Failure.Offline -> {
                val msg = UiText.StringResource(UiR.string.update_offline_error)
                updateFeedbackMessage.value = msg
                statusMessage.value = msg
            }
            is UpdateCheckResult.Failure.RateLimited -> {
                val msg = UiText.StringResource(UiR.string.update_rate_limited_error)
                updateFeedbackMessage.value = msg
                statusMessage.value = msg
            }
            is UpdateCheckResult.Failure.MalformedResponse -> {
                val msg = UiText.StringResource(UiR.string.update_malformed_error)
                updateFeedbackMessage.value = msg
                statusMessage.value = msg
            }
            is UpdateCheckResult.Failure.NetworkError -> {
                val msg = UiText.StringResource(UiR.string.update_network_error)
                updateFeedbackMessage.value = msg
                statusMessage.value = msg
            }
        }
    }

    fun dismissManualUpdateDialog() {
        manualUpdateRelease.value = null
    }
}
