package com.nizhal.gallery.feature.viewer

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.nizhal.gallery.core.common.formatDuration
import com.nizhal.gallery.core.security.VaultRandomAccessReader
import com.nizhal.gallery.core.ui.R
import kotlinx.coroutines.delay
import java.io.IOException

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerView(
    uri: Uri,
    mediaId: Long,
    isActivePage: Boolean,
    startMuted: Boolean,
    resumePositionMs: Long,
    onSavePosition: (Long) -> Unit,
    onOpenExternal: () -> Unit,
    onRequestPip: () -> Unit,
    controlsVisible: Boolean,
    onToggleControls: () -> Unit,
    vaultReaderProvider: (() -> VaultRandomAccessReader?)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var isPlaying by remember { mutableStateOf(false) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isMuted by remember(startMuted) { mutableStateOf(startMuted) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var showAudioMenu by remember { mutableStateOf(false) }
    var showSubtitleMenu by remember { mutableStateOf(false) }
    var currentTracks by remember { mutableStateOf(Tracks.EMPTY) }
    var trackSelectionVersion by remember { mutableIntStateOf(0) }

    val exoPlayer = remember(uri, vaultReaderProvider) {
        val builder = ExoPlayer.Builder(context)
        if (vaultReaderProvider != null) {
            builder.setMediaSourceFactory(
                DefaultMediaSourceFactory(DataSource.Factory { VaultStreamDataSource(vaultReaderProvider) })
            )
        }
        builder.build().apply {
            setMediaItem(Media3Item.fromUri(uri))
            prepare()
            if (resumePositionMs > 0L) seekTo(resumePositionMs)
            volume = if (startMuted) 0f else 1f
            playWhenReady = isActivePage
        }
    }

    LaunchedEffect(isActivePage) {
        if (!isActivePage && exoPlayer.isPlaying) {
            exoPlayer.pause()
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onTracksChanged(tracks: Tracks) {
                currentTracks = tracks
                trackSelectionVersion += 1
            }

            override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
                currentTracks = exoPlayer.currentTracks
                trackSelectionVersion += 1
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackError = error.localizedMessage ?: "Unsupported video format"
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            onSavePosition(exoPlayer.currentPosition)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer, isPlaying) {
        while (true) {
            currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            delay(250L)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggleControls
            )
    ) {
        if (playbackError != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(52.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.unsupported_format),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.unsupported_format_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.75f)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = onOpenExternal) {
                    Text(stringResource(R.string.open_with))
                }
            }
        } else {
            AndroidView(
                factory = { ctx ->
                    (android.view.LayoutInflater.from(ctx).inflate(
                        com.nizhal.gallery.feature.viewer.R.layout.view_texture_player,
                        null,
                        false
                    ) as PlayerView).apply {
                        useController = false
                        isClickable = false
                        isFocusable = false
                        player = exoPlayer
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { view -> view.player = exoPlayer },
                modifier = Modifier.fillMaxSize()
            )

            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = CircleShape,
                    modifier = Modifier.size(68.dp)
                ) {
                    IconButton(
                        onClick = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp, vertical = 72.dp)
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Slider(
                            value = if (durationMs > 0L) currentPosMs.toFloat() / durationMs.toFloat() else 0f,
                            onValueChange = { fraction ->
                                if (durationMs > 0L) {
                                    exoPlayer.seekTo((fraction * durationMs).toLong())
                                }
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${currentPosMs.formatDuration()} / ${durationMs.formatDuration()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.weight(1f)
                            )

                            IconButton(onClick = {
                                isMuted = !isMuted
                                exoPlayer.volume = if (isMuted) 0f else 1f
                            }) {
                                Icon(
                                    imageVector = if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                                    contentDescription = "Mute",
                                    tint = Color.White
                                )
                            }

                            Box {
                                IconButton(onClick = { showSpeedMenu = true }) {
                                    Icon(Icons.Filled.Speed, contentDescription = stringResource(R.string.playback_speed), tint = Color.White)
                                }
                                DropdownMenu(
                                    expanded = showSpeedMenu,
                                    onDismissRequest = { showSpeedMenu = false }
                                ) {
                                    listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { speed ->
                                        val isSpeedSelected = playbackSpeed == speed
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "${speed}x",
                                                    fontWeight = if (isSpeedSelected) androidx.compose.ui.text.font.FontWeight.Bold else null,
                                                    color = if (isSpeedSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                )
                                            },
                                            trailingIcon = {
                                                if (isSpeedSelected) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Check,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            },
                                            onClick = {
                                                playbackSpeed = speed
                                                exoPlayer.setPlaybackSpeed(speed)
                                                showSpeedMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            @Suppress("UNUSED_VARIABLE")
                            val refreshTrigger = trackSelectionVersion
                            val audioGroups = currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                            if (audioGroups.isNotEmpty()) {
                                val hasActiveAudio = audioGroups.any { isGroupSelected(it) }
                                Box {
                                    IconButton(onClick = { showAudioMenu = true }) {
                                        Icon(
                                            Icons.Filled.Audiotrack,
                                            contentDescription = stringResource(R.string.audio_track),
                                            tint = if (hasActiveAudio && audioGroups.size > 1) MaterialTheme.colorScheme.primary else Color.White
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showAudioMenu,
                                        onDismissRequest = { showAudioMenu = false }
                                    ) {
                                        audioGroups.forEachIndexed { index, group ->
                                            val isSelected = isGroupSelected(group)
                                            val label = formatTrackDisplayName(group, index, prefix = "Audio")
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = label,
                                                        fontWeight = if (isSelected) androidx.compose.ui.text.font.FontWeight.Bold else null,
                                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                    )
                                                },
                                                trailingIcon = {
                                                    if (isSelected) {
                                                        Icon(
                                                            imageVector = Icons.Filled.Check,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                },
                                                onClick = {
                                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                                        .buildUpon()
                                                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                                                        .build()
                                                    trackSelectionVersion += 1
                                                    showAudioMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            val textGroups = currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                            if (textGroups.isNotEmpty()) {
                                val subtitlesDisabled =
                                    C.TRACK_TYPE_TEXT in exoPlayer.trackSelectionParameters.disabledTrackTypes
                                val activeTextGroup = if (subtitlesDisabled) null else textGroups.firstOrNull { isGroupSelected(it) }
                                val isOffSelected = activeTextGroup == null
                                Box {
                                    IconButton(onClick = { showSubtitleMenu = true }) {
                                        Icon(
                                            Icons.Filled.Subtitles,
                                            contentDescription = stringResource(R.string.subtitles),
                                            tint = if (!isOffSelected) MaterialTheme.colorScheme.primary else Color.White
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showSubtitleMenu,
                                        onDismissRequest = { showSubtitleMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = stringResource(R.string.off),
                                                    fontWeight = if (isOffSelected) androidx.compose.ui.text.font.FontWeight.Bold else null,
                                                    color = if (isOffSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                )
                                            },
                                            trailingIcon = {
                                                if (isOffSelected) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Check,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            },
                                            onClick = {
                                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                                    .buildUpon()
                                                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                                    .build()
                                                trackSelectionVersion += 1
                                                showSubtitleMenu = false
                                            }
                                        )
                                        textGroups.forEachIndexed { index, group ->
                                            val isSelected = !subtitlesDisabled && isGroupSelected(group)
                                            val label = formatTrackDisplayName(group, index, prefix = "Subtitle")
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = label,
                                                        fontWeight = if (isSelected) androidx.compose.ui.text.font.FontWeight.Bold else null,
                                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                    )
                                                },
                                                trailingIcon = {
                                                    if (isSelected) {
                                                        Icon(
                                                            imageVector = Icons.Filled.Check,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                },
                                                onClick = {
                                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                                        .buildUpon()
                                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                                                        .build()
                                                    trackSelectionVersion += 1
                                                    showSubtitleMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            IconButton(onClick = onRequestPip) {
                                Icon(
                                    imageVector = Icons.Filled.PictureInPictureAlt,
                                    contentDescription = stringResource(R.string.picture_in_picture),
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun isGroupSelected(group: Tracks.Group): Boolean {
    if (group.isSelected) return true
    for (i in 0 until group.length) {
        if (group.isTrackSelected(i)) return true
    }
    return false
}

private fun formatTrackDisplayName(group: Tracks.Group, index: Int, prefix: String): String {
    val fmt = group.getTrackFormat(0)
    val rawLang = fmt.language?.takeIf { it.isNotBlank() && it != C.LANGUAGE_UNDETERMINED }
    val friendlyLang = rawLang?.let { code ->
        val display = java.util.Locale.forLanguageTag(code).displayLanguage
        if (display.isNotBlank() && !display.equals("und", ignoreCase = true)) display else code.uppercase()
    }
    val rawLabel = fmt.label?.takeIf { it.isNotBlank() }
    val base = when {
        rawLabel != null && friendlyLang != null && !rawLabel.contains(friendlyLang, ignoreCase = true) ->
            "$rawLabel ($friendlyLang)"
        rawLabel != null -> rawLabel
        friendlyLang != null -> friendlyLang
        else -> "$prefix ${index + 1}"
    }
    val channels = if (fmt.channelCount > 0 && group.type == C.TRACK_TYPE_AUDIO) " • ${fmt.channelCount}ch" else ""
    return "$base$channels"
}

@OptIn(UnstableApi::class)
private class VaultStreamDataSource(
    private val opener: () -> VaultRandomAccessReader?
) : BaseDataSource(/* isNetwork = */ false) {
    private var reader: VaultRandomAccessReader? = null
    private var openedUri: Uri? = null
    private var readPos: Long = 0L
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false

    override fun open(dataSpec: DataSpec): Long {
        openedUri = dataSpec.uri
        transferInitializing(dataSpec)
        val r = opener() ?: throw IOException("Unable to open encrypted vault video stream")
        reader = r
        readPos = dataSpec.position
        val available = (r.totalPlainSize - readPos).coerceAtLeast(0L)
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            minOf(dataSpec.length, available)
        } else {
            available
        }
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, readLength: Int): Int {
        if (readLength == 0) return 0
        if (bytesRemaining <= 0L) return C.RESULT_END_OF_INPUT
        val r = reader ?: return C.RESULT_END_OF_INPUT
        val toRead = minOf(readLength.toLong(), bytesRemaining).toInt()
        val n = try {
            r.readAt(readPos, buffer, offset, toRead)
        } catch (t: Throwable) {
            throw IOException("Failed to decrypt video chunk", t)
        }
        if (n < 0) return C.RESULT_END_OF_INPUT
        readPos += n.toLong()
        bytesRemaining -= n.toLong()
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = openedUri

    override fun close() {
        openedUri = null
        try {
            reader?.close()
        } finally {
            reader = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}
