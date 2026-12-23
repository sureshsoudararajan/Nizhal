package com.nizhal.gallery.feature.settings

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
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nizhal.gallery.core.media.ml.MlModelSpec
import com.nizhal.gallery.core.media.ml.SmartFeatureKind
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.components.MobileDataDownloadConfirmDialog
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors

@Composable
fun SmartFeaturesScreen(
    onBack: () -> Unit,
    onNavigateToMlModels: () -> Unit,
    onNavigateToPeople: () -> Unit,
    onNavigateToDuplicates: () -> Unit,
    onNavigateToSmartReview: () -> Unit,
    viewModel: SmartFeaturesViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showClearConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg.asString(context))
        viewModel.clearStatusMessage()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NizhalTopBar(
                title = stringResource(R.string.smart_features_title),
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    FilledTonalButton(onClick = onNavigateToPeople) {
                        Text(stringResource(R.string.smart_people_title))
                    }
                    FilledTonalButton(onClick = onNavigateToDuplicates) {
                        Text(stringResource(R.string.smart_duplicates_title))
                    }
                    FilledTonalButton(onClick = onNavigateToSmartReview) {
                        Text(stringResource(R.string.smart_review_title))
                    }
                    OutlinedButton(onClick = onNavigateToMlModels) {
                        Icon(Icons.Filled.Memory, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.ml_manage_models))
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = extended.cardSurface,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(
                            stringResource(R.string.ml_indexing_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        val prog = uiState.indexingProgress
                        val statusText = when {
                            prog.isRunning -> stringResource(
                                R.string.ml_indexing_running,
                                prog.processedCount,
                                prog.totalCount
                            )
                            prog.isPaused -> stringResource(
                                R.string.ml_indexing_paused,
                                prog.processedCount,
                                prog.totalCount
                            )
                            prog.lastCompletedAtMs > 0L -> stringResource(
                                R.string.smart_hub_indexed_delta,
                                prog.newlyProcessedCount,
                                prog.skippedCount
                            )
                            else -> stringResource(R.string.ml_indexing_idle_summary, uiState.indexedCount)
                        }
                        Text(
                            statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (prog.isRunning && prog.totalCount > 0) {
                            LinearProgressIndicator(
                                progress = {
                                    (prog.processedCount.toFloat() / prog.totalCount.toFloat()).coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (prog.isRunning) {
                                FilledTonalButton(onClick = viewModel::pauseIndexing) {
                                    Icon(Icons.Filled.Pause, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.ml_action_pause))
                                }
                            } else if (prog.isPaused) {
                                FilledTonalButton(onClick = viewModel::resumeIndexing) {
                                    Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.ml_action_resume))
                                }
                            } else {
                                FilledTonalButton(onClick = viewModel::startIndexingNow) {
                                    Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.ml_action_index_now))
                                }
                            }
                            OutlinedButton(onClick = { showClearConfirm = true }) {
                                Icon(Icons.Filled.CleaningServices, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.ml_clear_data))
                            }
                        }
                    }
                }
            }

            item {
                SmartFeatureToggleCard(
                    title = stringResource(R.string.ml_feature_people_title),
                    subtitle = stringResource(R.string.ml_feature_people_subtitle),
                    checked = uiState.preferences.mlPeopleEnabled,
                    onCheckedChange = viewModel::setPeopleEnabled,
                    missingModels = uiState.missingPeopleModels,
                    cardSurface = extended.cardSurface,
                    onInstallMissing = { viewModel.installMissingForFeature(SmartFeatureKind.PEOPLE_AND_FACES) }
                )
            }

            item {
                SmartFeatureToggleCard(
                    title = stringResource(R.string.ml_feature_duplicates_title),
                    subtitle = stringResource(R.string.ml_feature_duplicates_subtitle),
                    checked = uiState.preferences.mlDuplicatesEnabled,
                    onCheckedChange = viewModel::setDuplicatesEnabled,
                    missingModels = uiState.missingDuplicateModels,
                    cardSurface = extended.cardSurface,
                    onInstallMissing = { viewModel.installMissingForFeature(SmartFeatureKind.VISUAL_DUPLICATES) }
                )
            }

            item {
                SmartFeatureToggleCard(
                    title = stringResource(R.string.ml_feature_labels_title),
                    subtitle = stringResource(R.string.ml_feature_labels_subtitle),
                    checked = uiState.preferences.mlLabelsEnabled,
                    onCheckedChange = viewModel::setLabelsEnabled,
                    missingModels = uiState.missingLabelModels,
                    cardSurface = extended.cardSurface,
                    onInstallMissing = { viewModel.installMissingForFeature(SmartFeatureKind.IMAGE_LABELS) }
                )
            }

            item {
                SmartFeatureToggleCard(
                    title = stringResource(R.string.ml_feature_quality_docs_title),
                    subtitle = stringResource(R.string.ml_feature_quality_docs_subtitle),
                    checked = uiState.preferences.mlQualityAndDocumentsEnabled,
                    onCheckedChange = viewModel::setQualityAndDocumentsEnabled,
                    missingModels = uiState.missingQualityModels,
                    cardSurface = extended.cardSurface,
                    onInstallMissing = {
                        viewModel.installMissingForFeature(SmartFeatureKind.QUALITY_AND_DOCUMENTS)
                    }
                )
            }

            item {
                SmartFeatureToggleCard(
                    title = stringResource(R.string.ml_include_vault_title),
                    subtitle = stringResource(R.string.ml_include_vault_subtitle),
                    checked = uiState.preferences.mlIncludeVaultMedia,
                    onCheckedChange = viewModel::setIncludeVaultMedia,
                    missingModels = emptyList(),
                    cardSurface = extended.cardSurface,
                    onInstallMissing = {}
                )
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = if (extended.isAmoled) {
                extended.cardSurface
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            title = { Text(stringResource(R.string.ml_clear_data_confirm_title)) },
            text = { Text(stringResource(R.string.ml_clear_data_confirm_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        viewModel.clearMlData()
                    }
                ) {
                    Text(stringResource(R.string.ml_clear_data))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    uiState.pendingInstallFeature?.let { feature ->
        val missingNames = when (feature) {
            SmartFeatureKind.PEOPLE_AND_FACES -> uiState.missingPeopleModels
            SmartFeatureKind.VISUAL_DUPLICATES -> uiState.missingDuplicateModels
            SmartFeatureKind.IMAGE_LABELS -> uiState.missingLabelModels
            SmartFeatureKind.QUALITY_AND_DOCUMENTS -> uiState.missingQualityModels
        }.joinToString(", ") { it.displayName }

        if (missingNames.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = viewModel::dismissInstallPrompts,
                containerColor = if (extended.isAmoled) {
                    extended.cardSurface
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                title = { Text(stringResource(R.string.ml_install_model_prompt_title)) },
                text = { Text(stringResource(R.string.ml_model_missing_banner, missingNames)) },
                confirmButton = {
                    Button(onClick = { viewModel.installMissingForFeature(feature) }) {
                        Text(stringResource(R.string.ml_install_model_action))
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissInstallPrompts) {
                        Text(stringResource(R.string.later))
                    }
                }
            )
        }
    }

    uiState.pendingMobileConfirmSpec?.let { spec ->
        MobileDataDownloadConfirmDialog(
            itemName = spec.displayName,
            sizeBytes = spec.sizeBytes,
            onConfirm = viewModel::confirmMobileDataInstall,
            onDismiss = viewModel::dismissInstallPrompts
        )
    }
}

@Composable
private fun SmartFeatureToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    missingModels: List<MlModelSpec>,
    cardSurface: Color,
    onInstallMissing: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = cardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(checked = checked, onCheckedChange = onCheckedChange)
            }
            if (missingModels.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(
                            R.string.ml_model_missing_banner,
                            missingModels.joinToString(", ") { it.displayName }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = onInstallMissing) {
                        Icon(Icons.Filled.Download, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.ml_install_model_action))
                    }
                }
            }
        }
    }
}
