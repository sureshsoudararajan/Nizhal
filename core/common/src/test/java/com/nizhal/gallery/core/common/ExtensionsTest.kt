package com.nizhal.gallery.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionsTest {

    @Test
    fun `formatFileSize formats bytes KB MB GB accurately`() {
        assertEquals("0 B", 0L.formatFileSize())
        assertEquals("512 B", 512L.formatFileSize())
        assertEquals("1 KB", 1024L.formatFileSize())
        assertEquals("1.5 KB", 1536L.formatFileSize())
        assertEquals("1 MB", (1024L * 1024L).formatFileSize())
        assertEquals("2 GB", (2L * 1024L * 1024L * 1024L).formatFileSize())
    }

    @Test
    fun `formatDuration formats mm ss and h mm ss`() {
        assertEquals("0:00", 0L.formatDuration())
        assertEquals("0:45", 45_000L.formatDuration())
        assertEquals("2:05", 125_000L.formatDuration())
        assertEquals("1:01:05", 3_665_000L.formatDuration())
    }

    @Test
    fun `formatRemainingDuration formats negative mm ss and h mm ss with clamping`() {
        assertEquals("-0:00", formatRemainingDuration(positionMs = 0L, durationMs = 0L))
        assertEquals("-1:30", formatRemainingDuration(positionMs = 0L, durationMs = 90_000L))
        assertEquals("-0:45", formatRemainingDuration(positionMs = 45_000L, durationMs = 90_000L))
        assertEquals("-0:00", formatRemainingDuration(positionMs = 90_000L, durationMs = 90_000L))
        assertEquals("-0:00", formatRemainingDuration(positionMs = 120_000L, durationMs = 90_000L))
        assertEquals("-1:30", formatRemainingDuration(positionMs = -500L, durationMs = 90_000L))
        assertEquals("-1:01:05", formatRemainingDuration(positionMs = 10_000L, durationMs = 3_675_000L))
    }

    @Test
    fun `mime type and extension helpers identify image and video types`() {
        assertTrue("image/jpeg".isImageMimeType())
        assertFalse("image/jpeg".isVideoMimeType())
        assertTrue("video/mp4".isVideoMimeType())
        assertTrue("image/webp".isSupportedMediaType())
        assertTrue("video/mp4".isSupportedMediaType())
        assertTrue("application/x-matroska".isSupportedMediaType())
        assertEquals("jpg", "photo.JPG".getFileExtension())
        assertEquals("image/jpeg", "jpg".extensionToMimeType())
        assertEquals("video/mp4", "mp4".extensionToMimeType())
        assertEquals("video/x-matroska", "mkv".extensionToMimeType())
    }

    @Test
    fun `video fallback helper identifies mkv and rejects audio or text files`() {
        assertTrue(isVideoMediaFile(name = "movie.mkv", mimeType = "video/x-matroska"))
        assertTrue(isVideoMediaFile(name = "movie.MKV", mimeType = "application/x-matroska"))
        assertTrue(isVideoMediaFile(name = "movie.mkv", mimeType = "application/octet-stream"))
        assertTrue(isVideoMediaFile(name = "movie.mkv", mimeType = ""))
        assertTrue(isVideoMediaFile(name = "clip.avi", mimeType = ""))
        assertTrue(isVideoMediaFile(name = "clip.mov", mimeType = ""))
        assertTrue(isVideoMediaFile(name = "clip.webm", mimeType = ""))
        assertFalse(isVideoMediaFile(name = "audio.mka", mimeType = "audio/x-matroska"))
        assertFalse(isVideoMediaFile(name = "index.ts", mimeType = "text/plain"))
        assertFalse(isVideoMediaFile(name = "photo.jpg", mimeType = "image/jpeg"))
        assertEquals("video/x-matroska", resolveVideoMimeType("application/x-matroska", "movie.mkv"))
        assertEquals("video/x-matroska", resolveVideoMimeType(null, "movie.mkv"))
    }

    @Test
    fun `aspectRatioLabel simplifies resolution ratios`() {
        assertEquals("16:9", 1920.aspectRatioLabel(1080))
        assertEquals("4:3", 4000.aspectRatioLabel(3000))
        assertEquals("1:1", 1024.aspectRatioLabel(1024))
        assertEquals("—", 0.aspectRatioLabel(1080))
    }
}
