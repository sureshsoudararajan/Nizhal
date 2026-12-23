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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.nizhal.gallery.core.media.ml.MlModelUiItem
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.components.MobileDataDownloadConfirmDialog
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.components.downloadFailureMessageRes
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors

@Composable
fun MlModelsScreen(onBack: () -> Unit, viewModel: MlModelsViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val extended = LocalNizhalColors.current

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            NizhalTopBar(
                title = stringResource(R.string.ml_models_title),
                onNavigateBack = onBack
            )
        }
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.ml_models_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.ml_models_wifi_only_title),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    stringResource(R.string.ml_models_wifi_only_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = uiState.wifiOnly,
                                onCheckedChange = viewModel::setWifiOnly
                            )
                        }
                    }
                }
            }

            items(uiState.models, key = { it.spec.id }) { item ->
                MlModelRowCard(
                    item = item,
                    cardSurface = extended.cardSurface,
                    onInstall = { viewModel.installModel(item.spec) },
                    onCancel = { viewModel.cancelDownload(item.spec.id) },
                    onDelete = { viewModel.deleteModel(item.spec.id) }
                )
            }
        }
    }

    uiState.pendingMobileConfirmModel?.let { spec ->
        MobileDataDownloadConfirmDialog(
            itemName = spec.displayName,
            sizeBytes = spec.sizeBytes,
            onConfirm = viewModel::confirmMobileDataDownload,
            onDismiss = viewModel::dismissMobileDataConfirm
        )
    }
}

@Composable
private fun MlModelRowCard(
    item: MlModelUiItem,
    cardSurface: androidx.compose.ui.graphics.Color,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val state = item.state
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = cardSurface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.spec.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "${item.spec.license} • ${item.spec.sizeBytes.formatFileSize()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = item.spec.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.width(8.dp))

                when (state) {
                    is DownloadItemState.Installed -> {
                        IconButton(onClick = onDelete) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.ocr_action_delete),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    is DownloadItemState.Queued,
                    is DownloadItemState.Downloading -> {
                        IconButton(onClick = onCancel) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.close)
                            )
                        }
                    }
                    is DownloadItemState.Paused -> {
                        FilledTonalButton(onClick = onInstall) {
                            Text(stringResource(R.string.ocr_action_resume))
                        }
                    }
                    is DownloadItemState.Failed -> {
                        OutlinedButton(onClick = onInstall) {
                            Text(stringResource(R.string.ocr_action_retry))
                        }
                    }
                    is DownloadItemState.NotInstalled -> {
                        FilledTonalButton(onClick = onInstall) {
                            Icon(
                                imageVector = Icons.Filled.Download,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.ocr_action_install))
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            when (state) {
                is DownloadItemState.Installed -> {
                    Text(
                        text = stringResource(R.string.ocr_status_installed),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                is DownloadItemState.Queued -> {
                    Text(
                        text = stringResource(R.string.ocr_status_queued),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                is DownloadItemState.Downloading -> {
                    val percent = (state.progress * 100f).toInt().coerceIn(0, 100)
                    Text(
                        text = stringResource(
                            R.string.ocr_status_downloading,
                            state.bytesDownloaded.formatFileSize(),
                            state.totalBytes.formatFileSize(),
                            percent
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                is DownloadItemState.Paused -> {
                    Text(
                        text = stringResource(
                            R.string.ocr_status_paused,
                            state.bytesDownloaded.formatFileSize(),
                            state.totalBytes.formatFileSize()
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                is DownloadItemState.Failed -> {
                    Text(
                        text = stringResource(downloadFailureMessageRes(state.reason)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                is DownloadItemState.NotInstalled -> {
                    Text(
                        text = stringResource(R.string.ocr_status_not_installed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
