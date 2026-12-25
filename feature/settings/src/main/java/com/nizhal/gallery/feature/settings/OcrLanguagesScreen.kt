package com.nizhal.gallery.feature.settings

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nizhal.gallery.core.common.download.DownloadItemState
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.media.ocr.OcrLanguagePack
import com.nizhal.gallery.core.media.ocr.OcrLanguageUiItem
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.components.MobileDataDownloadConfirmDialog
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.components.downloadFailureMessageRes
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors

@Composable
fun OcrLanguagesScreen(onBack: () -> Unit, viewModel: OcrLanguagesViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val extended = LocalNizhalColors.current

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            NizhalTopBar(
                title = stringResource(R.string.ocr_languages_title),
                onNavigateBack = onBack
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = viewModel::setSearchQuery,
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.ocr_languages_search_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (uiState.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = extended.cardSurface,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.ocr_auto_index_title),
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = stringResource(R.string.ocr_auto_index_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = uiState.autoIndexEnabled,
                                onCheckedChange = viewModel::setAutoIndexEnabled
                            )
                        }
                        if (uiState.indexingProgress.isRunning && uiState.indexingProgress.totalCount > 0) {
                            val ratio = (
                                uiState.indexingProgress.processedCount.toFloat() /
                                    uiState.indexingProgress.totalCount.toFloat()
                                ).coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = stringResource(
                                    R.string.ocr_indexing_progress,
                                    uiState.indexingProgress.processedCount,
                                    uiState.indexingProgress.totalCount
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Text(
                                text = stringResource(
                                    R.string.ocr_indexed_summary,
                                    uiState.indexedPhotoCount,
                                    uiState.photosWithTextCount
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FilledTonalButton(
                                onClick = viewModel::runOcrRescanNow,
                                enabled = !uiState.indexingProgress.isRunning
                            ) {
                                Text(stringResource(R.string.ocr_rescan_now))
                            }
                            OutlinedButton(
                                onClick = viewModel::clearOcrIndex,
                                enabled = uiState.indexedPhotoCount > 0
                            ) {
                                Text(stringResource(R.string.ocr_clear_index))
                            }
                        }
                    }
                }

                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = extended.cardSurface,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.ocr_wifi_only_title),
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = stringResource(R.string.ocr_wifi_only_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = uiState.wifiOnlyDownload,
                                onCheckedChange = viewModel::setWifiOnly
                            )
                        }
                        val activeNames = uiState.items
                            .filter { it.isInstalled && it.isSelected }
                            .joinToString(", ") { it.pack.englishName }
                            .ifBlank { stringResource(R.string.ocr_lang_english) }
                        Text(
                            text = stringResource(R.string.ocr_active_summary, activeNames),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.ocr_multi_select_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (uiState.items.isEmpty()) {
                Text(
                    text = stringResource(R.string.ocr_no_search_matches),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        items = uiState.items,
                        key = { it.pack.code }
                    ) { item ->
                        OcrLanguageRowCard(
                            item = item,
                            cardColor = extended.cardSurface,
                            onToggleSelected = { viewModel.toggleSelected(item.pack.code) },
                            onInstall = { viewModel.installLanguage(item.pack) },
                            onCancel = { viewModel.cancelDownload(item.pack.code) },
                            onResume = { viewModel.resumeDownload(item.pack) },
                            onRetry = { viewModel.retryDownload(item.pack) },
                            onDelete = { viewModel.deleteLanguage(item.pack.code) }
                        )
                    }
                }
            }
        }

        val confirmPack = uiState.pendingMobileDataConfirmPack
        if (confirmPack != null) {
            MobileDataDownloadConfirmDialog(
                itemName = confirmPack.englishName,
                sizeBytes = confirmPack.sizeBytes,
                onConfirm = viewModel::confirmMobileDataDownload,
                onDismiss = viewModel::dismissMobileDataConfirm
            )
        }
    }
}

@Composable
private fun OcrLanguageRowCard(
    item: OcrLanguageUiItem,
    cardColor: androidx.compose.ui.graphics.Color,
    onToggleSelected: () -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit
) {
    val pack: OcrLanguagePack = item.pack
    val state = item.state
    val displayTitle = if (pack.nativeName == pack.englishName) {
        pack.englishName
    } else {
        "${pack.nativeName} • ${pack.englishName}"
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = cardColor,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (item.isInstalled) {
                    Checkbox(
                        checked = item.isSelected,
                        onCheckedChange = { onToggleSelected() }
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                    val sizeText = pack.sizeBytes.formatFileSize()
                    val statusText = when {
                        pack.isBundled -> stringResource(R.string.ocr_status_bundled)
                        state is DownloadItemState.Installed -> stringResource(R.string.ocr_status_installed)
                        state is DownloadItemState.Queued -> stringResource(R.string.ocr_status_queued)
                        state is DownloadItemState.Downloading -> stringResource(
                            R.string.ocr_status_downloading,
                            state.bytesDownloaded.formatFileSize(),
                            state.totalBytes.coerceAtLeast(pack.sizeBytes).formatFileSize(),
                            (state.progress * 100f).toInt().coerceIn(0, 100)
                        )
                        state is DownloadItemState.Paused -> stringResource(
                            R.string.ocr_status_paused,
                            state.bytesDownloaded.formatFileSize(),
                            state.totalBytes.coerceAtLeast(pack.sizeBytes).formatFileSize()
                        )
                        state is DownloadItemState.Failed -> stringResource(downloadFailureMessageRes(state.reason))
                        else -> stringResource(R.string.ocr_status_not_installed)
                    }
                    val statusColor = if (state is DownloadItemState.Failed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(
                        text = "$sizeText • $statusText",
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColor
                    )
                }

                Spacer(Modifier.width(8.dp))

                when {
                    pack.isBundled -> Unit
                    state is DownloadItemState.Installed -> {
                        IconButton(onClick = onDelete) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.ocr_action_delete),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    state is DownloadItemState.Queued || state is DownloadItemState.Downloading -> {
                        OutlinedButton(onClick = onCancel) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                    state is DownloadItemState.Paused -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilledTonalButton(onClick = onResume) {
                                Text(stringResource(R.string.ocr_action_resume))
                            }
                            IconButton(onClick = onDelete) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.ocr_action_delete)
                                )
                            }
                        }
                    }
                    state is DownloadItemState.Failed -> {
                        FilledTonalButton(onClick = onRetry) {
                            Text(stringResource(R.string.ocr_action_retry))
                        }
                    }
                    else -> {
                        FilledTonalButton(onClick = onInstall) {
                            Icon(
                                imageVector = Icons.Filled.Download,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.ocr_action_install))
                        }
                    }
                }
            }

            if (state is DownloadItemState.Downloading) {
                LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                )
            } else if (state is DownloadItemState.Queued) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                )
            }
        }
    }
}
