package com.nizhal.gallery.feature.manager

import android.app.Activity
import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.nizhal.gallery.core.media.model.DuplicateGroup
import com.nizhal.gallery.core.media.model.DuplicateMatchKind
import com.nizhal.gallery.core.media.model.ExportImageFormat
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

    // 0: Storage, 1: Files, 2: Tools, 3: Trash
    var activeTab by remember { mutableIntStateOf(0) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showToolsOverflow by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var folderTargetMode by remember { mutableStateOf<String?>(null) }
    var folderTargetInput by remember { mutableStateOf("NizhalManaged") }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showPdfDialog by remember { mutableStateOf(false) }
    var pdfNameInput by remember { mutableStateOf("Nizhal_Export") }
    var showConvertDialog by remember { mutableStateOf(false) }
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
                        Box {
                            IconButton(onClick = { showToolsOverflow = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_tools))
                            }
                            DropdownMenu(
                                expanded = showToolsOverflow,
                                onDismissRequest = { showToolsOverflow = false },
                                containerColor = if (extended.isAmoled) {
                                    extended.cardSurface
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                }
                            ) {
                                if (uiState.safTreeUri != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.saf_export_selected, uiState.selectedIds.size)) },
                                        leadingIcon = { Icon(Icons.Filled.Upload, contentDescription = null) },
                                        onClick = {
                                            showToolsOverflow = false
                                            viewModel.exportSelectedToSaf()
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.strip_gps_action, uiState.selectedIds.size)) },
                                    leadingIcon = { Icon(Icons.Filled.LocationOff, contentDescription = null) },
                                    onClick = {
                                        showToolsOverflow = false
                                        viewModel.batchStripGpsSelected()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.compress_image)) },
                                    leadingIcon = { Icon(Icons.Filled.Compress, contentDescription = null) },
                                    onClick = {
                                        showToolsOverflow = false
                                        showConvertDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.export_pdf)) },
                                    leadingIcon = { Icon(Icons.Filled.PictureAsPdf, contentDescription = null) },
                                    onClick = {
                                        showToolsOverflow = false
                                        showPdfDialog = true
                                    }
                                )
                                if (uiState.selectedIds.size >= 2) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.create_collage)) },
                                        leadingIcon = { Icon(Icons.Filled.GridView, contentDescription = null) },
                                        onClick = {
                                            showToolsOverflow = false
                                            viewModel.createCollageFromSelected()
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.extract_video_frame)) },
                                    leadingIcon = { Icon(Icons.Filled.VideoFile, contentDescription = null) },
                                    onClick = {
                                        showToolsOverflow = false
                                        viewModel.extractVideoFramesSelected()
                                    }
                                )
                            }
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
                    text = { Text(stringResource(R.string.tab_utilities), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                Tab(
                    selected = activeTab == 3,
                    onClick = { activeTab = 3 },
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
                    onScanAllTools = {
                        viewModel.scanAllUtilities()
                        activeTab = 2
                    },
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
                    onOpenSafPicker = { safTreeLauncher.launch(null) },
                    onOpenSavedSafRoot = viewModel::openSavedSafRoot,
                    onForgetSafRoot = viewModel::forgetSafRoot,
                    onNavigateSafCrumb = viewModel::navigateSafToBreadcrumb,
                    onNavigateSafUp = viewModel::navigateSafUp,
                    onSafSearchChange = viewModel::setSafSearchQuery,
                    onOpenSafDir = viewModel::openSafDirectory,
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
                2 -> UtilitiesTabContent(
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
private fun StorageTabContent(
    uiState: FileManagerUiState,
    onRefreshStorage: () -> Unit,
    onScanAllTools: () -> Unit,
    onBrowseAllFiles: () -> Unit,
    onOpenFolderInFiles: (String) -> Unit,
    onFilterExtensionInFiles: (String) -> Unit,
    onOpenSafPicker: () -> Unit,
    onOpenSavedSafRoot: (SafBreadcrumb) -> Unit,
    onForgetSafRoot: (Uri) -> Unit,
    onNavigateSafCrumb: (Int) -> Unit,
    onNavigateSafUp: () -> Unit,
    onSafSearchChange: (String) -> Unit,
    onOpenSafDir: (SafEntry) -> Unit,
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
                    onScanAllTools = onScanAllTools,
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
                            StorageVolumeRow(volume = vol)
                        }
                    }
                }
            }
        }

        item {
            ExternalSafExplorerCard(
                uiState = uiState,
                onOpenSafPicker = onOpenSafPicker,
                onOpenSavedSafRoot = onOpenSavedSafRoot,
                onForgetSafRoot = onForgetSafRoot,
                onNavigateSafCrumb = onNavigateSafCrumb,
                onNavigateSafUp = onNavigateSafUp,
                onSafSearchChange = onSafSearchChange,
                onOpenSafDir = onOpenSafDir,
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
    onScanAllTools: () -> Unit,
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
                FilledTonalButton(onClick = onScanAllTools) {
                    Icon(Icons.Filled.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.scan_now))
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
private fun StorageVolumeRow(volume: StorageVolumeUi) {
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
                        "${volume.freeBytes.formatFileSize()} $freeLabel (${volume.state})",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = volume.state,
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
    onOpenSavedSafRoot: (SafBreadcrumb) -> Unit,
    onForgetSafRoot: (Uri) -> Unit,
    onNavigateSafCrumb: (Int) -> Unit,
    onNavigateSafUp: () -> Unit,
    onSafSearchChange: (String) -> Unit,
    onOpenSafDir: (SafEntry) -> Unit,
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
                // Breadcrumbs + Up + New Folder + Export actions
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

                NizhalDivider()

                if (uiState.filteredSafEntries.isEmpty()) {
                    Text(
                        text = stringResource(R.string.saf_empty_folder),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    uiState.filteredSafEntries.take(60).forEach { entry ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = entry.isDirectory) { onOpenSafDir(entry) }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = if (entry.isDirectory) Icons.Filled.Folder else Icons.Filled.FolderOpen,
                                contentDescription = null,
                                tint = if (entry.isDirectory) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (entry.isDirectory) {
                                        entry.mimeType
                                    } else {
                                        "${entry.sizeBytes.formatFileSize()} • ${entry.mimeType}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!entry.isDirectory && (entry.mimeType.startsWith("image/") || entry.mimeType.startsWith("video/"))) {
                                IconButton(onClick = { onImportSafEntry(entry) }) {
                                    Icon(
                                        Icons.Filled.Download,
                                        contentDescription = stringResource(R.string.saf_import_to_gallery),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            if (!entry.isDirectory) {
                                IconButton(onClick = { onInspectHashes(entry.name, entry.uri) }) {
                                    Icon(
                                        Icons.Filled.Fingerprint,
                                        contentDescription = stringResource(R.string.file_checksums),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            IconButton(onClick = { onRenameSafEntry(entry) }) {
                                Icon(
                                    Icons.Filled.DriveFileRenameOutline,
                                    contentDescription = stringResource(R.string.rename),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(onClick = { onRequestDeleteSafEntry(entry) }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.delete),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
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
    onDeleteItems: (List<MediaItem>, Boolean) -> Unit,
    onOpenMedia: (Long) -> Unit
) {
    val extended = LocalNizhalColors.current
    var showMediaPicker by remember { mutableStateOf(false) }
    var showHashPicker by remember { mutableStateOf(false) }

    val reclaimableBytes = remember(uiState.exactDuplicates, uiState.similarImages, uiState.screenshots) {
        uiState.exactDuplicates.sumOf { it.wastedBytes } +
            uiState.similarImages.sumOf { it.wastedBytes } +
            uiState.screenshots.sumOf { it.size.coerceAtLeast(0L) }
    }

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
                                Text(
                                    item.size.formatFileSize(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.tab_utilities),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = stringResource(R.string.utilities_reclaimable_summary, reclaimableBytes.formatFileSize()),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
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

                    // 2-column compact Tool Grid
                    val tiles = listOf(
                        ToolTileSpec(
                            icon = Icons.Filled.SelectAll,
                            label = "${stringResource(R.string.select_media_for_utility)} (${uiState.selectedIds.size})",
                            enabled = true,
                            onClick = { showMediaPicker = true }
                        ),
                        ToolTileSpec(
                            icon = Icons.Filled.Fingerprint,
                            label = stringResource(R.string.compute_checksums),
                            enabled = true,
                            onClick = { showHashPicker = true }
                        ),
                        ToolTileSpec(
                            icon = Icons.Filled.BrokenImage,
                            label = stringResource(R.string.scan_broken_media),
                            enabled = !uiState.isScanningUtilities,
                            onClick = onScanBroken
                        ),
                        ToolTileSpec(
                            icon = Icons.Filled.BlurOn,
                            label = stringResource(R.string.scan_blurry_images),
                            enabled = !uiState.isScanningUtilities,
                            onClick = onScanBlurry
                        ),
                        ToolTileSpec(
                            icon = Icons.Filled.LocationOff,
                            label = stringResource(R.string.strip_gps_action, uiState.selectedIds.size),
                            enabled = uiState.selectedIds.isNotEmpty(),
                            onClick = onBatchStripGps
                        ),
                        ToolTileSpec(
                            icon = Icons.Filled.GridView,
                            label = stringResource(R.string.create_collage),
                            enabled = uiState.selectedIds.size >= 2,
                            onClick = onCreateCollage
                        ),
                        ToolTileSpec(
                            icon = Icons.Filled.Compress,
                            label = stringResource(R.string.compress_image),
                            enabled = uiState.selectedIds.isNotEmpty(),
                            onClick = onCompress
                        ),
                        ToolTileSpec(
                            icon = Icons.Filled.PictureAsPdf,
                            label = stringResource(R.string.export_pdf),
                            enabled = uiState.selectedIds.isNotEmpty(),
                            onClick = onExportPdf
                        ),
                        ToolTileSpec(
                            icon = Icons.Filled.VideoFile,
                            label = stringResource(R.string.extract_video_frame),
                            enabled = uiState.selectedIds.isNotEmpty(),
                            onClick = onExtractFrames
                        )
                    )
                    tiles.chunked(2).forEach { pair ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            pair.forEach { spec ->
                                ToolActionTile(
                                    spec = spec,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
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
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.delete),
                                tint = MaterialTheme.colorScheme.error
                            )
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
                        Text(
                            item.size.formatFileSize(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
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
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.delete),
                                tint = MaterialTheme.colorScheme.error
                            )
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
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.delete),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class ToolTileSpec(val icon: ImageVector, val label: String, val enabled: Boolean, val onClick: () -> Unit)

@Composable
private fun ToolActionTile(spec: ToolTileSpec, modifier: Modifier = Modifier) {
    FilledTonalButton(
        onClick = spec.onClick,
        enabled = spec.enabled,
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Icon(spec.icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = spec.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium
        )
    }
}

@Composable
private fun DuplicateGroupCard(group: DuplicateGroup, onOpenMedia: (Long) -> Unit, onDeleteDuplicates: (Boolean) -> Unit) {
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
