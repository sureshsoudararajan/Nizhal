package com.nizhal.gallery.feature.albums

import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.asString
import com.nizhal.gallery.core.ui.components.ConfirmDialog
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import java.io.File
import kotlinx.coroutines.flow.collectLatest

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrashScreen(onBack: () -> Unit, viewModel: TrashViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showEmptyConfirm by remember { mutableStateOf(false) }
    var showDeleteSelectedConfirm by remember { mutableStateOf(false) }
    var deleteSingleTarget by remember { mutableStateOf<RecentlyDeletedEntity?>(null) }
    var previewEntity by remember { mutableStateOf<RecentlyDeletedEntity?>(null) }

    val selectionActive = uiState.selectedIds.isNotEmpty()

    BackHandler(enabled = selectionActive) {
        viewModel.clearSelection()
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collectLatest { msg ->
            snackbarHostState.showSnackbar(msg.asString(context))
        }
    }

    if (showEmptyConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.trash_empty_confirm_title),
            message = stringResource(R.string.trash_empty_confirm_message, uiState.items.size),
            confirmLabel = stringResource(R.string.delete_forever_now),
            isDestructive = true,
            onConfirm = {
                showEmptyConfirm = false
                viewModel.emptyTrash()
            },
            onDismiss = { showEmptyConfirm = false }
        )
    }

    if (showDeleteSelectedConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.trash_delete_selected_title),
            message = stringResource(R.string.trash_delete_selected_message, uiState.selectedIds.size),
            confirmLabel = stringResource(R.string.delete_forever_now),
            isDestructive = true,
            onConfirm = {
                showDeleteSelectedConfirm = false
                viewModel.deleteSelectedForever()
            },
            onDismiss = { showDeleteSelectedConfirm = false }
        )
    }

    deleteSingleTarget?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.trash_delete_single_title),
            message = stringResource(R.string.trash_delete_single_message, target.displayName),
            confirmLabel = stringResource(R.string.delete_forever_now),
            isDestructive = true,
            onConfirm = {
                deleteSingleTarget = null
                previewEntity = null
                viewModel.permanentlyDelete(target)
            },
            onDismiss = { deleteSingleTarget = null }
        )
    }

    previewEntity?.let { target ->
        TrashPreviewDialog(
            entity = target,
            loadPreview = viewModel::loadPreviewContent,
            releaseTempFile = viewModel::releasePreviewTempFile,
            onRestore = {
                previewEntity = null
                viewModel.restoreItem(target)
            },
            onRequestDeleteForever = {
                deleteSingleTarget = target
            },
            onDismiss = { previewEntity = null }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (selectionActive) {
                NizhalTopBar(
                    title = stringResource(R.string.trash_selected_count, uiState.selectedIds.size),
                    onNavigateBack = viewModel::clearSelection,
                    actions = {
                        IconButton(onClick = viewModel::selectAllVisible) {
                            Icon(
                                imageVector = Icons.Filled.SelectAll,
                                contentDescription = stringResource(R.string.select_all)
                            )
                        }
                    }
                )
            } else {
                NizhalTopBar(
                    title = stringResource(R.string.trash_title),
                    onNavigateBack = onBack,
                    actions = {
                        if (uiState.items.isNotEmpty()) {
                            IconButton(onClick = viewModel::toggleViewMode) {
                                Icon(
                                    imageVector = if (uiState.isGridView) {
                                        Icons.AutoMirrored.Filled.ViewList
                                    } else {
                                        Icons.Filled.GridView
                                    },
                                    contentDescription = stringResource(
                                        if (uiState.isGridView) R.string.trash_view_list else R.string.trash_view_grid
                                    )
                                )
                            }
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (selectionActive) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 3.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        FilledTonalButton(
                            onClick = viewModel::restoreSelected,
                            enabled = !uiState.isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.RestoreFromTrash, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.restore))
                        }
                        FilledTonalButton(
                            onClick = { showDeleteSelectedConfirm = true },
                            enabled = !uiState.isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Filled.DeleteForever,
                                null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.delete_forever_now),
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        if (uiState.items.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.recently_deleted),
                subtitle = stringResource(R.string.trash_empty_subtitle),
                icon = Icons.Outlined.DeleteOutline,
                modifier = Modifier.padding(innerPadding)
            )
        } else if (uiState.isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "trash_summary") {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(bottom = 6.dp)
                    ) {
                        TrashSummaryBanner(
                            count = uiState.items.size,
                            totalBytes = uiState.totalBytes,
                            quotaBytes = uiState.quotaBytes,
                            isBusy = uiState.isBusy,
                            onEmptyClick = { showEmptyConfirm = true }
                        )
                        TrashFilterChipsRow(
                            selectedFilter = uiState.filter,
                            allCount = uiState.items.size,
                            photoCount = uiState.photoCount,
                            videoCount = uiState.videoCount,
                            onSelectFilter = viewModel::setFilter
                        )
                    }
                }
                if (uiState.filteredItems.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "trash_filter_empty") {
                        EmptyState(
                            title = stringResource(R.string.trash_empty_filter_title),
                            subtitle = stringResource(R.string.trash_empty_filter_subtitle),
                            icon = Icons.Outlined.DeleteOutline,
                            modifier = Modifier.padding(vertical = 32.dp)
                        )
                    }
                } else {
                    items(uiState.filteredItems, key = { it.id }) { entity ->
                        val isSelected = entity.id in uiState.selectedIds
                        TrashGridCell(
                            entity = entity,
                            loadThumbnail = viewModel::loadThumbnail,
                            selectionActive = selectionActive,
                            isSelected = isSelected,
                            showBadges = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .then(
                                    if (isSelected) {
                                        Modifier.border(
                                            width = 2.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (selectionActive) {
                                            viewModel.toggleSelect(entity.id)
                                        } else {
                                            previewEntity = entity
                                        }
                                    },
                                    onLongClick = { viewModel.toggleSelect(entity.id) }
                                )
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                item(key = "trash_summary_list") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TrashSummaryBanner(
                            count = uiState.items.size,
                            totalBytes = uiState.totalBytes,
                            quotaBytes = uiState.quotaBytes,
                            isBusy = uiState.isBusy,
                            onEmptyClick = { showEmptyConfirm = true }
                        )
                        TrashFilterChipsRow(
                            selectedFilter = uiState.filter,
                            allCount = uiState.items.size,
                            photoCount = uiState.photoCount,
                            videoCount = uiState.videoCount,
                            onSelectFilter = viewModel::setFilter
                        )
                    }
                }
                if (uiState.filteredItems.isEmpty()) {
                    item(key = "trash_filter_empty_list") {
                        EmptyState(
                            title = stringResource(R.string.trash_empty_filter_title),
                            subtitle = stringResource(R.string.trash_empty_filter_subtitle),
                            icon = Icons.Outlined.DeleteOutline,
                            modifier = Modifier.padding(vertical = 32.dp)
                        )
                    }
                } else {
                    items(uiState.filteredItems, key = { it.id }) { entity ->
                        val isSelected = entity.id in uiState.selectedIds
                        val daysLeft = computeTrashDaysRemaining(entity.deletedAt)
                        val daysLabel = if (daysLeft <= 0) {
                            stringResource(R.string.trash_expires_today)
                        } else {
                            stringResource(R.string.trash_days_left, daysLeft)
                        }
                        val typeLabel = stringResource(
                            if (entity.isVideo) R.string.trash_type_video else R.string.trash_type_photo
                        )
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                } else {
                                    extended.cardSurface
                                },
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (selectionActive) {
                                            viewModel.toggleSelect(entity.id)
                                        } else {
                                            previewEntity = entity
                                        }
                                    },
                                    onLongClick = { viewModel.toggleSelect(entity.id) }
                                )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(10.dp)
                            ) {
                                TrashGridCell(
                                    entity = entity,
                                    loadThumbnail = viewModel::loadThumbnail,
                                    selectionActive = false,
                                    isSelected = false,
                                    showBadges = false,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entity.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${entity.sizeBytes.formatFileSize()} • $typeLabel • $daysLabel",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (daysLeft <= 3) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                                if (selectionActive) {
                                    Icon(
                                        imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                                        contentDescription = null,
                                        tint = if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    )
                                } else {
                                    IconButton(
                                        onClick = { viewModel.restoreItem(entity) },
                                        enabled = !uiState.isBusy
                                    ) {
                                        Icon(
                                            Icons.Filled.RestoreFromTrash,
                                            contentDescription = stringResource(R.string.restore)
                                        )
                                    }
                                    IconButton(
                                        onClick = { deleteSingleTarget = entity },
                                        enabled = !uiState.isBusy
                                    ) {
                                        Icon(
                                            Icons.Filled.DeleteForever,
                                            contentDescription = stringResource(R.string.delete_forever_now),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrashFilterChipsRow(
    selectedFilter: TrashFilter,
    allCount: Int,
    photoCount: Int,
    videoCount: Int,
    onSelectFilter: (TrashFilter) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
    ) {
        FilterChip(
            selected = selectedFilter == TrashFilter.ALL,
            onClick = { onSelectFilter(TrashFilter.ALL) },
            label = { Text(stringResource(R.string.trash_filter_all, allCount)) }
        )
        FilterChip(
            selected = selectedFilter == TrashFilter.PHOTOS,
            onClick = { onSelectFilter(TrashFilter.PHOTOS) },
            label = { Text(stringResource(R.string.trash_filter_photos, photoCount)) }
        )
        FilterChip(
            selected = selectedFilter == TrashFilter.VIDEOS,
            onClick = { onSelectFilter(TrashFilter.VIDEOS) },
            label = { Text(stringResource(R.string.trash_filter_videos, videoCount)) }
        )
    }
}

@Composable
private fun TrashSummaryBanner(
    count: Int,
    totalBytes: Long,
    quotaBytes: Long,
    isBusy: Boolean,
    onEmptyClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = LocalNizhalColors.current
    val safeQuota = quotaBytes.coerceAtLeast(1L)
    val usageFraction = (totalBytes.toFloat() / safeQuota.toFloat()).coerceIn(0f, 1f)
    val nearFull = usageFraction >= 0.85f
    Surface(
        color = extended.cardSurface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            R.string.trash_usage_quota_summary,
                            count,
                            totalBytes.formatFileSize(),
                            safeQuota.formatFileSize()
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (nearFull) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { usageFraction },
                        color = if (nearFull) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }
                TextButton(
                    onClick = onEmptyClick,
                    enabled = !isBusy
                ) {
                    Text(
                        text = stringResource(R.string.trash_empty_action),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = stringResource(R.string.trash_retention_banner),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun TrashGridCell(
    entity: RecentlyDeletedEntity,
    loadThumbnail: suspend (RecentlyDeletedEntity) -> ByteArray?,
    selectionActive: Boolean,
    isSelected: Boolean,
    showBadges: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var thumbBytes by remember(entity.id) { mutableStateOf<ByteArray?>(null) }

    LaunchedEffect(entity.id) {
        thumbBytes = loadThumbnail(entity)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        val bytes = thumbBytes
        if (bytes != null) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(bytes)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .crossfade(true)
                    .build(),
                contentDescription = entity.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = if (entity.isVideo) Icons.Filled.Videocam else Icons.Filled.Image,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
            )
        }

        if (entity.isVideo && !selectionActive && showBadges) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f))
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (showBadges) {
            val daysLeft = computeTrashDaysRemaining(entity.deletedAt)
            val badgeText = if (daysLeft <= 0) "0d" else "${daysLeft}d"
            val badgeBg = if (daysLeft <= 3) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.88f)
            } else {
                Color.Black.copy(alpha = 0.62f)
            }
            Surface(
                color = badgeBg,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
            ) {
                Text(
                    text = badgeText,
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }

            if (selectionActive) {
                Icon(
                    imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                    contentDescription = null,
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) Color.White else Color.Black.copy(alpha = 0.35f))
                )
            }
        }
    }
}

@Composable
private fun TrashPreviewDialog(
    entity: RecentlyDeletedEntity,
    loadPreview: suspend (RecentlyDeletedEntity) -> TrashPreviewContent,
    releaseTempFile: (File) -> Unit,
    onRestore: () -> Unit,
    onRequestDeleteForever: () -> Unit,
    onDismiss: () -> Unit
) {
    var content by remember(entity.id) { mutableStateOf<TrashPreviewContent>(TrashPreviewContent.Loading) }
    val daysLeft = computeTrashDaysRemaining(entity.deletedAt)
    val daysText = if (daysLeft <= 0) {
        stringResource(R.string.trash_expires_today)
    } else {
        stringResource(R.string.trash_days_left, daysLeft)
    }

    LaunchedEffect(entity.id) {
        content = loadPreview(entity)
    }

    DisposableEffect(content) {
        val current = content
        onDispose {
            if (current is TrashPreviewContent.Video) {
                releaseTempFile(current.tempFile)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            when (val state = content) {
                TrashPreviewContent.Loading -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        CircularProgressIndicator(color = Color.White)
                        Text(
                            text = stringResource(R.string.trash_preview_loading),
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                is TrashPreviewContent.Unavailable -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.trash_preview_unavailable),
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium
                        )
                        state.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                            Text(
                                text = reason,
                                color = Color.White.copy(alpha = 0.78f),
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
                is TrashPreviewContent.Photo -> {
                    var scale by remember(entity.id) { mutableFloatStateOf(1f) }
                    var offset by remember(entity.id) { mutableStateOf(Offset.Zero) }
                    val img = remember(state.bitmap) { state.bitmap.asImageBitmap() }
                    Image(
                        bitmap = img,
                        contentDescription = entity.displayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(entity.id) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                    scale = nextScale
                                    offset = if (nextScale > 1f) offset + pan else Offset.Zero
                                }
                            }
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            )
                    )
                }
                is TrashPreviewContent.Video -> {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                val controller = MediaController(ctx)
                                controller.setAnchorView(this)
                                setMediaController(controller)
                                setVideoPath(state.tempFile.absolutePath)
                                setOnPreparedListener { mp ->
                                    mp.isLooping = true
                                    start()
                                }
                            }
                        },
                        onRelease = { view ->
                            runCatching { view.stopPlayback() }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .align(Alignment.Center)
                    )
                }
            }

            // Top overlay bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 8.dp, vertical = 10.dp)
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.close),
                        tint = Color.White
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entity.displayName,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${entity.sizeBytes.formatFileSize()} • $daysText",
                        color = Color.White.copy(alpha = 0.78f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            // Bottom Restore / Delete actions
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                FilledTonalButton(onClick = onRestore) {
                    Icon(Icons.Filled.RestoreFromTrash, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.restore))
                }
                FilledTonalButton(onClick = onRequestDeleteForever) {
                    Icon(
                        Icons.Filled.DeleteForever,
                        null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.delete_forever_now), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
