package com.nizhal.gallery.core.media.repository

import android.content.IntentSender
import android.net.Uri
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.database.entity.ExcludedFolderEntity
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.media.model.Album
import com.nizhal.gallery.core.media.model.FileHashInfo
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.model.MediaMetadataInfo
import kotlinx.coroutines.flow.Flow

const val HIDDEN_FILES_ALBUM_ID = "hidden_files"

interface MediaRepository {
    fun getMedia(
        filter: MediaFilter = MediaFilter.ALL,
        sortOrder: MediaSortOrder = MediaSortOrder.DATE_DESC,
        includeHidden: Boolean = false
    ): Flow<List<MediaItem>>

    fun getMediaById(id: Long): Flow<MediaItem?>

    fun getMediaByAlbum(
        albumId: String,
        sortOrder: MediaSortOrder = MediaSortOrder.DATE_DESC,
        includeHidden: Boolean = false
    ): Flow<List<MediaItem>>

    fun searchMedia(query: String, includeHidden: Boolean = false): Flow<List<MediaItem>>

    fun getAlbums(
        sortOrder: AlbumSortOrder = AlbumSortOrder.NAME_ASC,
        includeHidden: Boolean = false
    ): Flow<List<Album>>

    fun getAlbumById(albumId: String): Flow<Album?>

    fun getExcludedFolders(): Flow<List<ExcludedFolderEntity>>

    fun getRecentlyDeleted(): Flow<List<RecentlyDeletedEntity>>

    suspend fun refreshMedia()
    suspend fun recordViewed(item: MediaItem)
    suspend fun toggleFavorite(item: MediaItem)
    suspend fun togglePinned(item: MediaItem)
    suspend fun setMediaHidden(items: List<MediaItem>, hidden: Boolean)

    // Custom & Folder Album operations
    suspend fun createCustomAlbum(name: String, parentAlbumId: Long? = null): Long
    suspend fun renameCustomAlbum(albumId: Long, newName: String)
    suspend fun deleteCustomAlbum(albumId: Long)
    suspend fun addMediaToCustomAlbum(albumId: Long, items: List<MediaItem>)
    suspend fun removeMediaFromCustomAlbum(albumId: Long, mediaId: Long)
    suspend fun setAlbumPinned(album: Album, pinned: Boolean)
    suspend fun setAlbumHidden(album: Album, hidden: Boolean)
    suspend fun setAlbumCover(album: Album, coverUri: String?)
    suspend fun excludeFolder(path: String, bucketId: Long?)
    suspend fun includeFolder(path: String)

    // File operations respecting Scoped Storage
    suspend fun copyMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String, stripGps: Boolean = false): Result<Int>
    suspend fun moveMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String): MoveOutcome
    suspend fun renameMediaItem(item: MediaItem, newName: String): RenameOutcome
    suspend fun backupToLocalTrashAndCreateDeleteIntent(
        items: List<MediaItem>,
        moveToTrash: Boolean = true
    ): DeleteRequestOutcome
    suspend fun restoreFromLocalTrash(entity: RecentlyDeletedEntity): Result<Uri>
    suspend fun permanentlyRemoveTrashItem(entity: RecentlyDeletedEntity)
    suspend fun purgeExpiredTrash(
        nowMs: Long = System.currentTimeMillis(),
        maxAgeDays: Int = TrashCryptoEnvelope.DEFAULT_TRASH_RETENTION_DAYS
    ): Int
    suspend fun extractMetadata(item: MediaItem): MediaMetadataInfo
    suspend fun createGpsStrippedCopy(item: MediaItem): Result<Uri>
    suspend fun createShareableUri(item: MediaItem, stripGps: Boolean = false): Result<Uri>
    suspend fun computeFileHashes(uri: Uri): FileHashInfo?
    suspend fun completePendingSystemConfirmation(): DeleteRequestOutcome =
        DeleteRequestOutcome.Completed(0)
    fun clearPendingSystemConfirmation() {}
}

sealed interface DeleteRequestOutcome {
    data class RequiresConfirmation(val intentSender: IntentSender) : DeleteRequestOutcome
    data class Completed(val deletedCount: Int) : DeleteRequestOutcome
    data class Failed(val error: UiText) : DeleteRequestOutcome
}

sealed interface MoveOutcome {
    data class CopiedPendingSourceDelete(val copiedCount: Int, val deleteIntentSender: IntentSender?) : MoveOutcome
    data class Completed(val movedCount: Int) : MoveOutcome
    data class Failed(val error: UiText) : MoveOutcome
}

sealed interface RenameOutcome {
    data object Success : RenameOutcome
    data class RequiresWritePermission(val intentSender: IntentSender) : RenameOutcome
    data class Failed(val error: UiText) : RenameOutcome
}
