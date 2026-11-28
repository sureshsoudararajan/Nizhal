package com.nizhal.gallery.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val mediaId: Long,
    val uri: String,
    val dateAdded: Long
)

@Entity(tableName = "pinned_media")
data class PinnedMediaEntity(
    @PrimaryKey val mediaId: Long,
    val uri: String,
    val pinnedAt: Long
)

@Entity(tableName = "hidden_media")
data class HiddenMediaEntity(
    @PrimaryKey val mediaId: Long,
    val originalPath: String,
    val uri: String,
    val hiddenDate: Long
)

@Entity(tableName = "custom_albums")
data class AlbumEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val coverUri: String? = null,
    val parentAlbumId: Long? = null,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false,
    val sortOrder: Int = 0,
    val dateCreated: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "custom_album_media",
    primaryKeys = ["albumId", "mediaId"]
)
data class CustomAlbumMediaEntity(
    val albumId: Long,
    val mediaId: Long,
    val uri: String,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "folder_album_prefs")
data class FolderAlbumPrefEntity(
    @PrimaryKey val bucketId: Long,
    val customCoverUri: String? = null,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false
)

@Entity(tableName = "recently_viewed")
data class RecentlyViewedEntity(
    @PrimaryKey val mediaId: Long,
    val uri: String,
    val lastViewed: Long
)

@Entity(tableName = "vault_media")
data class VaultMediaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val originalMediaId: Long? = null,
    val originalPath: String,
    val encryptedFileName: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isVideo: Boolean,
    val dateAdded: Long
)

@Entity(tableName = "excluded_folders")
data class ExcludedFolderEntity(
    @PrimaryKey val path: String,
    val bucketId: Long? = null,
    val excludedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "recently_deleted")
data class RecentlyDeletedEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val displayName: String,
    val originalPath: String,
    val trashFilePath: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isVideo: Boolean,
    val deletedAt: Long = System.currentTimeMillis()
)
