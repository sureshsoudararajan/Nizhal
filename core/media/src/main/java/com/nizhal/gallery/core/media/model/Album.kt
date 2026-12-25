package com.nizhal.gallery.core.media.model

import android.net.Uri

data class Album(
    val id: String,
    val bucketId: Long? = null,
    val customAlbumId: Long? = null,
    val parentAlbumId: Long? = null,
    val name: String,
    val folderPath: String = "",
    val coverUri: Uri?,
    val mediaCount: Int,
    val photoCount: Int = 0,
    val videoCount: Int = 0,
    val totalSizeBytes: Long = 0L,
    val lastModified: Long,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false,
    val isCustom: Boolean = false,
    val hasCustomCover: Boolean = false
)
