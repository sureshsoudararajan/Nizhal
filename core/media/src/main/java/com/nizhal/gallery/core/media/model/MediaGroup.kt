package com.nizhal.gallery.core.media.model

data class MediaGroup(
    val key: String,
    val dateLabel: String,
    val items: List<MediaItem>,
)
