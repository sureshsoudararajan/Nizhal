package com.nizhal.gallery.feature.albums.smart

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.nizhal.gallery.core.media.ml.SmartReviewItemUi
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.asString
import com.nizhal.gallery.core.ui.components.DeleteChoiceDialog
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.MobileDataDownloadConfirmDialog
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest

@Composable
fun SmartReviewScreen(
    onBack: () -> Unit,
    onOpenMedia: (Long) -> Unit,
    onManageModels: () -> Unit,
    viewModel: SmartReviewViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    var activeTab by remember { mutableIntStateOf(0) }
    var pendingVaultConfirmItems by remember { mutableStateOf<List<SmartReviewItemUi>>(emptyList()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val intentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onSystemConfirmResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(Unit) {
        viewModel.events.collectLatest { event ->
            when (event) {
                is SmartReviewEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message.asString(context))
                is SmartReviewEvent.LaunchIntentSender -> intentSenderLauncher.launch(
                    IntentSenderRequest.Builder(event.intentSender).build()
                )
            }
        }
    }

    val currentList = if (activeTab == 0) uiState.documentItems else uiState.blurryItems
    val selectedInCurrentTab = currentList.filter { it.item.id in uiState.selectedIds }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NizhalTopBar(
                title = stringResource(R.string.smart_review_title),
                onNavigateBack = onBack
            )
        },
        bottomBar = {
            if (selectedInCurrentTab.isNotEmpty()) {
                Surface(
                    color = extended.cardSurface,
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp)
                    ) {
                        if (activeTab == 0) {
                            FilledTonalButton(onClick = { pendingVaultConfirmItems = selectedInCurrentTab }) {
                                Icon(Icons.Filled.Lock, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.move_to_vault))
                            }
                        } else {
                            FilledTonalButton(onClick = { showDeleteConfirm = true }) {
                                Icon(Icons.Filled.Delete, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.delete_selected, selectedInCurrentTab.size))
                            }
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
            PrimaryTabRow(selectedTabIndex = activeTab) {
                Tab(
                    selected = activeTab == 0,
                    onClick = {
                        activeTab = 0
                        viewModel.clearSelection()
                    },
                    text = { Text(stringResource(R.string.smart_review_tab_docs)) }
                )
                Tab(
                    selected = activeTab == 1,
                    onClick = {
                        activeTab = 1
                        viewModel.clearSelection()
                    },
                    text = { Text(stringResource(R.string.smart_review_tab_blur)) }
                )
            }

            if (uiState.isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (uiState.missingClassifierModels.isNotEmpty()) {
                InstallModelBanner(
                    missingNames = uiState.missingClassifierModels.joinToString(", ") { it.displayName },
                    cardSurface = extended.cardSurface,
                    onInstallNow = { viewModel.installClassifierModel() },
                    onManageModels = onManageModels
                )
            }

            if (activeTab == 0 && uiState.documentItems.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.smart_review_vault_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (currentList.isEmpty()) {
                EmptyState(
                    icon = if (activeTab == 0) Icons.Filled.Description else Icons.Filled.BlurOn,
                    title = stringResource(
                        if (activeTab == 0) R.string.smart_review_tab_docs else R.string.smart_review_tab_blur
                    ),
                    subtitle = stringResource(
                        if (activeTab == 0) R.string.smart_review_docs_empty else R.string.smart_review_blur_empty
                    ),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(currentList, key = { it.mediaKey }) { entry ->
                        SmartReviewCard(
                            entry = entry,
                            isDocumentTab = activeTab == 0,
                            isSelected = entry.item.id in uiState.selectedIds,
                            cardSurface = extended.cardSurface,
                            onToggleSelect = { viewModel.toggleSelect(entry.item.id) },
                            onSuggestVault = { pendingVaultConfirmItems = listOf(entry) },
                            onDismissSuggestion = { viewModel.dismissSuggestion(entry.mediaKey) },
                            onOpenMedia = { onOpenMedia(entry.item.id) }
                        )
                    }
                }
            }
        }
    }

    if (pendingVaultConfirmItems.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { pendingVaultConfirmItems = emptyList() },
            containerColor = if (extended.isAmoled) {
                extended.cardSurface
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            title = { Text(stringResource(R.string.smart_review_vault_confirm_title)) },
            text = {
                Text(stringResource(R.string.smart_review_vault_confirm_message, pendingVaultConfirmItems.size))
            },
            confirmButton = {
                Button(
                    onClick = {
                        val list = pendingVaultConfirmItems.map { it.item }
                        pendingVaultConfirmItems = emptyList()
                        viewModel.moveSelectedToVault(list)
                    }
                ) {
                    Text(stringResource(R.string.move_to_vault))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingVaultConfirmItems = emptyList() }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showDeleteConfirm) {
        DeleteChoiceDialog(
            itemCount = selectedInCurrentTab.size,
            onMoveToRecycleBin = {
                showDeleteConfirm = false
                viewModel.deleteSelected(selectedInCurrentTab.map { it.item }, moveToTrash = true)
            },
            onDeletePermanently = {
                showDeleteConfirm = false
                viewModel.deleteSelected(selectedInCurrentTab.map { it.item }, moveToTrash = false)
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
private fun SmartReviewCard(
    entry: SmartReviewItemUi,
    isDocumentTab: Boolean,
    isSelected: Boolean,
    cardSurface: androidx.compose.ui.graphics.Color,
    onToggleSelect: () -> Unit,
    onSuggestVault: () -> Unit,
    onDismissSuggestion: () -> Unit,
    onOpenMedia: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = cardSurface),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp))
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onToggleSelect)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenMedia)
            ) {
                AsyncImage(
                    model = entry.item.uri,
                    contentDescription = entry.item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.aspectRatio(1f)
                )
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.item.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = if (isDocumentTab) {
                    entry.labels.take(3).joinToString(", ").ifEmpty { entry.item.bucketName }
                } else {
                    stringResource(
                        R.string.smart_review_blur_score,
                        (entry.blurScore ?: 0.0).roundToInt().toString()
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isDocumentTab) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = onSuggestVault) {
                            Text(stringResource(R.string.smart_review_suggest_vault))
                        }
                        OutlinedButton(onClick = onDismissSuggestion) {
                            Text(stringResource(R.string.smart_review_dismiss_suggestion))
                        }
                    }
                }
            }
        }
    }
}
