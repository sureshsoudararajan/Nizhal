package com.nizhal.gallery.feature.manager

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.IoDispatcher
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.common.getFileExtension
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.media.model.Album
import com.nizhal.gallery.core.media.model.BlurryImageResult
import com.nizhal.gallery.core.media.model.DuplicateGroup
import com.nizhal.gallery.core.media.model.ExportImageFormat
import com.nizhal.gallery.core.media.model.FileHashInfo
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.model.MediaStatisticsSummary
import com.nizhal.gallery.core.media.model.StorageStats
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.media.repository.MediaUtilitiesManager
import com.nizhal.gallery.core.media.repository.MoveOutcome
import com.nizhal.gallery.core.media.repository.RenameOutcome
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

enum class FileSortField { NAME, SIZE, DATE, TYPE }

data class SafEntry(
    val uri: Uri,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val mimeType: String,
    val lastModified: Long
)

data class StorageVolumeUi(
    val description: String,
    val isRemovable: Boolean,
    val state: String
)

data class FileManagerUiState(
    val allItems: List<MediaItem> = emptyList(),
    val filteredFiles: List<MediaItem> = emptyList(),
    val folders: List<String> = emptyList(),
    val selectedFolder: String? = null,
    val searchQuery: String = "",
    val sortField: FileSortField = FileSortField.DATE,
    val sortAscending: Boolean = false,
    val selectedIds: Set<Long> = emptySet(),
    val storageStats: StorageStats? = null,
    val statsSummary: MediaStatisticsSummary? = null,
    val storageVolumes: List<StorageVolumeUi> = emptyList(),
    val safTreeUri: Uri? = null,
    val safEntries: List<SafEntry> = emptyList(),
    val trashItems: List<RecentlyDeletedEntity> = emptyList(),
    val exactDuplicates: List<DuplicateGroup> = emptyList(),
    val similarImages: List<DuplicateGroup> = emptyList(),
    val largeFiles: List<MediaItem> = emptyList(),
    val emptyAlbums: List<Album> = emptyList(),
    val brokenFiles: List<MediaItem> = emptyList(),
    val blurryImages: List<BlurryImageResult> = emptyList(),
    val screenshots: List<MediaItem> = emptyList(),
    val hashInspectName: String? = null,
    val activeFileHashes: FileHashInfo? = null,
    val isComputingHashes: Boolean = false,
    val hashError: UiText? = null,
    val isScanningUtilities: Boolean = false,
    val isBusy: Boolean = false
)

sealed interface ManagerEvent {
    data class ShowMessage(val message: UiText) : ManagerEvent
    data class LaunchIntentSender(val intentSender: IntentSender) : ManagerEvent
    data class ShareUris(val uris: List<Uri>) : ManagerEvent
}

@HiltViewModel
class FileManagerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val mediaRepository: MediaRepository,
    private val utilitiesManager: MediaUtilitiesManager
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val selectedFolder = MutableStateFlow<String?>(null)
    private val sortField = MutableStateFlow(FileSortField.DATE)
    private val sortAscending = MutableStateFlow(false)
    private val selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    private val storageStats = MutableStateFlow<StorageStats?>(null)
    private val statsSummary = MutableStateFlow<MediaStatisticsSummary?>(null)
    private val safTreeUri = MutableStateFlow<Uri?>(null)
    private val safEntries = MutableStateFlow<List<SafEntry>>(emptyList())
    private val exactDuplicates = MutableStateFlow<List<DuplicateGroup>>(emptyList())
    private val similarImages = MutableStateFlow<List<DuplicateGroup>>(emptyList())
    private val largeFiles = MutableStateFlow<List<MediaItem>>(emptyList())
    private val emptyAlbums = MutableStateFlow<List<Album>>(emptyList())
    private val brokenFiles = MutableStateFlow<List<MediaItem>>(emptyList())
    private val blurryImages = MutableStateFlow<List<BlurryImageResult>>(emptyList())
    private val screenshots = MutableStateFlow<List<MediaItem>>(emptyList())
    private val hashInspectName = MutableStateFlow<String?>(null)
    private val activeFileHashes = MutableStateFlow<FileHashInfo?>(null)
    private val isComputingHashes = MutableStateFlow(false)
    private val hashError = MutableStateFlow<UiText?>(null)
    private val isScanningUtilities = MutableStateFlow(false)
    private val isBusy = MutableStateFlow(false)
    private var pendingDeleteToTrash: Boolean = true

    private val _events = MutableSharedFlow<ManagerEvent>()
    val events = _events.asSharedFlow()

    private val baseDataFlow = combine(
        mediaRepository.getMedia(filter = MediaFilter.ALL, includeHidden = true),
        mediaRepository.getAlbums(includeHidden = true),
        mediaRepository.getRecentlyDeleted(),
        selectedFolder,
        searchQuery
    ) { items, albums, trash, folder, query ->
        listOf(items, albums, trash, folder, query)
    }

    val uiState: StateFlow<FileManagerUiState> = combine(
        baseDataFlow,
        combine(sortField, sortAscending, selectedIds, storageStats, statsSummary) { sf, asc, sel, st, sum ->
            listOf(sf, asc, sel, st, sum)
        },
        combine(safTreeUri, safEntries, exactDuplicates, similarImages, largeFiles) { safUri, saf, dup, sim, large ->
            listOf(safUri, saf, dup, sim, large)
        },
        combine(emptyAlbums, brokenFiles, blurryImages, screenshots, isScanningUtilities, isBusy) { vals ->
            vals.toList()
        },
        combine(hashInspectName, activeFileHashes, isComputingHashes, hashError) { hName, hashes, hBusy, hErr ->
            listOf(hName, hashes, hBusy, hErr)
        }
    ) { base, mid, util, flags, hashMeta ->
        @Suppress("UNCHECKED_CAST")
        val items = base[0] as List<MediaItem>
        @Suppress("UNCHECKED_CAST")
        val albums = base[1] as List<Album>
        @Suppress("UNCHECKED_CAST")
        val trash = base[2] as List<RecentlyDeletedEntity>
        val folder = base[3] as String?
        val query = base[4] as String

        val sf = mid[0] as FileSortField
        val asc = mid[1] as Boolean
        @Suppress("UNCHECKED_CAST")
        val selected = mid[2] as Set<Long>
        val st = mid[3] as StorageStats?
        val sum = mid[4] as MediaStatisticsSummary?

        val safUri = util[0] as Uri?
        @Suppress("UNCHECKED_CAST")
        val safList = util[1] as List<SafEntry>
        @Suppress("UNCHECKED_CAST")
        val dups = util[2] as List<DuplicateGroup>
        @Suppress("UNCHECKED_CAST")
        val sims = util[3] as List<DuplicateGroup>
        @Suppress("UNCHECKED_CAST")
        val large = util[4] as List<MediaItem>

        @Suppress("UNCHECKED_CAST")
        val emptyAlb = flags[0] as List<Album>
        @Suppress("UNCHECKED_CAST")
        val broken = flags[1] as List<MediaItem>
        @Suppress("UNCHECKED_CAST")
        val blurry = flags[2] as List<BlurryImageResult>
        @Suppress("UNCHECKED_CAST")
        val screenshotList = flags[3] as List<MediaItem>
        val scanning = flags[4] as Boolean
        val busy = flags[5] as Boolean

        val hName = hashMeta[0] as String?
        val hashes = hashMeta[1] as FileHashInfo?
        val hBusy = hashMeta[2] as Boolean
        val hErr = hashMeta[3] as UiText?

        val folders = items.mapNotNull { item ->
            item.bucketName.takeIf { it.isNotBlank() }
        }.distinct().sorted()

        val q = query.trim().lowercase()
        val filtered = items.filter { item ->
            val matchesFolder = folder == null || item.bucketName == folder
            val matchesQuery = q.isEmpty() ||
                item.name.lowercase().contains(q) ||
                item.mimeType.lowercase().contains(q) ||
                item.name.getFileExtension().contains(q)
            matchesFolder && matchesQuery
        }.let { list ->
            val sorted = when (sf) {
                FileSortField.NAME -> list.sortedBy { it.name.lowercase() }
                FileSortField.SIZE -> list.sortedBy { it.size }
                FileSortField.DATE -> list.sortedBy { it.effectiveTimestampMillis }
                FileSortField.TYPE -> list.sortedBy { it.mimeType }
            }
            if (asc) sorted else sorted.reversed()
        }

        FileManagerUiState(
            allItems = items,
            filteredFiles = filtered,
            folders = folders,
            selectedFolder = folder,
            searchQuery = query,
            sortField = sf,
            sortAscending = asc,
            selectedIds = selected,
            storageStats = st,
            statsSummary = sum,
            storageVolumes = readStorageVolumes(),
            safTreeUri = safUri,
            safEntries = safList,
            trashItems = trash,
            exactDuplicates = dups,
            similarImages = sims,
            largeFiles = large,
            emptyAlbums = emptyAlb,
            brokenFiles = broken,
            blurryImages = blurry,
            screenshots = screenshotList,
            hashInspectName = hName,
            activeFileHashes = hashes,
            isComputingHashes = hBusy,
            hashError = hErr,
            isScanningUtilities = scanning,
            isBusy = busy
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = FileManagerUiState()
    )

    init {
        viewModelScope.launch {
            mediaRepository.getMedia(filter = MediaFilter.ALL, includeHidden = true).collectLatest { items ->
                storageStats.value = utilitiesManager.computeStorageStats(items)
                largeFiles.value = utilitiesManager.findLargeFiles(items)
                brokenFiles.value = utilitiesManager.findZeroByteOrBrokenMedia(items)
                screenshots.value = utilitiesManager.findScreenshots(items)
            }
        }
    }

    private fun readStorageVolumes(): List<StorageVolumeUi> {
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager ?: return emptyList()
        return sm.storageVolumes.map { vol ->
            StorageVolumeUi(
                description = vol.getDescription(context) ?: context.getString(UiR.string.storage_default_label),
                isRemovable = vol.isRemovable,
                state = vol.state
            )
        }
    }

    fun refreshStorageAnalysis() {
        viewModelScope.launch {
            val items = mediaRepository.getMedia(filter = MediaFilter.ALL, includeHidden = true).first()
            val stats = utilitiesManager.computeStorageStats(items)
            storageStats.value = stats
            largeFiles.value = utilitiesManager.findLargeFiles(items)
            brokenFiles.value = utilitiesManager.findZeroByteOrBrokenMedia(items)
        }
    }

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setSelectedFolder(folder: String?) {
        selectedFolder.value = folder
    }

    fun setSort(field: FileSortField) {
        if (sortField.value == field) {
            sortAscending.value = !sortAscending.value
        } else {
            sortField.value = field
            sortAscending.value = field == FileSortField.NAME || field == FileSortField.TYPE
        }
    }

    fun toggleSelect(mediaId: Long) {
        val cur = selectedIds.value
        selectedIds.value = if (mediaId in cur) cur - mediaId else cur + mediaId
    }

    fun clearSelection() {
        selectedIds.value = emptySet()
    }

    fun selectAllVisible() {
        selectedIds.value = uiState.value.filteredFiles.map { it.id }.toSet()
    }

    fun onSafTreeSelected(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            safTreeUri.value = uri
            loadSafEntries(uri)
        }
    }

    private fun loadSafEntries(treeUri: Uri) {
        viewModelScope.launch {
            val entries = withContext(ioDispatcher) {
                val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
                root.listFiles().map { doc ->
                    SafEntry(
                        uri = doc.uri,
                        name = doc.name ?: "Unnamed",
                        isDirectory = doc.isDirectory,
                        sizeBytes = doc.length(),
                        mimeType = doc.type ?: (if (doc.isDirectory) "inode/directory" else "application/octet-stream"),
                        lastModified = doc.lastModified()
                    )
                }.sortedWith(compareByDescending<SafEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
            }
            safEntries.value = entries
        }
    }

    fun deleteSafEntry(entry: SafEntry) {
        val treeUri = safTreeUri.value ?: return
        viewModelScope.launch {
            val deleted = withContext(ioDispatcher) {
                DocumentFile.fromSingleUri(context, entry.uri)?.delete() ?: false
            }
            if (deleted) {
                loadSafEntries(treeUri)
                _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.saf_deleted_msg, entry.name)))
            } else {
                _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.saf_delete_failed_msg, entry.name)))
            }
        }
    }

    fun copySelected(targetFolder: String) {
        val items = uiState.value.allItems.filter { it.id in selectedIds.value }
        if (items.isEmpty()) return
        viewModelScope.launch {
            isBusy.value = true
            mediaRepository.copyMediaToFolder(items, targetFolder)
                .onSuccess { count ->
                    selectedIds.value = emptySet()
                    _events.emit(
                        ManagerEvent.ShowMessage(
                            UiText.StringResource(UiR.string.copied_to_folder_count, count, targetFolder)
                        )
                    )
                }
                .onFailure { err ->
                    val detail = err.message
                    _events.emit(
                        ManagerEvent.ShowMessage(
                            if (detail != null) UiText.DynamicString(detail)
                            else UiText.StringResource(UiR.string.copy_failed)
                        )
                    )
                }
            isBusy.value = false
        }
    }

    fun moveSelected(targetFolder: String) {
        val items = uiState.value.allItems.filter { it.id in selectedIds.value }
        if (items.isEmpty()) return
        viewModelScope.launch {
            isBusy.value = true
            when (val outcome = mediaRepository.moveMediaToFolder(items, targetFolder)) {
                is MoveOutcome.Completed -> {
                    selectedIds.value = emptySet()
                    _events.emit(
                        ManagerEvent.ShowMessage(
                            UiText.StringResource(UiR.string.moved_files_count, outcome.movedCount)
                        )
                    )
                }
                is MoveOutcome.CopiedPendingSourceDelete -> {
                    selectedIds.value = emptySet()
                    val sender = outcome.deleteIntentSender
                    if (sender != null) {
                        _events.emit(ManagerEvent.LaunchIntentSender(sender))
                    } else {
                        _events.emit(
                            ManagerEvent.ShowMessage(
                                UiText.StringResource(UiR.string.copied_files_count, outcome.copiedCount)
                            )
                        )
                    }
                }
                is MoveOutcome.Failed -> {
                    _events.emit(ManagerEvent.ShowMessage(outcome.error))
                }
            }
            isBusy.value = false
        }
    }

    fun renameSelected(newName: String) {
        val item = uiState.value.allItems.firstOrNull { it.id in selectedIds.value } ?: return
        viewModelScope.launch {
            isBusy.value = true
            when (val outcome = mediaRepository.renameMediaItem(item, newName)) {
                is RenameOutcome.Success -> {
                    selectedIds.value = emptySet()
                    _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.renamed_success_msg)))
                }
                is RenameOutcome.RequiresWritePermission -> {
                    _events.emit(ManagerEvent.LaunchIntentSender(outcome.intentSender))
                }
                is RenameOutcome.Failed -> {
                    _events.emit(ManagerEvent.ShowMessage(outcome.error))
                }
            }
            isBusy.value = false
        }
    }

    fun batchRenameSelected(prefix: String) {
        val items = uiState.value.allItems.filter { it.id in selectedIds.value }
        if (items.isEmpty() || prefix.isBlank()) return
        viewModelScope.launch {
            isBusy.value = true
            var successCount = 0
            items.forEachIndexed { idx, item ->
                val ext = item.name.getFileExtension()
                val newName = if (ext.isNotBlank()) "${prefix.trim()}_${idx + 1}.$ext" else "${prefix.trim()}_${idx + 1}"
                if (mediaRepository.renameMediaItem(item, newName) is RenameOutcome.Success) {
                    successCount++
                }
            }
            selectedIds.value = emptySet()
            isBusy.value = false
            _events.emit(
                ManagerEvent.ShowMessage(
                    UiText.StringResource(UiR.string.renamed_partial_count, successCount, items.size)
                )
            )
        }
    }

    fun deleteSelected(moveToTrash: Boolean = true) {
        val items = uiState.value.allItems.filter { it.id in selectedIds.value }
        if (items.isEmpty()) return
        pendingDeleteToTrash = moveToTrash
        viewModelScope.launch {
            isBusy.value = true
            when (
                val outcome = mediaRepository.backupToLocalTrashAndCreateDeleteIntent(
                    items = items,
                    moveToTrash = moveToTrash
                )
            ) {
                is DeleteRequestOutcome.RequiresConfirmation -> {
                    _events.emit(ManagerEvent.LaunchIntentSender(outcome.intentSender))
                }
                is DeleteRequestOutcome.Completed -> {
                    selectedIds.value = emptySet()
                    val msg = if (moveToTrash) {
                        UiText.StringResource(UiR.string.moved_to_trash_count, outcome.deletedCount)
                    } else {
                        UiText.StringResource(UiR.string.permanently_deleted_count, outcome.deletedCount)
                    }
                    _events.emit(ManagerEvent.ShowMessage(msg))
                }
                is DeleteRequestOutcome.Failed -> {
                    _events.emit(ManagerEvent.ShowMessage(outcome.error))
                }
            }
            isBusy.value = false
        }
    }

    fun shareSelected() {
        val items = uiState.value.allItems.filter { it.id in selectedIds.value }
        if (items.isEmpty()) return
        viewModelScope.launch {
            val uris = items.mapNotNull { item ->
                mediaRepository.createShareableUri(item, stripGps = false)
                    .getOrElse { item.uri.takeIf { u -> "content".equals(u.scheme, ignoreCase = true) } }
            }
            if (uris.isNotEmpty()) {
                _events.emit(ManagerEvent.ShareUris(uris))
            } else {
                _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.unable_to_share_selected)))
            }
            selectedIds.value = emptySet()
        }
    }

    fun onSystemConfirmCompleted() = onSystemConfirmResult(true)

    fun onSystemConfirmResult(confirmed: Boolean) {
        if (!confirmed) {
            mediaRepository.clearPendingSystemConfirmation()
            return
        }
        selectedIds.value = emptySet()
        viewModelScope.launch {
            when (val outcome = mediaRepository.completePendingSystemConfirmation()) {
                is DeleteRequestOutcome.RequiresConfirmation -> {
                    _events.emit(ManagerEvent.LaunchIntentSender(outcome.intentSender))
                }
                is DeleteRequestOutcome.Completed -> {
                    mediaRepository.refreshMedia()
                    refreshStorageAnalysis()
                }
                is DeleteRequestOutcome.Failed -> {
                    _events.emit(ManagerEvent.ShowMessage(outcome.error))
                }
            }
        }
    }

    fun restoreTrashItem(entity: RecentlyDeletedEntity) {
        viewModelScope.launch {
            isBusy.value = true
            mediaRepository.restoreFromLocalTrash(entity)
                .onSuccess {
                    _events.emit(
                        ManagerEvent.ShowMessage(
                            UiText.StringResource(UiR.string.restored_file_msg, entity.displayName)
                        )
                    )
                }
                .onFailure { err ->
                    val detail = err.message
                    _events.emit(
                        ManagerEvent.ShowMessage(
                            if (detail != null) UiText.DynamicString(detail)
                            else UiText.StringResource(UiR.string.restore_failed_msg)
                        )
                    )
                }
            isBusy.value = false
        }
    }

    fun permanentlyDeleteTrashItem(entity: RecentlyDeletedEntity) {
        viewModelScope.launch {
            mediaRepository.permanentlyRemoveTrashItem(entity)
            _events.emit(
                ManagerEvent.ShowMessage(
                    UiText.StringResource(UiR.string.permanently_deleted_file_msg, entity.displayName)
                )
            )
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            uiState.value.trashItems.forEach { mediaRepository.permanentlyRemoveTrashItem(it) }
            _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.trash_emptied_msg)))
        }
    }

    fun scanAllUtilities() {
        viewModelScope.launch {
            isScanningUtilities.value = true
            val items = uiState.value.allItems
            val albums = mediaRepository.getAlbums(includeHidden = true).first()
            storageStats.value = utilitiesManager.computeStorageStats(items)
            largeFiles.value = utilitiesManager.findLargeFiles(items)
            brokenFiles.value = utilitiesManager.findZeroByteOrBrokenMedia(items)
            screenshots.value = utilitiesManager.findScreenshots(items)
            emptyAlbums.value = utilitiesManager.findEmptyAlbums(albums)
            exactDuplicates.value = utilitiesManager.findExactDuplicates(items)
            similarImages.value = utilitiesManager.findSimilarImages(items)
            blurryImages.value = utilitiesManager.findBlurryImages(items)
            statsSummary.value = utilitiesManager.computeStatisticsSummary(items, albums)
            isScanningUtilities.value = false
            _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.local_scan_completed_msg)))
        }
    }

    fun inspectFileHashes(name: String, uri: Uri) {
        hashInspectName.value = name
        activeFileHashes.value = null
        hashError.value = null
        isComputingHashes.value = true
        viewModelScope.launch {
            val computed = utilitiesManager.computeFileHashes(uri)
            activeFileHashes.value = computed
            isComputingHashes.value = false
            if (computed == null) {
                hashError.value = UiText.StringResource(UiR.string.hash_unavailable)
            }
        }
    }

    fun dismissHashDialog() {
        hashInspectName.value = null
        activeFileHashes.value = null
        isComputingHashes.value = false
        hashError.value = null
    }

    fun batchStripGpsSelected() {
        val images = uiState.value.allItems.filter { it.id in selectedIds.value && it.isImage }
        if (images.isEmpty()) return
        viewModelScope.launch {
            isBusy.value = true
            val count = utilitiesManager.batchStripGpsMetadata(images)
            selectedIds.value = emptySet()
            isBusy.value = false
            mediaRepository.refreshMedia()
            _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.saved_gps_free_copies_count, count)))
        }
    }

    fun createCollageFromSelected() {
        val images = uiState.value.allItems.filter { it.id in selectedIds.value && it.isImage }.take(9)
        if (images.size < 2) {
            viewModelScope.launch {
                _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.select_2_to_9_images)))
            }
            return
        }
        viewModelScope.launch {
            isBusy.value = true
            utilitiesManager.createPhotoCollage(images)
                .onSuccess {
                    selectedIds.value = emptySet()
                    _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.collage_saved_msg)))
                }
                .onFailure { err ->
                    val detail = err.message
                    _events.emit(
                        ManagerEvent.ShowMessage(
                            if (detail != null) UiText.DynamicString(detail)
                            else UiText.StringResource(UiR.string.collage_failed_msg)
                        )
                    )
                }
            isBusy.value = false
        }
    }

    fun scanBrokenMedia() {
        viewModelScope.launch {
            isScanningUtilities.value = true
            val found = utilitiesManager.findZeroByteOrBrokenMedia(uiState.value.allItems)
            brokenFiles.value = found
            isScanningUtilities.value = false
            val msg = if (found.isEmpty()) {
                UiText.StringResource(UiR.string.no_broken_media_found)
            } else {
                UiText.StringResource(UiR.string.broken_media_found_count, found.size)
            }
            _events.emit(ManagerEvent.ShowMessage(msg))
        }
    }

    fun scanBlurryImages() {
        viewModelScope.launch {
            isScanningUtilities.value = true
            val found = utilitiesManager.findBlurryImages(uiState.value.allItems)
            blurryImages.value = found
            isScanningUtilities.value = false
            val msg = if (found.isEmpty()) {
                UiText.StringResource(UiR.string.no_blurry_images_found)
            } else {
                UiText.StringResource(UiR.string.blurry_images_found_count, found.size)
            }
            _events.emit(ManagerEvent.ShowMessage(msg))
        }
    }

    fun compressSelected(format: ExportImageFormat, quality: Int) {
        val items = uiState.value.allItems.filter { it.id in selectedIds.value && it.isImage }
        if (items.isEmpty()) return
        viewModelScope.launch {
            isBusy.value = true
            var count = 0
            items.forEach { item ->
                if (utilitiesManager.compressOrConvertImage(item, format, quality).isSuccess) {
                    count++
                }
            }
            selectedIds.value = emptySet()
            isBusy.value = false
            _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.compressed_saved_count, count)))
        }
    }

    fun extractVideoFramesSelected() {
        val videos = uiState.value.allItems.filter { it.id in selectedIds.value && it.isVideo }
        if (videos.isEmpty()) return
        viewModelScope.launch {
            isBusy.value = true
            var count = 0
            videos.forEach { vid ->
                if (utilitiesManager.extractVideoThumbnail(vid).isSuccess) count++
            }
            selectedIds.value = emptySet()
            isBusy.value = false
            _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.extracted_frames_count, count)))
        }
    }

    fun exportSelectedToPdf(pdfName: String) {
        val images = uiState.value.allItems.filter { it.id in selectedIds.value && it.isImage }
        if (images.isEmpty()) return
        viewModelScope.launch {
            isBusy.value = true
            utilitiesManager.exportImagesToPdf(images, pdfName)
                .onSuccess {
                    selectedIds.value = emptySet()
                    _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.pdf_saved_msg)))
                }
                .onFailure { err ->
                    val detail = err.message
                    _events.emit(
                        ManagerEvent.ShowMessage(
                            if (detail != null) UiText.DynamicString(detail)
                            else UiText.StringResource(UiR.string.pdf_export_failed_msg)
                        )
                    )
                }
            isBusy.value = false
        }
    }

    fun deleteItemsConfirmed(items: List<MediaItem>, moveToTrash: Boolean = true) {
        if (items.isEmpty()) return
        pendingDeleteToTrash = moveToTrash
        viewModelScope.launch {
            when (
                val outcome = mediaRepository.backupToLocalTrashAndCreateDeleteIntent(
                    items = items,
                    moveToTrash = moveToTrash
                )
            ) {
                is DeleteRequestOutcome.RequiresConfirmation -> {
                    _events.emit(ManagerEvent.LaunchIntentSender(outcome.intentSender))
                }
                is DeleteRequestOutcome.Completed -> {
                    scanAllUtilities()
                    val msg = if (moveToTrash) {
                        UiText.StringResource(UiR.string.moved_to_trash_count, outcome.deletedCount)
                    } else {
                        UiText.StringResource(UiR.string.permanently_deleted_count, outcome.deletedCount)
                    }
                    _events.emit(ManagerEvent.ShowMessage(msg))
                }
                is DeleteRequestOutcome.Failed -> {
                    _events.emit(ManagerEvent.ShowMessage(outcome.error))
                }
            }
        }
    }
}
