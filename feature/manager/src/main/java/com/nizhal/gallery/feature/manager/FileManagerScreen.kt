package com.nizhal.gallery.feature.manager

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.common.formatTimestamp
import com.nizhal.gallery.core.common.getFileExtension
import com.nizhal.gallery.core.media.model.DuplicateGroup
import com.nizhal.gallery.core.media.model.DuplicateMatchKind
import com.nizhal.gallery.core.media.model.ExportImageFormat
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.asString
import com.nizhal.gallery.core.ui.components.ConfirmDialog
import com.nizhal.gallery.core.ui.components.DeleteChoiceDialog
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.HashVerificationDialog
import com.nizhal.gallery.core.ui.components.NizhalDivider
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import kotlinx.coroutines.flow.collectLatest

@Composable
fun FileManagerScreen(
    onOpenMedia: (Long) -> Unit,
    viewModel: FileManagerViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    var activeTab by remember { mutableIntStateOf(0) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var folderTargetMode by remember { mutableStateOf<String?>(null) }
    var folderTargetInput by remember { mutableStateOf("NizhalManaged") }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showPdfDialog by remember { mutableStateOf(false) }
    var pdfNameInput by remember { mutableStateOf("Nizhal_Export") }
    var showConvertDialog by remember { mutableStateOf(false) }

    val intentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onSystemConfirmResult(result.resultCode == Activity.RESULT_OK)
    }

    val safTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.onSafTreeSelected(uri)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collectLatest { event ->
            when (event) {
                is ManagerEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message.asString(context))
                is ManagerEvent.LaunchIntentSender -> intentSenderLauncher.launch(
                    IntentSenderRequest.Builder(event.intentSender).build()
                )
                is ManagerEvent.ShareUris -> {
                    val shareIntent = if (event.uris.size == 1) {
                        Intent(Intent.ACTION_SEND).apply {
                            type = "*/*"
                            putExtra(Intent.EXTRA_STREAM, event.uris.first())
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    } else {
                        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                            type = "*/*"
                            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(event.uris))
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    }
                    context.startActivity(Intent.createChooser(shareIntent, null))
                }
            }
        }
    }

    if (showRenameDialog) {
        val isBatch = uiState.selectedIds.size > 1
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(if (isBatch) R.string.batch_rename else R.string.rename)) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text(stringResource(R.string.new_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (isBatch) viewModel.batchRenameSelected(renameText)
                        else viewModel.renameSelected(renameText)
                        showRenameDialog = false
                    }
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    folderTargetMode?.let { mode ->
        AlertDialog(
            onDismissRequest = { folderTargetMode = null },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(if (mode == "copy") R.string.copy else R.string.move)) },
            text = {
                OutlinedTextField(
                    value = folderTargetInput,
                    onValueChange = { folderTargetInput = it },
                    label = { Text(stringResource(R.string.target_folder_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (mode == "copy") viewModel.copySelected(folderTargetInput)
                        else viewModel.moveSelected(folderTargetInput)
                        folderTargetMode = null
                    }
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { folderTargetMode = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    uiState.hashInspectName?.let { fileName ->
        HashVerificationDialog(
            fileName = fileName,
            md5 = uiState.activeFileHashes?.md5,
            sha1 = uiState.activeFileHashes?.sha1,
            sha256 = uiState.activeFileHashes?.sha256,
            sha512 = uiState.activeFileHashes?.sha512,
            isComputing = uiState.isComputingHashes,
            errorMessage = uiState.hashError,
            onDismiss = viewModel::dismissHashDialog
        )
    }

    if (showDeleteConfirm) {
        DeleteChoiceDialog(
            itemCount = uiState.selectedIds.size,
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

    if (showPdfDialog) {
        AlertDialog(
            onDismissRequest = { showPdfDialog = false },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.export_pdf)) },
            text = {
                OutlinedTextField(
                    value = pdfNameInput,
                    onValueChange = { pdfNameInput = it },
                    label = { Text(stringResource(R.string.new_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPdfDialog = false
                        viewModel.exportSelectedToPdf(pdfNameInput)
                    }
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showPdfDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (showConvertDialog) {
        AlertDialog(
            onDismissRequest = { showConvertDialog = false },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.convert_format)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportImageFormat.entries.forEach { fmt ->
                        FilledTonalButton(
                            onClick = {
                                showConvertDialog = false
                                viewModel.compressSelected(fmt, quality = 82)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${fmt.name} (${fmt.mimeType})")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showConvertDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NizhalTopBar(
                title = stringResource(R.string.file_manager),
                selectionCount = uiState.selectedIds.size,
                onClearSelection = viewModel::clearSelection,
                actions = {
                    if (uiState.selectedIds.isNotEmpty()) {
                        IconButton(onClick = viewModel::selectAllVisible) {
                            Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.select_all))
                        }
                        IconButton(onClick = { folderTargetMode = "copy" }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.copy))
                        }
                        IconButton(onClick = { folderTargetMode = "move" }) {
                            Icon(Icons.Filled.DriveFileMove, contentDescription = stringResource(R.string.move))
                        }
                        IconButton(onClick = {
                            val first = uiState.filteredFiles.firstOrNull { it.id in uiState.selectedIds }
                            renameText = if (uiState.selectedIds.size == 1) first?.name.orEmpty() else "Nizhal"
                            showRenameDialog = true
                        }) {
                            Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = stringResource(R.string.rename))
                        }
                        IconButton(onClick = viewModel::shareSelected) {
                            Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.share))
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
                        }
                    } else if (activeTab == 0) {
                        IconButton(onClick = { safTreeLauncher.launch(null) }) {
                            Icon(Icons.Filled.Usb, contentDescription = stringResource(R.string.pick_external_folder))
                        }
                        Box {
                            IconButton(onClick = { showSortMenu = true }) {
                                Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.sort_by))
                            }
                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false },
                                containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainer
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.sort_name)) },
                                    onClick = { viewModel.setSort(FileSortField.NAME); showSortMenu = false }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.sort_size)) },
                                    onClick = { viewModel.setSort(FileSortField.SIZE); showSortMenu = false }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.sort_date)) },
                                    onClick = { viewModel.setSort(FileSortField.DATE); showSortMenu = false }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.sort_type)) },
                                    onClick = { viewModel.setSort(FileSortField.TYPE); showSortMenu = false }
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (uiState.isBusy || uiState.isScanningUtilities) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            PrimaryTabRow(
                selectedTabIndex = activeTab,
                containerColor = if (extended.isAmoled) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.surface
            ) {
                Tab(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    text = { Text(stringResource(R.string.tab_files)) }
                )
                Tab(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    text = { Text(stringResource(R.string.tab_utilities)) }
                )
                Tab(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    text = { Text("${stringResource(R.string.tab_trash)} (${uiState.trashItems.size})") }
                )
            }

            when (activeTab) {
                0 -> FilesTabContent(
                    uiState = uiState,
                    onSearchChange = viewModel::setSearchQuery,
                    onFolderSelect = viewModel::setSelectedFolder,
                    onOpenSaf = { safTreeLauncher.launch(null) },
                    onDeleteSafEntry = viewModel::deleteSafEntry,
                    onInspectHashes = viewModel::inspectFileHashes,
                    onToggleSelect = viewModel::toggleSelect,
                    onOpenMedia = onOpenMedia
                )
                1 -> UtilitiesTabContent(
                    uiState = uiState,
                    onScan = viewModel::scanAllUtilities,
                    onScanBroken = viewModel::scanBrokenMedia,
                    onScanBlurry = viewModel::scanBlurryImages,
                    onCompress = { showConvertDialog = true },
                    onExportPdf = { showPdfDialog = true },
                    onExtractFrames = viewModel::extractVideoFramesSelected,
                    onBatchStripGps = viewModel::batchStripGpsSelected,
                    onCreateCollage = viewModel::createCollageFromSelected,
                    onInspectHashes = viewModel::inspectFileHashes,
                    onToggleSelect = viewModel::toggleSelect,
                    onClearSelection = viewModel::clearSelection,
                    onDeleteItems = viewModel::deleteItemsConfirmed,
                    onOpenMedia = onOpenMedia
                )
                else -> TrashTabContent(
                    uiState = uiState,
                    onRestore = viewModel::restoreTrashItem,
                    onDeletePermanent = viewModel::permanentlyDeleteTrashItem,
                    onEmptyTrash = viewModel::emptyTrash
                )
            }
        }
    }
}

@Composable
private fun FilesTabContent(
    uiState: FileManagerUiState,
    onSearchChange: (String) -> Unit,
    onFolderSelect: (String?) -> Unit,
    onOpenSaf: () -> Unit,
    onDeleteSafEntry: (SafEntry) -> Unit,
    onInspectHashes: (String, Uri) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onOpenMedia: (Long) -> Unit
) {
    val context = LocalContext.current
    val extended = LocalNizhalColors.current

    LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Storage Usage Dashboard
        item {
            uiState.storageStats?.let { stats ->
                val usedFraction = if (stats.totalDeviceBytes > 0L) {
                    stats.usedDeviceBytes.toFloat() / stats.totalDeviceBytes.toFloat()
                } else 0f
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.storage_usage),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { usedFraction.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "${stats.usedDeviceBytes.formatFileSize()} / ${stats.totalDeviceBytes.formatFileSize()} (${stats.freeDeviceBytes.formatFileSize()} ${stringResource(R.string.free_storage)})",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${stringResource(R.string.photos_storage)}: ${stats.photosBytes.formatFileSize()} (${stats.photosCount}) • ${stringResource(R.string.videos_storage)}: ${stats.videosBytes.formatFileSize()} (${stats.videosCount})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // External Storage / SD / USB OTG SAF Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Usb, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.external_storage),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onOpenSaf) {
                            Text(stringResource(R.string.pick_external_folder))
                        }
                    }
                    uiState.storageVolumes.forEach { vol ->
                        val typeLabel = stringResource(
                            if (vol.isRemovable) R.string.storage_type_removable else R.string.storage_type_internal
                        )
                        Text(
                            text = stringResource(
                                R.string.storage_volume_summary,
                                vol.description,
                                typeLabel,
                                vol.state
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (uiState.safEntries.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        NizhalDivider()
                        uiState.safEntries.take(20).forEach { entry ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = if (entry.isDirectory) Icons.Filled.Folder else Icons.Filled.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${entry.name} (${entry.mimeType})",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (!entry.isDirectory) {
                                    IconButton(onClick = { onInspectHashes(entry.name, entry.uri) }) {
                                        Icon(
                                            Icons.Filled.Fingerprint,
                                            contentDescription = stringResource(R.string.file_checksums),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                IconButton(onClick = { onDeleteSafEntry(entry) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Search + Folder Filter Chips
        item {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = uiState.selectedFolder == null,
                    onClick = { onFolderSelect(null) },
                    label = { Text(stringResource(R.string.all_media)) }
                )
                uiState.folders.forEach { folder ->
                    FilterChip(
                        selected = uiState.selectedFolder == folder,
                        onClick = { onFolderSelect(folder) },
                        label = { Text(folder) }
                    )
                }
            }
        }

        items(uiState.filteredFiles, key = { it.id }) { item ->
            val selected = item.id in uiState.selectedIds
            val selectedState = stringResource(R.string.state_selected)
            val notSelectedState = stringResource(R.string.state_not_selected)
            val clickLabel = stringResource(
                if (uiState.selectedIds.isNotEmpty()) R.string.cd_toggle_selection else R.string.cd_open_media
            )
            ListItem(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .semantics(mergeDescendants = true) {
                        if (uiState.selectedIds.isNotEmpty() || selected) {
                            stateDescription = if (selected) selectedState else notSelectedState
                        }
                    }
                    .clickable(onClickLabel = clickLabel) {
                        if (uiState.selectedIds.isNotEmpty()) onToggleSelect(item.id)
                        else onOpenMedia(item.id)
                    },
                colors = ListItemDefaults.colors(
                    containerColor = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    } else extended.cardSurface
                ),
                leadingContent = {
                    AsyncImage(
                        model = item.uri,
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                },
                headlineContent = {
                    Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                supportingContent = {
                    Text(
                        text = "${item.name.getFileExtension().uppercase()} • ${item.mimeType} • ${item.size.formatFileSize()} • ${item.effectiveTimestampMillis.formatTimestamp(context)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { onInspectHashes(item.name, item.uri) }) {
                            Icon(
                                imageVector = Icons.Filled.Fingerprint,
                                contentDescription = stringResource(R.string.file_checksums),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(onClick = { onToggleSelect(item.id) }) {
                            Icon(
                                imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                contentDescription = stringResource(R.string.cd_selected),
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun UtilitiesTabContent(
    uiState: FileManagerUiState,
    onScan: () -> Unit,
    onScanBroken: () -> Unit,
    onScanBlurry: () -> Unit,
    onCompress: () -> Unit,
    onExportPdf: () -> Unit,
    onExtractFrames: () -> Unit,
    onBatchStripGps: () -> Unit,
    onCreateCollage: () -> Unit,
    onInspectHashes: (String, Uri) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onDeleteItems: (List<com.nizhal.gallery.core.media.model.MediaItem>, Boolean) -> Unit,
    onOpenMedia: (Long) -> Unit
) {
    val extended = LocalNizhalColors.current
    var showMediaPicker by remember { mutableStateOf(false) }
    var showHashPicker by remember { mutableStateOf(false) }

    if (showMediaPicker) {
        AlertDialog(
            onDismissRequest = { showMediaPicker = false },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("${stringResource(R.string.select_media_for_utility)} (${uiState.selectedIds.size})") },
            text = {
                LazyColumn(modifier = Modifier.height(340.dp)) {
                    items(uiState.allItems.take(250), key = { "pick_${it.id}" }) { item ->
                        val isSel = item.id in uiState.selectedIds
                        val selectedState = stringResource(R.string.state_selected)
                        val notSelectedState = stringResource(R.string.state_not_selected)
                        val toggleLabel = stringResource(R.string.cd_toggle_selection)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .semantics(mergeDescendants = true) {
                                    stateDescription = if (isSel) selectedState else notSelectedState
                                }
                                .clickable(onClickLabel = toggleLabel) { onToggleSelect(item.id) }
                                .padding(vertical = 6.dp)
                        ) {
                            AsyncImage(
                                model = item.uri,
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = item.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Icon(
                                imageVector = if (isSel) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMediaPicker = false }) {
                    Text(stringResource(R.string.done))
                }
            },
            dismissButton = {
                if (uiState.selectedIds.isNotEmpty()) {
                    TextButton(onClick = onClearSelection) { Text(stringResource(R.string.cancel)) }
                }
            }
        )
    }

    if (showHashPicker) {
        AlertDialog(
            onDismissRequest = { showHashPicker = false },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.utility_hash_lookup_title)) },
            text = {
                LazyColumn(modifier = Modifier.height(320.dp)) {
                    items(uiState.allItems.take(250), key = { "hash_${it.id}" }) { item ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showHashPicker = false
                                    onInspectHashes(item.name, item.uri)
                                }
                                .padding(vertical = 8.dp)
                        ) {
                            Icon(Icons.Filled.Fingerprint, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                Text(item.size.formatFileSize(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHashPicker = false }) { Text(stringResource(R.string.close)) }
            }
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Build, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.tab_utilities),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = onScan, enabled = !uiState.isScanningUtilities) {
                            Text(stringResource(R.string.scan_now))
                        }
                    }

                    Text(
                        text = stringResource(
                            R.string.utilities_counts_line,
                            stringResource(R.string.all_media),
                            uiState.allItems.size,
                            stringResource(R.string.large_files),
                            uiState.largeFiles.size,
                            stringResource(R.string.selected_label),
                            uiState.selectedIds.size
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    uiState.statsSummary?.let { sum ->
                        Text(
                            text = stringResource(
                                R.string.utilities_summary_line,
                                sum.totalPhotos,
                                sum.totalVideos,
                                sum.favoriteCount,
                                sum.hiddenCount,
                                sum.albumCount
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        FilledTonalButton(onClick = { showMediaPicker = true }) {
                            Icon(Icons.Filled.SelectAll, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("${stringResource(R.string.select_media_for_utility)} (${uiState.selectedIds.size})")
                        }
                        FilledTonalButton(onClick = { showHashPicker = true }) {
                            Icon(Icons.Filled.Fingerprint, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.compute_checksums))
                        }
                        FilledTonalButton(
                            onClick = onScanBroken,
                            enabled = !uiState.isScanningUtilities
                        ) {
                            Icon(Icons.Filled.BrokenImage, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.scan_broken_media))
                        }
                        FilledTonalButton(
                            onClick = onScanBlurry,
                            enabled = !uiState.isScanningUtilities
                        ) {
                            Icon(Icons.Filled.BlurOn, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.scan_blurry_images))
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        FilledTonalButton(
                            onClick = onBatchStripGps,
                            enabled = uiState.selectedIds.isNotEmpty()
                        ) {
                            Icon(Icons.Filled.LocationOff, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.strip_gps_action, uiState.selectedIds.size))
                        }
                        FilledTonalButton(
                            onClick = onCreateCollage,
                            enabled = uiState.selectedIds.size >= 2
                        ) {
                            Icon(Icons.Filled.GridView, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.create_collage))
                        }
                        FilledTonalButton(
                            onClick = onCompress,
                            enabled = uiState.selectedIds.isNotEmpty()
                        ) {
                            Icon(Icons.Filled.Compress, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.compress_image))
                        }
                        FilledTonalButton(
                            onClick = onExportPdf,
                            enabled = uiState.selectedIds.isNotEmpty()
                        ) {
                            Icon(Icons.Filled.PictureAsPdf, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.export_pdf))
                        }
                        FilledTonalButton(
                            onClick = onExtractFrames,
                            enabled = uiState.selectedIds.isNotEmpty()
                        ) {
                            Icon(Icons.Filled.VideoFile, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.extract_video_frame))
                        }
                    }
                }
            }
        }

        if (uiState.brokenFiles.isNotEmpty()) {
            item {
                Text(
                    text = "${stringResource(R.string.utility_broken_media_title)} (${uiState.brokenFiles.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            items(uiState.brokenFiles.take(25), key = { "broken_${it.id}" }) { item ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth().clickable { onOpenMedia(item.id) }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${item.size.formatFileSize()} • ${item.width}x${item.height}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onInspectHashes(item.name, item.uri) }) {
                            Icon(Icons.Filled.Fingerprint, contentDescription = stringResource(R.string.file_checksums))
                        }
                        IconButton(onClick = { onDeleteItems(listOf(item), true) }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        if (uiState.exactDuplicates.isNotEmpty()) {
            item {
                Text(
                    text = "${stringResource(R.string.find_exact_duplicates)} (${uiState.exactDuplicates.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(uiState.exactDuplicates, key = { it.key }) { group ->
                DuplicateGroupCard(group = group, onOpenMedia = onOpenMedia, onDeleteDuplicates = { moveToTrash ->
                    onDeleteItems(group.items.drop(1), moveToTrash)
                })
            }
        }

        if (uiState.similarImages.isNotEmpty()) {
            item {
                Text(
                    text = "${stringResource(R.string.find_similar_images)} (${uiState.similarImages.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(uiState.similarImages, key = { it.key }) { group ->
                DuplicateGroupCard(group = group, onOpenMedia = onOpenMedia, onDeleteDuplicates = { moveToTrash ->
                    onDeleteItems(group.items.drop(1), moveToTrash)
                })
            }
        }

        if (uiState.largeFiles.isNotEmpty()) {
            item {
                Text(
                    text = "${stringResource(R.string.large_files)} (${uiState.largeFiles.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(uiState.largeFiles.take(15), key = { "large_${it.id}" }) { item ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth().clickable { onOpenMedia(item.id) }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Text(item.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(item.size.formatFileSize(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        if (uiState.blurryImages.isNotEmpty()) {
            item {
                Text(
                    text = "${stringResource(R.string.utility_blurry_images_title)} (${uiState.blurryImages.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(uiState.blurryImages.take(20), key = { "blurry_${it.item.id}" }) { result ->
                val item = result.item
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth().clickable { onOpenMedia(item.id) }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        AsyncImage(
                            model = item.uri,
                            contentDescription = item.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${item.size.formatFileSize()} • ${stringResource(R.string.blur_score_label, result.sharpnessVariance)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteItems(listOf(item), true) }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        if (uiState.screenshots.isNotEmpty()) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${stringResource(R.string.utility_screenshots_title)} (${uiState.screenshots.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { onDeleteItems(uiState.screenshots, true) }) {
                        Text(stringResource(R.string.delete_all_screenshots), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            items(uiState.screenshots.take(20), key = { "screenshot_${it.id}" }) { item ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth().clickable { onOpenMedia(item.id) }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        AsyncImage(
                            model = item.uri,
                            contentDescription = item.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                item.size.formatFileSize(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteItems(listOf(item), true) }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DuplicateGroupCard(
    group: DuplicateGroup,
    onOpenMedia: (Long) -> Unit,
    onDeleteDuplicates: (Boolean) -> Unit
) {
    val extended = LocalNizhalColors.current
    var showConfirm by remember { mutableStateOf(false) }

    if (showConfirm) {
        DeleteChoiceDialog(
            itemCount = group.items.size - 1,
            onMoveToRecycleBin = {
                showConfirm = false
                onDeleteDuplicates(true)
            },
            onDeletePermanently = {
                showConfirm = false
                onDeleteDuplicates(false)
            },
            onDismiss = { showConfirm = false }
        )
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            when (group.matchKind) {
                                DuplicateMatchKind.EXACT_SHA256 -> R.string.duplicate_match_exact
                                DuplicateMatchKind.SIMILAR_DHASH -> R.string.duplicate_match_similar
                            }
                        ),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = stringResource(
                            R.string.duplicate_recoverable_summary,
                            group.items.size,
                            group.wastedBytes.formatFileSize()
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = { showConfirm = true }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                group.items.take(4).forEach { item ->
                    AsyncImage(
                        model = item.uri,
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenMedia(item.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun TrashTabContent(
    uiState: FileManagerUiState,
    onRestore: (com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity) -> Unit,
    onDeletePermanent: (com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity) -> Unit,
    onEmptyTrash: () -> Unit
) {
    val extended = LocalNizhalColors.current
    if (uiState.trashItems.isEmpty()) {
        EmptyState(
            title = stringResource(R.string.recently_deleted),
            subtitle = stringResource(R.string.no_media_subtitle),
            icon = Icons.Outlined.DeleteOutline
        )
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Surface(
                color = extended.cardSurface,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.trash_retention_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onEmptyTrash) {
                        Text(stringResource(R.string.delete_forever_now), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        items(uiState.trashItems, key = { it.id }) { entity ->
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(entity.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${entity.sizeBytes.formatFileSize()} • ${entity.mimeType}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onRestore(entity) }) {
                        Icon(Icons.Filled.RestoreFromTrash, contentDescription = stringResource(R.string.restore))
                    }
                    IconButton(onClick = { onDeletePermanent(entity) }) {
                        Icon(
                            Icons.Filled.DeleteForever,
                            contentDescription = stringResource(R.string.delete),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}
