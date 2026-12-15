package com.nizhal.gallery.feature.albums.smart

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.nizhal.gallery.core.media.ml.PersonFaceUi
import com.nizhal.gallery.core.media.ml.PersonGroupUi
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.MobileDataDownloadConfirmDialog
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import java.io.File

@Composable
fun PeopleScreen(
    onBack: () -> Unit,
    onOpenMedia: (Long) -> Unit,
    onManageModels: () -> Unit,
    viewModel: PeopleViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val extended = LocalNizhalColors.current

    var renameTarget by remember { mutableStateOf<PersonGroupUi?>(null) }
    var renameText by remember { mutableStateOf("") }
    var showMergeDialog by remember { mutableStateOf(false) }
    var mergeNameText by remember { mutableStateOf("") }
    var showSplitNameDialog by remember { mutableStateOf(false) }
    var splitNameText by remember { mutableStateOf("") }

    BackHandler(enabled = uiState.activeClusterForPhotos != null || uiState.splitTargetCluster != null) {
        when {
            uiState.splitTargetCluster != null -> viewModel.cancelSplit()
            uiState.activeClusterForPhotos != null -> viewModel.closePersonPhotos()
        }
    }

    val topTitle = when {
        uiState.splitTargetCluster != null -> stringResource(R.string.smart_people_split)
        uiState.activeClusterForPhotos != null -> stringResource(
            R.string.smart_people_photos_title,
            uiState.activeClusterForPhotos?.name.orEmpty()
        )
        else -> stringResource(R.string.smart_people_title)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            NizhalTopBar(
                title = topTitle,
                onNavigateBack = {
                    when {
                        uiState.splitTargetCluster != null -> viewModel.cancelSplit()
                        uiState.activeClusterForPhotos != null -> viewModel.closePersonPhotos()
                        else -> onBack()
                    }
                },
                actions = {
                    if (uiState.activeClusterForPhotos == null && uiState.splitTargetCluster == null) {
                        IconButton(onClick = viewModel::toggleMergeMode) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.MergeType,
                                contentDescription = stringResource(R.string.smart_people_merge_mode),
                                tint = if (uiState.mergeMode) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                        IconButton(onClick = viewModel::toggleShowHidden) {
                            Icon(
                                imageVector = if (uiState.showHidden) {
                                    Icons.Filled.Visibility
                                } else {
                                    Icons.Filled.VisibilityOff
                                },
                                contentDescription = stringResource(R.string.smart_people_show_hidden)
                            )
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
            if (uiState.missingModels.isNotEmpty()) {
                InstallModelBanner(
                    missingNames = uiState.missingModels.joinToString(", ") { it.displayName },
                    cardSurface = extended.cardSurface,
                    onInstallNow = { viewModel.installMissingModels() },
                    onManageModels = onManageModels
                )
            }

            if (uiState.mergeMode && uiState.selectedMergeClusterIds.size >= 2) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.items_selected, uiState.selectedMergeClusterIds.size),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            onClick = {
                                mergeNameText = uiState.groups
                                    .firstOrNull { it.clusterId in uiState.selectedMergeClusterIds }
                                    ?.name
                                    .orEmpty()
                                showMergeDialog = true
                            }
                        ) {
                            Text(stringResource(R.string.smart_people_merge))
                        }
                    }
                }
            }

            val activeSplitCluster = uiState.splitTargetCluster
            val activePhotosCluster = uiState.activeClusterForPhotos

            when {
                activeSplitCluster != null -> {
                    SplitFacesContent(
                        faces = uiState.splitFaces,
                        selectedFaceIds = uiState.selectedSplitFaceIds,
                        onToggleFace = viewModel::toggleSplitFaceSelection,
                        onConfirmSplit = {
                            splitNameText = ""
                            showSplitNameDialog = true
                        }
                    )
                }
                activePhotosCluster != null -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(uiState.activeClusterPhotos, key = { it.id }) { item ->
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
                uiState.groups.isEmpty() -> {
                    Column(
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        EmptyState(
                            icon = Icons.Filled.Face,
                            title = stringResource(R.string.smart_people_title),
                            subtitle = stringResource(R.string.smart_people_empty),
                            modifier = Modifier.padding(16.dp)
                        )
                        if (uiState.missingModels.isEmpty() && !uiState.isIndexing) {
                            FilledTonalButton(onClick = viewModel::runIndexingNow) {
                                Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.ml_action_index_now))
                            }
                        }
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(uiState.groups, key = { it.clusterId }) { group ->
                            PersonClusterCard(
                                group = group,
                                cardSurface = extended.cardSurface,
                                mergeMode = uiState.mergeMode,
                                isSelectedForMerge = group.clusterId in uiState.selectedMergeClusterIds,
                                onClick = {
                                    if (uiState.mergeMode) {
                                        viewModel.toggleMergeClusterSelection(group.clusterId)
                                    } else {
                                        viewModel.openPersonPhotos(group)
                                    }
                                },
                                onRename = {
                                    renameTarget = group
                                    renameText = group.name
                                },
                                onSplit = { viewModel.startSplit(group) },
                                onToggleHide = { viewModel.setPersonHidden(group.clusterId, !group.isHidden) }
                            )
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = if (extended.isAmoled) {
                extended.cardSurface
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            title = { Text(stringResource(R.string.smart_people_rename)) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text(stringResource(R.string.smart_people_rename_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.renamePerson(target.clusterId, renameText)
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

    if (showMergeDialog) {
        AlertDialog(
            onDismissRequest = { showMergeDialog = false },
            containerColor = if (extended.isAmoled) {
                extended.cardSurface
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            title = { Text(stringResource(R.string.smart_people_merge)) },
            text = {
                OutlinedTextField(
                    value = mergeNameText,
                    onValueChange = { mergeNameText = it },
                    label = { Text(stringResource(R.string.smart_people_merge_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showMergeDialog = false
                        viewModel.confirmMergeSelected(mergeNameText)
                    }
                ) {
                    Text(stringResource(R.string.smart_people_merge))
                }
            },
            dismissButton = {
                TextButton(onClick = { showMergeDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showSplitNameDialog) {
        AlertDialog(
            onDismissRequest = { showSplitNameDialog = false },
            containerColor = if (extended.isAmoled) {
                extended.cardSurface
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            title = { Text(stringResource(R.string.smart_people_split_action)) },
            text = {
                OutlinedTextField(
                    value = splitNameText,
                    onValueChange = { splitNameText = it },
                    label = { Text(stringResource(R.string.smart_people_split_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSplitNameDialog = false
                        viewModel.confirmSplit(splitNameText)
                    }
                ) {
                    Text(stringResource(R.string.smart_people_split_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSplitNameDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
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
private fun PersonClusterCard(
    group: PersonGroupUi,
    cardSurface: androidx.compose.ui.graphics.Color,
    mergeMode: Boolean,
    isSelectedForMerge: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onSplit: () -> Unit,
    onToggleHide: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = cardSurface),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelectedForMerge) {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(12.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                val thumbFile = group.thumbnailPath?.let(::File)?.takeIf { it.isFile }
                if (thumbFile != null) {
                    AsyncImage(
                        model = thumbFile,
                        contentDescription = group.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .align(Alignment.Center)
                    )
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .align(Alignment.Center)
                    ) {
                        Icon(Icons.Filled.Face, null, modifier = Modifier.size(36.dp))
                    }
                }

                if (mergeMode && isSelectedForMerge) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.TopEnd)
                    )
                } else if (!mergeMode) {
                    Box(modifier = Modifier.align(Alignment.TopEnd)) {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = null)
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.smart_people_rename)) },
                                leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, null) },
                                onClick = {
                                    menuExpanded = false
                                    onRename()
                                }
                            )
                            if (group.faceCount >= 2) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.smart_people_split)) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.CallSplit, null) },
                                    onClick = {
                                        menuExpanded = false
                                        onSplit()
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            if (group.isHidden) R.string.smart_people_unhide else R.string.smart_people_hide
                                        )
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        if (group.isHidden) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                        null
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onToggleHide()
                                }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = group.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.smart_people_face_count, group.faceCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (group.isHidden) {
                Text(
                    text = stringResource(R.string.smart_people_hidden_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun SplitFacesContent(
    faces: List<PersonFaceUi>,
    selectedFaceIds: Set<Long>,
    onToggleFace: (Long) -> Unit,
    onConfirmSplit: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        val canSplit = selectedFaceIds.isNotEmpty() && selectedFaceIds.size < faces.size
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                text = "${selectedFaceIds.size} / ${faces.size}",
                style = MaterialTheme.typography.titleSmall
            )
            Button(onClick = onConfirmSplit, enabled = canSplit) {
                Text(stringResource(R.string.smart_people_split_action))
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(faces, key = { it.faceId }) { face ->
                val selected = face.faceId in selectedFaceIds
                Box(
                    modifier = Modifier
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .then(
                            if (selected) {
                                Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                            } else {
                                Modifier
                            }
                        )
                        .clickable { onToggleFace(face.faceId) }
                ) {
                    val file = face.thumbnailPath?.let(::File)?.takeIf { it.isFile }
                    if (file != null) {
                        AsyncImage(
                            model = file,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Icon(Icons.Filled.Face, null)
                        }
                    }
                    if (selected) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun InstallModelBanner(
    missingNames: String,
    cardSurface: androidx.compose.ui.graphics.Color,
    onInstallNow: () -> Unit,
    onManageModels: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = cardSurface),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Text(
                text = stringResource(R.string.ml_install_model_prompt_title),
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = stringResource(R.string.ml_model_missing_banner, missingNames),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onInstallNow) {
                    Icon(Icons.Filled.Download, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.ml_install_model_action))
                }
                OutlinedButton(onClick = onManageModels) {
                    Text(stringResource(R.string.ml_models_title))
                }
            }
        }
    }
}
