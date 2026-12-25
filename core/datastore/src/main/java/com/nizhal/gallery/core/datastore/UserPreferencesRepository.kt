package com.nizhal.gallery.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.DateFormatOption
import com.nizhal.gallery.core.common.LayoutType
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.common.SubtitleBackground
import com.nizhal.gallery.core.common.ThumbnailSize
import com.nizhal.gallery.core.common.TimeFormatOption
import com.nizhal.gallery.core.common.TimelineGrouping
import com.nizhal.gallery.core.common.update.GitHubReleaseInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "nizhal_user_preferences"
)

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    AMOLED,
    CUSTOM
}

enum class ColorPreset(val key: String) {
    MATERIAL_PURPLE("material_purple"),
    OCEAN_BLUE("ocean_blue"),
    EMERALD_GREEN("emerald_green"),
    SUNSET_ORANGE("sunset_orange"),
    ROSE_PINK("rose_pink"),
    MONOCHROME("monochrome"),
    CRIMSON_RED("crimson_red"),
    CORAL_BLOSSOM("coral_blossom"),
    AMBER_GOLD("amber_gold"),
    LIME_MOSS("lime_moss"),
    TEAL_CYAN("teal_cyan"),
    SKY_AZURE("sky_azure"),
    INDIGO_NIGHT("indigo_night"),
    LAVENDER_MIST("lavender_mist"),
    PLUM_BERRY("plum_berry"),
    CHOCOLATE_ESPRESSO("chocolate_espresso"),
    SLATE_GRAPHITE("slate_graphite"),
    DYNAMIC("dynamic");

    companion object {
        fun fromKey(key: String?): ColorPreset = entries.firstOrNull { it.key == key || it.name == key } ?: MATERIAL_PURPLE
    }
}

enum class BottomNavTab(val route: String) {
    PHOTOS("photos"),
    ALBUMS("albums"),
    SMART("smart_grouping"),
    VAULT("vault_tab"),
    SETTINGS("settings");

    companion object {
        fun parseOrder(raw: String?): List<BottomNavTab> {
            if (raw.isNullOrBlank()) return entries.toList()
            val parsed = raw.split(",").mapNotNull { token ->
                entries.firstOrNull { it.name == token.trim() }
            }
            val remaining = entries.filterNot { it in parsed }
            return if (parsed.lastOrNull() == SETTINGS && remaining.isNotEmpty()) {
                (parsed.dropLast(1) + remaining + SETTINGS).distinct()
            } else {
                (parsed + remaining).distinct()
            }
        }
    }
}

enum class GalleryWidgetSource {
    RECENT,
    FAVORITES,
    RANDOM
}

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val colorPreset: ColorPreset = ColorPreset.MATERIAL_PURPLE,
    val customAccentColor: Long = 0xFF6750A4L,
    val customDarkSurface: Boolean = false,
    val customAmoledSurface: Boolean = false,
    val dynamicColorEnabled: Boolean = false,
    val gridColumns: Int = 3,
    val thumbnailSize: ThumbnailSize = ThumbnailSize.MEDIUM,
    val layoutType: LayoutType = LayoutType.GRID,
    val timelineGrouping: TimelineGrouping = TimelineGrouping.DAY,
    val mediaSortOrder: MediaSortOrder = MediaSortOrder.DATE_DESC,
    val albumSortOrder: AlbumSortOrder = AlbumSortOrder.NAME_ASC,
    val dateFormat: DateFormatOption = DateFormatOption.READABLE,
    val timeFormat: TimeFormatOption = TimeFormatOption.SYSTEM,
    val reduceAnimations: Boolean = false,
    val doubleTapToZoom: Boolean = true,
    val swipeToNavigate: Boolean = true,
    val showMediaOverlayInfo: Boolean = true,
    val showHiddenAlbums: Boolean = false,
    val slideshowIntervalSeconds: Int = 4,
    val slideshowLoop: Boolean = true,
    val startVideoMuted: Boolean = false,
    val resumeVideoPosition: Boolean = true,
    val videoPlaybackPositions: Map<Long, Long> = emptyMap(),
    val immersiveViewerOnTap: Boolean = true,
    val subtitleBackground: SubtitleBackground = SubtitleBackground.TRANSPARENT,
    val showRemainingVideoTime: Boolean = false,
    val appLockEnabled: Boolean = false,
    val biometricEnabled: Boolean = false,
    val vaultAutoLockSeconds: Int = 60,
    val removeExifGpsByDefault: Boolean = false,
    val bottomNavOrder: List<BottomNavTab> = BottomNavTab.entries.toList(),
    val showVaultTab: Boolean = true,
    val showSmartTab: Boolean = true,
    val showBottomBar: Boolean = true,
    val appLanguage: String = "system",
    val hasPromptedAllFilesAccess: Boolean = false,
    val widgetSource: GalleryWidgetSource = GalleryWidgetSource.RECENT,
    val widgetRefreshHours: Int = 6,
    val widgetShowCaption: Boolean = true,
    val widgetRespectAppLock: Boolean = true,
    val expandedSettingsSections: Set<String> = DEFAULT_EXPANDED_SETTINGS_SECTIONS,
    val autoUpdateCheckEnabled: Boolean = false,
    val hasPromptedAutoUpdateCheck: Boolean = false,
    val lastUpdateCheckTimestampMs: Long = 0L,
    val pendingUpdateRelease: GitHubReleaseInfo? = null,
    val selectedOcrLanguages: Set<String> = setOf("eng"),
    val ocrWifiOnlyDownload: Boolean = false,
    val hasMigratedOcrLanguages: Boolean = false,
    val ocrAutoIndexEnabled: Boolean = true,
    val mlPeopleEnabled: Boolean = false,
    val mlDuplicatesEnabled: Boolean = false,
    val mlLabelsEnabled: Boolean = false,
    val mlQualityAndDocumentsEnabled: Boolean = false,
    val mlIncludeVaultMedia: Boolean = false,
    val mlWifiOnlyDownload: Boolean = false,
    val mlIndexingPaused: Boolean = false
)

object SettingsSectionKey {
    const val BROWSE = "browse"
    const val VIEWER = "viewer"
    const val PRIVACY = "privacy"
    const val LANGUAGE_CACHE = "language_cache"
    const val WIDGET = "widget"
    const val UPDATES = "updates"
}

val DEFAULT_EXPANDED_SETTINGS_SECTIONS: Set<String> = emptySet()

@Singleton
class UserPreferencesRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val dataStore = context.userPreferencesDataStore

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LAST_STANDARD_THEME_MODE = stringPreferencesKey("last_standard_theme_mode")
        val COLOR_PRESET = stringPreferencesKey("color_preset")
        val CUSTOM_ACCENT_COLOR = longPreferencesKey("custom_accent_color")
        val CUSTOM_DARK_SURFACE = booleanPreferencesKey("custom_dark_surface")
        val CUSTOM_AMOLED_SURFACE = booleanPreferencesKey("custom_amoled_surface")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val THUMBNAIL_SIZE = stringPreferencesKey("thumbnail_size")
        val LAYOUT_TYPE = stringPreferencesKey("layout_type")
        val TIMELINE_GROUPING = stringPreferencesKey("timeline_grouping")
        val MEDIA_SORT_ORDER = stringPreferencesKey("media_sort_order")
        val ALBUM_SORT_ORDER = stringPreferencesKey("album_sort_order")
        val DATE_FORMAT = stringPreferencesKey("date_format")
        val TIME_FORMAT = stringPreferencesKey("time_format")
        val REDUCE_ANIMATIONS = booleanPreferencesKey("reduce_animations")
        val DOUBLE_TAP_ZOOM = booleanPreferencesKey("double_tap_zoom")
        val SWIPE_NAVIGATE = booleanPreferencesKey("swipe_navigate")
        val SHOW_MEDIA_OVERLAY_INFO = booleanPreferencesKey("show_media_overlay_info")
        val SHOW_HIDDEN_ALBUMS = booleanPreferencesKey("show_hidden_albums")
        val SLIDESHOW_INTERVAL = intPreferencesKey("slideshow_interval")
        val SLIDESHOW_LOOP = booleanPreferencesKey("slideshow_loop")
        val START_VIDEO_MUTED = booleanPreferencesKey("start_video_muted")
        val RESUME_VIDEO_POS = booleanPreferencesKey("resume_video_pos")
        val VIDEO_PLAYBACK_POSITIONS = stringPreferencesKey("video_playback_positions")
        val IMMERSIVE_TAP = booleanPreferencesKey("immersive_tap")
        val SUBTITLE_BACKGROUND = stringPreferencesKey("subtitle_background")
        val SHOW_REMAINING_VIDEO_TIME = booleanPreferencesKey("show_remaining_video_time")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val VAULT_AUTO_LOCK_SEC = intPreferencesKey("vault_auto_lock_sec")
        val REMOVE_EXIF_GPS = booleanPreferencesKey("remove_exif_gps")
        val BOTTOM_NAV_ORDER = stringPreferencesKey("bottom_nav_order")
        val SHOW_VAULT_TAB = booleanPreferencesKey("show_vault_tab")
        val SHOW_SMART_TAB = booleanPreferencesKey("show_smart_tab")
        val SHOW_BOTTOM_BAR = booleanPreferencesKey("show_bottom_bar")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val PROMPTED_ALL_FILES_ACCESS = booleanPreferencesKey("prompted_all_files_access")
        val WIDGET_SOURCE = stringPreferencesKey("widget_source")
        val WIDGET_REFRESH_HOURS = intPreferencesKey("widget_refresh_hours")
        val WIDGET_SHOW_CAPTION = booleanPreferencesKey("widget_show_caption")
        val WIDGET_RESPECT_APP_LOCK = booleanPreferencesKey("widget_respect_app_lock")
        val EXPANDED_SETTINGS_SECTIONS = stringSetPreferencesKey("expanded_settings_sections")
        val AUTO_UPDATE_CHECK_ENABLED = booleanPreferencesKey("auto_update_check_enabled")
        val HAS_PROMPTED_AUTO_UPDATE_CHECK = booleanPreferencesKey("has_prompted_auto_update_check")
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
        val PENDING_UPDATE_TAG = stringPreferencesKey("pending_update_tag")
        val PENDING_UPDATE_NAME = stringPreferencesKey("pending_update_name")
        val PENDING_UPDATE_NOTES = stringPreferencesKey("pending_update_notes")
        val PENDING_UPDATE_URL = stringPreferencesKey("pending_update_url")
        val SELECTED_OCR_LANGUAGES = stringSetPreferencesKey("selected_ocr_languages")
        val OCR_WIFI_ONLY_DOWNLOAD = booleanPreferencesKey("ocr_wifi_only_download")
        val HAS_MIGRATED_OCR_LANGUAGES = booleanPreferencesKey("has_migrated_ocr_languages")
        val OCR_AUTO_INDEX_ENABLED = booleanPreferencesKey("ocr_auto_index_enabled")
        val ML_PEOPLE_ENABLED = booleanPreferencesKey("ml_people_enabled")
        val ML_DUPLICATES_ENABLED = booleanPreferencesKey("ml_duplicates_enabled")
        val ML_LABELS_ENABLED = booleanPreferencesKey("ml_labels_enabled")
        val ML_QUALITY_DOCUMENTS_ENABLED = booleanPreferencesKey("ml_quality_documents_enabled")
        val ML_INCLUDE_VAULT_MEDIA = booleanPreferencesKey("ml_include_vault_media")
        val ML_WIFI_ONLY_DOWNLOAD = booleanPreferencesKey("ml_wifi_only_download")
        val ML_INDEXING_PAUSED = booleanPreferencesKey("ml_indexing_paused")
    }

    val userPreferences: Flow<UserPreferences> = dataStore.data.map { prefs ->
        val pendingTag = prefs[Keys.PENDING_UPDATE_TAG]
        val pendingUrl = prefs[Keys.PENDING_UPDATE_URL]
        val pendingRelease = if (!pendingTag.isNullOrBlank() && !pendingUrl.isNullOrBlank()) {
            GitHubReleaseInfo(
                tagName = pendingTag,
                releaseName = prefs[Keys.PENDING_UPDATE_NAME].orEmpty().ifBlank { pendingTag },
                releaseNotes = prefs[Keys.PENDING_UPDATE_NOTES].orEmpty(),
                htmlUrl = pendingUrl
            )
        } else {
            null
        }
        UserPreferences(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            colorPreset = ColorPreset.fromKey(prefs[Keys.COLOR_PRESET]),
            customAccentColor = prefs[Keys.CUSTOM_ACCENT_COLOR] ?: 0xFF6750A4L,
            customDarkSurface = prefs[Keys.CUSTOM_DARK_SURFACE] ?: false,
            customAmoledSurface = prefs[Keys.CUSTOM_AMOLED_SURFACE] ?: false,
            dynamicColorEnabled = prefs[Keys.DYNAMIC_COLOR] ?: false,
            gridColumns = (prefs[Keys.GRID_COLUMNS] ?: 3).coerceIn(2, 6),
            thumbnailSize = prefs[Keys.THUMBNAIL_SIZE]?.let { runCatching { ThumbnailSize.valueOf(it) }.getOrNull() }
                ?: ThumbnailSize.MEDIUM,
            layoutType = prefs[Keys.LAYOUT_TYPE]?.let { runCatching { LayoutType.valueOf(it) }.getOrNull() }
                ?: LayoutType.GRID,
            timelineGrouping = prefs[Keys.TIMELINE_GROUPING]?.let { runCatching { TimelineGrouping.valueOf(it) }.getOrNull() }
                ?: TimelineGrouping.DAY,
            mediaSortOrder = prefs[Keys.MEDIA_SORT_ORDER]?.let { runCatching { MediaSortOrder.valueOf(it) }.getOrNull() }
                ?: MediaSortOrder.DATE_DESC,
            albumSortOrder = prefs[Keys.ALBUM_SORT_ORDER]?.let { runCatching { AlbumSortOrder.valueOf(it) }.getOrNull() }
                ?: AlbumSortOrder.NAME_ASC,
            dateFormat = prefs[Keys.DATE_FORMAT]?.let { runCatching { DateFormatOption.valueOf(it) }.getOrNull() }
                ?: DateFormatOption.READABLE,
            timeFormat = prefs[Keys.TIME_FORMAT]?.let { runCatching { TimeFormatOption.valueOf(it) }.getOrNull() }
                ?: TimeFormatOption.SYSTEM,
            reduceAnimations = prefs[Keys.REDUCE_ANIMATIONS] ?: false,
            doubleTapToZoom = prefs[Keys.DOUBLE_TAP_ZOOM] ?: true,
            swipeToNavigate = prefs[Keys.SWIPE_NAVIGATE] ?: true,
            showMediaOverlayInfo = prefs[Keys.SHOW_MEDIA_OVERLAY_INFO] ?: true,
            showHiddenAlbums = prefs[Keys.SHOW_HIDDEN_ALBUMS] ?: false,
            slideshowIntervalSeconds = (prefs[Keys.SLIDESHOW_INTERVAL] ?: 4).coerceIn(1, 30),
            slideshowLoop = prefs[Keys.SLIDESHOW_LOOP] ?: true,
            startVideoMuted = prefs[Keys.START_VIDEO_MUTED] ?: false,
            resumeVideoPosition = prefs[Keys.RESUME_VIDEO_POS] ?: true,
            videoPlaybackPositions = parseVideoPlaybackPositions(prefs[Keys.VIDEO_PLAYBACK_POSITIONS]),
            immersiveViewerOnTap = prefs[Keys.IMMERSIVE_TAP] ?: true,
            subtitleBackground = prefs[Keys.SUBTITLE_BACKGROUND]
                ?.let { runCatching { SubtitleBackground.valueOf(it) }.getOrNull() }
                ?: SubtitleBackground.TRANSPARENT,
            showRemainingVideoTime = prefs[Keys.SHOW_REMAINING_VIDEO_TIME] ?: false,
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
            vaultAutoLockSeconds = prefs[Keys.VAULT_AUTO_LOCK_SEC] ?: 60,
            removeExifGpsByDefault = prefs[Keys.REMOVE_EXIF_GPS] ?: false,
            bottomNavOrder = BottomNavTab.parseOrder(prefs[Keys.BOTTOM_NAV_ORDER]),
            showVaultTab = prefs[Keys.SHOW_VAULT_TAB] ?: true,
            showSmartTab = prefs[Keys.SHOW_SMART_TAB] ?: true,
            showBottomBar = prefs[Keys.SHOW_BOTTOM_BAR] ?: true,
            appLanguage = prefs[Keys.APP_LANGUAGE] ?: "system",
            hasPromptedAllFilesAccess = prefs[Keys.PROMPTED_ALL_FILES_ACCESS] ?: false,
            widgetSource = prefs[Keys.WIDGET_SOURCE]
                ?.let { runCatching { GalleryWidgetSource.valueOf(it) }.getOrNull() }
                ?: GalleryWidgetSource.RECENT,
            widgetRefreshHours = prefs[Keys.WIDGET_REFRESH_HOURS] ?: 6,
            widgetShowCaption = prefs[Keys.WIDGET_SHOW_CAPTION] ?: true,
            widgetRespectAppLock = prefs[Keys.WIDGET_RESPECT_APP_LOCK] ?: true,
            expandedSettingsSections = prefs[Keys.EXPANDED_SETTINGS_SECTIONS]
                ?: DEFAULT_EXPANDED_SETTINGS_SECTIONS,
            autoUpdateCheckEnabled = prefs[Keys.AUTO_UPDATE_CHECK_ENABLED] ?: false,
            hasPromptedAutoUpdateCheck = prefs[Keys.HAS_PROMPTED_AUTO_UPDATE_CHECK] ?: false,
            lastUpdateCheckTimestampMs = prefs[Keys.LAST_UPDATE_CHECK_MS] ?: 0L,
            pendingUpdateRelease = pendingRelease,
            selectedOcrLanguages = prefs[Keys.SELECTED_OCR_LANGUAGES]?.takeIf { it.isNotEmpty() } ?: setOf("eng"),
            ocrWifiOnlyDownload = prefs[Keys.OCR_WIFI_ONLY_DOWNLOAD] ?: false,
            hasMigratedOcrLanguages = prefs[Keys.HAS_MIGRATED_OCR_LANGUAGES] ?: false,
            ocrAutoIndexEnabled = prefs[Keys.OCR_AUTO_INDEX_ENABLED] ?: true,
            mlPeopleEnabled = prefs[Keys.ML_PEOPLE_ENABLED] ?: false,
            mlDuplicatesEnabled = prefs[Keys.ML_DUPLICATES_ENABLED] ?: false,
            mlLabelsEnabled = prefs[Keys.ML_LABELS_ENABLED] ?: false,
            mlQualityAndDocumentsEnabled = prefs[Keys.ML_QUALITY_DOCUMENTS_ENABLED] ?: false,
            mlIncludeVaultMedia = prefs[Keys.ML_INCLUDE_VAULT_MEDIA] ?: false,
            mlWifiOnlyDownload = prefs[Keys.ML_WIFI_ONLY_DOWNLOAD] ?: false,
            mlIndexingPaused = prefs[Keys.ML_INDEXING_PAUSED] ?: false
        )
    }

    private fun resolveFallbackStandardMode(prefs: Preferences): ThemeMode {
        val saved = prefs[Keys.LAST_STANDARD_THEME_MODE]
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?.takeIf { it != ThemeMode.CUSTOM }
        if (saved != null) return saved
        return when {
            prefs[Keys.CUSTOM_AMOLED_SURFACE] == true -> ThemeMode.AMOLED
            prefs[Keys.CUSTOM_DARK_SURFACE] == true -> ThemeMode.DARK
            else -> ThemeMode.LIGHT
        }
    }

    suspend fun updateThemeMode(mode: ThemeMode) {
        dataStore.edit {
            it[Keys.THEME_MODE] = mode.name
            if (mode != ThemeMode.CUSTOM) {
                it[Keys.LAST_STANDARD_THEME_MODE] = mode.name
            }
        }
    }

    suspend fun updateColorPreset(preset: ColorPreset) {
        dataStore.edit {
            it[Keys.COLOR_PRESET] = preset.key
            it[Keys.DYNAMIC_COLOR] = (preset == ColorPreset.DYNAMIC)
            if (it[Keys.THEME_MODE] == ThemeMode.CUSTOM.name) {
                it[Keys.THEME_MODE] = resolveFallbackStandardMode(it).name
            }
        }
    }

    suspend fun updateCustomAccentColor(color: Long, darkSurface: Boolean? = null, amoledSurface: Boolean? = null) {
        dataStore.edit {
            it[Keys.CUSTOM_ACCENT_COLOR] = color
            if (darkSurface != null) it[Keys.CUSTOM_DARK_SURFACE] = darkSurface
            if (amoledSurface != null) it[Keys.CUSTOM_AMOLED_SURFACE] = amoledSurface
        }
    }

    suspend fun updateDynamicColor(enabled: Boolean) {
        dataStore.edit {
            it[Keys.DYNAMIC_COLOR] = enabled
            if (enabled) {
                it[Keys.COLOR_PRESET] = ColorPreset.DYNAMIC.key
                if (it[Keys.THEME_MODE] == ThemeMode.CUSTOM.name) {
                    it[Keys.THEME_MODE] = resolveFallbackStandardMode(it).name
                }
            }
        }
    }
    suspend fun updateGridColumns(columns: Int) {
        dataStore.edit { it[Keys.GRID_COLUMNS] = columns.coerceIn(2, 6) }
    }
    suspend fun updateThumbnailSize(size: ThumbnailSize) {
        dataStore.edit { it[Keys.THUMBNAIL_SIZE] = size.name }
    }
    suspend fun updateLayoutType(layout: LayoutType) {
        dataStore.edit { it[Keys.LAYOUT_TYPE] = layout.name }
    }
    suspend fun updateTimelineGrouping(grouping: TimelineGrouping) {
        dataStore.edit { it[Keys.TIMELINE_GROUPING] = grouping.name }
    }
    suspend fun updateMediaSortOrder(order: MediaSortOrder) {
        dataStore.edit { it[Keys.MEDIA_SORT_ORDER] = order.name }
    }
    suspend fun updateAlbumSortOrder(order: AlbumSortOrder) {
        dataStore.edit { it[Keys.ALBUM_SORT_ORDER] = order.name }
    }
    suspend fun updateDateFormat(format: DateFormatOption) {
        dataStore.edit { it[Keys.DATE_FORMAT] = format.name }
    }
    suspend fun updateTimeFormat(format: TimeFormatOption) {
        dataStore.edit { it[Keys.TIME_FORMAT] = format.name }
    }
    suspend fun updateReduceAnimations(reduce: Boolean) {
        dataStore.edit { it[Keys.REDUCE_ANIMATIONS] = reduce }
    }
    suspend fun updateDoubleTapZoom(enabled: Boolean) {
        dataStore.edit { it[Keys.DOUBLE_TAP_ZOOM] = enabled }
    }
    suspend fun updateSwipeNavigate(enabled: Boolean) {
        dataStore.edit { it[Keys.SWIPE_NAVIGATE] = enabled }
    }
    suspend fun updateShowMediaOverlayInfo(show: Boolean) {
        dataStore.edit { it[Keys.SHOW_MEDIA_OVERLAY_INFO] = show }
    }
    suspend fun updateShowHiddenAlbums(show: Boolean) {
        dataStore.edit { it[Keys.SHOW_HIDDEN_ALBUMS] = show }
    }
    suspend fun updateSlideshowSettings(intervalSec: Int, loop: Boolean) {
        dataStore.edit {
            it[Keys.SLIDESHOW_INTERVAL] = intervalSec.coerceIn(1, 30)
            it[Keys.SLIDESHOW_LOOP] = loop
        }
    }
    suspend fun updateViewerPreferences(startMuted: Boolean, resumePosition: Boolean, immersiveOnTap: Boolean) {
        dataStore.edit {
            it[Keys.START_VIDEO_MUTED] = startMuted
            it[Keys.RESUME_VIDEO_POS] = resumePosition
            it[Keys.IMMERSIVE_TAP] = immersiveOnTap
        }
    }
    suspend fun updateSubtitleBackground(style: SubtitleBackground) {
        dataStore.edit { it[Keys.SUBTITLE_BACKGROUND] = style.name }
    }
    suspend fun updateShowRemainingVideoTime(showRemaining: Boolean) {
        dataStore.edit { it[Keys.SHOW_REMAINING_VIDEO_TIME] = showRemaining }
    }
    suspend fun updateAppLockEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.APP_LOCK_ENABLED] = enabled }
    }
    suspend fun updateBiometricEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }
    suspend fun updateVaultAutoLockSeconds(seconds: Int) {
        dataStore.edit { it[Keys.VAULT_AUTO_LOCK_SEC] = seconds }
    }
    suspend fun updateRemoveExifGps(remove: Boolean) {
        dataStore.edit { it[Keys.REMOVE_EXIF_GPS] = remove }
    }
    suspend fun updateShowVaultTab(show: Boolean) {
        dataStore.edit { it[Keys.SHOW_VAULT_TAB] = show }
    }
    suspend fun updateShowSmartTab(show: Boolean) {
        dataStore.edit { it[Keys.SHOW_SMART_TAB] = show }
    }
    suspend fun updateShowBottomBar(show: Boolean) {
        dataStore.edit { it[Keys.SHOW_BOTTOM_BAR] = show }
    }
    suspend fun updateBottomNavOrder(order: List<BottomNavTab>) {
        dataStore.edit {
            it[Keys.BOTTOM_NAV_ORDER] = order.joinToString(",") { tab -> tab.name }
        }
    }
    suspend fun updateAppLanguage(lang: String) {
        dataStore.edit { it[Keys.APP_LANGUAGE] = lang }
    }
    suspend fun updateHasPromptedAllFilesAccess(prompted: Boolean) {
        dataStore.edit { it[Keys.PROMPTED_ALL_FILES_ACCESS] = prompted }
    }
    suspend fun updateWidgetSource(source: GalleryWidgetSource) {
        dataStore.edit { it[Keys.WIDGET_SOURCE] = source.name }
    }
    suspend fun updateWidgetRefreshHours(hours: Int) {
        dataStore.edit { it[Keys.WIDGET_REFRESH_HOURS] = hours.coerceAtLeast(0) }
    }
    suspend fun updateWidgetShowCaption(show: Boolean) {
        dataStore.edit { it[Keys.WIDGET_SHOW_CAPTION] = show }
    }
    suspend fun updateWidgetRespectAppLock(respect: Boolean) {
        dataStore.edit { it[Keys.WIDGET_RESPECT_APP_LOCK] = respect }
    }
    suspend fun updateExpandedSettingsSections(sections: Set<String>) {
        dataStore.edit { it[Keys.EXPANDED_SETTINGS_SECTIONS] = sections }
    }
    suspend fun toggleSettingsSectionExpanded(sectionKey: String) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.EXPANDED_SETTINGS_SECTIONS] ?: DEFAULT_EXPANDED_SETTINGS_SECTIONS
            prefs[Keys.EXPANDED_SETTINGS_SECTIONS] = if (sectionKey in current) {
                current - sectionKey
            } else {
                current + sectionKey
            }
        }
    }

    suspend fun updateAutoUpdateCheckEnabled(enabled: Boolean) {
        dataStore.edit {
            it[Keys.AUTO_UPDATE_CHECK_ENABLED] = enabled
            it[Keys.HAS_PROMPTED_AUTO_UPDATE_CHECK] = true
        }
    }

    suspend fun updateHasPromptedAutoUpdateCheck(prompted: Boolean) {
        dataStore.edit { it[Keys.HAS_PROMPTED_AUTO_UPDATE_CHECK] = prompted }
    }

    suspend fun updateLastUpdateCheckTimestampMs(timestampMs: Long) {
        dataStore.edit { it[Keys.LAST_UPDATE_CHECK_MS] = timestampMs }
    }

    suspend fun updatePendingUpdateRelease(release: GitHubReleaseInfo?) {
        dataStore.edit {
            if (release == null) {
                it.remove(Keys.PENDING_UPDATE_TAG)
                it.remove(Keys.PENDING_UPDATE_NAME)
                it.remove(Keys.PENDING_UPDATE_NOTES)
                it.remove(Keys.PENDING_UPDATE_URL)
            } else {
                it[Keys.PENDING_UPDATE_TAG] = release.tagName
                it[Keys.PENDING_UPDATE_NAME] = release.releaseName
                it[Keys.PENDING_UPDATE_NOTES] = release.releaseNotes
                it[Keys.PENDING_UPDATE_URL] = release.htmlUrl
            }
        }
    }

    suspend fun updateSelectedOcrLanguages(languages: Set<String>) {
        val sanitized = languages.filter { it.isNotBlank() }.toSet().ifEmpty { setOf("eng") }
        dataStore.edit { it[Keys.SELECTED_OCR_LANGUAGES] = sanitized }
    }

    suspend fun updateOcrWifiOnlyDownload(wifiOnly: Boolean) {
        dataStore.edit { it[Keys.OCR_WIFI_ONLY_DOWNLOAD] = wifiOnly }
    }

    suspend fun updateHasMigratedOcrLanguages(migrated: Boolean) {
        dataStore.edit { it[Keys.HAS_MIGRATED_OCR_LANGUAGES] = migrated }
    }

    suspend fun updateMlPeopleEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ML_PEOPLE_ENABLED] = enabled }
    }

    suspend fun updateMlDuplicatesEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ML_DUPLICATES_ENABLED] = enabled }
    }

    suspend fun updateMlLabelsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ML_LABELS_ENABLED] = enabled }
    }

    suspend fun updateMlQualityAndDocumentsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ML_QUALITY_DOCUMENTS_ENABLED] = enabled }
    }

    suspend fun updateMlIncludeVaultMedia(includeVault: Boolean) {
        dataStore.edit { it[Keys.ML_INCLUDE_VAULT_MEDIA] = includeVault }
    }

    suspend fun updateMlWifiOnlyDownload(wifiOnly: Boolean) {
        dataStore.edit { it[Keys.ML_WIFI_ONLY_DOWNLOAD] = wifiOnly }
    }

    suspend fun updateOcrAutoIndexEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.OCR_AUTO_INDEX_ENABLED] = enabled }
    }

    suspend fun updateMlIndexingPaused(paused: Boolean) {
        dataStore.edit { it[Keys.ML_INDEXING_PAUSED] = paused }
    }

    suspend fun updateVideoPlaybackPosition(mediaId: Long, positionMs: Long) {
        if (mediaId <= 0L) return
        dataStore.edit { prefs ->
            val map = LinkedHashMap<Long, Long>()
            map.putAll(parseVideoPlaybackPositions(prefs[Keys.VIDEO_PLAYBACK_POSITIONS]))
            map.remove(mediaId)
            if (positionMs > 0L) {
                map[mediaId] = positionMs
            }
            while (map.size > MAX_VIDEO_PLAYBACK_POSITIONS) {
                val eldestKey = map.keys.firstOrNull() ?: break
                map.remove(eldestKey)
            }
            if (map.isEmpty()) {
                prefs.remove(Keys.VIDEO_PLAYBACK_POSITIONS)
            } else {
                prefs[Keys.VIDEO_PLAYBACK_POSITIONS] = encodeVideoPlaybackPositions(map)
            }
        }
    }

    companion object {
        private const val MAX_VIDEO_PLAYBACK_POSITIONS = 200

        fun parseVideoPlaybackPositions(raw: String?): Map<Long, Long> {
            if (raw.isNullOrBlank()) return emptyMap()
            val result = LinkedHashMap<Long, Long>()
            for (token in raw.split(',')) {
                val sep = token.indexOf(':')
                if (sep <= 0) continue
                val id = token.substring(0, sep).trim().toLongOrNull() ?: continue
                val pos = token.substring(sep + 1).trim().toLongOrNull() ?: continue
                if (id > 0L && pos > 0L) {
                    result[id] = pos
                }
            }
            return result
        }

        fun encodeVideoPlaybackPositions(positions: Map<Long, Long>): String {
            return positions.entries
                .filter { (id, pos) -> id > 0L && pos > 0L }
                .joinToString(",") { (id, pos) -> "$id:$pos" }
        }
    }
}
