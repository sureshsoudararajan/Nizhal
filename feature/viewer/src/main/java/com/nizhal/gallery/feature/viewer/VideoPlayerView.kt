package com.nizhal.gallery.feature.viewer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogWindowProvider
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
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.nizhal.gallery.core.common.SubtitleBackground
import com.nizhal.gallery.core.common.formatDuration
import com.nizhal.gallery.core.security.VaultRandomAccessReader
import com.nizhal.gallery.core.ui.LocalIsInPictureInPictureMode
import com.nizhal.gallery.core.ui.LocalPipPlaybackActiveSetter
import com.nizhal.gallery.core.ui.LocalSubtitleBackground
import com.nizhal.gallery.core.ui.LocalSubtitleBackgroundSetter
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.components.SecureScreenEffect
import kotlinx.coroutines.delay
import java.io.IOException
import kotlin.math.roundToInt

private const val SEEK_STEP_MS = 10_000L

private enum class GestureHudKind {
    VOLUME,
    BRIGHTNESS
}

/**
 * In-built ExoPlayer video player supporting:
 * - Vertical right-side swipe (down-to-up increases, up-to-down decreases) for media sound level
 * - Vertical left-side swipe (down-to-up increases, up-to-down decreases) for screen brightness
 * - 10-second backward/forward seek buttons and left/right double-tap gestures
 * - Portrait / Landscape orientation toggle button
 * - Playback speed, audio/subtitle track switching, mute, PiP, and NZL3 vault streaming
 */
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
    controlsVisible: Boolean,
    onToggleControls: () -> Unit,
    modifier: Modifier = Modifier,
    onRequestPip: (() -> Unit)? = null,
    vaultReaderProvider: (() -> VaultRandomAccessReader?)? = null,
    enableAutoPip: Boolean = false,
    bottomOverlayPadding: Dp = 72.dp,
    onAutoHideControls: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val isInPipMode = LocalIsInPictureInPictureMode.current
    val setAutoPipPlayback = LocalPipPlaybackActiveSetter.current
    val hostSubtitleBackground = LocalSubtitleBackground.current
    val setHostSubtitleBackground = LocalSubtitleBackgroundSetter.current
    var activeSubtitleBackground by remember(hostSubtitleBackground) {
        mutableStateOf(hostSubtitleBackground)
    }
    var controlsInteractionVersion by remember { mutableIntStateOf(0) }

    val hostActivity = remember(context) { context.findActivity() }
    val isVaultVideo = remember(uri, vaultReaderProvider) {
        vaultReaderProvider != null || "vault".equals(uri.scheme, ignoreCase = true)
    }
    if (isVaultVideo) {
        SecureScreenEffect()
    }
    val targetWindow = remember(view, hostActivity) {
        findTargetWindow(view, hostActivity)
    }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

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

    var containerWidthPx by remember { mutableIntStateOf(0) }
    var containerHeightPx by remember { mutableIntStateOf(0) }

    var activeHudKind by remember { mutableStateOf<GestureHudKind?>(null) }
    var hudLevel by remember { mutableFloatStateOf(0f) }
    var hudVisible by remember { mutableStateOf(false) }
    var hudHideToken by remember { mutableIntStateOf(0) }
    var isDraggingGesture by remember { mutableStateOf(false) }
    var gestureVolumeLevel by remember { mutableFloatStateOf(0.5f) }
    var gestureBrightnessLevel by remember { mutableFloatStateOf(0.5f) }

    var seekFeedbackDeltaMs by remember { mutableLongStateOf(0L) }
    var seekFeedbackVisible by remember { mutableStateOf(false) }
    var seekFeedbackToken by remember { mutableIntStateOf(0) }

    val initialWindowBrightness = remember(targetWindow) {
        targetWindow?.attributes?.screenBrightness
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    val initialRequestedOrientation = remember(hostActivity) {
        hostActivity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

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

    fun seekBy(deltaMs: Long) {
        val rawDur = exoPlayer.duration
        val effectiveDur = if (rawDur != C.TIME_UNSET && rawDur > 0L) rawDur else durationMs
        val target = computeSeekTargetMs(
            currentPosMs = exoPlayer.currentPosition,
            deltaMs = deltaMs,
            durationMs = effectiveDur
        )
        exoPlayer.seekTo(target)
        currentPosMs = target
        seekFeedbackDeltaMs = deltaMs
        seekFeedbackVisible = true
        seekFeedbackToken += 1
        controlsInteractionVersion += 1
    }

    LaunchedEffect(isActivePage) {
        if (!isActivePage) {
            if (exoPlayer.isPlaying) {
                exoPlayer.pause()
            }
            applyWindowBrightness(targetWindow, initialWindowBrightness)
        }
    }

    val shouldAutoEnterPip = enableAutoPip && isActivePage && isPlaying && playbackError == null
    LaunchedEffect(shouldAutoEnterPip) {
        setAutoPipPlayback(shouldAutoEnterPip)
    }
    DisposableEffect(enableAutoPip) {
        onDispose {
            if (enableAutoPip) {
                setAutoPipPlayback(false)
            }
        }
    }

    LaunchedEffect(hudHideToken, isDraggingGesture) {
        if (hudVisible && !isDraggingGesture) {
            delay(1100L)
            hudVisible = false
        }
    }

    LaunchedEffect(seekFeedbackToken) {
        if (seekFeedbackToken > 0) {
            delay(750L)
            seekFeedbackVisible = false
        }
    }

    LaunchedEffect(
        isActivePage,
        isInPipMode,
        isPlaying,
        controlsVisible,
        showSpeedMenu,
        showAudioMenu,
        showSubtitleMenu,
        controlsInteractionVersion,
        onAutoHideControls
    ) {
        if (isActivePage && !isInPipMode && isPlaying && controlsVisible &&
            !showSpeedMenu && !showAudioMenu && !showSubtitleMenu &&
            onAutoHideControls != null
        ) {
            delay(2500L)
            onAutoHideControls()
        }
    }

    DisposableEffect(targetWindow) {
        onDispose {
            applyWindowBrightness(targetWindow, initialWindowBrightness)
        }
    }

    DisposableEffect(hostActivity) {
        onDispose {
            hostActivity?.requestedOrientation = initialRequestedOrientation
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
            val dur = exoPlayer.duration
            durationMs = if (dur != C.TIME_UNSET && dur > 0L) dur else 0L
            delay(250L)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { size ->
                containerWidthPx = size.width
                containerHeightPx = size.height
            }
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
                        applySubtitleStyle(this, activeSubtitleBackground)
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { playerView ->
                    playerView.player = exoPlayer
                    applySubtitleStyle(playerView, activeSubtitleBackground)
                },
                modifier = Modifier.fillMaxSize()
            )

            // Gesture surface sits above PlayerView and beneath interactive HUD buttons (disabled in PiP)
            if (!isInPipMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(exoPlayer, isActivePage) {
                        detectTapGestures(
                            onTap = { onToggleControls() },
                            onDoubleTap = { tapOffset ->
                                val width = containerWidthPx.toFloat().coerceAtLeast(1f)
                                when {
                                    tapOffset.x < width * 0.4f -> seekBy(-SEEK_STEP_MS)
                                    tapOffset.x > width * 0.6f -> seekBy(+SEEK_STEP_MS)
                                    else -> {
                                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                    }
                                }
                            }
                        )
                    }
                    .pointerInput(exoPlayer, targetWindow, audioManager) {
                        detectVerticalDragGestures(
                            onDragStart = { startOffset ->
                                isDraggingGesture = true
                                val rightSide = isRightSideGesture(startOffset.x, containerWidthPx)
                                if (rightSide) {
                                    activeHudKind = GestureHudKind.VOLUME
                                    val maxVol = audioManager
                                        ?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                        ?.coerceAtLeast(1) ?: 15
                                    val curVol = audioManager
                                        ?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                                    gestureVolumeLevel = if (isMuted || exoPlayer.volume == 0f) {
                                        0f
                                    } else {
                                        (curVol.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
                                    }
                                    hudLevel = gestureVolumeLevel
                                } else {
                                    activeHudKind = GestureHudKind.BRIGHTNESS
                                    gestureBrightnessLevel = resolveCurrentBrightnessFraction(
                                        context = context,
                                        window = targetWindow
                                    )
                                    hudLevel = gestureBrightnessLevel
                                }
                                hudVisible = true
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                when (activeHudKind) {
                                    GestureHudKind.VOLUME -> {
                                        val nextLevel = computeSwipeAdjustedLevel(
                                            currentLevel = gestureVolumeLevel,
                                            verticalDragPx = dragAmount,
                                            containerHeightPx = containerHeightPx.toFloat(),
                                            minLevel = 0f,
                                            maxLevel = 1f
                                        )
                                        gestureVolumeLevel = nextLevel
                                        hudLevel = nextLevel
                                        audioManager?.let { am ->
                                            val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                            val targetVol = (nextLevel * maxVol).roundToInt().coerceIn(0, maxVol)
                                            if (am.getStreamVolume(AudioManager.STREAM_MUSIC) != targetVol) {
                                                am.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                            }
                                        }
                                        if (nextLevel > 0f && isMuted) {
                                            isMuted = false
                                            exoPlayer.volume = 1f
                                        }
                                    }
                                    GestureHudKind.BRIGHTNESS -> {
                                        val nextLevel = computeSwipeAdjustedLevel(
                                            currentLevel = gestureBrightnessLevel,
                                            verticalDragPx = dragAmount,
                                            containerHeightPx = containerHeightPx.toFloat(),
                                            minLevel = 0.01f,
                                            maxLevel = 1f
                                        )
                                        gestureBrightnessLevel = nextLevel
                                        hudLevel = nextLevel
                                        applyWindowBrightness(targetWindow, nextLevel)
                                    }
                                    null -> Unit
                                }
                            },
                            onDragEnd = {
                                isDraggingGesture = false
                                hudHideToken += 1
                            },
                            onDragCancel = {
                                isDraggingGesture = false
                                hudHideToken += 1
                            }
                        )
                    }
            )
            }

            // Vertical Sound (Right) & Brightness (Left) Swipe Indicator Bar
            AnimatedVisibility(
                visible = !isInPipMode && hudVisible && activeHudKind != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(
                        if (activeHudKind == GestureHudKind.VOLUME) {
                            Alignment.CenterEnd
                        } else {
                            Alignment.CenterStart
                        }
                    )
                    .padding(horizontal = 24.dp)
            ) {
                val kind = activeHudKind ?: GestureHudKind.VOLUME
                GestureLevelBarHud(
                    kind = kind,
                    level = hudLevel,
                    compact = isLandscape
                )
            }

            // Double-Tap / Button Seek Feedback Pill (-10s / +10s)
            AnimatedVisibility(
                visible = !isInPipMode && seekFeedbackVisible && seekFeedbackDeltaMs != 0L,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(
                        if (seekFeedbackDeltaMs < 0L) Alignment.CenterStart else Alignment.CenterEnd
                    )
                    .padding(horizontal = 28.dp)
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = if (seekFeedbackDeltaMs < 0L) {
                                Icons.Filled.Replay10
                            } else {
                                Icons.Filled.Forward10
                            },
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = if (seekFeedbackDeltaMs < 0L) "-10s" else "+10s",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }
            }

            // Center Playback Row: [-10s] [Play / Pause] [+10s]
            AnimatedVisibility(
                visible = !isInPipMode && controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                val seekBtnSize = if (isLandscape) 44.dp else 52.dp
                val playBtnSize = if (isLandscape) 56.dp else 66.dp
                val playIconSize = if (isLandscape) 32.dp else 38.dp
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 20.dp else 26.dp)
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.56f),
                        shape = CircleShape,
                        modifier = Modifier.size(seekBtnSize)
                    ) {
                        IconButton(
                            onClick = { seekBy(-SEEK_STEP_MS) },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Replay10,
                                contentDescription = stringResource(R.string.seek_backward_10s),
                                tint = Color.White,
                                modifier = Modifier.size(if (isLandscape) 24.dp else 28.dp)
                            )
                        }
                    }

                    Surface(
                        color = Color.Black.copy(alpha = 0.62f),
                        shape = CircleShape,
                        modifier = Modifier.size(playBtnSize)
                    ) {
                        IconButton(
                            onClick = {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = stringResource(
                                    if (isPlaying) R.string.pause_video else R.string.play_video
                                ),
                                tint = Color.White,
                                modifier = Modifier.size(playIconSize)
                            )
                        }
                    }

                    Surface(
                        color = Color.Black.copy(alpha = 0.56f),
                        shape = CircleShape,
                        modifier = Modifier.size(seekBtnSize)
                    ) {
                        IconButton(
                            onClick = { seekBy(+SEEK_STEP_MS) },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Forward10,
                                contentDescription = stringResource(R.string.seek_forward_10s),
                                tint = Color.White,
                                modifier = Modifier.size(if (isLandscape) 24.dp else 28.dp)
                            )
                        }
                    }
                }
            }

            // Bottom Player Controls (Seek Slider, Timestamps, Mute, Speed, Audio, Subtitles, Orientation, PiP)
            AnimatedVisibility(
                visible = !isInPipMode && controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = bottomOverlayPadding)
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.68f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(
                            horizontal = 12.dp,
                            vertical = if (isLandscape) 4.dp else 6.dp
                        )
                    ) {
                        Slider(
                            value = if (durationMs > 0L) {
                                (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                            } else 0f,
                            onValueChange = { fraction ->
                                controlsInteractionVersion += 1
                                if (durationMs > 0L) {
                                    val target = (fraction * durationMs).toLong()
                                    exoPlayer.seekTo(target)
                                    currentPosMs = target
                                }
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (isLandscape) 28.dp else 34.dp)
                        )

                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp)
                        ) {
                            Text(
                                text = currentPosMs.formatDuration(),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                            Text(
                                text = durationMs.formatDuration(),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.78f)
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            IconButton(
                                onClick = {
                                    controlsInteractionVersion += 1
                                    isMuted = !isMuted
                                    exoPlayer.volume = if (isMuted) 0f else 1f
                                },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                                    contentDescription = stringResource(
                                        if (isMuted) R.string.unmute_video else R.string.mute_video
                                    ),
                                    tint = Color.White
                                )
                            }

                            Box {
                                IconButton(
                                    onClick = { showSpeedMenu = true },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Speed,
                                        contentDescription = stringResource(R.string.playback_speed),
                                        tint = if (playbackSpeed != 1.0f) MaterialTheme.colorScheme.primary else Color.White
                                    )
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
                                                    fontWeight = if (isSpeedSelected) FontWeight.Bold else null,
                                                    color = if (isSpeedSelected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    }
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
                                    IconButton(
                                        onClick = { showAudioMenu = true },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.Audiotrack,
                                            contentDescription = stringResource(R.string.audio_track),
                                            tint = if (hasActiveAudio && audioGroups.size > 1) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                Color.White
                                            }
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showAudioMenu,
                                        onDismissRequest = { showAudioMenu = false }
                                    ) {
                                        audioGroups.forEachIndexed { index, group ->
                                            val isSelected = isGroupSelected(group)
                                            val fallbackName = stringResource(R.string.viewer_audio_track_default, index + 1)
                                            val label = formatTrackDisplayName(group, fallbackName)
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = label,
                                                        fontWeight = if (isSelected) FontWeight.Bold else null,
                                                        color = if (isSelected) {
                                                            MaterialTheme.colorScheme.primary
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurface
                                                        }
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
                            val subtitlesDisabled =
                                C.TRACK_TYPE_TEXT in exoPlayer.trackSelectionParameters.disabledTrackTypes
                            val activeTextGroup =
                                if (subtitlesDisabled) null else textGroups.firstOrNull { isGroupSelected(it) }
                            val isOffSelected = activeTextGroup == null
                            Box {
                                IconButton(
                                    onClick = {
                                        controlsInteractionVersion += 1
                                        showSubtitleMenu = true
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Subtitles,
                                        contentDescription = stringResource(R.string.subtitles),
                                        tint = if (!isOffSelected || activeSubtitleBackground != SubtitleBackground.TRANSPARENT) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            Color.White
                                        }
                                    )
                                }
                                DropdownMenu(
                                    expanded = showSubtitleMenu,
                                    onDismissRequest = { showSubtitleMenu = false }
                                ) {
                                    if (textGroups.isNotEmpty()) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = stringResource(R.string.off),
                                                    fontWeight = if (isOffSelected) FontWeight.Bold else null,
                                                    color = if (isOffSelected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    }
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
                                                controlsInteractionVersion += 1
                                                showSubtitleMenu = false
                                            }
                                        )
                                        textGroups.forEachIndexed { index, group ->
                                            val isSelected = !subtitlesDisabled && isGroupSelected(group)
                                            val fallbackName = stringResource(R.string.viewer_subtitle_track_default, index + 1)
                                            val label = formatTrackDisplayName(group, fallbackName)
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = label,
                                                        fontWeight = if (isSelected) FontWeight.Bold else null,
                                                        color = if (isSelected) {
                                                            MaterialTheme.colorScheme.primary
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurface
                                                        }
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
                                                    controlsInteractionVersion += 1
                                                    showSubtitleMenu = false
                                                }
                                            )
                                        }
                                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                    }

                                    Text(
                                        text = stringResource(R.string.subtitle_background),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                    )
                                    listOf(
                                        SubtitleBackground.TRANSPARENT to stringResource(R.string.subtitle_bg_transparent),
                                        SubtitleBackground.BLACK to stringResource(R.string.subtitle_bg_black),
                                        SubtitleBackground.WHITE to stringResource(R.string.subtitle_bg_white)
                                    ).forEach { (bgOption, bgLabel) ->
                                        val isBgSelected = activeSubtitleBackground == bgOption
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = bgLabel,
                                                    fontWeight = if (isBgSelected) FontWeight.Bold else null,
                                                    color = if (isBgSelected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    }
                                                )
                                            },
                                            trailingIcon = {
                                                if (isBgSelected) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Check,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            },
                                            onClick = {
                                                activeSubtitleBackground = bgOption
                                                setHostSubtitleBackground(bgOption)
                                                controlsInteractionVersion += 1
                                                showSubtitleMenu = false
                                            }
                                        )
                                    }
                                }
                            }

                            if (hostActivity != null) {
                                IconButton(
                                    onClick = {
                                        hostActivity.requestedOrientation = if (isLandscape) {
                                            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                        } else {
                                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        }
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ScreenRotation,
                                        contentDescription = stringResource(
                                            if (isLandscape) {
                                                R.string.switch_to_portrait
                                            } else {
                                                R.string.switch_to_landscape
                                            }
                                        ),
                                        tint = if (isLandscape) MaterialTheme.colorScheme.primary else Color.White
                                    )
                                }
                            }

                            if (onRequestPip != null) {
                                IconButton(
                                    onClick = onRequestPip,
                                    modifier = Modifier.size(40.dp)
                                ) {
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
}

@Composable
private fun GestureLevelBarHud(
    kind: GestureHudKind,
    level: Float,
    compact: Boolean
) {
    val clamped = level.coerceIn(0f, 1f)
    val percent = (clamped * 100f).roundToInt().coerceIn(0, 100)
    val icon = when (kind) {
        GestureHudKind.VOLUME -> when {
            percent == 0 -> Icons.Filled.VolumeOff
            percent < 50 -> Icons.Filled.VolumeDown
            else -> Icons.Filled.VolumeUp
        }
        GestureHudKind.BRIGHTNESS -> when {
            percent < 35 -> Icons.Filled.BrightnessLow
            percent < 70 -> Icons.Filled.BrightnessMedium
            else -> Icons.Filled.BrightnessHigh
        }
    }
    val label = stringResource(
        if (kind == GestureHudKind.VOLUME) R.string.player_volume else R.string.player_brightness
    )

    Surface(
        color = Color.Black.copy(alpha = 0.72f),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
            Box(
                contentAlignment = Alignment.BottomCenter,
                modifier = Modifier
                    .width(8.dp)
                    .height(if (compact) 104.dp else 136.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.White.copy(alpha = 0.25f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(clamped)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
            Text(
                text = "$percent%",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
        }
    }
}

internal fun isRightSideGesture(startX: Float, containerWidthPx: Int): Boolean {
    if (containerWidthPx <= 0) return false
    return startX >= containerWidthPx.toFloat() / 2f
}

internal fun computeSwipeAdjustedLevel(
    currentLevel: Float,
    verticalDragPx: Float,
    containerHeightPx: Float,
    minLevel: Float = 0f,
    maxLevel: Float = 1f
): Float {
    val fullSweepPx = (containerHeightPx * 0.65f).coerceAtLeast(180f)
    val delta = -verticalDragPx / fullSweepPx
    return (currentLevel + delta).coerceIn(minLevel, maxLevel)
}

internal fun computeSeekTargetMs(
    currentPosMs: Long,
    deltaMs: Long,
    durationMs: Long
): Long {
    val safeCurrent = currentPosMs.coerceAtLeast(0L)
    val rawTarget = safeCurrent + deltaMs
    return if (durationMs > 0L) {
        rawTarget.coerceIn(0L, durationMs)
    } else {
        rawTarget.coerceAtLeast(0L)
    }
}

@OptIn(UnstableApi::class)
internal fun buildCaptionStyleCompat(background: SubtitleBackground): CaptionStyleCompat {
    return when (background) {
        SubtitleBackground.TRANSPARENT -> CaptionStyleCompat(
            android.graphics.Color.WHITE,
            android.graphics.Color.TRANSPARENT,
            android.graphics.Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
            android.graphics.Color.BLACK,
            Typeface.DEFAULT
        )
        SubtitleBackground.BLACK -> CaptionStyleCompat(
            android.graphics.Color.WHITE,
            android.graphics.Color.BLACK,
            android.graphics.Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_NONE,
            android.graphics.Color.TRANSPARENT,
            Typeface.DEFAULT
        )
        SubtitleBackground.WHITE -> CaptionStyleCompat(
            android.graphics.Color.BLACK,
            android.graphics.Color.WHITE,
            android.graphics.Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_NONE,
            android.graphics.Color.TRANSPARENT,
            Typeface.DEFAULT
        )
    }
}

@OptIn(UnstableApi::class)
private fun applySubtitleStyle(playerView: PlayerView, background: SubtitleBackground) {
    val subtitleView = playerView.subtitleView ?: return
    subtitleView.setApplyEmbeddedStyles(false)
    subtitleView.setApplyEmbeddedFontSizes(true)
    subtitleView.setStyle(buildCaptionStyleCompat(background))
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun findTargetWindow(view: View, activity: Activity?): Window? {
    var parent = view.parent
    while (parent != null) {
        if (parent is DialogWindowProvider) {
            return parent.window
        }
        parent = parent.parent
    }
    return activity?.window
}

private fun resolveCurrentBrightnessFraction(context: Context, window: Window?): Float {
    val override = window?.attributes?.screenBrightness
    if (override != null && override in 0f..1f) {
        return override.coerceIn(0.01f, 1f)
    }
    val cr = context.contentResolver
    val floatSetting = runCatching {
        Settings.System.getFloat(cr, "screen_brightness_float", -1f)
    }.getOrDefault(-1f)
    if (floatSetting in 0f..1f) {
        return floatSetting.coerceIn(0.01f, 1f)
    }
    val intSetting = runCatching {
        Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
    }.getOrDefault(128)
    return (intSetting.coerceIn(1, 255).toFloat() / 255f).coerceIn(0.01f, 1f)
}

private fun applyWindowBrightness(window: Window?, brightness: Float) {
    window ?: return
    val lp = window.attributes
    if (lp.screenBrightness != brightness) {
        lp.screenBrightness = brightness
        window.attributes = lp
    }
}

private fun isGroupSelected(group: Tracks.Group): Boolean {
    if (group.isSelected) return true
    for (i in 0 until group.length) {
        if (group.isTrackSelected(i)) return true
    }
    return false
}

private fun formatTrackDisplayName(group: Tracks.Group, fallbackName: String): String {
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
        else -> fallbackName
    }
    val channels = if (fmt.channelCount > 0 && group.type == C.TRACK_TYPE_AUDIO) " • ${fmt.channelCount}ch" else ""
    return "$base$channels"
}

@OptIn(UnstableApi::class)
internal class VaultStreamDataSource(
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
        if (readPos < 0L || readPos > r.totalPlainSize) {
            runCatching { r.close() }
            reader = null
            throw IOException("Seek offset out of range for encrypted vault stream: $readPos")
        }
        val available = r.totalPlainSize - readPos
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
        if (n < 0) {
            throw IOException("Unexpected end of authenticated vault video stream")
        }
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
