package com.nizhal.gallery.feature.albums.smart

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.media.ml.SmartDuplicateGroup
import com.nizhal.gallery.core.media.ml.SmartDuplicateReason
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.asString
import com.nizhal.gallery.core.ui.components.DeleteChoiceDialog
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.MobileDataDownloadConfirmDialog
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import kotlinx.coroutines.flow.collectLatest

@Composable
fun DuplicatesScreen(
    onBack: () -> Unit,
    onOpenMedia: (Long) -> Unit,
    onManageModels: () -> Unit,
    viewModel: DuplicatesViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val intentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onSystemConfirmResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(Unit) {
        viewModel.events.collectLatest { event ->
            when (event) {
                is DuplicatesEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message.asString(context))
                is DuplicatesEvent.LaunchIntentSender -> intentSenderLauncher.launch(
                    IntentSenderRequest.Builder(event.intentSender).build()
                )
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NizhalTopBar(
                title = stringResource(R.string.smart_duplicates_title),
                onNavigateBack = onBack,
                actions = {
                    if (uiState.groups.isNotEmpty()) {
                        TextButton(onClick = viewModel::selectAllNonBest) {
                            Text(stringResource(R.string.smart_duplicates_keep_best_all))
                        }
                    }
                    IconButton(onClick = viewModel::scanDuplicates) {
                        Icon(Icons.Filled.Refresh, contentDescription = null)
                    }
                }
            )
        },
        bottomBar = {
            if (uiState.selectedDeleteIds.isNotEmpty()) {
                Surface(
                    color = extended.cardSurface,
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        Button(
                            onClick = { showDeleteConfirm = true },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        ) {
                            Icon(Icons.Filled.Delete, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(
                                    R.string.smart_duplicates_delete_selected,
                                    uiState.selectedDeleteIds.size
                                )
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (uiState.isScanning) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (uiState.missingEmbedderModels.isNotEmpty()) {
                InstallModelBanner(
                    missingNames = uiState.missingEmbedderModels.joinToString(", ") { it.displayName },
                    cardSurface = extended.cardSurface,
                    onInstallNow = { viewModel.installVisualEmbedder() },
                    onManageModels = onManageModels
                )
            }

            if (uiState.groups.isEmpty() && !uiState.isScanning) {
                EmptyState(
                    icon = Icons.Filled.AutoAwesomeMotion,
                    title = stringResource(R.string.smart_duplicates_title),
                    subtitle = stringResource(R.string.smart_duplicates_empty),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(uiState.groups, key = { it.key }) { group ->
                        DuplicateGroupCard(
                            group = group,
                            selectedIds = uiState.selectedDeleteIds,
                            cardSurface = extended.cardSurface,
                            onToggleItem = viewModel::toggleSelect,
                            onKeepBest = { viewModel.selectNonBestInGroup(group) },
                            onOpenMedia = onOpenMedia
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        DeleteChoiceDialog(
            itemCount = uiState.selectedDeleteIds.size,
            onMoveToRecycleBin = {
                showDeleteConfirm = false
                viewModel.deleteSelected(moveToTrash = true)
            },
            onDeletePermanently = {
                showDeleteConfirm = false
                viewModel.deleteSelected(moveToTrash = false)
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }

    uiState.pendingMobileConfirmSpec?.let { spec ->
        MobileDataDownloadConfirmDialog(
            itemName = spec.displayName,
            sizeBytes = spec.sizeBytes,
            onConfirm = viewModel::confirmMobileDataDownload,
            onDismiss = viewModel::dismissMobileDataConfirm
        )
    }
}

@Composable
private fun DuplicateGroupCard(
    group: SmartDuplicateGroup,
    selectedIds: Set<Long>,
    cardSurface: androidx.compose.ui.graphics.Color,
    onToggleItem: (Long) -> Unit,
    onKeepBest: () -> Unit,
    onOpenMedia: (Long) -> Unit
) {
    val reasonLabel = when (group.reason) {
        SmartDuplicateReason.EXACT_FILE -> stringResource(R.string.smart_duplicates_reason_exact)
        SmartDuplicateReason.PERCEPTUAL_HASH -> stringResource(R.string.smart_duplicates_reason_hash)
        SmartDuplicateReason.VISUAL_EMBEDDING -> stringResource(R.string.smart_duplicates_reason_embedding)
    }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(reasonLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                    Text(
                        stringResource(R.string.smart_duplicates_wasted, group.wastedBytes.formatFileSize()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(onClick = onKeepBest) {
                    Text(stringResource(R.string.smart_duplicates_keep_best))
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                group.items.forEach { item ->
                    val isBest = item.id == group.bestMediaId
                    val isSelectedForDelete = item.id in selectedIds
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(104.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(104.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .then(
                                    if (isSelectedForDelete) {
                                        Modifier.border(
                                            2.dp,
                                            MaterialTheme.colorScheme.error,
                                            RoundedCornerShape(10.dp)
                                        )
                                    } else if (isBest) {
                                        Modifier.border(
                                            2.dp,
                                            MaterialTheme.colorScheme.primary,
                                            RoundedCornerShape(10.dp)
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable { onOpenMedia(item.id) }
                        ) {
                            AsyncImage(
                                model = item.uri,
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (isBest) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(4.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.smart_duplicates_best_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onToggleItem(item.id) },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(30.dp)
                                    .padding(2.dp)
                                    .background(
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                                        RoundedCornerShape(50)
                                    )
                            ) {
                                Icon(
                                    imageVector = if (isSelectedForDelete) {
                                        Icons.Filled.CheckCircle
                                    } else {
                                        Icons.Outlined.RadioButtonUnchecked
                                    },
                                    contentDescription = null,
                                    tint = if (isSelectedForDelete) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${item.width}x${item.height}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = item.size.formatFileSize(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
