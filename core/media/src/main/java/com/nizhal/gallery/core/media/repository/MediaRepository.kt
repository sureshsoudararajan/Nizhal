package com.nizhal.gallery.core.media.repository

import android.content.IntentSender
import android.net.Uri
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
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
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

const val HIDDEN_FILES_ALBUM_ID = "hidden_files"

interface MediaRepository {
    fun getMedia(
        filter: MediaFilter = MediaFilter.ALL,
        sortOrder: MediaSortOrder = MediaSortOrder.DATE_DESC,
        includeHidden: Boolean = false
    ): Flow<List<MediaItem>>

    @OptIn(ExperimentalCoroutinesApi::class)
    fun getPagedMedia(
        filter: MediaFilter = MediaFilter.ALL,
        sortOrder: MediaSortOrder = MediaSortOrder.DATE_DESC,
        searchQuery: String = "",
        includeHidden: Boolean = false,
        contentMatchIds: Set<Long> = emptySet(),
        matchIdsOnly: Boolean = false
    ): Flow<PagingData<MediaItem>> = getMedia(filter = filter, sortOrder = sortOrder, includeHidden = includeHidden).flatMapLatest { list ->
        val q = searchQuery.trim().lowercase(Locale.getDefault())
        val filtered = when {
            matchIdsOnly -> list.filter { it.id in contentMatchIds }
            q.isEmpty() -> list
            else -> list.filter {
                it.name.lowercase(Locale.getDefault()).contains(q) ||
                    it.bucketName.lowercase(Locale.getDefault()).contains(q) ||
                    it.mimeType.lowercase(Locale.getDefault()).contains(q) ||
                    it.id in contentMatchIds
            }
        }
        Pager(
            config = PagingConfig(
                pageSize = 90,
                prefetchDistance = 45,
                initialLoadSize = 180,
                enablePlaceholders = false
            ),
            pagingSourceFactory = { ListWindowPagingSource(filtered) }
        ).flow
    }

    suspend fun getFilteredMediaIds(
        filter: MediaFilter = MediaFilter.ALL,
        sortOrder: MediaSortOrder = MediaSortOrder.DATE_DESC,
        searchQuery: String = "",
        includeHidden: Boolean = false,
        contentMatchIds: Set<Long> = emptySet(),
        matchIdsOnly: Boolean = false
    ): List<Long> {
        val list = getMedia(filter = filter, sortOrder = sortOrder, includeHidden = includeHidden).first()
        val q = searchQuery.trim().lowercase(Locale.getDefault())
        return when {
            matchIdsOnly -> list.filter { it.id in contentMatchIds }.map { it.id }
            q.isEmpty() -> list.map { it.id }
            else -> list.filter {
                it.name.lowercase(Locale.getDefault()).contains(q) ||
                    it.bucketName.lowercase(Locale.getDefault()).contains(q) ||
                    it.mimeType.lowercase(Locale.getDefault()).contains(q) ||
                    it.id in contentMatchIds
            }.map { it.id }
        }
    }

    suspend fun getMediaItemsByIds(ids: Set<Long>): List<MediaItem> {
        if (ids.isEmpty()) return emptyList()
        return getMedia(MediaFilter.ALL, MediaSortOrder.DATE_DESC, includeHidden = true)
            .first()
            .filter { it.id in ids }
    }

    fun getMediaById(id: Long): Flow<MediaItem?>

    fun getMediaByAlbum(
        albumId: String,
        sortOrder: MediaSortOrder = MediaSortOrder.DATE_DESC,
        includeHidden: Boolean = false
    ): Flow<List<MediaItem>>

    fun searchMedia(query: String, includeHidden: Boolean = false): Flow<List<MediaItem>>

    fun getAlbums(sortOrder: AlbumSortOrder = AlbumSortOrder.NAME_ASC, includeHidden: Boolean = false): Flow<List<Album>>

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
    suspend fun backupToLocalTrashAndCreateDeleteIntent(items: List<MediaItem>, moveToTrash: Boolean = true): DeleteRequestOutcome
    suspend fun restoreFromLocalTrash(entity: RecentlyDeletedEntity): Result<Uri>
    suspend fun permanentlyRemoveTrashItem(entity: RecentlyDeletedEntity)
    suspend fun decryptTrashThumbnailBytes(entity: RecentlyDeletedEntity, maxDim: Int = 360): ByteArray? = null
    suspend fun decryptTrashToTempFile(entity: RecentlyDeletedEntity, targetFile: java.io.File): Result<java.io.File> =
        Result.failure(UnsupportedOperationException("Trash preview unsupported"))
    suspend fun secureDeleteTrashTempFile(file: java.io.File) {
        file.delete()
    }
    suspend fun purgeExpiredTrash(
        nowMs: Long = System.currentTimeMillis(),
        maxAgeDays: Int = TrashCryptoEnvelope.DEFAULT_TRASH_RETENTION_DAYS
    ): Int
    fun getTrashQuotaBytes(): Long = 1_073_741_824L
    suspend fun extractMetadata(item: MediaItem): MediaMetadataInfo
    suspend fun createGpsStrippedCopy(item: MediaItem): Result<Uri>
    suspend fun createShareableUri(item: MediaItem, stripGps: Boolean = false): Result<Uri>
    suspend fun computeFileHashes(uri: Uri): FileHashInfo?
    suspend fun computeFileHash(uri: Uri, algorithm: com.nizhal.gallery.core.media.model.HashAlgorithm): String? {
        val all = computeFileHashes(uri) ?: return null
        return when (algorithm) {
            com.nizhal.gallery.core.media.model.HashAlgorithm.MD5 -> all.md5
            com.nizhal.gallery.core.media.model.HashAlgorithm.SHA1 -> all.sha1
            com.nizhal.gallery.core.media.model.HashAlgorithm.SHA256 -> all.sha256
            com.nizhal.gallery.core.media.model.HashAlgorithm.SHA512 -> all.sha512
        }
    }
    suspend fun completePendingSystemConfirmation(): DeleteRequestOutcome = DeleteRequestOutcome.Completed(0)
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
