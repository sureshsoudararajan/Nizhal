package com.nizhal.gallery.feature.albums.external

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.asString
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.LoadingState
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import kotlinx.coroutines.flow.collectLatest

@Composable
fun ExternalDriveScreen(onBack: () -> Unit, viewModel: ExternalDriveViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    val treePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.onTreeSelected(uri)
    }

    val intentTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.data?.data
        if (uri != null) viewModel.onTreeSelected(uri)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshVolumes()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val noAppMsg by rememberUpdatedState(stringResource(R.string.saf_no_open_app))

    LaunchedEffect(Unit) {
        viewModel.events.collectLatest { event ->
            when (event) {
                is ExternalDriveEvent.LaunchTreePicker -> {
                    if (event.intent != null) {
                        runCatching { intentTreeLauncher.launch(event.intent) }
                            .onFailure { treePickerLauncher.launch(null) }
                    } else {
                        treePickerLauncher.launch(null)
                    }
                }
                is ExternalDriveEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message.asString(context))
                is ExternalDriveEvent.OpenFile -> {
                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(event.uri, event.mimeType)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(viewIntent) }
                        .onFailure { snackbarHostState.showSnackbar(noAppMsg) }
                }
            }
        }
    }

    BackHandler(enabled = uiState.breadcrumbs.isNotEmpty()) {
        viewModel.navigateUp()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NizhalTopBar(
                title = stringResource(R.string.external_drive_explorer_title),
                onNavigateBack = {
                    if (uiState.breadcrumbs.isNotEmpty()) viewModel.navigateUp() else onBack()
                },
                actions = {
                    IconButton(onClick = viewModel::refreshVolumes) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.refresh))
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
            if (uiState.breadcrumbs.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    uiState.breadcrumbs.forEachIndexed { idx, crumb ->
                        if (idx > 0) Text(" / ", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { viewModel.navigateToBreadcrumb(idx) }) {
                            Text(crumb.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                when {
                    uiState.isLoading -> LoadingState()
                    uiState.error != null -> EmptyState(
                        title = stringResource(R.string.external_drive_explorer_title),
                        subtitle = uiState.error?.asString().orEmpty(),
                        icon = Icons.Filled.Usb
                    )
                    uiState.entries.isEmpty() -> EmptyState(
                        title = stringResource(R.string.no_media_title),
                        subtitle = stringResource(R.string.no_media_subtitle),
                        icon = Icons.Filled.Folder
                    )
                    else -> LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(uiState.entries, key = { it.documentUri.toString() }) { entry ->
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = extended.cardSurface,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.openEntry(entry) }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Icon(
                                        imageVector = if (entry.isDirectory) {
                                            Icons.Filled.Folder
                                        } else {
                                            Icons.AutoMirrored.Filled.InsertDriveFile
                                        },
                                        contentDescription = null,
                                        tint = if (entry.isDirectory) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (!entry.isDirectory) {
                                            Text(
                                                text = entry.sizeBytes.formatFileSize(),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    IconButton(onClick = { viewModel.deleteEntry(entry) }) {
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
            } else if (uiState.volumes.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.external_drives_none_title),
                    subtitle = stringResource(R.string.external_drives_none_subtitle),
                    icon = Icons.Filled.Usb
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(uiState.volumes, key = { it.uuid ?: it.description }) { vol ->
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = extended.cardSurface,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.browseVolume(vol) }
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Filled.Usb,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = vol.description,
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { viewModel.browseVolume(vol) }) {
                                        Text(stringResource(R.string.saf_browse_drive))
                                    }
                                }
                                if (vol.totalBytes > 0L) {
                                    val frac = (vol.usedBytes.toFloat() / vol.totalBytes.toFloat()).coerceIn(0f, 1f)
                                    Spacer(Modifier.height(2.dp))
                                    LinearProgressIndicator(
                                        progress = { frac },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                    )
                                    Text(
                                        text = "${vol.usedBytes.formatFileSize()} / ${vol.totalBytes.formatFileSize()} • " +
                                            "${vol.freeBytes.formatFileSize()} ${stringResource(R.string.free_storage)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
