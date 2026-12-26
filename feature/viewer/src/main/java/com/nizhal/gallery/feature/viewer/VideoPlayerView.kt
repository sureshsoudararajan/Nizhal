package com.nizhal.gallery.feature.viewer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.nizhal.gallery.core.common.SubtitleBackground
import com.nizhal.gallery.core.common.VideoAspectMode
import com.nizhal.gallery.core.common.formatDuration
import com.nizhal.gallery.core.common.formatRemainingDuration
import com.nizhal.gallery.core.security.VaultRandomAccessReader
import com.nizhal.gallery.core.ui.LocalIsInPictureInPictureMode
import com.nizhal.gallery.core.ui.LocalPipPlaybackActiveSetter
import com.nizhal.gallery.core.ui.LocalShowRemainingVideoTime
import com.nizhal.gallery.core.ui.LocalShowRemainingVideoTimeSetter
import com.nizhal.gallery.core.ui.LocalSubtitleBackground
import com.nizhal.gallery.core.ui.LocalSubtitleBackgroundSetter
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.components.SecureScreenEffect
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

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
    onAutoHideControls: (() -> Unit)? = null,
    reduceAnimations: Boolean = false
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val isInPipMode = LocalIsInPictureInPictureMode.current
    val setAutoPipPlayback = LocalPipPlaybackActiveSetter.current
    val hostSubtitleBackground = LocalSubtitleBackground.current
    val setHostSubtitleBackground = LocalSubtitleBackgroundSetter.current
    var activeSubtitleBackground by remember(hostSubtitleBackground) {
        mutableStateOf(hostSubtitleBackground)
    }
    val hostShowRemainingTime = LocalShowRemainingVideoTime.current
    val setHostShowRemainingTime = LocalShowRemainingVideoTimeSetter.current
    var showRemainingTime by remember(hostShowRemainingTime) {
        mutableStateOf(hostShowRemainingTime)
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
    var playbackState by remember { mutableIntStateOf(Player.STATE_IDLE) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableLongStateOf(0L) }
    var wasPlayingBeforeScrub by remember { mutableStateOf(false) }
    var isMuted by remember(startMuted) { mutableStateOf(startMuted) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var showAudioMenu by remember { mutableStateOf(false) }
    var showSubtitleMenu by remember { mutableStateOf(false) }
    var currentTracks by remember { mutableStateOf(Tracks.EMPTY) }
    var trackSelectionVersion by remember { mutableIntStateOf(0) }
    var videoWidthPx by remember { mutableIntStateOf(0) }
    var videoHeightPx by remember { mutableIntStateOf(0) }
    var aspectMode by remember(uri) { mutableStateOf(VideoAspectMode.FIT) }
    var aspectOverlayVisible by remember { mutableStateOf(false) }
    var aspectOverlayToken by remember { mutableIntStateOf(0) }
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    var isLifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    var externalSubtitle by remember(uri) { mutableStateOf<ExternalSubtitleSelection?>(null) }
    var appliedExternalSubtitle by remember(uri) { mutableStateOf<ExternalSubtitleSelection?>(null) }
    var subtitleStatusMessage by remember(uri) { mutableStateOf<String?>(null) }

    val unsupportedSubtitleMessage = stringResource(R.string.subtitle_unsupported_format)

    val subtitlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { pickedUri ->
        if (pickedUri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                pickedUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val displayName = resolveOpenableDisplayName(context, pickedUri)
        val systemMime = runCatching { context.contentResolver.getType(pickedUri) }.getOrNull()
        val resolvedMime = resolveSubtitleMimeType(displayName, systemMime)
        if (resolvedMime != null) {
            externalSubtitle = ExternalSubtitleSelection(
                uri = pickedUri,
                displayName = displayName ?: "External Subtitle",
                mimeType = resolvedMime
            )
            subtitleStatusMessage = null
            controlsInteractionVersion += 1
        } else {
            subtitleStatusMessage = unsupportedSubtitleMessage
        }
    }

    LaunchedEffect(subtitleStatusMessage) {
        if (subtitleStatusMessage != null) {
            delay(3000L)
            subtitleStatusMessage = null
        }
    }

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
    val latestOnSavePosition by rememberUpdatedState(onSavePosition)

    val initialWindowBrightness = remember(targetWindow) {
        targetWindow?.attributes?.screenBrightness
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    val initialRequestedOrientation = remember(hostActivity) {
        hostActivity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    val exoPlayer = remember(uri, vaultReaderProvider) {
        val initialStartMs = resumePositionMs.coerceAtLeast(0L)
        val builder = ExoPlayer.Builder(context)
        if (vaultReaderProvider != null) {
            val localFactory = DefaultDataSource.Factory(context)
            builder.setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    DataSource.Factory {
                        DelegatingVaultOrLocalDataSource(
                            vaultVideoUri = uri,
                            vaultSourceFactory = { VaultStreamDataSource(vaultReaderProvider) },
                            localSource = localFactory.createDataSource()
                        )
                    }
                )
            )
        }
        builder.build().apply {
            setSeekParameters(SeekParameters.CLOSEST_SYNC)
            setMediaItem(buildPlayerMediaItem(uri), initialStartMs)
            prepare()
            volume = if (startMuted) 0f else 1f
            playWhenReady = isActivePage
        }
    }

    var lastSavedPositionMs by remember(exoPlayer, uri) { mutableLongStateOf(-1L) }
    var appliedInitialResume by remember(exoPlayer, uri) { mutableStateOf(resumePositionMs > 0L) }
    var hasUserInteractedWithSeek by remember(exoPlayer, uri) { mutableStateOf(false) }
    var skipPauseSaveAfterCancelledScrub by remember(exoPlayer, uri) { mutableStateOf(false) }

    fun persistCurrentPlaybackPosition(force: Boolean = false, markEnded: Boolean = false) {
        if (!shouldPersistPlaybackPosition(isScrubbing, exoPlayer.isScrubbingModeEnabled)) return
        val rawDur = exoPlayer.duration
        val effectiveDur = if (rawDur != C.TIME_UNSET && rawDur > 0L) rawDur else durationMs
        val rawPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val saveValue = computeSaveablePlaybackPosition(
            positionMs = rawPos,
            durationMs = effectiveDur,
            isEnded = markEnded || exoPlayer.playbackState == Player.STATE_ENDED
        )
        val shouldPersistClearedEnd = saveValue == 0L && lastSavedPositionMs > 0L
        val shouldPersistActive = saveValue > 0L && abs(saveValue - lastSavedPositionMs) >= 2_000L
        if (force || shouldPersistClearedEnd || shouldPersistActive) {
            lastSavedPositionMs = saveValue
            latestOnSavePosition(saveValue)
        }
    }

    fun onScrubChange(fraction: Float) {
        controlsInteractionVersion += 1
        if (durationMs <= 0L) return
        val targetMs = computeScrubPositionMs(fraction, durationMs)
        skipPauseSaveAfterCancelledScrub = false
        if (!isScrubbing) {
            wasPlayingBeforeScrub = isPlaying || exoPlayer.isPlaying
            isScrubbing = true
            hasUserInteractedWithSeek = true
            exoPlayer.setSeekParameters(SeekParameters.EXACT)
            exoPlayer.setScrubbingModeEnabled(true)
        }
        scrubPositionMs = targetMs
        exoPlayer.seekTo(targetMs)
    }

    fun endScrubbing(seekFinal: Boolean, persistPosition: Boolean) {
        if (!isScrubbing && !exoPlayer.isScrubbingModeEnabled) return
        val shouldSeek = seekFinal && isScrubbing && durationMs > 0L
        val finalPosMs = scrubPositionMs
        if (shouldSeek) {
            hasUserInteractedWithSeek = true
            exoPlayer.seekTo(finalPosMs)
            currentPosMs = finalPosMs
        }
        if (exoPlayer.isScrubbingModeEnabled) {
            exoPlayer.setScrubbingModeEnabled(false)
        }
        val wasPlaying = wasPlayingBeforeScrub
        isScrubbing = false
        wasPlayingBeforeScrub = false
        currentTracks = exoPlayer.currentTracks
        trackSelectionVersion += 1
        if (!wasPlaying || exoPlayer.playbackState == Player.STATE_ENDED) {
            isPlaying = exoPlayer.isPlaying
        }
        if (persistPosition && shouldSeek) {
            skipPauseSaveAfterCancelledScrub = false
            persistCurrentPlaybackPosition(force = true)
        }
    }

    LaunchedEffect(exoPlayer, resumePositionMs) {
        val canApplyResume = !appliedInitialResume && !hasUserInteractedWithSeek
        if (canApplyResume && resumePositionMs > 0L && exoPlayer.currentPosition < 1_500L) {
            exoPlayer.seekTo(resumePositionMs)
            currentPosMs = resumePositionMs
            appliedInitialResume = true
        }
    }

    LaunchedEffect(exoPlayer, externalSubtitle) {
        if (externalSubtitle == appliedExternalSubtitle) return@LaunchedEffect
        val resumeAt = exoPlayer.currentPosition.coerceAtLeast(0L)
        val keepPlaying = exoPlayer.playWhenReady
        exoPlayer.setMediaItem(buildPlayerMediaItem(uri, externalSubtitle), resumeAt)
        if (externalSubtitle != null) {
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .build()
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = keepPlaying
        appliedExternalSubtitle = externalSubtitle
        trackSelectionVersion += 1
    }

    fun seekBy(deltaMs: Long) {
        hasUserInteractedWithSeek = true
        val rawDur = exoPlayer.duration
        val effectiveDur = if (rawDur != C.TIME_UNSET && rawDur > 0L) rawDur else durationMs
        val basePos = if (isSeekBurstActive(seekFeedbackVisible, seekFeedbackDeltaMs, deltaMs)) {
            currentPosMs
        } else {
            exoPlayer.currentPosition.coerceAtLeast(0L)
        }
        val target = computeSeekTargetMs(
            currentPosMs = basePos,
            deltaMs = deltaMs,
            durationMs = effectiveDur
        )
        exoPlayer.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        exoPlayer.seekTo(target)
        if (exoPlayer.playbackState == Player.STATE_ENDED && exoPlayer.playWhenReady) {
            exoPlayer.prepare()
        }
        currentPosMs = target
        persistCurrentPlaybackPosition(force = true)
        seekFeedbackDeltaMs = computeNextSeekFeedbackDelta(
            isFeedbackVisible = seekFeedbackVisible,
            currentDeltaMs = seekFeedbackDeltaMs,
            stepDeltaMs = deltaMs
        )
        seekFeedbackVisible = true
        seekFeedbackToken += 1
        controlsInteractionVersion += 1
    }

    LaunchedEffect(isActivePage) {
        if (!isActivePage) {
            endScrubbing(seekFinal = false, persistPosition = false)
            if (exoPlayer.isPlaying || exoPlayer.playWhenReady) {
                exoPlayer.pause()
            }
            isPlaying = exoPlayer.isPlaying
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
            delay(900L)
            seekFeedbackVisible = false
            seekFeedbackDeltaMs = 0L
        }
    }

    LaunchedEffect(aspectOverlayToken) {
        if (aspectOverlayToken > 0) {
            delay(1300L)
            aspectOverlayVisible = false
        }
    }

    val hasVideoTrack = currentTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO && it.length > 0 } ||
        (videoWidthPx > 0 && videoHeightPx > 0)
    val shouldKeepScreenOn = shouldKeepPlayerScreenOn(
        isActivePage = isActivePage,
        isPlaying = isPlaying,
        playbackState = playbackState,
        hasPlaybackError = playbackError != null,
        isLifecycleStarted = isLifecycleStarted,
        hasVideoTrack = hasVideoTrack
    )

    LaunchedEffect(shouldKeepScreenOn, targetWindow, playerViewRef) {
        syncKeepScreenOnWindowFlag(targetWindow, shouldKeepScreenOn)
        playerViewRef?.keepScreenOn = shouldKeepScreenOn
    }

    DisposableEffect(lifecycleOwner, targetWindow) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    isLifecycleStarted = true
                    skipPauseSaveAfterCancelledScrub = false
                }
                Lifecycle.Event.ON_PAUSE -> {
                    val wasMidDrag = isScrubbing || exoPlayer.isScrubbingModeEnabled
                    if (wasMidDrag) {
                        skipPauseSaveAfterCancelledScrub = true
                        endScrubbing(seekFinal = false, persistPosition = false)
                    } else if (!skipPauseSaveAfterCancelledScrub) {
                        persistCurrentPlaybackPosition(force = true)
                    }
                }
                Lifecycle.Event.ON_STOP,
                Lifecycle.Event.ON_DESTROY -> {
                    isLifecycleStarted = false
                    val wasMidDrag = isScrubbing || exoPlayer.isScrubbingModeEnabled
                    if (wasMidDrag) {
                        skipPauseSaveAfterCancelledScrub = true
                        endScrubbing(seekFinal = false, persistPosition = false)
                    } else if (!skipPauseSaveAfterCancelledScrub) {
                        persistCurrentPlaybackPosition(force = true)
                    }
                    syncKeepScreenOnWindowFlag(targetWindow, keepScreenOn = false)
                    playerViewRef?.keepScreenOn = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            syncKeepScreenOnWindowFlag(targetWindow, keepScreenOn = false)
            playerViewRef?.keepScreenOn = false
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
        isScrubbing,
        controlsInteractionVersion,
        onAutoHideControls
    ) {
        val playbackActiveVisible = isActivePage && !isInPipMode && isPlaying && controlsVisible
        val menuOrScrubActive = showSpeedMenu || showAudioMenu || showSubtitleMenu || isScrubbing
        if (playbackActiveVisible && !menuOrScrubActive && onAutoHideControls != null) {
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
                if (isScrubbing || exoPlayer.isScrubbingModeEnabled) return
                isPlaying = playing
                if (!playing) {
                    persistCurrentPlaybackPosition(force = true)
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                if (state == Player.STATE_ENDED && !isScrubbing && !exoPlayer.isScrubbingModeEnabled) {
                    persistCurrentPlaybackPosition(force = true, markEnded = true)
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                videoWidthPx = videoSize.width
                videoHeightPx = videoSize.height
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (isScrubbing || exoPlayer.isScrubbingModeEnabled) return
                currentTracks = tracks
                trackSelectionVersion += 1
            }

            override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
                if (isScrubbing || exoPlayer.isScrubbingModeEnabled) return
                currentTracks = exoPlayer.currentTracks
                trackSelectionVersion += 1
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackError = error.localizedMessage ?: "Unsupported video format"
            }
        }
        exoPlayer.addListener(listener)
        isPlaying = exoPlayer.isPlaying
        playbackState = exoPlayer.playbackState
        currentTracks = exoPlayer.currentTracks
        videoWidthPx = exoPlayer.videoSize.width
        videoHeightPx = exoPlayer.videoSize.height
        onDispose {
            val wasMidDrag = isScrubbing || exoPlayer.isScrubbingModeEnabled || skipPauseSaveAfterCancelledScrub
            endScrubbing(seekFinal = false, persistPosition = false)
            syncKeepScreenOnWindowFlag(targetWindow, keepScreenOn = false)
            playerViewRef?.keepScreenOn = false
            if (!wasMidDrag) {
                persistCurrentPlaybackPosition(force = true)
            }
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            if (!isScrubbing) {
                currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            val dur = exoPlayer.duration
            durationMs = if (dur != C.TIME_UNSET && dur > 0L) dur else 0L
            if (exoPlayer.isPlaying && !isScrubbing && !exoPlayer.isScrubbingModeEnabled) {
                persistCurrentPlaybackPosition(force = false)
            }
            delay(250L)
        }
    }

    Box(
        contentAlignment = Alignment.Center,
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
            val effectiveAspectMode = if (isInPipMode) VideoAspectMode.FIT else aspectMode
            val targetResizeMode = resolvePlayerResizeMode(effectiveAspectMode)
            val targetBoxPx = computeAspectContainerSizePx(
                mode = effectiveAspectMode,
                containerWidthPx = containerWidthPx,
                containerHeightPx = containerHeightPx,
                videoWidthPx = videoWidthPx,
                videoHeightPx = videoHeightPx
            )
            val hasSizedFrame = minOf(
                targetBoxPx.first,
                targetBoxPx.second,
                containerWidthPx,
                containerHeightPx
            ) > 0
            val playerFrameModifier = if (hasSizedFrame) {
                Modifier.size(
                    width = with(density) { targetBoxPx.first.toDp() },
                    height = with(density) { targetBoxPx.second.toDp() }
                )
            } else {
                Modifier.fillMaxSize()
            }

            LaunchedEffect(playerViewRef, activeSubtitleBackground) {
                playerViewRef?.let { applySubtitleStyle(it, activeSubtitleBackground) }
            }

            AndroidView(
                factory = { ctx ->
                    (
                        android.view.LayoutInflater.from(ctx).inflate(
                            com.nizhal.gallery.feature.viewer.R.layout.view_texture_player,
                            null,
                            false
                        ) as PlayerView
                        ).apply {
                        useController = false
                        isClickable = false
                        isFocusable = false
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                        setKeepContentOnPlayerReset(true)
                        player = exoPlayer
                        resizeMode = targetResizeMode
                        keepScreenOn = shouldKeepScreenOn
                        applySubtitleStyle(this, activeSubtitleBackground)
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        playerViewRef = this
                    }
                },
                update = { playerView ->
                    playerViewRef = playerView
                    if (playerView.player !== exoPlayer) {
                        playerView.player = exoPlayer
                    }
                    if (playerView.resizeMode != targetResizeMode) {
                        playerView.resizeMode = targetResizeMode
                        playerView.requestLayout()
                    }
                    if (playerView.keepScreenOn != shouldKeepScreenOn) {
                        playerView.keepScreenOn = shouldKeepScreenOn
                    }
                },
                modifier = playerFrameModifier
            )

            // Gesture surface sits above PlayerView and beneath interactive HUD buttons (disabled in PiP)
            if (!isInPipMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(exoPlayer, isActivePage) {
                            detectTapGestures(
                                onTap = { tapOffset ->
                                    val width = containerWidthPx.toFloat().coerceAtLeast(1f)
                                    val tapForwardBurst = seekFeedbackVisible &&
                                        seekFeedbackDeltaMs > 0L &&
                                        tapOffset.x > width * 0.6f
                                    val tapBackwardBurst = seekFeedbackVisible &&
                                        seekFeedbackDeltaMs < 0L &&
                                        tapOffset.x < width * 0.4f
                                    when {
                                        tapForwardBurst -> seekBy(+SEEK_STEP_MS)
                                        tapBackwardBurst -> seekBy(-SEEK_STEP_MS)
                                        else -> onToggleControls()
                                    }
                                },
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

            AnimatedVisibility(
                visible = !isInPipMode && subtitleStatusMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 72.dp, start = 24.dp, end = 24.dp)
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = subtitleStatusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }

            // Double-Tap / Button Seek Overlay (transparent over live playing video, zero background dim/freeze)
            AnimatedVisibility(
                visible = !isInPipMode && seekFeedbackVisible && seekFeedbackDeltaMs != 0L,
                enter = fadeIn(animationSpec = tween(durationMillis = 120)),
                exit = fadeOut(animationSpec = tween(durationMillis = 220)),
                modifier = Modifier.fillMaxSize()
            ) {
                DoubleTapSeekAnimationOverlay(
                    deltaMs = seekFeedbackDeltaMs,
                    pulseToken = seekFeedbackToken,
                    reduceAnimations = reduceAnimations
                )
            }

            // Brief Aspect Ratio Mode Overlay Pill
            AnimatedVisibility(
                visible = !isInPipMode && aspectOverlayVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text(
                        text = stringResource(aspectModeLabelRes(aspectMode)),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }

            // Bottom Integrated Player Controls (Seek Bar + Timestamps + Transport + Utility Actions)
            AnimatedVisibility(
                visible = !isInPipMode && controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                val safeBottomInsets = WindowInsets.navigationBars
                    .union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                val extraBottomPadding = bottomOverlayPadding.coerceIn(4.dp, 16.dp)
                val displayPosMs = if (isScrubbing) scrubPositionMs else currentPosMs
                val sliderFraction = computeProgressFraction(displayPosMs, durationMs)

                Box(
                    contentAlignment = Alignment.BottomCenter,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.52f),
                                    Color.Black.copy(alpha = 0.86f)
                                )
                            )
                        )
                        .windowInsetsPadding(safeBottomInsets)
                        .padding(
                            start = 12.dp,
                            end = 12.dp,
                            top = if (isLandscape) 12.dp else 18.dp,
                            bottom = extraBottomPadding
                        )
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(if (isLandscape) 2.dp else 4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 760.dp)
                    ) {
                        // Aligned Seek Bar with inline start/end timestamps
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = displayPosMs.formatDuration(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = Color.White
                            )
                            Slider(
                                value = sliderFraction,
                                onValueChange = { fraction ->
                                    onScrubChange(fraction)
                                },
                                onValueChangeFinished = {
                                    endScrubbing(seekFinal = true, persistPosition = true)
                                    controlsInteractionVersion += 1
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            val endTimeLabel = if (showRemainingTime) {
                                formatRemainingDuration(displayPosMs, durationMs)
                            } else {
                                durationMs.formatDuration()
                            }
                            val toggleRemainingDesc = stringResource(R.string.cd_toggle_remaining_time)
                            Text(
                                text = endTimeLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.82f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        val next = !showRemainingTime
                                        showRemainingTime = next
                                        setHostShowRemainingTime(next)
                                        controlsInteractionVersion += 1
                                    }
                                    .semantics {
                                        role = Role.Button
                                        contentDescription = toggleRemainingDesc
                                    }
                                    .padding(horizontal = 6.dp, vertical = 6.dp)
                            )
                        }

                        // Unified Transport Controls (left) + Utility Actions (right)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 4.dp else 6.dp)
                            ) {
                                IconButton(
                                    onClick = { seekBy(-SEEK_STEP_MS) },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Replay10,
                                        contentDescription = stringResource(R.string.seek_backward_10s),
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }

                                val displayPlaying = resolveDisplayPlayingState(
                                    isPlaying = isPlaying,
                                    isScrubbing = isScrubbing,
                                    wasPlayingBeforeScrub = wasPlayingBeforeScrub
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = CircleShape,
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    IconButton(
                                        onClick = {
                                            controlsInteractionVersion += 1
                                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        Icon(
                                            imageVector = if (displayPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                            contentDescription = stringResource(
                                                if (displayPlaying) R.string.pause_video else R.string.play_video
                                            ),
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = { seekBy(+SEEK_STEP_MS) },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Forward10,
                                        contentDescription = stringResource(R.string.seek_forward_10s),
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState())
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
                                val hasAnySubtitleTracks = textGroups.isNotEmpty()
                                val subtitlesDisabled =
                                    C.TRACK_TYPE_TEXT in exoPlayer.trackSelectionParameters.disabledTrackTypes
                                val activeTextGroup =
                                    if (subtitlesDisabled) null else textGroups.firstOrNull { isGroupSelected(it) }
                                val isOffSelected = activeTextGroup == null
                                val isSubtitleActive = shouldHighlightSubtitleButton(
                                    hasAvailableTracks = hasAnySubtitleTracks,
                                    hasActiveTrack = !isOffSelected
                                )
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
                                            tint = when {
                                                isSubtitleActive -> MaterialTheme.colorScheme.primary
                                                hasAnySubtitleTracks -> Color.White
                                                else -> Color.White.copy(alpha = 0.6f)
                                            }
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showSubtitleMenu,
                                        onDismissRequest = { showSubtitleMenu = false }
                                    ) {
                                        if (!hasAnySubtitleTracks) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = stringResource(R.string.subtitle_none_embedded),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                },
                                                enabled = false,
                                                onClick = {}
                                            )
                                        } else {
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
                                        }

                                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.subtitle_select_external)) },
                                            leadingIcon = {
                                                Icon(Icons.Filled.AttachFile, contentDescription = null)
                                            },
                                            onClick = {
                                                showSubtitleMenu = false
                                                controlsInteractionVersion += 1
                                                subtitlePickerLauncher.launch(arrayOf("*/*"))
                                            }
                                        )

                                        externalSubtitle?.let { activeExternal ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = stringResource(
                                                            R.string.subtitle_external_label,
                                                            activeExternal.displayName
                                                        ),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                },
                                                enabled = false,
                                                onClick = {}
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = stringResource(R.string.subtitle_remove_external),
                                                        color = MaterialTheme.colorScheme.error
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Filled.Close,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.error
                                                    )
                                                },
                                                onClick = {
                                                    externalSubtitle = null
                                                    trackSelectionVersion += 1
                                                    controlsInteractionVersion += 1
                                                    showSubtitleMenu = false
                                                }
                                            )
                                        }

                                        if (hasAnySubtitleTracks) {
                                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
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
                                }

                                val currentAspectLabel = stringResource(aspectModeLabelRes(aspectMode))
                                IconButton(
                                    onClick = {
                                        aspectMode = aspectMode.next()
                                        aspectOverlayVisible = true
                                        aspectOverlayToken += 1
                                        controlsInteractionVersion += 1
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AspectRatio,
                                        contentDescription = stringResource(R.string.cd_aspect_ratio, currentAspectLabel),
                                        tint = if (aspectMode != VideoAspectMode.FIT) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            Color.White
                                        }
                                    )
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
}

@Composable
private fun GestureLevelBarHud(kind: GestureHudKind, level: Float, compact: Boolean) {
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

internal fun computeProgressFraction(positionMs: Long, durationMs: Long): Float {
    if (durationMs <= 0L) return 0f
    return (positionMs.coerceIn(0L, durationMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
}

internal fun computeSeekTargetMs(currentPosMs: Long, deltaMs: Long, durationMs: Long): Long {
    val safeCurrent = currentPosMs.coerceAtLeast(0L)
    val rawTarget = safeCurrent + deltaMs
    return if (durationMs > 0L) {
        rawTarget.coerceIn(0L, durationMs)
    } else {
        rawTarget.coerceAtLeast(0L)
    }
}

internal fun shouldKeepPlayerScreenOn(
    isActivePage: Boolean,
    isPlaying: Boolean,
    playbackState: Int,
    hasPlaybackError: Boolean,
    isLifecycleStarted: Boolean,
    hasVideoTrack: Boolean
): Boolean {
    return isActivePage &&
        isPlaying &&
        playbackState == Player.STATE_READY &&
        !hasPlaybackError &&
        isLifecycleStarted &&
        hasVideoTrack
}

internal fun syncKeepScreenOnWindowFlag(window: Window?, keepScreenOn: Boolean) {
    window ?: return
    if (keepScreenOn) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    } else {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

@OptIn(UnstableApi::class)
internal fun resolvePlayerResizeMode(mode: VideoAspectMode): Int {
    return when (mode) {
        VideoAspectMode.FIT,
        VideoAspectMode.ORIGINAL -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        VideoAspectMode.FILL,
        VideoAspectMode.RATIO_16_9,
        VideoAspectMode.RATIO_4_3,
        VideoAspectMode.RATIO_1_1 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        VideoAspectMode.CROP -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    }
}

internal fun computeAspectContainerSizePx(
    mode: VideoAspectMode,
    containerWidthPx: Int,
    containerHeightPx: Int,
    videoWidthPx: Int,
    videoHeightPx: Int
): Pair<Int, Int> {
    if (containerWidthPx <= 0 || containerHeightPx <= 0) {
        return containerWidthPx to containerHeightPx
    }
    return when (mode) {
        VideoAspectMode.FIT,
        VideoAspectMode.FILL,
        VideoAspectMode.CROP -> containerWidthPx to containerHeightPx
        VideoAspectMode.RATIO_16_9 -> fitAspectBoxPx(containerWidthPx, containerHeightPx, 16f / 9f)
        VideoAspectMode.RATIO_4_3 -> fitAspectBoxPx(containerWidthPx, containerHeightPx, 4f / 3f)
        VideoAspectMode.RATIO_1_1 -> fitAspectBoxPx(containerWidthPx, containerHeightPx, 1f)
        VideoAspectMode.ORIGINAL -> {
            if (videoWidthPx > 0 && videoHeightPx > 0) {
                val scale = minOf(
                    1f,
                    containerWidthPx.toFloat() / videoWidthPx.toFloat(),
                    containerHeightPx.toFloat() / videoHeightPx.toFloat()
                )
                val targetW = (videoWidthPx * scale).roundToInt().coerceIn(1, containerWidthPx)
                val targetH = (videoHeightPx * scale).roundToInt().coerceIn(1, containerHeightPx)
                targetW to targetH
            } else {
                containerWidthPx to containerHeightPx
            }
        }
    }
}

private fun fitAspectBoxPx(containerWidthPx: Int, containerHeightPx: Int, targetRatio: Float): Pair<Int, Int> {
    val containerRatio = containerWidthPx.toFloat() / containerHeightPx.toFloat()
    return if (containerRatio >= targetRatio) {
        val w = (containerHeightPx * targetRatio).roundToInt().coerceIn(1, containerWidthPx)
        w to containerHeightPx
    } else {
        val h = (containerWidthPx / targetRatio).roundToInt().coerceIn(1, containerHeightPx)
        containerWidthPx to h
    }
}

private fun aspectModeLabelRes(mode: VideoAspectMode): Int = when (mode) {
    VideoAspectMode.FIT -> R.string.aspect_mode_fit
    VideoAspectMode.FILL -> R.string.aspect_mode_fill
    VideoAspectMode.CROP -> R.string.aspect_mode_crop
    VideoAspectMode.RATIO_16_9 -> R.string.aspect_mode_16_9
    VideoAspectMode.RATIO_4_3 -> R.string.aspect_mode_4_3
    VideoAspectMode.RATIO_1_1 -> R.string.aspect_mode_1_1
    VideoAspectMode.ORIGINAL -> R.string.aspect_mode_original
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

internal data class ExternalSubtitleSelection(val uri: Uri, val displayName: String, val mimeType: String)

internal fun resolveSubtitleMimeType(fileName: String?, systemMimeType: String?): String? {
    val ext = fileName?.substringAfterLast('.', "")?.lowercase(Locale.US).orEmpty()
    return when (ext) {
        "srt" -> MimeTypes.APPLICATION_SUBRIP
        "vtt" -> MimeTypes.TEXT_VTT
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        "ttml", "dfxp", "xml" -> MimeTypes.APPLICATION_TTML
        else -> when (systemMimeType?.trim()?.lowercase(Locale.US)) {
            MimeTypes.APPLICATION_SUBRIP, "application/srt", "text/srt" -> MimeTypes.APPLICATION_SUBRIP
            MimeTypes.TEXT_VTT -> MimeTypes.TEXT_VTT
            MimeTypes.TEXT_SSA, "text/x-ssa", "text/x-ass", "application/x-ass" -> MimeTypes.TEXT_SSA
            MimeTypes.APPLICATION_TTML -> MimeTypes.APPLICATION_TTML
            else -> null
        }
    }
}

internal fun buildPlayerMediaItem(uri: Uri, externalSubtitle: ExternalSubtitleSelection? = null): Media3Item {
    val builder = Media3Item.Builder().setUri(uri)
    if (externalSubtitle != null) {
        val config = Media3Item.SubtitleConfiguration.Builder(externalSubtitle.uri)
            .setMimeType(externalSubtitle.mimeType)
            .setLabel(externalSubtitle.displayName)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        builder.setSubtitleConfigurations(listOf(config))
    }
    return builder.build()
}

internal fun shouldHighlightSubtitleButton(hasAvailableTracks: Boolean, hasActiveTrack: Boolean): Boolean =
    hasAvailableTracks && hasActiveTrack

@Composable
private fun DoubleTapSeekAnimationOverlay(deltaMs: Long, pulseToken: Int, reduceAnimations: Boolean) {
    val isForward = deltaMs >= 0L
    val pulseProgress = remember { Animatable(0f) }

    LaunchedEffect(pulseToken, reduceAnimations) {
        if (reduceAnimations) {
            pulseProgress.snapTo(1f)
        } else {
            pulseProgress.snapTo(0f)
            pulseProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
            )
        }
    }

    val p = pulseProgress.value
    val iconScale = if (reduceAnimations) 1f else 0.9f + (0.2f * kotlin.math.sin(p * kotlin.math.PI).toFloat())
    val rippleAlpha = if (reduceAnimations) 0.16f else (0.28f * (1f - p * 0.55f)).coerceIn(0f, 0.28f)

    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension * (0.42f + 0.34f * p)
            val centerX = if (isForward) size.width * 0.88f else size.width * 0.12f
            val center = Offset(centerX, size.height * 0.5f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = rippleAlpha),
                        Color.White.copy(alpha = rippleAlpha * 0.35f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius.coerceAtLeast(1f)
                ),
                center = center,
                radius = radius
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .align(if (isForward) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(horizontal = 36.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((-6).dp),
                modifier = Modifier.graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                }
            ) {
                val chevronCount = 3
                val order = if (isForward) (0 until chevronCount) else (chevronCount - 1 downTo 0)
                order.forEach { step ->
                    val phase = ((p * 1.4f) - step * 0.22f).coerceIn(0f, 1f)
                    val chevronAlpha = if (reduceAnimations) {
                        0.9f
                    } else {
                        0.32f + 0.68f * kotlin.math.sin(phase * kotlin.math.PI).toFloat()
                    }
                    Icon(
                        imageVector = if (isForward) Icons.Filled.ChevronRight else Icons.Filled.ChevronLeft,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = chevronAlpha.coerceIn(0.25f, 1f)),
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Surface(
                color = Color.Black.copy(alpha = 0.58f),
                shape = RoundedCornerShape(20.dp)
            ) {
                val secArg = formatSeekSecondsArg(deltaMs)
                Text(
                    text = stringResource(
                        if (isForward) R.string.seek_delta_forward else R.string.seek_delta_backward,
                        secArg
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    }
}

internal fun computeSaveablePlaybackPosition(positionMs: Long, durationMs: Long, isEnded: Boolean): Long {
    if (isEnded || positionMs < 1_000L) return 0L
    if (durationMs > 3_000L && positionMs >= durationMs - 1_500L) return 0L
    return positionMs
}

internal fun computeScrubPositionMs(fraction: Float, durationMs: Long): Long {
    if (durationMs <= 0L) return 0L
    return (fraction.coerceIn(0f, 1f) * durationMs).toLong().coerceIn(0L, durationMs)
}

internal fun resolveDisplayPlayingState(isPlaying: Boolean, isScrubbing: Boolean, wasPlayingBeforeScrub: Boolean): Boolean =
    if (isScrubbing) wasPlayingBeforeScrub else isPlaying

internal fun shouldPersistPlaybackPosition(isScrubbing: Boolean, isScrubbingModeEnabled: Boolean): Boolean =
    !isScrubbing && !isScrubbingModeEnabled

internal fun isSeekBurstActive(isFeedbackVisible: Boolean, currentDeltaMs: Long, stepDeltaMs: Long): Boolean {
    if (!isFeedbackVisible || currentDeltaMs == 0L || stepDeltaMs == 0L) return false
    return (currentDeltaMs > 0L) == (stepDeltaMs > 0L)
}

internal fun computeNextSeekFeedbackDelta(isFeedbackVisible: Boolean, currentDeltaMs: Long, stepDeltaMs: Long): Long {
    return if (isSeekBurstActive(isFeedbackVisible, currentDeltaMs, stepDeltaMs)) {
        currentDeltaMs + stepDeltaMs
    } else {
        stepDeltaMs
    }
}

internal fun formatSeekSecondsArg(deltaMs: Long): Int = (abs(deltaMs) / 1000L).toInt().coerceAtLeast(1)

private fun resolveOpenableDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment
}

@OptIn(UnstableApi::class)
private class DelegatingVaultOrLocalDataSource(
    private val vaultVideoUri: Uri,
    private val vaultSourceFactory: () -> DataSource,
    private val localSource: DataSource
) : DataSource {
    private var activeSource: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        localSource.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val useVault = dataSpec.uri == vaultVideoUri || "vault".equals(dataSpec.uri.scheme, ignoreCase = true)
        val selected = if (useVault) vaultSourceFactory() else localSource
        activeSource = selected
        return selected.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        return activeSource?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
    }

    override fun getUri(): Uri? = activeSource?.uri

    override fun close() {
        try {
            activeSource?.close()
        } finally {
            activeSource = null
        }
    }
}
