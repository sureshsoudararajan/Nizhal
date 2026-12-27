package com.nizhal.gallery.feature.albums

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.media.model.Album
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.LoadingState
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import com.nizhal.gallery.feature.albums.external.ExternalDriveViewModel
import kotlinx.coroutines.flow.collectLatest

@Composable
fun AlbumsScreen(
    onOpenAlbum: (String, String) -> Unit,
    onNavigateToPeople: () -> Unit = {},
    onNavigateToDuplicates: () -> Unit = {},
    onNavigateToSmartReview: () -> Unit = {},
    onNavigateToSmartFeatures: () -> Unit = {},
    onNavigateToTrash: () -> Unit = {},
    onNavigateToExternalDrive: () -> Unit = {},
    viewModel: AlbumsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreateDialog by remember { mutableStateOf(false) }
    var newAlbumName by remember { mutableStateOf("") }
    var selectedParentAlbum by remember { mutableStateOf<Album?>(null) }

    var renameTarget by remember { mutableStateOf<Album?>(null) }
    var renameText by remember { mutableStateOf("") }

    var showSortMenu by remember { mutableStateOf(false) }
    var showExcludedDialog by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var mountedExternalCount by remember {
        mutableStateOf(ExternalDriveViewModel.readMountedRemovableVolumes(context).size)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                mountedExternalCount = ExternalDriveViewModel.readMountedRemovableVolumes(context).size
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collectLatest { event ->
            if (event is AlbumsEvent.ShowMessage) {
                snackbarHostState.showSnackbar(event.message.asString(context))
            }
        }
    }

    if (showCreateDialog) {
        val customAlbums = uiState.albums.filter { it.isCustom }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.create_album)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newAlbumName,
                        onValueChange = { newAlbumName = it },
                        label = { Text(stringResource(R.string.album_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (customAlbums.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.parent_album_optional),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TextButton(onClick = { selectedParentAlbum = null }) {
                                Text(
                                    text = stringResource(R.string.none),
                                    color = if (selectedParentAlbum == null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            customAlbums.take(3).forEach { candidate ->
                                TextButton(onClick = { selectedParentAlbum = candidate }) {
                                    Text(
                                        text = candidate.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (selectedParentAlbum?.id == candidate.id) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.createCustomAlbum(newAlbumName, selectedParentAlbum?.customAlbumId)
                        newAlbumName = ""
                        selectedParentAlbum = null
                        showCreateDialog = false
                    }
                ) {
                    Text(stringResource(R.string.create_album))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.rename_album)) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text(stringResource(R.string.album_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renameCustomAlbum(target, renameText)
                        renameTarget = null
                    }
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showExcludedDialog) {
        AlertDialog(
            onDismissRequest = { showExcludedDialog = false },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.excluded_folders)) },
            text = {
                if (uiState.excludedFolders.isEmpty()) {
                    Text(stringResource(R.string.none))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        uiState.excludedFolders.forEach { folder ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = folder.path,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                TextButton(onClick = { viewModel.restoreExcludedFolder(folder.path) }) {
                                    Text(stringResource(R.string.include_folder))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExcludedDialog = false }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NizhalTopBar(
                title = stringResource(R.string.albums_title),
                actions = {
                    IconButton(onClick = { showSearch = !showSearch }) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.search_media))
                    }
                    IconButton(onClick = viewModel::toggleShowHiddenAlbums) {
                        Icon(
                            imageVector = if (uiState.preferences.showHiddenAlbums) {
                                Icons.Filled.Visibility
                            } else {
                                Icons.Filled.VisibilityOff
                            },
                            contentDescription = stringResource(R.string.show_hidden_albums)
                        )
                    }
                    IconButton(onClick = { showExcludedDialog = true }) {
                        Icon(Icons.Filled.FolderOff, contentDescription = stringResource(R.string.excluded_folders))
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
                                text = { Text(stringResource(R.string.sort_name_az)) },
                                onClick = {
                                    viewModel.setAlbumSortOrder(AlbumSortOrder.NAME_ASC)
                                    showSortMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sort_name_za)) },
                                onClick = {
                                    viewModel.setAlbumSortOrder(AlbumSortOrder.NAME_DESC)
                                    showSortMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sort_size)) },
                                onClick = {
                                    viewModel.setAlbumSortOrder(AlbumSortOrder.COUNT_DESC)
                                    showSortMenu = false
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sort_date)) },
                                onClick = {
                                    viewModel.setAlbumSortOrder(AlbumSortOrder.DATE_DESC)
                                    showSortMenu = false
                                }
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.create_album))
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (showSearch) {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = viewModel::updateSearchQuery,
                    placeholder = { Text(stringResource(R.string.album_name)) },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                AssistChip(
                    onClick = onNavigateToPeople,
                    leadingIcon = { Icon(Icons.Filled.Face, null, modifier = Modifier.size(16.dp)) },
                    label = { Text(stringResource(R.string.smart_people_title)) }
                )
                AssistChip(
                    onClick = onNavigateToDuplicates,
                    leadingIcon = { Icon(Icons.Filled.AutoAwesomeMotion, null, modifier = Modifier.size(16.dp)) },
                    label = { Text(stringResource(R.string.smart_duplicates_title)) }
                )
                AssistChip(
                    onClick = onNavigateToSmartReview,
                    leadingIcon = { Icon(Icons.Filled.Description, null, modifier = Modifier.size(16.dp)) },
                    label = { Text(stringResource(R.string.smart_docs_short)) }
                )
                AssistChip(
                    onClick = onNavigateToSmartFeatures,
                    leadingIcon = { Icon(Icons.Filled.AutoAwesome, null, modifier = Modifier.size(16.dp)) },
                    label = { Text(stringResource(R.string.smart_features_title)) }
                )
            }

            if (mountedExternalCount > 0) {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .clickable(onClick = onNavigateToExternalDrive)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Usb,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.external_drives_detected_count, mountedExternalCount),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.external_drives_open_subtitle),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            val trashQuery = uiState.searchQuery.trim().lowercase()
            val trashLabelLower = stringResource(R.string.trash_title).lowercase()
            val showTrashCard = trashQuery.isEmpty() ||
                "trash".contains(trashQuery) ||
                "recycle".contains(trashQuery) ||
                "bin".contains(trashQuery) ||
                "recently deleted".contains(trashQuery) ||
                trashLabelLower.contains(trashQuery)

            when {
                uiState.isLoading -> LoadingState()
                uiState.albums.isEmpty() && uiState.hiddenFilesAlbum == null && !showTrashCard -> {
                    EmptyState(
                        title = stringResource(R.string.no_albums_title),
                        subtitle = stringResource(R.string.no_albums_subtitle),
                        icon = Icons.Outlined.PhotoAlbum,
                        actionLabel = stringResource(R.string.create_album),
                        onAction = { showCreateDialog = true }
                    )
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 160.dp),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (showTrashCard) {
                            item(
                                key = "trash_album_card_top",
                                span = { GridItemSpan(maxLineSpan) }
                            ) {
                                TrashBannerAlbumCard(
                                    count = uiState.trashCount,
                                    totalBytes = uiState.trashTotalBytes,
                                    quotaBytes = uiState.trashQuotaBytes,
                                    latestEntity = uiState.latestTrashEntity,
                                    loadCoverBytes = viewModel::loadTrashCoverThumbnail,
                                    onClick = onNavigateToTrash
                                )
                            }
                        }
                        uiState.hiddenFilesAlbum?.let { hiddenAlbum ->
                            item(
                                key = "hidden_files_pinned_top",
                                span = { GridItemSpan(maxLineSpan) }
                            ) {
                                HiddenFilesBannerAlbumCard(
                                    album = hiddenAlbum,
                                    onClick = { onOpenAlbum(hiddenAlbum.id, hiddenAlbum.name) }
                                )
                            }
                        }
                        items(uiState.albums, key = { it.id }) { album ->
                            AlbumCard(
                                album = album,
                                onClick = { onOpenAlbum(album.id, album.name) },
                                onTogglePin = { viewModel.togglePinAlbum(album) },
                                onToggleHide = { viewModel.toggleHideAlbum(album) },
                                onExclude = { viewModel.excludeFolder(album) },
                                onRename = {
                                    renameTarget = album
                                    renameText = album.name
                                },
                                onDelete = { viewModel.deleteCustomAlbum(album) },
                                onResetCover = { viewModel.setAlbumCover(album, null) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrashBannerAlbumCard(
    count: Int,
    totalBytes: Long,
    quotaBytes: Long,
    latestEntity: com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity?,
    loadCoverBytes: suspend (com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity) -> ByteArray?,
    onClick: () -> Unit
) {
    val extended = LocalNizhalColors.current
    val context = LocalContext.current
    var coverBytes by remember(latestEntity?.id) { mutableStateOf<ByteArray?>(null) }
    val safeQuota = quotaBytes.coerceAtLeast(1L)
    val usageFraction = (totalBytes.toFloat() / safeQuota.toFloat()).coerceIn(0f, 1f)
    val nearFull = usageFraction >= 0.85f

    LaunchedEffect(latestEntity?.id) {
        coverBytes = if (latestEntity != null) loadCoverBytes(latestEntity) else null
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = extended.cardSurface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                val bytes = coverBytes
                if (bytes != null) {
                    AsyncImage(
                        model = coil.request.ImageRequest.Builder(context)
                            .data(bytes)
                            .diskCachePolicy(coil.request.CachePolicy.DISABLED)
                            .crossfade(true)
                            .build(),
                        contentDescription = stringResource(R.string.trash_title),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.trash_title),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (count > 0) {
                        stringResource(
                            R.string.trash_usage_quota_summary,
                            count,
                            totalBytes.formatFileSize(),
                            safeQuota.formatFileSize()
                        )
                    } else {
                        stringResource(R.string.trash_empty_subtitle)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (count > 0 && nearFull) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                if (count > 0) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { usageFraction },
                        color = if (nearFull) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun HiddenFilesBannerAlbumCard(album: Album, onClick: () -> Unit) {
    val extended = LocalNizhalColors.current
    val openAlbumLabel = stringResource(R.string.cd_open_album)
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .clickable(onClickLabel = openAlbumLabel, onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                if (album.coverUri != null) {
                    AsyncImage(
                        model = album.coverUri,
                        contentDescription = album.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.VisibilityOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.hidden_files_album),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(
                        R.string.album_stats_summary_compact,
                        album.mediaCount,
                        album.totalSizeBytes.formatFileSize()
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.Filled.VisibilityOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun AlbumCard(
    album: Album,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleHide: () -> Unit,
    onExclude: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onResetCover: () -> Unit
) {
    val extended = LocalNizhalColors.current
    val openAlbumLabel = stringResource(R.string.cd_open_album)
    var menuExpanded by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .clickable(onClickLabel = openAlbumLabel, onClick = onClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.1f)
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (album.coverUri != null) {
                    AsyncImage(
                        model = album.coverUri,
                        contentDescription = album.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.PhotoAlbum,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(48.dp)
                            .align(Alignment.Center)
                    )
                }

                if (album.isPinned) {
                    Icon(
                        imageVector = Icons.Filled.PushPin,
                        contentDescription = stringResource(R.string.cd_pinned_badge),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .size(18.dp)
                    )
                }

                Box(modifier = Modifier.align(Alignment.TopEnd)) {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.cd_more),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (album.isPinned) R.string.unpin_album else R.string.pin_album
                                    )
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onTogglePin()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(
                                        if (album.isHidden) R.string.unhide_album else R.string.hide_album
                                    )
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleHide()
                            }
                        )
                        if (album.hasCustomCover) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.clear_custom_cover)) },
                                onClick = {
                                    menuExpanded = false
                                    onResetCover()
                                }
                            )
                        }
                        if (album.isCustom) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.rename_album)) },
                                onClick = {
                                    menuExpanded = false
                                    onRename()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.delete_album)) },
                                onClick = {
                                    menuExpanded = false
                                    onDelete()
                                }
                            )
                        } else if (album.folderPath.isNotBlank()) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.exclude_folder)) },
                                onClick = {
                                    menuExpanded = false
                                    onExclude()
                                }
                            )
                        }
                    }
                }
            }

            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = album.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (album.totalSizeBytes > 0L) {
                        "${stringResource(R.string.album_media_count, album.mediaCount)} • ${album.totalSizeBytes.formatFileSize()}"
                    } else {
                        stringResource(R.string.album_media_count, album.mediaCount)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
