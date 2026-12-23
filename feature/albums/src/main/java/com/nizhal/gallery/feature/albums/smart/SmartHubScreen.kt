package com.nizhal.gallery.feature.albums.smart

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.nizhal.gallery.core.media.ml.PersonGroupUi
import com.nizhal.gallery.core.media.ml.SmartCategorySummary
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.MobileDataDownloadConfirmDialog
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import java.io.File

@Composable
fun SmartHubScreen(
    onOpenMedia: (Long) -> Unit,
    onNavigateToPeople: () -> Unit,
    onNavigateToDuplicates: () -> Unit,
    onNavigateToSmartReview: () -> Unit,
    onNavigateToSmartFeatures: () -> Unit,
    onNavigateToMlModels: () -> Unit,
    viewModel: SmartHubViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val extended = LocalNizhalColors.current
    val activeCategory = uiState.activeCategory

    BackHandler(enabled = activeCategory != null) {
        viewModel.closeCategory()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            NizhalTopBar(
                title = if (activeCategory != null) {
                    stringResource(smartCategoryLabelRes(activeCategory))
                } else {
                    stringResource(R.string.smart_hub_title)
                },
                onNavigateBack = if (activeCategory != null) viewModel::closeCategory else null,
                actions = {
                    if (activeCategory == null) {
                        IconButton(onClick = onNavigateToMlModels) {
                            Icon(
                                imageVector = Icons.Filled.Memory,
                                contentDescription = stringResource(R.string.ml_models_title)
                            )
                        }
                        IconButton(onClick = onNavigateToSmartFeatures) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = stringResource(R.string.smart_features_title)
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (activeCategory != null) {
            if (uiState.activeCategoryPhotos.isEmpty()) {
                EmptyState(
                    icon = smartCategoryIcon(activeCategory),
                    title = stringResource(smartCategoryLabelRes(activeCategory)),
                    subtitle = stringResource(R.string.smart_hub_category_empty),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(16.dp)
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    items(uiState.activeCategoryPhotos, key = { it.id }) { item ->
                        AsyncImage(
                            model = item.uri,
                            contentDescription = item.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onOpenMedia(item.id) }
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                item {
                    SmartIndexingStatusCard(
                        uiState = uiState,
                        cardSurface = extended.cardSurface,
                        onIndexNow = viewModel::startIndexingNow,
                        onPause = viewModel::pauseIndexing,
                        onResume = viewModel::resumeIndexing,
                        onInstallMissing = viewModel::installNextMissingModel,
                        onManageModels = onNavigateToMlModels
                    )
                }

                item {
                    SmartSectionHeader(
                        title = stringResource(R.string.smart_people_title),
                        actionLabel = stringResource(R.string.smart_hub_see_all),
                        onAction = onNavigateToPeople
                    )
                    Spacer(Modifier.height(8.dp))
                    if (uiState.peopleGroups.isEmpty()) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onNavigateToPeople)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Face,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(32.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = stringResource(R.string.smart_people_empty),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    } else {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(uiState.peopleGroups.take(12), key = { it.clusterId }) { person ->
                                SmartPersonAvatarTile(person = person, onClick = onNavigateToPeople)
                            }
                        }
                    }
                }

                item {
                    SmartSectionHeader(
                        title = stringResource(R.string.smart_hub_groups_section),
                        actionLabel = null,
                        onAction = null
                    )
                    Spacer(Modifier.height(8.dp))
                    if (uiState.categories.isEmpty()) {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.smart_hub_groups_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            uiState.categories.chunked(2).forEach { pair ->
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    pair.forEach { summary ->
                                        SmartCategoryCard(
                                            summary = summary,
                                            coverUri = summary.coverMediaId?.let { uiState.coverUrisByMediaId[it] },
                                            cardSurface = extended.cardSurface,
                                            onClick = { viewModel.openCategory(summary.category) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (pair.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    SmartSectionHeader(
                        title = stringResource(R.string.smart_collections_title),
                        actionLabel = null,
                        onAction = null
                    )
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SmartToolRowCard(
                            icon = Icons.Filled.AutoAwesomeMotion,
                            title = stringResource(R.string.smart_duplicates_title),
                            subtitle = stringResource(R.string.smart_hub_duplicates_subtitle),
                            cardSurface = extended.cardSurface,
                            onClick = onNavigateToDuplicates
                        )
                        SmartToolRowCard(
                            icon = Icons.Filled.Description,
                            title = stringResource(R.string.smart_review_tab_docs),
                            subtitle = stringResource(R.string.smart_hub_count_items, uiState.documentCount),
                            cardSurface = extended.cardSurface,
                            onClick = onNavigateToSmartReview
                        )
                        SmartToolRowCard(
                            icon = Icons.Filled.BlurOn,
                            title = stringResource(R.string.smart_review_tab_blur),
                            subtitle = stringResource(R.string.smart_hub_count_items, uiState.blurryCount),
                            cardSurface = extended.cardSurface,
                            onClick = onNavigateToSmartReview
                        )
                    }
                }
            }
        }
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
private fun SmartIndexingStatusCard(
    uiState: SmartHubUiState,
    cardSurface: Color,
    onIndexNow: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onInstallMissing: () -> Unit,
    onManageModels: () -> Unit
) {
    val prog = uiState.indexingProgress
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = cardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = stringResource(R.string.ml_indexing_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            val summary = when {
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
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (prog.isRunning && prog.totalCount > 0) {
                LinearProgressIndicator(
                    progress = { (prog.processedCount.toFloat() / prog.totalCount.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (uiState.missingModels.isNotEmpty()) {
                Text(
                    text = stringResource(
                        R.string.ml_model_missing_banner,
                        uiState.missingModels.joinToString(", ") { it.displayName }
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                when {
                    prog.isRunning -> FilledTonalButton(onClick = onPause) {
                        Icon(Icons.Filled.Pause, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.ml_action_pause))
                    }
                    prog.isPaused -> FilledTonalButton(onClick = onResume) {
                        Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.ml_action_resume))
                    }
                    else -> FilledTonalButton(onClick = onIndexNow) {
                        Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.ml_action_index_now))
                    }
                }
                if (uiState.missingModels.isNotEmpty()) {
                    OutlinedButton(onClick = onInstallMissing) {
                        Icon(Icons.Filled.Download, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.ml_install_model_action))
                    }
                } else {
                    OutlinedButton(onClick = onManageModels) {
                        Icon(Icons.Filled.Memory, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.ml_manage_models))
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartSectionHeader(title: String, actionLabel: String?, onAction: (() -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun SmartPersonAvatarTile(person: PersonGroupUi, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(76.dp)
            .clickable(onClick = onClick)
    ) {
        val thumbFile = person.thumbnailPath?.let(::File)?.takeIf { it.isFile }
        if (thumbFile != null) {
            AsyncImage(
                model = thumbFile,
                contentDescription = person.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
            )
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Icon(Icons.Filled.Face, contentDescription = null, modifier = Modifier.size(30.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = person.name,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = stringResource(R.string.smart_people_face_count, person.faceCount),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun SmartCategoryCard(
    summary: SmartCategorySummary,
    coverUri: String?,
    cardSurface: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cardSurface),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
            ) {
                if (coverUri != null) {
                    AsyncImage(
                        model = Uri.parse(coverUri),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = smartCategoryIcon(summary.category),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(smartCategoryLabelRes(summary.category)),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.smart_hub_count_items, summary.count),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SmartToolRowCard(icon: ImageVector, title: String, subtitle: String, cardSurface: Color, onClick: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cardSurface),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun smartCategoryIcon(category: String): ImageVector = when (category) {
    "beach" -> Icons.Filled.BeachAccess
    "food" -> Icons.Filled.Restaurant
    "nature" -> Icons.Filled.Landscape
    "animal" -> Icons.Filled.Pets
    "vehicle" -> Icons.Filled.DirectionsCar
    "document" -> Icons.Filled.Description
    "building" -> Icons.Filled.LocationCity
    "tech" -> Icons.Filled.Computer
    else -> Icons.Filled.Memory
}

private fun smartCategoryLabelRes(category: String): Int = when (category) {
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
