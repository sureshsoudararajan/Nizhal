package com.nizhal.gallery.feature.home

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PushPin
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import coil.compose.AsyncImage
import com.nizhal.gallery.core.common.LayoutType
import com.nizhal.gallery.core.common.TimelineGrouping
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.common.formatTimestamp
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.asString
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.LoadingState
import com.nizhal.gallery.core.ui.components.MediaThumbnail
import com.nizhal.gallery.core.ui.components.MobileDataDownloadConfirmDialog
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.components.PermissionRequestView
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    hasStoragePermission: Boolean,
    isLimitedMediaAccess: Boolean,
    onRequestPermission: () -> Unit,
    onOpenMedia: (Long) -> Unit,
    onNavigateToMlModels: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pagedItems = viewModel.pagedTimeline.collectAsLazyPagingItems()
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showGroupingMenu by remember { mutableStateOf(false) }
    var renameInitialName by remember { mutableStateOf<String?>(null) }
    var wasStorageGranted by rememberSaveable { mutableStateOf(hasStoragePermission) }
    var isUserRefreshing by remember { mutableStateOf(false) }
    var sawRefreshLoading by remember { mutableStateOf(false) }

    val deleteConfirmLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.onDeleteConfirmedBySystem()
        } else {
            viewModel.onSystemConfirmCancelled()
        }
    }

    LaunchedEffect(hasStoragePermission) {
        if (hasStoragePermission && !wasStorageGranted) {
            viewModel.refresh()
        }
        wasStorageGranted = hasStoragePermission
    }

    LaunchedEffect(isUserRefreshing, pagedItems.loadState.refresh) {
        if (!isUserRefreshing) return@LaunchedEffect
        if (pagedItems.loadState.refresh is LoadState.Loading) {
            sawRefreshLoading = true
        } else if (sawRefreshLoading) {
            isUserRefreshing = false
            sawRefreshLoading = false
        } else {
            delay(600L)
            isUserRefreshing = false
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collectLatest { event ->
            when (event) {
                is HomeEvent.LaunchIntentSender -> {
                    deleteConfirmLauncher.launch(
                        IntentSenderRequest.Builder(event.intentSender).build()
                    )
                }
                is HomeEvent.ShareUris -> {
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
                is HomeEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(event.message.asString(context))
                }
                is HomeEvent.ShowRenameDialog -> {
                    renameInitialName = event.initialName
                }
            }
        }
    }

    renameInitialName?.let { currentName ->
        com.nizhal.gallery.core.ui.components.RenameMediaDialog(
            initialName = currentName,
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            onConfirm = { newName ->
                renameInitialName = null
                viewModel.renameSelected(newName)
            },
            onDismiss = { renameInitialName = null }
        )
    }

    if (showDeleteConfirm) {
        com.nizhal.gallery.core.ui.components.DeleteChoiceDialog(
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

    uiState.pendingMobileConfirmSpec?.let { spec ->
        MobileDataDownloadConfirmDialog(
            itemName = spec.displayName,
            sizeBytes = spec.sizeBytes,
            onConfirm = viewModel::confirmMobileDataClassifierDownload,
            onDismiss = viewModel::dismissMobileDataConfirm
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NizhalTopBar(
                title = stringResource(R.string.app_display_name),
                selectionCount = uiState.selectedIds.size,
                onClearSelection = viewModel::clearSelection,
                actions = {
                    if (uiState.inSelectionMode) {
                        IconButton(onClick = viewModel::selectAll) {
                            Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.select_all))
                        }
                    } else {
                        IconButton(onClick = { viewModel.toggleSearch(!uiState.isSearchActive) }) {
                            Icon(
                                imageVector = if (uiState.isSearchActive) Icons.Filled.Close else Icons.Filled.Search,
                                contentDescription = stringResource(R.string.search_media)
                            )
                        }
                        Box {
                            IconButton(onClick = { showGroupingMenu = true }) {
                                Icon(
                                    imageVector = Icons.Filled.CalendarToday,
                                    contentDescription = when (uiState.preferences.timelineGrouping) {
                                        TimelineGrouping.DAY -> stringResource(R.string.timeline_day)
                                        TimelineGrouping.MONTH -> stringResource(R.string.timeline_month)
                                        TimelineGrouping.YEAR -> stringResource(R.string.timeline_year)
                                    }
                                )
                            }
                            DropdownMenu(
                                expanded = showGroupingMenu,
                                onDismissRequest = { showGroupingMenu = false },
                                containerColor = if (extended.isAmoled) {
                                    extended.cardSurface
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                }
                            ) {
                                listOf(
                                    TimelineGrouping.DAY to R.string.timeline_day,
                                    TimelineGrouping.MONTH to R.string.timeline_month,
                                    TimelineGrouping.YEAR to R.string.timeline_year
                                ).forEach { (grouping, labelRes) ->
                                    val isCurrent = uiState.preferences.timelineGrouping == grouping
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(labelRes),
                                                color = if (isCurrent) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                }
                                            )
                                        },
                                        trailingIcon = if (isCurrent) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Filled.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        onClick = {
                                            viewModel.setTimelineGrouping(grouping)
                                            showGroupingMenu = false
                                        }
                                    )
                                }
                            }
                        }
                        IconButton(onClick = viewModel::toggleLayoutType) {
                            Icon(
                                imageVector = if (uiState.preferences.layoutType == LayoutType.GRID) {
                                    Icons.AutoMirrored.Filled.ViewList
                                } else {
                                    Icons.Filled.GridView
                                },
                                contentDescription = if (uiState.preferences.layoutType == LayoutType.GRID) {
                                    stringResource(R.string.layout_list)
                                } else {
                                    stringResource(R.string.layout_grid)
                                }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (uiState.inSelectionMode) {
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
                            onClick = viewModel::moveSelectedToVault,
                            enabled = uiState.processingMessage == null
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.move_to_vault))
                        }
                        FilledTonalButton(onClick = viewModel::toggleFavoriteSelected) {
                            Icon(
                                imageVector = if (uiState.allSelectedFavorites) {
                                    Icons.Filled.FavoriteBorder
                                } else {
                                    Icons.Filled.Favorite
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(
                                    if (uiState.allSelectedFavorites) R.string.unfavorite else R.string.favorite
                                )
                            )
                        }
                        FilledTonalButton(onClick = viewModel::togglePinSelected) {
                            Icon(
                                imageVector = if (uiState.allSelectedPinned) {
                                    Icons.Outlined.PushPin
                                } else {
                                    Icons.Filled.PushPin
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(
                                    if (uiState.allSelectedPinned) R.string.unpin else R.string.pin
                                )
                            )
                        }
                        FilledTonalButton(onClick = viewModel::hideSelected) {
                            Icon(Icons.Filled.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.hide_album))
                        }
                        if (uiState.selectedIds.size == 1) {
                            FilledTonalButton(onClick = viewModel::requestRenameSelected) {
                                Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.rename))
                            }
                        }
                        FilledTonalButton(onClick = viewModel::shareSelected) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.share))
                        }
                        FilledTonalButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        if (!hasStoragePermission) {
            PermissionRequestView(
                onGrantPermission = onRequestPermission,
                modifier = Modifier.padding(innerPadding)
            )
            return@Scaffold
        }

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

            if (isLimitedMediaAccess) {
                Surface(
                    color = extended.cardSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.limited_access_banner),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onRequestPermission) {
                            Text(stringResource(R.string.manage_limited_access))
                        }
                    }
                }
            }

            AnimatedVisibility(visible = uiState.isSearchActive) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = viewModel::updateSearchQuery,
                        placeholder = { Text(stringResource(R.string.search_hint)) },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close))
                                }
                            }
                        },
                        shape = RoundedCornerShape(28.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 2.dp)
                    ) {
                        val scopeChips = listOf(
                            SearchScope.ALL to stringResource(R.string.search_scope_all),
                            SearchScope.NAME to stringResource(R.string.search_scope_name),
                            SearchScope.OCR to stringResource(R.string.search_scope_ocr),
                            SearchScope.ML to stringResource(R.string.search_scope_ml)
                        )
                        scopeChips.forEach { (scope, label) ->
                            FilterChip(
                                selected = uiState.searchScope == scope,
                                onClick = { viewModel.setSearchScope(scope) },
                                label = { Text(label) }
                            )
                        }
                    }
                    val showModelSuggestions = (uiState.searchScope == SearchScope.ALL || uiState.searchScope == SearchScope.ML) &&
                        uiState.recommendedSearchCategories.isNotEmpty()
                    if (showModelSuggestions) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 2.dp)
                        ) {
                            uiState.recommendedSearchCategories.forEach { categoryKey ->
                                AssistChip(
                                    onClick = { viewModel.updateSearchQuery(categoryKey) },
                                    label = { Text(stringResource(smartSearchCategoryLabelRes(categoryKey))) }
                                )
                            }
                        }
                    }
                    if (uiState.isClassifierModelMissing) {
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.smart_search_install_prompt),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { viewModel.installClassifierModel() }) {
                                    Icon(Icons.Filled.Download, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.ml_install_model_action))
                                }
                                TextButton(onClick = onNavigateToMlModels) {
                                    Text(stringResource(R.string.ml_models_title))
                                }
                            }
                        }
                    }
                    if (uiState.smartSearchMatches.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.smart_search_matches_title),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(uiState.smartSearchMatches, key = { "smart_${it.id}" }) { match ->
                                    Box(modifier = Modifier.size(88.dp)) {
                                        MediaThumbnail(
                                            uri = match.uri,
                                            contentDescription = match.name,
                                            isVideo = match.isVideo,
                                            durationMs = match.duration,
                                            isFavorite = match.isFavorite,
                                            isPinned = match.isPinned,
                                            isSelected = false,
                                            inSelectionMode = false,
                                            showOverlayInfo = uiState.preferences.showMediaOverlayInfo,
                                            decodeSizePx = 256,
                                            onClick = { onOpenMedia(match.id) },
                                            onLongClick = { onOpenMedia(match.id) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Filter Chips Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val filterChips = listOf(
                    MediaFilter.ALL to stringResource(R.string.all_media),
                    MediaFilter.PHOTOS to stringResource(R.string.all_photos),
                    MediaFilter.VIDEOS to stringResource(R.string.all_videos),
                    MediaFilter.FAVORITES to stringResource(R.string.favorites),
                    MediaFilter.PINNED to stringResource(R.string.pinned),
                    MediaFilter.RECENTLY_ADDED to stringResource(R.string.recently_added),
                    MediaFilter.RECENTLY_VIEWED to stringResource(R.string.recently_viewed)
                )
                filterChips.forEach { (filter, label) ->
                    FilterChip(
                        selected = uiState.activeFilter == filter,
                        onClick = { viewModel.setFilter(filter) },
                        label = { Text(label) }
                    )
                }
            }

            val isInitialLoading = pagedItems.loadState.refresh is LoadState.Loading && pagedItems.itemCount == 0
            when {
                isInitialLoading -> LoadingState()
                pagedItems.itemCount == 0 && uiState.smartSearchMatches.isEmpty() -> {
                    EmptyState(
                        title = if (uiState.searchQuery.isNotBlank()) {
                            stringResource(R.string.no_search_results)
                        } else {
                            stringResource(R.string.no_media_title)
                        },
                        subtitle = stringResource(R.string.no_media_subtitle),
                        icon = Icons.Outlined.PhotoLibrary
                    )
                }
                else -> {
                    PullToRefreshBox(
                        isRefreshing = isUserRefreshing,
                        onRefresh = {
                            sawRefreshLoading = false
                            isUserRefreshing = true
                            viewModel.refresh()
                            pagedItems.refresh()
                        },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (uiState.preferences.layoutType == LayoutType.GRID) {
                            MediaGridContent(
                                pagedItems = pagedItems,
                                uiState = uiState,
                                onOpenMedia = onOpenMedia,
                                onToggleSelect = viewModel::toggleSelect
                            )
                        } else {
                            MediaListContent(
                                pagedItems = pagedItems,
                                uiState = uiState,
                                onOpenMedia = onOpenMedia,
                                onToggleSelect = viewModel::toggleSelect
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaGridContent(
    pagedItems: LazyPagingItems<HomeTimelineItem>,
    uiState: HomeUiState,
    onOpenMedia: (Long) -> Unit,
    onToggleSelect: (MediaItem) -> Unit
) {
    val gridState = rememberLazyGridState()
    val baseColumns = uiState.preferences.gridColumns.coerceIn(2, 6)
    val (columns, thumbSpacing, decodePx) = when (uiState.preferences.thumbnailSize.dpSize) {
        88 -> Triple((baseColumns + 2).coerceIn(3, 6), 2.dp, 256)
        160 -> Triple((baseColumns - 1).coerceIn(1, 4), 6.dp, 512)
        else -> Triple(baseColumns, 4.dp, 384)
    }

    // Track current visible date group in O(1) via LazyPagingItems.peek for fast-scroll indicator
    val visibleDateLabel by remember {
        derivedStateOf {
            val count = pagedItems.itemCount
            if (count == 0) return@derivedStateOf ""
            val idx = gridState.firstVisibleItemIndex.coerceIn(0, count - 1)
            when (val entry = pagedItems.peek(idx)) {
                is HomeTimelineItem.Header -> entry.dateLabel
                is HomeTimelineItem.Media -> entry.dateLabel
                null -> ""
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(columns),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(thumbSpacing),
            verticalArrangement = Arrangement.spacedBy(thumbSpacing),
            modifier = Modifier.fillMaxSize()
        ) {
            items(
                count = pagedItems.itemCount,
                key = pagedItems.itemKey { it.stableKey },
                contentType = pagedItems.itemContentType { item ->
                    when (item) {
                        is HomeTimelineItem.Header -> "header"
                        is HomeTimelineItem.Media -> "media"
                    }
                },
                span = { index ->
                    when (pagedItems.peek(index)) {
                        is HomeTimelineItem.Header, null -> GridItemSpan(maxLineSpan)
                        is HomeTimelineItem.Media -> GridItemSpan(1)
                    }
                }
            ) { index ->
                when (val entry = pagedItems[index]) {
                    is HomeTimelineItem.Header -> {
                        Text(
                            text = entry.dateLabel,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier
                                .padding(horizontal = 6.dp, vertical = 10.dp)
                                .semantics { heading() }
                        )
                    }
                    is HomeTimelineItem.Media -> {
                        val item = entry.item
                        val isSelected = item.id in uiState.selectedIds
                        MediaThumbnail(
                            uri = item.uri,
                            contentDescription = item.name,
                            isVideo = item.isVideo,
                            durationMs = item.duration,
                            isFavorite = item.isFavorite,
                            isPinned = item.isPinned,
                            isSelected = isSelected,
                            inSelectionMode = uiState.inSelectionMode,
                            showOverlayInfo = uiState.preferences.showMediaOverlayInfo,
                            decodeSizePx = decodePx,
                            onClick = {
                                if (uiState.inSelectionMode) {
                                    onToggleSelect(item)
                                } else {
                                    onOpenMedia(item.id)
                                }
                            },
                            onLongClick = { onToggleSelect(item) }
                        )
                    }
                    null -> Unit
                }
            }
        }

        if (gridState.isScrollInProgress && visibleDateLabel.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(16.dp),
                tonalElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
            ) {
                Text(
                    text = visibleDateLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun MediaListContent(
    pagedItems: LazyPagingItems<HomeTimelineItem>,
    uiState: HomeUiState,
    onOpenMedia: (Long) -> Unit,
    onToggleSelect: (MediaItem) -> Unit
) {
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val listThumbSize = when (uiState.preferences.thumbnailSize.dpSize) {
        88 -> 44.dp
        160 -> 80.dp
        else -> 56.dp
    }
    LazyColumn(
        contentPadding = PaddingValues(vertical = 8.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(
            count = pagedItems.itemCount,
            key = pagedItems.itemKey { it.stableKey },
            contentType = pagedItems.itemContentType { item ->
                when (item) {
                    is HomeTimelineItem.Header -> "header"
                    is HomeTimelineItem.Media -> "media"
                }
            }
        ) { index ->
            when (val entry = pagedItems[index]) {
                is HomeTimelineItem.Header -> {
                    Text(
                        text = entry.dateLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .semantics { heading() }
                    )
                }
                is HomeTimelineItem.Media -> {
                    val item = entry.item
                    val selected = item.id in uiState.selectedIds
                    val selectedState = stringResource(R.string.state_selected)
                    val notSelectedState = stringResource(R.string.state_not_selected)
                    val clickLabel = stringResource(
                        if (uiState.inSelectionMode) R.string.cd_toggle_selection else R.string.cd_open_media
                    )
                    val selectLabel = stringResource(R.string.cd_select_item)
                    ListItem(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) {
                                if (uiState.inSelectionMode || selected) {
                                    stateDescription = if (selected) selectedState else notSelectedState
                                }
                            }
                            .combinedClickable(
                                onClickLabel = clickLabel,
                                onLongClickLabel = selectLabel,
                                onClick = {
                                    if (uiState.inSelectionMode) {
                                        onToggleSelect(item)
                                    } else {
                                        onOpenMedia(item.id)
                                    }
                                },
                                onLongClick = { onToggleSelect(item) }
                            ),
                        colors = ListItemDefaults.colors(
                            containerColor = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            } else if (extended.isAmoled) {
                                MaterialTheme.colorScheme.background
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        ),
                        leadingContent = {
                            AsyncImage(
                                model = item.uri,
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(listThumbSize)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(extended.cardSurface)
                            )
                        },
                        headlineContent = {
                            Text(
                                text = item.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        supportingContent = {
                            Text(
                                text = "${item.size.formatFileSize()} • ${
                                    item.effectiveTimestampMillis.formatTimestamp(
                                        context,
                                        uiState.preferences.dateFormat,
                                        uiState.preferences.timeFormat
                                    )
                                }",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        trailingContent = {
                            if (item.isFavorite) {
                                Icon(
                                    imageVector = Icons.Filled.Favorite,
                                    contentDescription = stringResource(R.string.cd_favorite_badge),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    )
                }
                null -> Unit
            }
        }
    }
}

private fun smartSearchCategoryLabelRes(category: String): Int = when (category) {
    "beach" -> R.string.smart_cat_beach
    "food" -> R.string.smart_cat_food
    "nature" -> R.string.smart_cat_nature
    "animal" -> R.string.smart_cat_animal
    "vehicle" -> R.string.smart_cat_vehicle
    "document" -> R.string.smart_cat_document
    "building" -> R.string.smart_cat_building
    "tech" -> R.string.smart_cat_tech
    else -> R.string.smart_hub_groups_section
}
