package com.nizhal.gallery.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.DateFormatOption
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.common.ProjectMetadata
import com.nizhal.gallery.core.common.SubtitleBackground
import com.nizhal.gallery.core.common.ThumbnailSize
import com.nizhal.gallery.core.common.TimeFormatOption
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.datastore.BottomNavTab
import com.nizhal.gallery.core.datastore.ColorPreset
import com.nizhal.gallery.core.datastore.GalleryWidgetSource
import com.nizhal.gallery.core.datastore.ThemeMode
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.asString
import kotlinx.coroutines.launch
import com.nizhal.gallery.core.ui.components.NizhalDivider
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.components.SupportDeveloperCard
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import com.nizhal.gallery.feature.privacy.PrivacySecuritySettingsCard

@Composable
fun SettingsScreen(
    onNavigateToAppearance: () -> Unit,
    onNavigateToVault: () -> Unit,
    onNavigateToAbout: () -> Unit,
    onNavigateToDeviceInfo: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs = uiState.preferences
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.refreshCacheSize()
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage?.asString(context)
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NizhalTopBar(title = stringResource(R.string.settings))
        }
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Appearance Navigation Card
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onNavigateToAppearance)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Icon(Icons.Filled.Palette, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.appearance), style = MaterialTheme.typography.titleMedium)
                            val themeLabel = stringResource(themeModeLabelRes(prefs.themeMode))
                            val presetLabel = stringResource(colorPresetLabelRes(prefs.colorPreset))
                            Text(
                                "$themeLabel • $presetLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    }
                }
            }

            // Browsing, Grid, Sort, Date/Time, Animations
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.browse_layout),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )

                        Text("${stringResource(R.string.grid_columns)}: ${prefs.gridColumns}", style = MaterialTheme.typography.bodyMedium)
                        Slider(
                            value = prefs.gridColumns.toFloat(),
                            onValueChange = { viewModel.setGridColumns(it.toInt()) },
                            valueRange = 2f..6f,
                            steps = 3
                        )

                        Text(stringResource(R.string.thumbnail_size), style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                ThumbnailSize.SMALL to stringResource(R.string.size_small),
                                ThumbnailSize.MEDIUM to stringResource(R.string.size_medium),
                                ThumbnailSize.LARGE to stringResource(R.string.size_large)
                            ).forEach { (size, label) ->
                                FilterChip(
                                    selected = prefs.thumbnailSize == size,
                                    onClick = { viewModel.setThumbnailSize(size) },
                                    label = { Text(label) }
                                )
                            }
                        }

                        Text(stringResource(R.string.sort_by), style = MaterialTheme.typography.bodyMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MediaSortOrder.entries.forEach { order ->
                                FilterChip(
                                    selected = prefs.mediaSortOrder == order,
                                    onClick = { viewModel.setMediaSortOrder(order) },
                                    label = { Text(stringResource(mediaSortOrderLabelRes(order))) }
                                )
                            }
                        }

                        Text("${stringResource(R.string.albums_title)} ${stringResource(R.string.sort_by)}", style = MaterialTheme.typography.bodyMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AlbumSortOrder.entries.forEach { order ->
                                FilterChip(
                                    selected = prefs.albumSortOrder == order,
                                    onClick = { viewModel.setAlbumSortOrder(order) },
                                    label = { Text(stringResource(albumSortOrderLabelRes(order))) }
                                )
                            }
                        }

                        Text(stringResource(R.string.date_format), style = MaterialTheme.typography.bodyMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DateFormatOption.entries.forEach { fmt ->
                                FilterChip(
                                    selected = prefs.dateFormat == fmt,
                                    onClick = { viewModel.setDateFormat(fmt) },
                                    label = { Text(stringResource(dateFormatOptionLabelRes(fmt))) }
                                )
                            }
                        }

                        Text(stringResource(R.string.time_format), style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TimeFormatOption.entries.forEach { fmt ->
                                FilterChip(
                                    selected = prefs.timeFormat == fmt,
                                    onClick = { viewModel.setTimeFormat(fmt) },
                                    label = { Text(stringResource(timeFormatOptionLabelRes(fmt))) }
                                )
                            }
                        }

                        SettingSwitchRow(
                            title = stringResource(R.string.reduce_animations),
                            checked = prefs.reduceAnimations,
                            onCheckedChange = viewModel::setReduceAnimations
                        )
                    }
                }
            }

            // Gestures, Viewer & Slideshow, Bottom Nav Customization
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.viewer_preferences),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        SettingSwitchRow(
                            title = stringResource(R.string.double_tap_zoom),
                            checked = prefs.doubleTapToZoom,
                            onCheckedChange = viewModel::setDoubleTapZoom
                        )
                        SettingSwitchRow(
                            title = stringResource(R.string.swipe_navigate),
                            checked = prefs.swipeToNavigate,
                            onCheckedChange = viewModel::setSwipeNavigate
                        )
                        SettingSwitchRow(
                            title = stringResource(R.string.show_media_overlay),
                            checked = prefs.showMediaOverlayInfo,
                            onCheckedChange = viewModel::setShowMediaOverlayInfo
                        )
                        SettingSwitchRow(
                            title = stringResource(R.string.start_video_muted),
                            checked = prefs.startVideoMuted,
                            onCheckedChange = {
                                viewModel.setViewerPrefs(it, prefs.resumeVideoPosition, prefs.immersiveViewerOnTap)
                            }
                        )
                        SettingSwitchRow(
                            title = stringResource(R.string.resume_video_position),
                            checked = prefs.resumeVideoPosition,
                            onCheckedChange = {
                                viewModel.setViewerPrefs(prefs.startVideoMuted, it, prefs.immersiveViewerOnTap)
                            }
                        )
                        Text(
                            text = stringResource(R.string.subtitle_background),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            listOf(
                                SubtitleBackground.TRANSPARENT to stringResource(R.string.subtitle_bg_transparent),
                                SubtitleBackground.BLACK to stringResource(R.string.subtitle_bg_black),
                                SubtitleBackground.WHITE to stringResource(R.string.subtitle_bg_white)
                            ).forEach { (style, label) ->
                                FilterChip(
                                    selected = prefs.subtitleBackground == style,
                                    onClick = { viewModel.setSubtitleBackground(style) },
                                    label = { Text(label) }
                                )
                            }
                        }
                        Text(
                            text = "${stringResource(R.string.slideshow_interval)}: ${prefs.slideshowIntervalSeconds}s",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Slider(
                            value = prefs.slideshowIntervalSeconds.toFloat(),
                            onValueChange = { viewModel.setSlideshowSettings(it.toInt(), prefs.slideshowLoop) },
                            valueRange = 2f..15f
                        )
                        NizhalDivider()
                        Text(
                            text = stringResource(R.string.bottom_nav_customization),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        SettingSwitchRow(
                            title = stringResource(R.string.show_bottom_bar),
                            checked = prefs.showBottomBar,
                            onCheckedChange = viewModel::setShowBottomBar
                        )
                        SettingSwitchRow(
                            title = stringResource(R.string.show_vault_tab),
                            checked = prefs.showVaultTab,
                            onCheckedChange = viewModel::setShowVaultTab
                        )
                        SettingSwitchRow(
                            title = stringResource(R.string.show_manage_tab),
                            checked = prefs.showManageTab,
                            onCheckedChange = viewModel::setShowManageTab
                        )
                        prefs.bottomNavOrder.forEachIndexed { idx, tab ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "${idx + 1}. ${stringResource(bottomNavTabLabelRes(tab))}",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (idx > 0) {
                                    IconButton(onClick = { viewModel.moveNavTabUp(tab) }) {
                                        Icon(
                                            Icons.Filled.ArrowUpward,
                                            contentDescription = stringResource(R.string.cd_move_tab_up),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Privacy & Security Section
            item {
                PrivacySecuritySettingsCard(onOpenVault = onNavigateToVault)
            }

            // Language & Cache Management
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Language, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.language),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                "system" to stringResource(R.string.language_system),
                                "en" to stringResource(R.string.language_english),
                                "ta" to stringResource(R.string.language_tamil)
                            ).forEach { (code, label) ->
                                FilterChip(
                                    selected = prefs.appLanguage == code,
                                    onClick = { viewModel.setLanguage(code) },
                                    label = { Text(label) }
                                )
                            }
                        }

                        NizhalDivider()
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.CleaningServices, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.cache_management), style = MaterialTheme.typography.titleSmall)
                                Text(
                                    uiState.cacheSizeBytes.formatFileSize(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = viewModel::clearCache) {
                                Text(stringResource(R.string.clear_cache))
                            }
                        }
                    }
                }
            }

            // Home Screen Widget Options
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Widgets, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.widget_options_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = stringResource(R.string.widget_options_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(stringResource(R.string.widget_source_label), style = MaterialTheme.typography.bodyMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                GalleryWidgetSource.RECENT to stringResource(R.string.widget_source_recent),
                                GalleryWidgetSource.FAVORITES to stringResource(R.string.widget_source_favorites),
                                GalleryWidgetSource.RANDOM to stringResource(R.string.widget_source_random)
                            ).forEach { (source, label) ->
                                FilterChip(
                                    selected = prefs.widgetSource == source,
                                    onClick = { viewModel.setWidgetSource(source) },
                                    label = { Text(label) }
                                )
                            }
                        }
                        Text(stringResource(R.string.widget_refresh_label), style = MaterialTheme.typography.bodyMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                0 to stringResource(R.string.widget_refresh_manual),
                                1 to stringResource(R.string.widget_refresh_1h),
                                6 to stringResource(R.string.widget_refresh_6h),
                                24 to stringResource(R.string.widget_refresh_24h)
                            ).forEach { (hours, label) ->
                                FilterChip(
                                    selected = prefs.widgetRefreshHours == hours,
                                    onClick = { viewModel.setWidgetRefreshHours(hours) },
                                    label = { Text(label) }
                                )
                            }
                        }
                        SettingSwitchRow(
                            title = stringResource(R.string.widget_show_caption),
                            checked = prefs.widgetShowCaption,
                            onCheckedChange = viewModel::setWidgetShowCaption
                        )
                        SettingSwitchRow(
                            title = stringResource(R.string.widget_respect_lock),
                            checked = prefs.widgetRespectAppLock,
                            onCheckedChange = viewModel::setWidgetRespectAppLock
                        )
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FilledTonalButton(
                                onClick = viewModel::requestPinGalleryWidget,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Widgets, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.widget_add_to_home))
                            }
                            OutlinedButton(
                                onClick = viewModel::refreshGalleryWidgets,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.widget_refresh_now))
                            }
                        }
                    }
                }
            }

            // Support the Developer (UPI)
            item {
                SupportDeveloperCard(
                    onStatusMessage = { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                )
            }

            // About & Device Information
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onNavigateToDeviceInfo)
                                .padding(16.dp)
                        ) {
                            Icon(Icons.Filled.Smartphone, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.device_information), style = MaterialTheme.typography.titleSmall)
                                Text(
                                    stringResource(R.string.device_information_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                        }
                        NizhalDivider()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onNavigateToAbout)
                                .padding(16.dp)
                        ) {
                            Icon(Icons.Filled.Info, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.about_title), style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${ProjectMetadata.DEVELOPER_NAME} • ${ProjectMetadata.REPOSITORY_GIT_URL}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun themeModeLabelRes(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.system_default
    ThemeMode.LIGHT -> R.string.light_theme
    ThemeMode.DARK -> R.string.dark_theme
    ThemeMode.AMOLED -> R.string.amoled_black
    ThemeMode.CUSTOM -> R.string.custom_theme
}

private fun colorPresetLabelRes(preset: ColorPreset): Int = when (preset) {
    ColorPreset.MATERIAL_PURPLE -> R.string.material_purple
    ColorPreset.OCEAN_BLUE -> R.string.ocean_blue
    ColorPreset.EMERALD_GREEN -> R.string.emerald_green
    ColorPreset.SUNSET_ORANGE -> R.string.sunset_orange
    ColorPreset.ROSE_PINK -> R.string.rose_pink
    ColorPreset.MONOCHROME -> R.string.monochrome
    ColorPreset.CRIMSON_RED -> R.string.crimson_red
    ColorPreset.CORAL_BLOSSOM -> R.string.coral_blossom
    ColorPreset.AMBER_GOLD -> R.string.amber_gold
    ColorPreset.LIME_MOSS -> R.string.lime_moss
    ColorPreset.TEAL_CYAN -> R.string.teal_cyan
    ColorPreset.SKY_AZURE -> R.string.sky_azure
    ColorPreset.INDIGO_NIGHT -> R.string.indigo_night
    ColorPreset.LAVENDER_MIST -> R.string.lavender_mist
    ColorPreset.PLUM_BERRY -> R.string.plum_berry
    ColorPreset.CHOCOLATE_ESPRESSO -> R.string.chocolate_espresso
    ColorPreset.SLATE_GRAPHITE -> R.string.slate_graphite
    ColorPreset.DYNAMIC -> R.string.dynamic_color
}

private fun mediaSortOrderLabelRes(order: MediaSortOrder): Int = when (order) {
    MediaSortOrder.DATE_DESC -> R.string.sort_order_date_desc
    MediaSortOrder.DATE_ASC -> R.string.sort_order_date_asc
    MediaSortOrder.NAME_ASC -> R.string.sort_order_name_asc
    MediaSortOrder.NAME_DESC -> R.string.sort_order_name_desc
    MediaSortOrder.SIZE_DESC -> R.string.sort_order_size_desc
    MediaSortOrder.SIZE_ASC -> R.string.sort_order_size_asc
}

private fun albumSortOrderLabelRes(order: AlbumSortOrder): Int = when (order) {
    AlbumSortOrder.NAME_ASC -> R.string.sort_order_name_asc
    AlbumSortOrder.NAME_DESC -> R.string.sort_order_name_desc
    AlbumSortOrder.COUNT_DESC -> R.string.album_sort_count_desc
    AlbumSortOrder.DATE_DESC -> R.string.sort_order_date_desc
}

private fun dateFormatOptionLabelRes(option: DateFormatOption): Int = when (option) {
    DateFormatOption.SYSTEM -> R.string.date_format_system
    DateFormatOption.ISO -> R.string.date_format_iso
    DateFormatOption.US -> R.string.date_format_mdy
    DateFormatOption.EU -> R.string.date_format_dmy
    DateFormatOption.READABLE -> R.string.date_format_readable
}

private fun timeFormatOptionLabelRes(option: TimeFormatOption): Int = when (option) {
    TimeFormatOption.SYSTEM -> R.string.time_format_system
    TimeFormatOption.TWELVE_HOUR -> R.string.time_format_12h
    TimeFormatOption.TWENTY_FOUR_HOUR -> R.string.time_format_24h
}

private fun bottomNavTabLabelRes(tab: BottomNavTab): Int = when (tab) {
    BottomNavTab.PHOTOS -> R.string.nav_photos
    BottomNavTab.ALBUMS -> R.string.nav_albums
    BottomNavTab.VAULT -> R.string.nav_vault
    BottomNavTab.FILES -> R.string.nav_manage
    BottomNavTab.SETTINGS -> R.string.nav_settings
}
