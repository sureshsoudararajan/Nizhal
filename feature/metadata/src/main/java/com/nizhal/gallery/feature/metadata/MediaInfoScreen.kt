package com.nizhal.gallery.feature.metadata

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nizhal.gallery.core.common.formatDuration
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.common.formatTimestamp
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.LoadingState
import com.nizhal.gallery.core.ui.components.NizhalDivider
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import kotlinx.coroutines.launch

@Composable
fun MediaInfoScreen(
    mediaId: Long,
    onBack: () -> Unit,
    viewModel: MediaInfoViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val copiedMsg = stringResource(R.string.copied_to_clipboard)

    LaunchedEffect(mediaId) {
        viewModel.load(mediaId)
    }

    LaunchedEffect(uiState.message) {
        val msg = uiState.message
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    fun copyField(label: String, value: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
        scope.launch { snackbarHostState.showSnackbar("$label: $copiedMsg") }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NizhalTopBar(
                title = stringResource(R.string.media_information),
                onNavigateBack = onBack
            )
        }
    ) { innerPadding ->
        when {
            uiState.isLoading -> LoadingState(modifier = Modifier.padding(innerPadding))
            uiState.info == null -> EmptyState(
                title = stringResource(R.string.no_media_title),
                subtitle = stringResource(R.string.no_media_subtitle),
                modifier = Modifier.padding(innerPadding)
            )
            else -> {
                val info = uiState.info!!
                val item = info.mediaItem
                val fileRows = buildList {
                    add("Filename" to item.name)
                    add("File Size" to "${item.size.formatFileSize()} (${item.size} bytes)")
                    if (item.bucketName.isNotBlank()) add("Album / Bucket" to item.bucketName)
                    if (item.relativePath.isNotBlank()) add("Relative Folder" to item.relativePath)
                    if (item.path.isNotBlank()) add("Full Path" to item.path)
                    add("Media ID" to item.id.toString())
                    add("Content URI" to item.uri.toString())
                    if (item.width > 0 && item.height > 0) {
                        add("Dimensions" to "${item.width} × ${item.height} px")
                        val mp = (item.width.toLong() * item.height.toLong()) / 1_000_000.0
                        add("Megapixels" to String.format("%.2f MP", mp))
                        add("Aspect Ratio" to info.aspectRatio)
                    }
                    add("MIME Type" to item.mimeType)
                    add("Extension" to info.fileExtension)
                    if (item.dateTaken > 0L) {
                        add("Date Captured" to item.dateTaken.formatTimestamp(context))
                    }
                    if (item.dateAdded > 0L) {
                        val addedMs = if (item.dateAdded < 10_000_000_000L) item.dateAdded * 1000L else item.dateAdded
                        add("Date Added" to addedMs.formatTimestamp(context))
                    }
                    if (item.dateModified > 0L) {
                        val modMs = if (item.dateModified < 10_000_000_000L) item.dateModified * 1000L else item.dateModified
                        add("Modified" to modMs.formatTimestamp(context))
                    }
                    info.orientationLabel?.let { add("Orientation" to it) }
                    info.colorSpace?.let { add("Color Profile" to it) }
                    val flags = listOfNotNull(
                        "Favorite".takeIf { item.isFavorite },
                        "Pinned".takeIf { item.isPinned },
                        "Hidden".takeIf { item.isHidden }
                    )
                    if (flags.isNotEmpty()) {
                        add("Status" to flags.joinToString(" • "))
                    }
                }

                val cameraRows = buildList {
                    info.cameraMake?.let { add("Manufacturer" to it) }
                    info.cameraModel?.let { add("Model" to it) }
                    info.lensModel?.let { add("Lens" to it) }
                    info.iso?.let { add("ISO" to it) }
                    info.exposureTime?.let { add("Exposure Time" to it) }
                    info.aperture?.let { add("Aperture" to it) }
                    info.focalLength?.let { add("Focal Length" to it) }
                    info.focalLength35mm?.let { add("Focal Length (35mm)" to it) }
                    info.flashMode?.let { add("Flash" to it) }
                    info.whiteBalance?.let { add("White Balance" to it) }
                    info.meteringMode?.let { add("Metering Mode" to it) }
                    info.exposureBias?.let { add("Exposure Bias" to it) }
                    info.software?.let { add("Software" to it) }
                    info.artist?.let { add("Artist / Author" to it) }
                }

                val videoRows = buildList {
                    info.mediaTitle?.let { add("Title" to it) }
                    info.videoResolution?.let { add("Video Resolution" to it) }
                    if (item.isVideo && item.duration > 0L) add("Duration" to item.duration.formatDuration())
                    info.videoCodec?.let { add("Video Codec" to it) }
                    info.frameRate?.let { add("Frame Rate" to it) }
                    info.bitrate?.let { add("Bitrate" to it) }
                    info.videoRotation?.let { add("Rotation" to it) }
                    info.audioCodec?.let { add("Audio Codec" to it) }
                    info.audioSampleRate?.let { add("Audio Sample Rate" to it) }
                    info.audioChannels?.let { add("Audio Channels" to it) }
                }

                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    item {
                        MetadataCard(
                            title = stringResource(R.string.file_details),
                            rows = fileRows,
                            onCopy = ::copyField
                        )
                    }

                    if (cameraRows.isNotEmpty()) {
                        item {
                            MetadataCard(
                                title = stringResource(R.string.camera_details),
                                rows = cameraRows,
                                onCopy = ::copyField
                            )
                        }
                    }

                    if (info.gpsCoordinates != null) {
                        val locRows = buildList {
                            add("GPS Coordinates" to info.gpsCoordinates!!)
                            info.gpsAltitude?.let { add("GPS Altitude" to it) }
                        }
                        item {
                            MetadataCard(
                                title = stringResource(R.string.location_details),
                                rows = locRows,
                                onCopy = ::copyField,
                                footer = {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    FilledTonalButton(
                                        onClick = viewModel::saveGpsStrippedCopy,
                                        colors = ButtonDefaults.filledTonalButtonColors()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.LocationOff,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.size(8.dp))
                                        Text(stringResource(R.string.strip_gps_now))
                                    }
                                }
                            )
                        }
                    }

                    if (videoRows.isNotEmpty()) {
                        item {
                            MetadataCard(
                                title = stringResource(R.string.video_details),
                                rows = videoRows,
                                onCopy = ::copyField
                            )
                        }
                    }

                    item {
                        com.nizhal.gallery.core.ui.components.HashVerificationCard(
                            md5 = uiState.hashes?.md5,
                            sha1 = uiState.hashes?.sha1,
                            sha256 = uiState.hashes?.sha256,
                            sha512 = uiState.hashes?.sha512,
                            isComputing = uiState.isHashing,
                            errorMessage = uiState.hashError,
                            onGenerateClick = viewModel::generateChecksums
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataCard(
    title: String,
    rows: List<Pair<String, String>>,
    onCopy: (String, String) -> Unit,
    footer: (@Composable () -> Unit)? = null
) {
    val extended = LocalNizhalColors.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(10.dp))
            rows.forEachIndexed { index, (label, value) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onCopy(label, value) }
                        .padding(vertical = 8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = if (label.contains("MIME") || label.contains("GPS") || label.contains("Location")) {
                                FontFamily.Monospace
                            } else FontFamily.Default,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = stringResource(R.string.copy_value),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
                if (index < rows.lastIndex) {
                    NizhalDivider()
                }
            }
            footer?.invoke()
        }
    }
}
