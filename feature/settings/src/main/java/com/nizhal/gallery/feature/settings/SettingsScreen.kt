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
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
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
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.components.NizhalDivider
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.components.SupportDeveloperCard
import com.nizhal.gallery.core.ui.components.VaultStorageWarningBanner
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
    val extended = LocalNizhalColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.refreshCacheSize()
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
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
                            Text(
                                "${prefs.themeMode.name} • ${prefs.colorPreset.key}",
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
                                    label = { Text(order.name.replace('_', ' ')) }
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
                                    label = { Text(order.name.replace('_', ' ')) }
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
                                    label = { Text(fmt.name) }
                                )
                            }
                        }

                        Text(stringResource(R.string.time_format), style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TimeFormatOption.entries.forEach { fmt ->
                                FilterChip(
                                    selected = prefs.timeFormat == fmt,
                                    onClick = { viewModel.setTimeFormat(fmt) },
                                    label = { Text(fmt.name.replace('_', ' ')) }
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
                                Text("${idx + 1}. ${tab.name}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                if (idx > 0) {
                                    IconButton(onClick = { viewModel.moveNavTabUp(tab) }) {
                                        Icon(Icons.Filled.ArrowUpward, contentDescription = null, modifier = Modifier.size(18.dp))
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

                        VaultStorageWarningBanner()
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
