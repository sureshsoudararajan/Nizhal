package com.nizhal.gallery.feature.albums

import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.database.entity.ExcludedFolderEntity
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.model.Album
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.HIDDEN_FILES_ALBUM_ID
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.media.repository.MoveOutcome
import com.nizhal.gallery.core.media.repository.RenameOutcome
import com.nizhal.gallery.core.security.VaultManager
import com.nizhal.gallery.core.security.VaultSourceDescriptor
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AlbumsUiState(
    val isLoading: Boolean = true,
    val albums: List<Album> = emptyList(),
    val hiddenFilesAlbum: Album? = null,
    val excludedFolders: List<ExcludedFolderEntity> = emptyList(),
    val trashCount: Int = 0,
    val trashTotalBytes: Long = 0L,
    val trashQuotaBytes: Long = 1_073_741_824L,
    val latestTrashEntity: com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity? = null,
    val searchQuery: String = "",
    val preferences: UserPreferences = UserPreferences(),
    val processingMessage: UiText? = null
)

sealed interface AlbumsEvent {
    data class ShowMessage(val message: UiText) : AlbumsEvent
    data class LaunchIntentSender(val intentSender: IntentSender) : AlbumsEvent
}

@HiltViewModel
class AlbumsViewModel @Inject constructor(
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val vaultManager: VaultManager
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val processingMessage = MutableStateFlow<UiText?>(null)
    private val _events = MutableSharedFlow<AlbumsEvent>()
    val events = _events.asSharedFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val albumsFlow = preferencesRepository.userPreferences.flatMapLatest { prefs ->
        mediaRepository.getAlbums(
            sortOrder = prefs.albumSortOrder,
            includeHidden = prefs.showHiddenAlbums
        )
    }

    private val hiddenMediaFlow = mediaRepository.getMediaByAlbum(
        albumId = HIDDEN_FILES_ALBUM_ID,
        includeHidden = true
    )

    private val metaFlow = combine(
        searchQuery,
        processingMessage,
        mediaRepository.getRecentlyDeleted()
    ) { q, msg, trash ->
        Triple(q, msg, trash)
    }

    val uiState: StateFlow<AlbumsUiState> = combine(
        albumsFlow,
        hiddenMediaFlow,
        mediaRepository.getExcludedFolders(),
        preferencesRepository.userPreferences,
        metaFlow
    ) { albums, hiddenItems, excluded, prefs, meta ->
        val query = meta.first
        val procMsg = meta.second
        val trashItems = meta.third
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) {
            albums
        } else {
            albums.filter {
                it.name.lowercase().contains(q)
            }
        }
        val hiddenAlbum = if (hiddenItems.isNotEmpty() && (q.isEmpty() || "hidden files".contains(q))) {
            Album(
                id = HIDDEN_FILES_ALBUM_ID,
                name = "Hidden Files",
                coverUri = hiddenItems.firstOrNull()?.uri,
                mediaCount = hiddenItems.size,
                photoCount = hiddenItems.count { it.isImage },
                videoCount = hiddenItems.count { it.isVideo },
                totalSizeBytes = hiddenItems.sumOf { it.size },
                lastModified = hiddenItems.maxOfOrNull { it.effectiveTimestampMillis } ?: 0L,
                isHidden = true
            )
        } else {
            null
        }
        AlbumsUiState(
            isLoading = false,
            albums = filtered,
            hiddenFilesAlbum = hiddenAlbum,
            excludedFolders = excluded,
            trashCount = trashItems.size,
            trashTotalBytes = trashItems.sumOf { it.sizeBytes.coerceAtLeast(0L) },
            trashQuotaBytes = mediaRepository.getTrashQuotaBytes(),
            latestTrashEntity = trashItems.maxByOrNull { it.deletedAt },
            searchQuery = query,
            preferences = prefs,
            processingMessage = procMsg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AlbumsUiState()
    )

    suspend fun loadTrashCoverThumbnail(entity: com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity): ByteArray? =
        mediaRepository.decryptTrashThumbnailBytes(entity, maxDim = 256)

    fun observeAlbumMedia(albumId: String): Flow<List<MediaItem>> = mediaRepository.getMediaByAlbum(albumId = albumId, includeHidden = true)

    fun observeAlbum(albumId: String): Flow<Album?> = mediaRepository.getAlbumById(albumId)

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setAlbumSortOrder(order: AlbumSortOrder) {
        viewModelScope.launch {
            preferencesRepository.updateAlbumSortOrder(order)
        }
    }

    fun toggleShowHiddenAlbums() {
        viewModelScope.launch {
            preferencesRepository.updateShowHiddenAlbums(!uiState.value.preferences.showHiddenAlbums)
        }
    }

    fun createCustomAlbum(name: String, parentAlbumId: Long? = null) {
        if (name.isBlank()) return
        viewModelScope.launch {
            mediaRepository.createCustomAlbum(name, parentAlbumId)
            _events.emit(AlbumsEvent.ShowMessage(UiText.StringResource(UiR.string.album_created, name)))
        }
    }

    fun renameCustomAlbum(album: Album, newName: String) {
        val id = album.customAlbumId ?: return
        if (newName.isBlank()) return
        viewModelScope.launch {
            mediaRepository.renameCustomAlbum(id, newName)
        }
    }

    fun deleteCustomAlbum(album: Album) {
        val id = album.customAlbumId ?: return
        viewModelScope.launch {
            mediaRepository.deleteCustomAlbum(id)
        }
    }

    fun togglePinAlbum(album: Album) {
        viewModelScope.launch {
            mediaRepository.setAlbumPinned(album, !album.isPinned)
        }
    }

    fun toggleHideAlbum(album: Album) {
        viewModelScope.launch {
            mediaRepository.setAlbumHidden(album, !album.isHidden)
        }
    }

    fun setAlbumCover(album: Album, coverUri: String?) {
        viewModelScope.launch {
            mediaRepository.setAlbumCover(album, coverUri)
            val msgRes = if (coverUri == null) UiR.string.cover_reset_msg else UiR.string.cover_updated_msg
            _events.emit(AlbumsEvent.ShowMessage(UiText.StringResource(msgRes)))
        }
    }

    fun excludeFolder(album: Album) {
        if (album.folderPath.isBlank()) return
        viewModelScope.launch {
            mediaRepository.excludeFolder(album.folderPath, album.bucketId)
        }
    }

    fun restoreExcludedFolder(path: String) {
        viewModelScope.launch {
            mediaRepository.includeFolder(path)
        }
    }

    fun addMediaToCustomAlbum(customAlbumId: Long, items: List<MediaItem>) {
        viewModelScope.launch {
            mediaRepository.addMediaToCustomAlbum(customAlbumId, items)
            _events.emit(AlbumsEvent.ShowMessage(UiText.StringResource(UiR.string.added_to_album_count, items.size)))
        }
    }

    fun copyMediaToFolder(items: List<MediaItem>, folderName: String) {
        viewModelScope.launch {
            val res = mediaRepository.copyMediaToFolder(items, folderName)
            res.onSuccess { count ->
                _events.emit(
                    AlbumsEvent.ShowMessage(
                        UiText.StringResource(UiR.string.copied_to_folder_count, count, folderName)
                    )
                )
            }.onFailure { err ->
                val detail = err.message
                _events.emit(
                    AlbumsEvent.ShowMessage(
                        if (detail != null) {
                            UiText.DynamicString(detail)
                        } else {
                            UiText.StringResource(UiR.string.copy_failed)
                        }
                    )
                )
            }
        }
    }

    fun moveMediaToFolder(items: List<MediaItem>, folderName: String) {
        viewModelScope.launch {
            when (val outcome = mediaRepository.moveMediaToFolder(items, folderName)) {
                is MoveOutcome.Completed -> {
                    _events.emit(
                        AlbumsEvent.ShowMessage(
                            UiText.StringResource(UiR.string.moved_items_count, outcome.movedCount)
                        )
                    )
                }
                is MoveOutcome.CopiedPendingSourceDelete -> {
                    val sender = outcome.deleteIntentSender
                    if (sender != null) {
                        _events.emit(AlbumsEvent.LaunchIntentSender(sender))
                    } else {
                        _events.emit(
                            AlbumsEvent.ShowMessage(
                                UiText.StringResource(UiR.string.copied_items_count, outcome.copiedCount)
                            )
                        )
                    }
                }
                is MoveOutcome.Failed -> {
                    _events.emit(AlbumsEvent.ShowMessage(outcome.error))
                }
            }
        }
    }

    fun deleteMediaFromAlbum(items: List<MediaItem>, moveToTrash: Boolean = true) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            when (
                val outcome = mediaRepository.backupToLocalTrashAndCreateDeleteIntent(
                    items = items,
                    moveToTrash = moveToTrash
                )
            ) {
                is DeleteRequestOutcome.RequiresConfirmation -> {
                    _events.emit(AlbumsEvent.LaunchIntentSender(outcome.intentSender))
                }
                is DeleteRequestOutcome.Completed -> {
                    val msg = if (moveToTrash) {
                        UiText.StringResource(UiR.string.moved_to_trash_count, outcome.deletedCount)
                    } else {
                        UiText.StringResource(UiR.string.permanently_deleted_count, outcome.deletedCount)
                    }
                    _events.emit(AlbumsEvent.ShowMessage(msg))
                }
                is DeleteRequestOutcome.Failed -> {
                    _events.emit(AlbumsEvent.ShowMessage(outcome.error))
                }
            }
        }
    }

    fun unhideMedia(items: List<MediaItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            mediaRepository.setMediaHidden(items, false)
            _events.emit(AlbumsEvent.ShowMessage(UiText.StringResource(UiR.string.unhid_items_count, items.size)))
        }
    }

    fun moveMediaToVault(items: List<MediaItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            processingMessage.value = UiText.StringResource(UiR.string.encrypting_please_wait, items.size)
            val descriptors = items.map { item ->
                VaultSourceDescriptor(
                    sourceUri = item.uri,
                    originalMediaId = item.id,
                    originalPath = item.path,
                    displayName = item.name,
                    mimeType = item.mimeType,
                    sizeBytes = item.size,
                    isVideo = item.isVideo,
                    originalTimestampMs = item.effectiveTimestampMillis
                )
            }
            val batch = vaultManager.encryptBatchDetailed(descriptors, maxConcurrency = 2)
            val succeededIds = batch.succeededIds.toSet()
            val encryptedItems = items.filter { it.id in succeededIds }
            processingMessage.value = null

            if (encryptedItems.isEmpty()) {
                val reason = batch.failures.values.firstOrNull()
                _events.emit(
                    AlbumsEvent.ShowMessage(
                        if (reason != null) {
                            UiText.StringResource(UiR.string.vault_verification_failed_reason, reason)
                        } else {
                            UiText.StringResource(UiR.string.vault_encrypt_failed_selected)
                        }
                    )
                )
                return@launch
            }

            if (batch.failures.isNotEmpty()) {
                _events.emit(
                    AlbumsEvent.ShowMessage(
                        UiText.StringResource(UiR.string.vault_partial_verification_failed, batch.failures.size)
                    )
                )
            }

            when (
                val outcome = mediaRepository.backupToLocalTrashAndCreateDeleteIntent(
                    items = encryptedItems,
                    moveToTrash = false
                )
            ) {
                is DeleteRequestOutcome.RequiresConfirmation -> {
                    _events.emit(
                        AlbumsEvent.ShowMessage(
                            UiText.StringResource(
                                UiR.string.vault_encrypted_confirm_public_delete,
                                encryptedItems.size
                            )
                        )
                    )
                    _events.emit(AlbumsEvent.LaunchIntentSender(outcome.intentSender))
                }
                is DeleteRequestOutcome.Completed -> {
                    mediaRepository.refreshMedia()
                    _events.emit(
                        AlbumsEvent.ShowMessage(
                            UiText.StringResource(UiR.string.moved_to_vault_count, encryptedItems.size)
                        )
                    )
                }
                is DeleteRequestOutcome.Failed -> {
                    _events.emit(
                        AlbumsEvent.ShowMessage(UiText.StringResource(UiR.string.vault_encrypted_public_kept))
                    )
                }
            }
        }
    }

    fun removeFromCustomAlbum(albumId: String, items: List<MediaItem>) {
        val customId = albumId.removePrefix("custom_").toLongOrNull() ?: return
        viewModelScope.launch {
            items.forEach { mediaRepository.removeMediaFromCustomAlbum(customId, it.id) }
        }
    }

    private var pendingRenameConfirmation: Boolean = false

    fun renameMediaItem(item: MediaItem, newName: String) {
        viewModelScope.launch {
            when (val outcome = mediaRepository.renameMediaItem(item, newName)) {
                is RenameOutcome.Success -> {
                    _events.emit(AlbumsEvent.ShowMessage(UiText.StringResource(UiR.string.renamed_success_msg)))
                }
                is RenameOutcome.RequiresWritePermission -> {
                    pendingRenameConfirmation = true
                    _events.emit(AlbumsEvent.LaunchIntentSender(outcome.intentSender))
                }
                is RenameOutcome.Failed -> {
                    _events.emit(AlbumsEvent.ShowMessage(outcome.error))
                }
            }
        }
    }

    fun onSystemConfirmResult(confirmed: Boolean) {
        if (!confirmed) {
            pendingRenameConfirmation = false
            mediaRepository.clearPendingSystemConfirmation()
            return
        }
        val wasRename = pendingRenameConfirmation
        pendingRenameConfirmation = false
        viewModelScope.launch {
            when (val outcome = mediaRepository.completePendingSystemConfirmation()) {
                is DeleteRequestOutcome.RequiresConfirmation -> {
                    pendingRenameConfirmation = wasRename
                    _events.emit(AlbumsEvent.LaunchIntentSender(outcome.intentSender))
                }
                is DeleteRequestOutcome.Completed -> {
                    mediaRepository.refreshMedia()
                    if (wasRename) {
                        _events.emit(AlbumsEvent.ShowMessage(UiText.StringResource(UiR.string.renamed_success_msg)))
                    }
                }
                is DeleteRequestOutcome.Failed -> {
                    _events.emit(AlbumsEvent.ShowMessage(outcome.error))
                }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch { mediaRepository.refreshMedia() }
    }
}
