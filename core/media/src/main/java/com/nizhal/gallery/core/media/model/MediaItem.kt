package com.nizhal.gallery.core.media.model

import android.net.Uri

data class MediaItem(
    val id: Long,
    val uri: Uri,
    val name: String,
    val path: String,
    val relativePath: String = "",
    val mimeType: String,
    val dateAdded: Long,
    val dateModified: Long,
    val dateTaken: Long,
    val size: Long,
    val width: Int,
    val height: Int,
    val duration: Long = 0L,
    val bucketId: Long = 0L,
    val bucketName: String = "",
    val orientation: Int = 0,
    val isFavorite: Boolean = false,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false,
    val isTrashed: Boolean = false,
) {
    val isVideo: Boolean get() = mimeType.startsWith("video/")
    val isImage: Boolean get() = mimeType.startsWith("image/")
    val isGif: Boolean get() = mimeType == "image/gif"
    val effectiveTimestampMillis: Long
        get() = when {
            dateTaken > 0L -> dateTaken
            dateModified > 0L -> if (dateModified < 10_000_000_000L) dateModified * 1000L else dateModified
            else -> if (dateAdded < 10_000_000_000L) dateAdded * 1000L else dateAdded
        }
}
