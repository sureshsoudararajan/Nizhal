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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nizhal.gallery.core.common.formatDuration
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.common.formatTimestamp
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.asString
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.LoadingState
import com.nizhal.gallery.core.ui.components.NizhalDivider
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import kotlinx.coroutines.launch

@Composable
fun MediaInfoScreen(mediaId: Long, onBack: () -> Unit, viewModel: MediaInfoViewModel = hiltViewModel()) {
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
        if (msg != null) {
            snackbarHostState.showSnackbar(msg.asString(context))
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
        val currentInfo = uiState.info
        when {
            uiState.isLoading -> LoadingState(modifier = Modifier.padding(innerPadding))
            currentInfo == null -> EmptyState(
                title = stringResource(R.string.no_media_title),
                subtitle = stringResource(R.string.no_media_subtitle),
                modifier = Modifier.padding(innerPadding)
            )
            else -> {
                val info = currentInfo
                val item = info.mediaItem
                val fileRows = buildList {
                    add(Triple(stringResource(R.string.meta_filename), item.name, false))
                    add(
                        Triple(
                            stringResource(R.string.meta_file_size),
                            "${item.size.formatFileSize()} (${stringResource(R.string.meta_bytes_suffix, item.size)})",
                            false
                        )
                    )
                    if (item.bucketName.isNotBlank()) add(Triple(stringResource(R.string.meta_album_bucket), item.bucketName, false))
                    if (item.relativePath.isNotBlank()) add(Triple(stringResource(R.string.meta_relative_folder), item.relativePath, false))
                    if (item.path.isNotBlank()) add(Triple(stringResource(R.string.meta_full_path), item.path, true))
                    add(Triple(stringResource(R.string.meta_media_id), item.id.toString(), true))
                    add(Triple(stringResource(R.string.meta_content_uri), item.uri.toString(), true))
                    if (item.width > 0 && item.height > 0) {
                        add(Triple(stringResource(R.string.meta_dimensions), "${item.width} × ${item.height} px", false))
                        val mp = (item.width.toLong() * item.height.toLong()) / 1_000_000.0
                        add(Triple(stringResource(R.string.meta_megapixels), String.format("%.2f MP", mp), false))
                        add(Triple(stringResource(R.string.meta_aspect_ratio), info.aspectRatio, false))
                    }
                    add(Triple(stringResource(R.string.meta_mime_type), item.mimeType, true))
                    add(Triple(stringResource(R.string.meta_extension), info.fileExtension, false))
                    if (item.dateTaken > 0L) {
                        add(Triple(stringResource(R.string.meta_date_captured), item.dateTaken.formatTimestamp(context), false))
                    }
                    if (item.dateAdded > 0L) {
                        val addedMs = if (item.dateAdded < 10_000_000_000L) item.dateAdded * 1000L else item.dateAdded
                        add(Triple(stringResource(R.string.meta_date_added), addedMs.formatTimestamp(context), false))
                    }
                    if (item.dateModified > 0L) {
                        val modMs = if (item.dateModified < 10_000_000_000L) item.dateModified * 1000L else item.dateModified
                        add(Triple(stringResource(R.string.meta_modified), modMs.formatTimestamp(context), false))
                    }
                    info.orientationLabel?.let { add(Triple(stringResource(R.string.meta_orientation), it, false)) }
                    info.colorSpace?.let { add(Triple(stringResource(R.string.meta_color_space), it, false)) }
                    val flags = listOfNotNull(
                        stringResource(R.string.favorite).takeIf { item.isFavorite },
                        stringResource(R.string.pinned).takeIf { item.isPinned },
                        stringResource(R.string.meta_hidden).takeIf { item.isHidden }
                    )
                    if (flags.isNotEmpty()) {
                        add(Triple(stringResource(R.string.meta_status), flags.joinToString(" • "), false))
                    }
                }

                val cameraRows = buildList {
                    info.cameraMake?.let { add(Triple(stringResource(R.string.meta_manufacturer), it, false)) }
                    info.cameraModel?.let { add(Triple(stringResource(R.string.meta_model), it, false)) }
                    info.lensModel?.let { add(Triple(stringResource(R.string.meta_lens), it, false)) }
                    info.iso?.let { add(Triple(stringResource(R.string.meta_iso), it, false)) }
                    info.exposureTime?.let { add(Triple(stringResource(R.string.meta_exposure_time), it, false)) }
                    info.aperture?.let { add(Triple(stringResource(R.string.meta_aperture), it, false)) }
                    info.focalLength?.let { add(Triple(stringResource(R.string.meta_focal_length), it, false)) }
                    info.focalLength35mm?.let { add(Triple(stringResource(R.string.meta_focal_length_35mm), it, false)) }
                    info.flashMode?.let { add(Triple(stringResource(R.string.meta_flash), it, false)) }
                    info.whiteBalance?.let { add(Triple(stringResource(R.string.meta_white_balance), it, false)) }
                    info.meteringMode?.let { add(Triple(stringResource(R.string.meta_metering_mode), it, false)) }
                    info.exposureBias?.let { add(Triple(stringResource(R.string.meta_exposure_bias), it, false)) }
                    info.software?.let { add(Triple(stringResource(R.string.meta_software), it, false)) }
                    info.artist?.let { add(Triple(stringResource(R.string.meta_artist), it, false)) }
                }

                val videoRows = buildList {
                    info.mediaTitle?.let { add(Triple(stringResource(R.string.meta_title), it, false)) }
                    info.videoResolution?.let { add(Triple(stringResource(R.string.meta_video_resolution), it, false)) }
                    if (item.isVideo && item.duration > 0L) {
                        add(Triple(stringResource(R.string.meta_duration), item.duration.formatDuration(), false))
                    }
                    info.videoCodec?.let { add(Triple(stringResource(R.string.meta_video_codec), it, true)) }
                    info.frameRate?.let { add(Triple(stringResource(R.string.meta_frame_rate), it, false)) }
                    info.bitrate?.let { add(Triple(stringResource(R.string.meta_bitrate), it, false)) }
                    info.videoRotation?.let { add(Triple(stringResource(R.string.meta_rotation), it, false)) }
                    info.audioCodec?.let { add(Triple(stringResource(R.string.meta_audio_codec), it, true)) }
                    info.audioSampleRate?.let { add(Triple(stringResource(R.string.meta_audio_sample_rate), it, false)) }
                    info.audioChannels?.let { add(Triple(stringResource(R.string.meta_audio_channels), it, false)) }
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

                    info.gpsCoordinates?.let { coordinates ->
                        item {
                            val locRows = buildList {
                                add(Triple(stringResource(R.string.meta_gps_coordinates), coordinates, true))
                                info.gpsAltitude?.let { add(Triple(stringResource(R.string.meta_gps_altitude), it, false)) }
                            }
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
                            onGenerateAlgorithm = viewModel::generateChecksum,
                            computingAlgorithmName = uiState.computingAlgorithm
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
    rows: List<Triple<String, String, Boolean>>,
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
            rows.forEachIndexed { index, (label, value, mono) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics(mergeDescendants = true) {}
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
                            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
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
