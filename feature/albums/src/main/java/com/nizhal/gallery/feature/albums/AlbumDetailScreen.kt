package com.nizhal.gallery.feature.albums

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.media.repository.HIDDEN_FILES_ALBUM_ID
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.asString
import com.nizhal.gallery.core.ui.components.DeleteChoiceDialog
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.MediaThumbnail
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import kotlinx.coroutines.flow.collectLatest

@Composable
fun AlbumDetailScreen(
    albumId: String,
    albumName: String,
    onBack: () -> Unit,
    onOpenMedia: (Long) -> Unit,
    viewModel: AlbumsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val album by viewModel.observeAlbum(albumId).collectAsStateWithLifecycle(initialValue = null)
    val mediaItems by viewModel.observeAlbumMedia(albumId).collectAsStateWithLifecycle(initialValue = emptyList())
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var folderActionMode by remember { mutableStateOf<String?>(null) } // "copy" or "move"
    var targetFolderText by remember { mutableStateOf("NizhalExports") }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<com.nizhal.gallery.core.media.model.MediaItem?>(null) }
    val isHiddenAlbum = albumId == HIDDEN_FILES_ALBUM_ID

    val intentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            selectedIds = emptySet()
            viewModel.onSystemConfirmResult(true)
        } else {
            viewModel.onSystemConfirmResult(false)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collectLatest { event ->
            when (event) {
                is AlbumsEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message.asString(context))
                is AlbumsEvent.LaunchIntentSender -> intentSenderLauncher.launch(
                    IntentSenderRequest.Builder(event.intentSender).build()
                )
            }
        }
    }

    val selectedItems = remember(mediaItems, selectedIds) {
        mediaItems.filter { it.id in selectedIds }
    }

    if (showDeleteConfirm) {
        DeleteChoiceDialog(
            itemCount = selectedItems.size,
            onMoveToRecycleBin = {
                showDeleteConfirm = false
                viewModel.deleteMediaFromAlbum(selectedItems, moveToTrash = true)
                selectedIds = emptySet()
            },
            onDeletePermanently = {
                showDeleteConfirm = false
                viewModel.deleteMediaFromAlbum(selectedItems, moveToTrash = false)
                selectedIds = emptySet()
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }

    renameTarget?.let { target ->
        com.nizhal.gallery.core.ui.components.RenameMediaDialog(
            initialName = target.name,
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            onConfirm = { newName ->
                renameTarget = null
                selectedIds = emptySet()
                viewModel.renameMediaItem(target, newName)
            },
            onDismiss = { renameTarget = null }
        )
    }

    folderActionMode?.let { mode ->
        AlertDialog(
            onDismissRequest = { folderActionMode = null },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    stringResource(
                        if (mode == "copy") R.string.copy_to_album else R.string.move_to_album
                    )
                )
            },
            text = {
                OutlinedTextField(
                    value = targetFolderText,
                    onValueChange = { targetFolderText = it },
                    label = { Text(stringResource(R.string.target_folder_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (mode == "copy") {
                            viewModel.copyMediaToFolder(selectedItems, targetFolderText)
                        } else {
                            viewModel.moveMediaToFolder(selectedItems, targetFolderText)
                        }
                        folderActionMode = null
                        selectedIds = emptySet()
                    }
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { folderActionMode = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NizhalTopBar(
                title = if (isHiddenAlbum) stringResource(R.string.hidden_files_album) else (album?.name ?: albumName),
                onNavigateBack = onBack,
                selectionCount = selectedIds.size,
                onClearSelection = { selectedIds = emptySet() },
                actions = {
                    if (selectedIds.isNotEmpty()) {
                        IconButton(onClick = { selectedIds = mediaItems.map { it.id }.toSet() }) {
                            Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.select_all))
                        }
                        val currentAlbum = album
                        val singleSelected = selectedItems.singleOrNull()
                        if (singleSelected != null && currentAlbum != null) {
                            IconButton(
                                onClick = {
                                    viewModel.setAlbumCover(currentAlbum, singleSelected.uri.toString())
                                    selectedIds = emptySet()
                                }
                            ) {
                                Icon(Icons.Filled.Image, contentDescription = stringResource(R.string.set_custom_cover))
                            }
                        }
                        IconButton(
                            onClick = {
                                viewModel.moveMediaToVault(selectedItems)
                                selectedIds = emptySet()
                            },
                            enabled = uiState.processingMessage == null
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.move_to_vault))
                        }
                        IconButton(onClick = { folderActionMode = "copy" }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.copy_to_album))
                        }
                        IconButton(onClick = { folderActionMode = "move" }) {
                            Icon(Icons.Filled.DriveFileMove, contentDescription = stringResource(R.string.move_to_album))
                        }
                        if (isHiddenAlbum) {
                            IconButton(
                                onClick = {
                                    viewModel.unhideMedia(selectedItems)
                                    selectedIds = emptySet()
                                }
                            ) {
                                Icon(Icons.Filled.Visibility, contentDescription = stringResource(R.string.unhide))
                            }
                        }
                        IconButton(
                            onClick = {
                                if (album?.isCustom == true) {
                                    viewModel.removeFromCustomAlbum(albumId, selectedItems)
                                    selectedIds = emptySet()
                                } else {
                                    showDeleteConfirm = true
                                }
                            }
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
                        }
                    } else if (isHiddenAlbum && mediaItems.isNotEmpty()) {
                        IconButton(onClick = { viewModel.unhideMedia(mediaItems) }) {
                            Icon(Icons.Filled.Visibility, contentDescription = stringResource(R.string.unhide))
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (selectedIds.isNotEmpty()) {
                Surface(
                    color = extended.cardSurface,
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                viewModel.moveMediaToVault(selectedItems)
                                selectedIds = emptySet()
                            },
                            enabled = uiState.processingMessage == null
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.move_to_vault))
                        }
                        FilledTonalButton(onClick = { folderActionMode = "copy" }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.copy))
                        }
                        FilledTonalButton(onClick = { folderActionMode = "move" }) {
                            Icon(Icons.Filled.DriveFileMove, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.move))
                        }
                        selectedItems.singleOrNull()?.let { singleItem ->
                            FilledTonalButton(onClick = { renameTarget = singleItem }) {
                                Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.rename))
                            }
                        }
                        if (isHiddenAlbum) {
                            FilledTonalButton(
                                onClick = {
                                    viewModel.unhideMedia(selectedItems)
                                    selectedIds = emptySet()
                                }
                            ) {
                                Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.unhide))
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
            uiState.processingMessage?.let { status ->
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(
                            text = status.asString(),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            album?.let { info ->
                Surface(
                    color = extended.secondarySurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(
                            R.string.album_stats,
                            info.photoCount,
                            info.videoCount,
                            info.totalSizeBytes.formatFileSize()
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            if (isHiddenAlbum && mediaItems.isNotEmpty()) {
                Surface(
                    color = extended.secondarySurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "${stringResource(R.string.hidden_files_subtitle)} (${mediaItems.size})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(onClick = { viewModel.unhideMedia(mediaItems) }) {
                            Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.unhide))
                        }
                    }
                }
            }

            if (mediaItems.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.no_media_title),
                    subtitle = stringResource(R.string.no_media_subtitle),
                    icon = Icons.Outlined.PhotoLibrary
                )
            } else {
                val baseCols = uiState.preferences.gridColumns.coerceIn(2, 6)
                val (cols, spacing, decodePx) = when (uiState.preferences.thumbnailSize.dpSize) {
                    88 -> Triple((baseCols + 2).coerceIn(3, 6), 2.dp, 256)
                    160 -> Triple((baseCols - 1).coerceIn(1, 4), 6.dp, 512)
                    else -> Triple(baseCols, 4.dp, 384)
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    contentPadding = PaddingValues(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                    verticalArrangement = Arrangement.spacedBy(spacing),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(mediaItems, key = { it.id }) { item ->
                        val isSelected = item.id in selectedIds
                        MediaThumbnail(
                            uri = item.uri,
                            contentDescription = item.name,
                            isVideo = item.isVideo,
                            durationMs = item.duration,
                            isFavorite = item.isFavorite,
                            isPinned = item.isPinned,
                            isSelected = isSelected,
                            inSelectionMode = selectedIds.isNotEmpty(),
                            showOverlayInfo = uiState.preferences.showMediaOverlayInfo,
                            decodeSizePx = decodePx,
                            onClick = {
                                if (selectedIds.isNotEmpty()) {
                                    selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                } else {
                                    onOpenMedia(item.id)
                                }
                            },
                            onLongClick = {
                                selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                            }
                        )
                    }
                }
            }
        }
    }
}
