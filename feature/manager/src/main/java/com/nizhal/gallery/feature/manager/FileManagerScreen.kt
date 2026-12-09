package com.nizhal.gallery.feature.manager

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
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
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.common.formatTimestamp
import com.nizhal.gallery.core.common.getFileExtension
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.model.StorageStats
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.asString
import com.nizhal.gallery.core.ui.components.DeleteChoiceDialog
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.HashVerificationDialog
import com.nizhal.gallery.core.ui.components.NizhalDivider
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest

@Composable
fun FileManagerScreen(onOpenMedia: (Long) -> Unit, viewModel: FileManagerViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    // 0: Storage, 1: Files, 2: Trash
    var activeTab by remember { mutableIntStateOf(0) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var folderTargetMode by remember { mutableStateOf<String?>(null) }
    var folderTargetInput by remember { mutableStateOf("NizhalManaged") }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showNewSafFolderDialog by remember { mutableStateOf(false) }
    var newSafFolderInput by remember { mutableStateOf("") }
    var safRenameTarget by remember { mutableStateOf<SafEntry?>(null) }
    var safRenameInput by remember { mutableStateOf("") }
    var safDeleteTarget by remember { mutableStateOf<SafEntry?>(null) }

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

    val volumeTreeIntentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val treeUri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && treeUri != null) {
            viewModel.onSafTreeSelected(treeUri)
        }
    }

    val safNoOpenAppMessage = stringResource(R.string.saf_no_open_app)
    LaunchedEffect(safNoOpenAppMessage) {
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
                is ManagerEvent.OpenExternalUri -> {
                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(event.uri, event.mimeType)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    try {
                        context.startActivity(Intent.createChooser(viewIntent, null))
                    } catch (_: ActivityNotFoundException) {
                        snackbarHostState.showSnackbar(safNoOpenAppMessage)
                    }
                }
                is ManagerEvent.LaunchVolumeTreePicker -> {
                    if (event.intent != null) {
                        runCatching { volumeTreeIntentLauncher.launch(event.intent) }
                            .onFailure { safTreeLauncher.launch(null) }
                    } else {
                        safTreeLauncher.launch(null)
                    }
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
                        if (isBatch) {
                            viewModel.batchRenameSelected(renameText)
                        } else {
                            viewModel.renameSelected(renameText)
                        }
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
                        if (mode == "copy") {
                            viewModel.copySelected(folderTargetInput)
                        } else {
                            viewModel.moveSelected(folderTargetInput)
                        }
                        folderTargetMode = null
                    }
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { folderTargetMode = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (showNewSafFolderDialog) {
        AlertDialog(
            onDismissRequest = { showNewSafFolderDialog = false },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.saf_new_folder)) },
            text = {
                OutlinedTextField(
                    value = newSafFolderInput,
                    onValueChange = { newSafFolderInput = it },
                    label = { Text(stringResource(R.string.saf_folder_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newSafFolderInput.isNotBlank(),
                    onClick = {
                        viewModel.createSafFolder(newSafFolderInput)
                        newSafFolderInput = ""
                        showNewSafFolderDialog = false
                    }
                ) { Text(stringResource(R.string.saf_create_folder)) }
            },
            dismissButton = {
                TextButton(onClick = { showNewSafFolderDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    safRenameTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { safRenameTarget = null },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.rename)) },
            text = {
                OutlinedTextField(
                    value = safRenameInput,
                    onValueChange = { safRenameInput = it },
                    label = { Text(stringResource(R.string.new_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = safRenameInput.isNotBlank(),
                    onClick = {
                        viewModel.renameSafEntry(entry, safRenameInput)
                        safRenameTarget = null
                    }
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { safRenameTarget = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    safDeleteTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { safDeleteTarget = null },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.delete)) },
            text = { Text(entry.name) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteSafEntry(entry)
                        safDeleteTarget = null
                    }
                ) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { safDeleteTarget = null }) { Text(stringResource(R.string.cancel)) }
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
                        if (uiState.safTreeUri != null && uiState.safCanWrite) {
                            IconButton(onClick = viewModel::exportSelectedToSaf) {
                                Icon(
                                    Icons.Filled.Upload,
                                    contentDescription = stringResource(R.string.saf_export_selected, uiState.selectedIds.size)
                                )
                            }
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
                        }
                    } else {
                        when (activeTab) {
                            0 -> {
                                IconButton(onClick = viewModel::refreshStorageAnalysis) {
                                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.refresh_storage))
                                }
                                IconButton(onClick = { safTreeLauncher.launch(null) }) {
                                    Icon(Icons.Filled.Usb, contentDescription = stringResource(R.string.pick_external_folder))
                                }
                            }
                            1 -> {
                                IconButton(onClick = viewModel::toggleViewMode) {
                                    Icon(
                                        imageVector = if (uiState.isGridView) Icons.Filled.ViewList else Icons.Filled.GridView,
                                        contentDescription = stringResource(
                                            if (uiState.isGridView) R.string.list_view else R.string.grid_view
                                        )
                                    )
                                }
                                Box {
                                    IconButton(onClick = { showSortMenu = true }) {
                                        Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.sort_by))
                                    }
                                    DropdownMenu(
                                        expanded = showSortMenu,
                                        onDismissRequest = { showSortMenu = false },
                                        containerColor = if (extended.isAmoled) {
                                            extended.cardSurface
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainer
                                        }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.sort_name)) },
                                            onClick = {
                                                viewModel.setSort(FileSortField.NAME)
                                                showSortMenu = false
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.sort_size)) },
                                            onClick = {
                                                viewModel.setSort(FileSortField.SIZE)
                                                showSortMenu = false
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.sort_date)) },
                                            onClick = {
                                                viewModel.setSort(FileSortField.DATE)
                                                showSortMenu = false
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.sort_type)) },
                                            onClick = {
                                                viewModel.setSort(FileSortField.TYPE)
                                                showSortMenu = false
                                            }
                                        )
                                    }
                                }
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
            if (uiState.isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            PrimaryTabRow(
                selectedTabIndex = activeTab.coerceIn(0, 2),
                containerColor = if (extended.isAmoled) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.surface
            ) {
                Tab(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    text = { Text(stringResource(R.string.tab_storage), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                Tab(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    text = { Text(stringResource(R.string.tab_files), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                Tab(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    text = {
                        Text(
                            "${stringResource(R.string.tab_trash)} (${uiState.trashItems.size})",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }

            when (activeTab) {
                0 -> StorageTabContent(
                    uiState = uiState,
                    onRefreshStorage = viewModel::refreshStorageAnalysis,
                    onBrowseAllFiles = {
                        viewModel.setSelectedFolder(null)
                        viewModel.setTypeFilter(FileTypeFilter.ALL)
                        viewModel.setSearchQuery("")
                        activeTab = 1
                    },
                    onOpenFolderInFiles = { folder ->
                        viewModel.setSelectedFolder(folder)
                        viewModel.setTypeFilter(FileTypeFilter.ALL)
                        activeTab = 1
                    },
                    onFilterExtensionInFiles = { ext ->
                        viewModel.setSelectedFolder(null)
                        viewModel.setSearchQuery(ext)
                        activeTab = 1
                    },
                    onBrowseVolume = viewModel::browseRemovableVolume,
                    onOpenSafPicker = { safTreeLauncher.launch(null) },
                    onRefreshSaf = viewModel::refreshActiveSafDirectory,
                    onOpenSavedSafRoot = viewModel::openSavedSafRoot,
                    onForgetSafRoot = viewModel::forgetSafRoot,
                    onNavigateSafCrumb = viewModel::navigateSafToBreadcrumb,
                    onNavigateSafUp = viewModel::navigateSafUp,
                    onSafSearchChange = viewModel::setSafSearchQuery,
                    onOpenSafEntry = viewModel::openSafEntry,
                    onShareSafEntry = viewModel::shareSafEntry,
                    onCreateSafFolder = {
                        newSafFolderInput = ""
                        showNewSafFolderDialog = true
                    },
                    onRenameSafEntry = { entry ->
                        safRenameInput = entry.name
                        safRenameTarget = entry
                    },
                    onImportSafEntry = viewModel::importSafEntryToGallery,
                    onExportSelectedToSaf = viewModel::exportSelectedToSaf,
                    onInspectHashes = viewModel::inspectFileHashes,
                    onRequestDeleteSafEntry = { safDeleteTarget = it }
                )
                1 -> FilesTabContent(
                    uiState = uiState,
                    onOpenStorageTab = { activeTab = 0 },
                    onSearchChange = viewModel::setSearchQuery,
                    onTypeFilterChange = viewModel::setTypeFilter,
                    onFolderSelect = viewModel::setSelectedFolder,
                    onToggleSelect = viewModel::toggleSelect,
                    onInspectHashes = viewModel::inspectFileHashes,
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
private fun StorageTabContent(
    uiState: FileManagerUiState,
    onRefreshStorage: () -> Unit,
    onBrowseAllFiles: () -> Unit,
    onOpenFolderInFiles: (String) -> Unit,
    onFilterExtensionInFiles: (String) -> Unit,
    onBrowseVolume: (StorageVolumeUi) -> Unit,
    onOpenSafPicker: () -> Unit,
    onRefreshSaf: () -> Unit,
    onOpenSavedSafRoot: (SafBreadcrumb) -> Unit,
    onForgetSafRoot: (Uri) -> Unit,
    onNavigateSafCrumb: (Int) -> Unit,
    onNavigateSafUp: () -> Unit,
    onSafSearchChange: (String) -> Unit,
    onOpenSafEntry: (SafEntry) -> Unit,
    onShareSafEntry: (SafEntry) -> Unit,
    onCreateSafFolder: () -> Unit,
    onRenameSafEntry: (SafEntry) -> Unit,
    onImportSafEntry: (SafEntry) -> Unit,
    onExportSelectedToSaf: () -> Unit,
    onInspectHashes: (String, Uri) -> Unit,
    onRequestDeleteSafEntry: (SafEntry) -> Unit
) {
    val extended = LocalNizhalColors.current
    LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        uiState.storageStats?.let { stats ->
            item {
                StorageUsageDashboardCard(
                    stats = stats,
                    trashTotalBytes = uiState.trashTotalBytes,
                    onRefreshStorage = onRefreshStorage,
                    onBrowseAllFiles = onBrowseAllFiles
                )
            }
        }

        if (uiState.formatBreakdown.isNotEmpty() || uiState.topFolders.isNotEmpty()) {
            item {
                FormatAndFolderBreakdownCard(
                    formats = uiState.formatBreakdown,
                    topFolders = uiState.topFolders,
                    onFilterExtensionInFiles = onFilterExtensionInFiles,
                    onOpenFolderInFiles = onOpenFolderInFiles
                )
            }
        }

        if (uiState.storageVolumes.isNotEmpty()) {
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.SdStorage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.storage_volumes_title),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        uiState.storageVolumes.forEach { vol ->
                            StorageVolumeRow(volume = vol, onBrowseVolume = onBrowseVolume)
                        }
                    }
                }
            }
        }

        item {
            ExternalSafExplorerCard(
                uiState = uiState,
                onOpenSafPicker = onOpenSafPicker,
                onRefreshSaf = onRefreshSaf,
                onOpenSavedSafRoot = onOpenSavedSafRoot,
                onForgetSafRoot = onForgetSafRoot,
                onNavigateSafCrumb = onNavigateSafCrumb,
                onNavigateSafUp = onNavigateSafUp,
                onSafSearchChange = onSafSearchChange,
                onOpenSafEntry = onOpenSafEntry,
                onShareSafEntry = onShareSafEntry,
                onCreateSafFolder = onCreateSafFolder,
                onRenameSafEntry = onRenameSafEntry,
                onImportSafEntry = onImportSafEntry,
                onExportSelectedToSaf = onExportSelectedToSaf,
                onInspectHashes = onInspectHashes,
                onRequestDeleteSafEntry = onRequestDeleteSafEntry
            )
        }
    }
}

@Composable
private fun StorageUsageDashboardCard(
    stats: StorageStats,
    trashTotalBytes: Long,
    onRefreshStorage: () -> Unit,
    onBrowseAllFiles: () -> Unit
) {
    val extended = LocalNizhalColors.current
    val total = stats.totalDeviceBytes.coerceAtLeast(1L)
    val usedPct = ((stats.usedDeviceBytes.toDouble() / total.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
    val mediaBytes = stats.photosBytes + stats.videosBytes
    val otherBytes = (stats.usedDeviceBytes - mediaBytes - stats.appCacheBytes - trashTotalBytes).coerceAtLeast(0L)

    val photosColor = MaterialTheme.colorScheme.primary
    val videosColor = MaterialTheme.colorScheme.tertiary
    val appColor = MaterialTheme.colorScheme.secondary
    val otherColor = MaterialTheme.colorScheme.outline
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.storage_usage),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    val freeLabel = stringResource(R.string.free_storage)
                    Text(
                        text = "${stats.usedDeviceBytes.formatFileSize()} / " +
                            "${stats.totalDeviceBytes.formatFileSize()} " +
                            "(${stats.freeDeviceBytes.formatFileSize()} $freeLabel)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = stringResource(R.string.storage_percent_used, usedPct),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Segmented Storage Usage Bar
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(RoundedCornerShape(7.dp))
            ) {
                drawRect(color = trackColor, size = size)
                val segSpecs = listOf(
                    stats.photosBytes to photosColor,
                    stats.videosBytes to videosColor,
                    (stats.appCacheBytes + trashTotalBytes) to appColor,
                    otherBytes to otherColor
                )
                var cursorX = 0f
                for ((segBytes, color) in segSpecs) {
                    if (segBytes <= 0L) continue
                    val w = (segBytes.toFloat() / total.toFloat()) * size.width
                    drawRect(
                        color = color,
                        topLeft = Offset(cursorX, 0f),
                        size = Size(w.coerceAtLeast(2f), size.height)
                    )
                    cursorX += w
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StorageLegendRow(
                    color = photosColor,
                    label = "${stringResource(R.string.photos_storage)} (${stats.photosCount})",
                    sizeText = stats.photosBytes.formatFileSize()
                )
                StorageLegendRow(
                    color = videosColor,
                    label = "${stringResource(R.string.videos_storage)} (${stats.videosCount})",
                    sizeText = stats.videosBytes.formatFileSize()
                )
                StorageLegendRow(
                    color = appColor,
                    label = stringResource(R.string.storage_app_cache_trash),
                    sizeText = (stats.appCacheBytes + trashTotalBytes).formatFileSize()
                )
                StorageLegendRow(
                    color = otherColor,
                    label = stringResource(R.string.storage_other_and_system),
                    sizeText = otherBytes.formatFileSize()
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                FilledTonalButton(onClick = onBrowseAllFiles) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.browse_all_files))
                }
                OutlinedButton(onClick = onRefreshStorage) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.refresh_storage))
                }
            }
        }
    }
}

@Composable
private fun StorageLegendRow(color: Color, label: String, sizeText: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = sizeText,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun FormatAndFolderBreakdownCard(
    formats: List<FormatBreakdownUi>,
    topFolders: List<FolderUsageUi>,
    onFilterExtensionInFiles: (String) -> Unit,
    onOpenFolderInFiles: (String) -> Unit
) {
    val extended = LocalNizhalColors.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            if (formats.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.storage_format_breakdown),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    formats.forEach { fmt ->
                        AssistChip(
                            onClick = { onFilterExtensionInFiles(fmt.extension) },
                            label = {
                                Text("${fmt.extension} (${fmt.count}) • ${fmt.totalBytes.formatFileSize()}")
                            }
                        )
                    }
                }
            }

            if (topFolders.isNotEmpty()) {
                if (formats.isNotEmpty()) NizhalDivider()
                Text(
                    text = stringResource(R.string.storage_top_folders),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                val maxFolderBytes = topFolders.maxOf { it.totalBytes }.coerceAtLeast(1L)
                topFolders.forEach { folder ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenFolderInFiles(folder.folderName) }
                            .padding(vertical = 4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = folder.folderName,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            val filesLabel = stringResource(R.string.files_count_badge, folder.itemCount)
                            Text(
                                text = "$filesLabel • ${folder.totalBytes.formatFileSize()}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { (folder.totalBytes.toFloat() / maxFolderBytes.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageVolumeRow(volume: StorageVolumeUi, onBrowseVolume: (StorageVolumeUi) -> Unit) {
    val stateLabel = when (volume.state) {
        Environment.MEDIA_MOUNTED -> stringResource(R.string.saf_volume_mounted)
        Environment.MEDIA_MOUNTED_READ_ONLY -> stringResource(R.string.saf_volume_read_only)
        else -> stringResource(R.string.saf_volume_unmounted)
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (volume.isRemovable) Icons.Filled.Usb else Icons.Filled.Storage,
                    contentDescription = null,
                    tint = if (volume.isRemovable) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = volume.description,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = stringResource(
                            if (volume.isRemovable) R.string.storage_type_removable else R.string.storage_type_internal
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                if (volume.isRemovable && volume.isMounted) {
                    Spacer(Modifier.width(6.dp))
                    TextButton(
                        onClick = { onBrowseVolume(volume) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Text(stringResource(R.string.saf_browse_drive))
                    }
                }
            }
            if (volume.totalBytes > 0L) {
                val frac = (volume.usedBytes.toFloat() / volume.totalBytes.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { frac },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
                val freeLabel = stringResource(R.string.free_storage)
                Text(
                    text = "${volume.usedBytes.formatFileSize()} / ${volume.totalBytes.formatFileSize()} • " +
                        "${volume.freeBytes.formatFileSize()} $freeLabel • $stateLabel",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = stateLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ExternalSafExplorerCard(
    uiState: FileManagerUiState,
    onOpenSafPicker: () -> Unit,
    onRefreshSaf: () -> Unit,
    onOpenSavedSafRoot: (SafBreadcrumb) -> Unit,
    onForgetSafRoot: (Uri) -> Unit,
    onNavigateSafCrumb: (Int) -> Unit,
    onNavigateSafUp: () -> Unit,
    onSafSearchChange: (String) -> Unit,
    onOpenSafEntry: (SafEntry) -> Unit,
    onShareSafEntry: (SafEntry) -> Unit,
    onCreateSafFolder: () -> Unit,
    onRenameSafEntry: (SafEntry) -> Unit,
    onImportSafEntry: (SafEntry) -> Unit,
    onExportSelectedToSaf: () -> Unit,
    onInspectHashes: (String, Uri) -> Unit,
    onRequestDeleteSafEntry: (SafEntry) -> Unit
) {
    val extended = LocalNizhalColors.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Usb, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.saf_explorer_title),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (uiState.safTreeUri != null && !uiState.safCanWrite) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = stringResource(R.string.saf_read_only_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                if (uiState.safTreeUri != null) {
                    IconButton(onClick = onRefreshSaf) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.refresh_storage)
                        )
                    }
                }
            }
            FilledTonalButton(
                onClick = onOpenSafPicker,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.pick_external_folder),
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (uiState.savedSafRoots.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.saf_saved_roots),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    uiState.savedSafRoots.forEach { root ->
                        val active = uiState.safTreeUri == root.uri
                        FilterChip(
                            selected = active,
                            onClick = { onOpenSavedSafRoot(root) },
                            label = { Text(root.label) },
                            trailingIcon = {
                                IconButton(
                                    onClick = { onForgetSafRoot(root.uri) },
                                    modifier = Modifier.size(20.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.LinkOff,
                                        contentDescription = stringResource(R.string.saf_disconnect_root),
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        )
                    }
                }
            }

            if (uiState.safTreeUri == null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.saf_no_folder_connected),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    if (uiState.safBreadcrumbs.size > 1) {
                        IconButton(onClick = onNavigateSafUp) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.saf_navigate_up))
                        }
                    }
                    uiState.safBreadcrumbs.forEachIndexed { idx, crumb ->
                        AssistChip(
                            onClick = { onNavigateSafCrumb(idx) },
                            label = { Text(crumb.label) }
                        )
                    }
                }

                if (uiState.safCanWrite) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        OutlinedButton(onClick = onCreateSafFolder) {
                            Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.saf_new_folder))
                        }
                        if (uiState.selectedIds.isNotEmpty()) {
                            FilledTonalButton(onClick = onExportSelectedToSaf) {
                                Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.saf_export_selected, uiState.selectedIds.size))
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = uiState.safSearchQuery,
                    onValueChange = onSafSearchChange,
                    placeholder = { Text(stringResource(R.string.saf_search_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = if (uiState.safSearchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { onSafSearchChange("") }) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.deselect_all))
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                val folderCount = uiState.filteredSafEntries.count { it.isDirectory }
                val fileCount = uiState.filteredSafEntries.size - folderCount
                if (!uiState.isLoadingSafEntries && uiState.safError == null) {
                    Text(
                        text = stringResource(R.string.saf_folder_stats, folderCount, fileCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                NizhalDivider()

                when {
                    uiState.isLoadingSafEntries -> {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                        ) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = stringResource(R.string.saf_loading_folder),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    uiState.safError != null -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Filled.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = uiState.safError.asString(LocalContext.current),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = onRefreshSaf) {
                                        Text(stringResource(R.string.refresh_storage))
                                    }
                                    FilledTonalButton(onClick = onOpenSafPicker) {
                                        Text(stringResource(R.string.saf_reconnect_folder))
                                    }
                                }
                            }
                        }
                    }
                    uiState.filteredSafEntries.isEmpty() -> {
                        Text(
                            text = stringResource(R.string.saf_empty_folder),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                    else -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 380.dp)
                        ) {
                            items(uiState.filteredSafEntries, key = { it.uri.toString() }) { entry ->
                                SafEntryRow(
                                    entry = entry,
                                    onOpen = { onOpenSafEntry(entry) },
                                    onImport = { onImportSafEntry(entry) },
                                    onShare = { onShareSafEntry(entry) },
                                    onInspectHashes = { onInspectHashes(entry.name, entry.uri) },
                                    onRename = { onRenameSafEntry(entry) },
                                    onDelete = { onRequestDeleteSafEntry(entry) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SafEntryRow(
    entry: SafEntry,
    onOpen: () -> Unit,
    onImport: () -> Unit,
    onShare: () -> Unit,
    onInspectHashes: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }
    val entryIcon = when {
        entry.isDirectory -> Icons.Filled.Folder
        entry.mimeType.startsWith("image/") -> Icons.Filled.Image
        entry.mimeType.startsWith("video/") -> Icons.Filled.VideoFile
        else -> Icons.Filled.Description
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        Icon(
            imageVector = entryIcon,
            contentDescription = null,
            tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val tsText = if (entry.lastModified > 0L) " • ${entry.lastModified.formatTimestamp(context)}" else ""
            val subtitleText = if (entry.isDirectory) {
                entry.lastModified.takeIf { it > 0L }?.formatTimestamp(context) ?: stringResource(R.string.tab_files)
            } else {
                "${entry.sizeBytes.formatFileSize()} • ${entry.mimeType}$tsText"
            }
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (entry.isMedia) {
            IconButton(onClick = onImport) {
                Icon(
                    Icons.Filled.Download,
                    contentDescription = stringResource(R.string.saf_import_to_gallery),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Box {
            IconButton(onClick = { showMenu = true }) {
                Icon(
                    Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.saf_more_actions),
                    modifier = Modifier.size(18.dp)
                )
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                if (!entry.isDirectory) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.saf_open_file)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onOpen()
                        }
                    )
                    if (entry.isMedia) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.saf_import_to_gallery)) },
                            leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onImport()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.share)) },
                        leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onShare()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.file_checksums)) },
                        leadingIcon = { Icon(Icons.Filled.Fingerprint, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onInspectHashes()
                        }
                    )
                }
                if (entry.canRename) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.rename)) },
                        leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onRename()
                        }
                    )
                }
                if (entry.canDelete) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            showMenu = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun FilesTabContent(
    uiState: FileManagerUiState,
    onOpenStorageTab: () -> Unit,
    onSearchChange: (String) -> Unit,
    onTypeFilterChange: (FileTypeFilter) -> Unit,
    onFolderSelect: (String?) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onInspectHashes: (String, Uri) -> Unit,
    onOpenMedia: (Long) -> Unit
) {
    val context = LocalContext.current
    val extended = LocalNizhalColors.current

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            uiState.storageStats?.let { stats ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = extended.cardSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenStorageTab)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            Icons.Filled.Storage,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                R.string.storage_summary_banner,
                                stats.freeDeviceBytes.formatFileSize(),
                                uiState.filteredFiles.size
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = stringResource(R.string.tab_storage),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = if (uiState.searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.deselect_all))
                        }
                    }
                } else {
                    null
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                FileTypeFilter.entries.forEach { tf ->
                    val labelRes = when (tf) {
                        FileTypeFilter.ALL -> R.string.filter_all
                        FileTypeFilter.PHOTOS -> R.string.photos_storage
                        FileTypeFilter.VIDEOS -> R.string.videos_storage
                        FileTypeFilter.LARGE -> R.string.filter_large
                        FileTypeFilter.SCREENSHOTS -> R.string.filter_screenshots
                    }
                    FilterChip(
                        selected = uiState.typeFilter == tf,
                        onClick = { onTypeFilterChange(tf) },
                        label = { Text(stringResource(labelRes)) }
                    )
                }
            }

            if (uiState.folders.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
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
        }

        if (uiState.isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (uiState.filteredFiles.isEmpty()) {
                    item(span = { GridItemSpan(3) }) {
                        EmptyState(
                            title = stringResource(R.string.tab_files),
                            subtitle = stringResource(R.string.no_media_subtitle)
                        )
                    }
                } else {
                    items(uiState.filteredFiles, key = { it.id }) { item ->
                        MediaFileGridItem(
                            item = item,
                            selected = item.id in uiState.selectedIds,
                            inSelectionMode = uiState.selectedIds.isNotEmpty(),
                            onToggleSelect = { onToggleSelect(item.id) },
                            onOpenMedia = { onOpenMedia(item.id) }
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (uiState.filteredFiles.isEmpty()) {
                    item {
                        EmptyState(
                            title = stringResource(R.string.tab_files),
                            subtitle = stringResource(R.string.no_media_subtitle)
                        )
                    }
                } else {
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
                                    if (uiState.selectedIds.isNotEmpty()) {
                                        onToggleSelect(item.id)
                                    } else {
                                        onOpenMedia(item.id)
                                    }
                                },
                            colors = ListItemDefaults.colors(
                                containerColor = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                } else {
                                    extended.cardSurface
                                }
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
                                val ext = item.name.getFileExtension().uppercase()
                                val ts = item.effectiveTimestampMillis.formatTimestamp(context)
                                Text(
                                    text = "$ext • ${item.size.formatFileSize()} • $ts",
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
                                            tint = if (selected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaFileGridItem(
    item: MediaItem,
    selected: Boolean,
    inSelectionMode: Boolean,
    onToggleSelect: () -> Unit,
    onOpenMedia: () -> Unit
) {
    val selectedState = stringResource(R.string.state_selected)
    val notSelectedState = stringResource(R.string.state_not_selected)
    val clickLabel = stringResource(if (inSelectionMode) R.string.cd_toggle_selection else R.string.cd_open_media)

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .semantics(mergeDescendants = true) {
                if (inSelectionMode || selected) {
                    stateDescription = if (selected) selectedState else notSelectedState
                }
            }
            .clickable(onClickLabel = clickLabel) {
                if (inSelectionMode) onToggleSelect() else onOpenMedia()
            }
    ) {
        AsyncImage(
            model = item.uri,
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Surface(
            color = Color.Black.copy(alpha = 0.55f),
            shape = RoundedCornerShape(topEnd = 6.dp),
            modifier = Modifier.align(Alignment.BottomStart)
        ) {
            Text(
                text = item.size.formatFileSize(),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }
        IconButton(
            onClick = onToggleSelect,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(36.dp)
        ) {
            Icon(
                imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                contentDescription = stringResource(R.string.cd_toggle_selection),
                tint = if (selected) MaterialTheme.colorScheme.primary else Color.White
            )
        }
    }
}

@Composable
private fun TrashTabContent(
    uiState: FileManagerUiState,
    onRestore: (RecentlyDeletedEntity) -> Unit,
    onDeletePermanent: (RecentlyDeletedEntity) -> Unit,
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
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                R.string.trash_usage_summary,
                                uiState.trashItems.size,
                                uiState.trashTotalBytes.formatFileSize()
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.trash_retention_banner),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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
                        Text(
                            entity.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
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
