package com.nizhal.gallery.feature.viewer

import android.graphics.Color
import androidx.media3.ui.CaptionStyleCompat
import com.nizhal.gallery.core.common.SubtitleBackground
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
