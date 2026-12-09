package com.nizhal.gallery.core.media.model

import android.net.Uri
import com.nizhal.gallery.core.common.isVideoMediaFile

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
    val isTrashed: Boolean = false
) {
    val isVideo: Boolean get() = isVideoMediaFile(name = name, path = path, mimeType = mimeType)
    val isImage: Boolean get() = !isVideo && mimeType.startsWith("image/", ignoreCase = true)
    val isGif: Boolean get() = mimeType.equals("image/gif", ignoreCase = true)
    val effectiveTimestampMillis: Long
        get() = when {
            dateTaken > 0L -> dateTaken
            dateModified > 0L -> if (dateModified < 10_000_000_000L) dateModified * 1000L else dateModified
            else -> if (dateAdded < 10_000_000_000L) dateAdded * 1000L else dateAdded
        }
}
