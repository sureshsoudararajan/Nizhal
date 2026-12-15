package com.nizhal.gallery.feature.viewer

import android.graphics.Color
import android.net.Uri
import android.view.WindowManager
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import com.nizhal.gallery.core.common.SubtitleBackground
import com.nizhal.gallery.core.common.VideoAspectMode
import com.nizhal.gallery.core.common.formatRemainingDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VideoPlayerUtilsTest {

    @Test
    fun `right half gesture handles sound and left half handles brightness`() {
        assertFalse(isRightSideGesture(startX = 120f, containerWidthPx = 1080))
        assertTrue(isRightSideGesture(startX = 540f, containerWidthPx = 1080))
        assertTrue(isRightSideGesture(startX = 960f, containerWidthPx = 1080))
    }

    @Test
    fun `swiping down to up increases level and up to down decreases level`() {
        val increased = computeSwipeAdjustedLevel(
            currentLevel = 0.40f,
            verticalDragPx = -200f,
            containerHeightPx = 1000f,
            minLevel = 0f,
            maxLevel = 1f
        )
        assertTrue(increased > 0.40f)

        val decreased = computeSwipeAdjustedLevel(
            currentLevel = 0.40f,
            verticalDragPx = 200f,
            containerHeightPx = 1000f,
            minLevel = 0f,
            maxLevel = 1f
        )
        assertTrue(decreased < 0.40f)

        val clampedMax = computeSwipeAdjustedLevel(
            currentLevel = 0.95f,
            verticalDragPx = -500f,
            containerHeightPx = 1000f,
            minLevel = 0.01f,
            maxLevel = 1f
        )
        assertEquals(1f, clampedMax, 0.0001f)

        val clampedBrightnessMin = computeSwipeAdjustedLevel(
            currentLevel = 0.05f,
            verticalDragPx = 500f,
            containerHeightPx = 1000f,
            minLevel = 0.01f,
            maxLevel = 1f
        )
        assertEquals(0.01f, clampedBrightnessMin, 0.0001f)
    }

    @Test
    fun `seek 10 seconds before and after clamps safely to bounds`() {
        assertEquals(0L, computeSeekTargetMs(currentPosMs = 4_000L, deltaMs = -10_000L, durationMs = 60_000L))
        assertEquals(15_000L, computeSeekTargetMs(currentPosMs = 25_000L, deltaMs = -10_000L, durationMs = 60_000L))
        assertEquals(35_000L, computeSeekTargetMs(currentPosMs = 25_000L, deltaMs = 10_000L, durationMs = 60_000L))
        assertEquals(60_000L, computeSeekTargetMs(currentPosMs = 56_000L, deltaMs = 10_000L, durationMs = 60_000L))
        assertEquals(10_000L, computeSeekTargetMs(currentPosMs = 0L, deltaMs = 10_000L, durationMs = 0L))
    }

    @Test
    fun `progress fraction clamps cleanly across valid and zero durations`() {
        assertEquals(0f, computeProgressFraction(positionMs = 1_000L, durationMs = 0L), 0.0001f)
        assertEquals(0f, computeProgressFraction(positionMs = -500L, durationMs = 10_000L), 0.0001f)
        assertEquals(0.5f, computeProgressFraction(positionMs = 5_000L, durationMs = 10_000L), 0.0001f)
        assertEquals(1f, computeProgressFraction(positionMs = 15_000L, durationMs = 10_000L), 0.0001f)
    }

    @Test
    fun `subtitle caption styles match transparent default white and black backgrounds`() {
        val transparent = buildCaptionStyleCompat(SubtitleBackground.TRANSPARENT)
        assertEquals(Color.WHITE, transparent.foregroundColor)
        assertEquals(Color.TRANSPARENT, transparent.backgroundColor)
        assertEquals(Color.TRANSPARENT, transparent.windowColor)
        assertEquals(CaptionStyleCompat.EDGE_TYPE_OUTLINE, transparent.edgeType)
        assertEquals(Color.BLACK, transparent.edgeColor)

        val black = buildCaptionStyleCompat(SubtitleBackground.BLACK)
        assertEquals(Color.WHITE, black.foregroundColor)
        assertEquals(Color.BLACK, black.backgroundColor)
        assertEquals(CaptionStyleCompat.EDGE_TYPE_NONE, black.edgeType)

        val white = buildCaptionStyleCompat(SubtitleBackground.WHITE)
        assertEquals(Color.BLACK, white.foregroundColor)
        assertEquals(Color.WHITE, white.backgroundColor)
        assertEquals(CaptionStyleCompat.EDGE_TYPE_NONE, white.edgeType)
    }

    @Test
    fun `subtitle button highlights only when tracks exist and subtitles are active`() {
        assertFalse(shouldHighlightSubtitleButton(hasAvailableTracks = false, hasActiveTrack = false))
        assertFalse(shouldHighlightSubtitleButton(hasAvailableTracks = false, hasActiveTrack = true))
        assertFalse(shouldHighlightSubtitleButton(hasAvailableTracks = true, hasActiveTrack = false))
        assertTrue(shouldHighlightSubtitleButton(hasAvailableTracks = true, hasActiveTrack = true))
    }

    @Test
    fun `resolveSubtitleMimeType maps standard formats and rejects unrelated files`() {
        assertEquals(MimeTypes.APPLICATION_SUBRIP, resolveSubtitleMimeType("movie.srt", null))
        assertEquals(MimeTypes.TEXT_VTT, resolveSubtitleMimeType("captions.VTT", "application/octet-stream"))
        assertEquals(MimeTypes.TEXT_SSA, resolveSubtitleMimeType("anime.ass", null))
        assertEquals(MimeTypes.APPLICATION_TTML, resolveSubtitleMimeType("timed.ttml", null))
        assertEquals(MimeTypes.TEXT_VTT, resolveSubtitleMimeType("document", "text/vtt"))
        assertNull(resolveSubtitleMimeType("photo.jpg", "image/jpeg"))
    }

    @Test
    fun `buildPlayerMediaItem attaches external subtitle configuration when selected`() {
        val videoUri = Uri.parse("content://media/external/video/media/42")
        val withoutSub = buildPlayerMediaItem(videoUri, externalSubtitle = null)
        assertTrue(withoutSub.localConfiguration?.subtitleConfigurations.orEmpty().isEmpty())

        val subUri = Uri.parse("content://com.android.externalstorage.documents/document/subs.srt")
        val withSub = buildPlayerMediaItem(
            uri = videoUri,
            externalSubtitle = ExternalSubtitleSelection(
                uri = subUri,
                displayName = "subs.srt",
                mimeType = MimeTypes.APPLICATION_SUBRIP
            )
        )
        val subs = withSub.localConfiguration?.subtitleConfigurations.orEmpty()
        assertEquals(1, subs.size)
        assertEquals(subUri, subs.first().uri)
        assertEquals(MimeTypes.APPLICATION_SUBRIP, subs.first().mimeType)
        assertEquals("subs.srt", subs.first().label)
    }

    @Test
    fun `shouldKeepPlayerScreenOn is true only during active started video playback`() {
        assertTrue(
            shouldKeepPlayerScreenOn(
                isActivePage = true,
                isPlaying = true,
                playbackState = Player.STATE_READY,
                hasPlaybackError = false,
                isLifecycleStarted = true,
                hasVideoTrack = true
            )
        )
        assertFalse(
            shouldKeepPlayerScreenOn(
                isActivePage = true,
                isPlaying = false,
                playbackState = Player.STATE_READY,
                hasPlaybackError = false,
                isLifecycleStarted = true,
                hasVideoTrack = true
            )
        )
        assertFalse(
            shouldKeepPlayerScreenOn(
                isActivePage = true,
                isPlaying = true,
                playbackState = Player.STATE_ENDED,
                hasPlaybackError = false,
                isLifecycleStarted = true,
                hasVideoTrack = true
            )
        )
        assertFalse(
            shouldKeepPlayerScreenOn(
                isActivePage = true,
                isPlaying = true,
                playbackState = Player.STATE_IDLE,
                hasPlaybackError = false,
                isLifecycleStarted = true,
                hasVideoTrack = true
            )
        )
        assertFalse(
            shouldKeepPlayerScreenOn(
                isActivePage = true,
                isPlaying = true,
                playbackState = Player.STATE_READY,
                hasPlaybackError = false,
                isLifecycleStarted = false,
                hasVideoTrack = true
            )
        )
        assertFalse(
            shouldKeepPlayerScreenOn(
                isActivePage = true,
                isPlaying = true,
                playbackState = Player.STATE_READY,
                hasPlaybackError = false,
                isLifecycleStarted = true,
                hasVideoTrack = false
            )
        )
        assertFalse(
            shouldKeepPlayerScreenOn(
                isActivePage = false,
                isPlaying = true,
                playbackState = Player.STATE_READY,
                hasPlaybackError = false,
                isLifecycleStarted = true,
                hasVideoTrack = true
            )
        )
    }

    @Test
    fun `syncKeepScreenOnWindowFlag sets and clears FLAG_KEEP_SCREEN_ON cleanly`() {
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).create().get()
        val window = activity.window

        syncKeepScreenOnWindowFlag(window, keepScreenOn = true)
        assertTrue((window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0)

        syncKeepScreenOnWindowFlag(window, keepScreenOn = false)
        assertEquals(0, window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Test
    fun `aspect modes cycle through all 7 modes and compute portrait and landscape boxes`() {
        val cycled = generateSequence(VideoAspectMode.FIT) { it.next() }.take(8).toList()
        assertEquals(
            listOf(
                VideoAspectMode.FIT,
                VideoAspectMode.FILL,
                VideoAspectMode.CROP,
                VideoAspectMode.RATIO_16_9,
                VideoAspectMode.RATIO_4_3,
                VideoAspectMode.RATIO_1_1,
                VideoAspectMode.ORIGINAL,
                VideoAspectMode.FIT
            ),
            cycled
        )

        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, resolvePlayerResizeMode(VideoAspectMode.FIT))
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FILL, resolvePlayerResizeMode(VideoAspectMode.FILL))
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, resolvePlayerResizeMode(VideoAspectMode.CROP))
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FILL, resolvePlayerResizeMode(VideoAspectMode.RATIO_16_9))
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, resolvePlayerResizeMode(VideoAspectMode.ORIGINAL))

        // Portrait 1080x2400 -> 16:9 fits width 1080, height 608
        assertEquals(1080 to 608, computeAspectContainerSizePx(VideoAspectMode.RATIO_16_9, 1080, 2400, 1920, 1080))
        // Landscape 2400x1080 -> 4:3 fits height 1080, width 1440
        assertEquals(1440 to 1080, computeAspectContainerSizePx(VideoAspectMode.RATIO_4_3, 2400, 1080, 1920, 1080))
        // Square 1:1
        assertEquals(1080 to 1080, computeAspectContainerSizePx(VideoAspectMode.RATIO_1_1, 1080, 2400, 1920, 1080))
        // Original keeps smaller video at native 640x480 and scales oversized 3840x2160 to 1080x608
        assertEquals(640 to 480, computeAspectContainerSizePx(VideoAspectMode.ORIGINAL, 1080, 2400, 640, 480))
        assertEquals(1080 to 608, computeAspectContainerSizePx(VideoAspectMode.ORIGINAL, 1080, 2400, 3840, 2160))
    }

    @Test
    fun `formatRemainingDuration updates live across seconds and hours`() {
        assertEquals("-0:00", formatRemainingDuration(0L, 0L))
        assertEquals("-2:05", formatRemainingDuration(5_000L, 130_000L))
        assertEquals("-1:00:05", formatRemainingDuration(60_000L, 3_665_000L))
    }
}
