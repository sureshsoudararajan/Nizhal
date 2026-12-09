package com.nizhal.gallery.feature.manager

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.IoDispatcher
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.common.getFileExtension
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.media.model.FileHashInfo
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.model.StorageStats
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.media.repository.MediaUtilitiesManager
import com.nizhal.gallery.core.media.repository.MoveOutcome
import com.nizhal.gallery.core.media.repository.RenameOutcome
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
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

enum class FileSortField { NAME, SIZE, DATE, TYPE }

enum class FileTypeFilter { ALL, PHOTOS, VIDEOS, LARGE, SCREENSHOTS }

data class SafEntry(
    val uri: Uri,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val mimeType: String,
    val lastModified: Long,
    val canRename: Boolean = true,
    val canDelete: Boolean = true,
    val isMedia: Boolean = false
)

data class SafBreadcrumb(val uri: Uri, val label: String, val canWrite: Boolean = true, val pathSegments: List<String> = emptyList())

data class StorageVolumeUi(
    val description: String,
    val isRemovable: Boolean,
    val state: String,
    val isPrimary: Boolean = false,
    val totalBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val usedBytes: Long = 0L,
    val uuid: String? = null,
    val isMounted: Boolean = false,
    val isReadOnly: Boolean = false
)

data class FormatBreakdownUi(val extension: String, val count: Int, val totalBytes: Long)

data class FolderUsageUi(val folderName: String, val itemCount: Int, val totalBytes: Long)

data class FileManagerUiState(
    val allItems: List<MediaItem> = emptyList(),
    val filteredFiles: List<MediaItem> = emptyList(),
    val folders: List<String> = emptyList(),
    val selectedFolder: String? = null,
    val typeFilter: FileTypeFilter = FileTypeFilter.ALL,
    val isGridView: Boolean = false,
    val searchQuery: String = "",
    val safSearchQuery: String = "",
    val sortField: FileSortField = FileSortField.DATE,
    val sortAscending: Boolean = false,
    val selectedIds: Set<Long> = emptySet(),
    val storageStats: StorageStats? = null,
    val formatBreakdown: List<FormatBreakdownUi> = emptyList(),
    val topFolders: List<FolderUsageUi> = emptyList(),
    val storageVolumes: List<StorageVolumeUi> = emptyList(),
    val safTreeUri: Uri? = null,
    val safCanWrite: Boolean = false,
    val safBreadcrumbs: List<SafBreadcrumb> = emptyList(),
    val savedSafRoots: List<SafBreadcrumb> = emptyList(),
    val safEntries: List<SafEntry> = emptyList(),
    val filteredSafEntries: List<SafEntry> = emptyList(),
    val isLoadingSafEntries: Boolean = false,
    val safError: UiText? = null,
    val trashItems: List<RecentlyDeletedEntity> = emptyList(),
    val trashTotalBytes: Long = 0L,
    val largeFiles: List<MediaItem> = emptyList(),
    val screenshots: List<MediaItem> = emptyList(),
    val hashInspectName: String? = null,
    val activeFileHashes: FileHashInfo? = null,
    val isComputingHashes: Boolean = false,
    val hashError: UiText? = null,
    val isBusy: Boolean = false
)

sealed interface ManagerEvent {
    data class ShowMessage(val message: UiText) : ManagerEvent
    data class LaunchIntentSender(val intentSender: IntentSender) : ManagerEvent
    data class ShareUris(val uris: List<Uri>) : ManagerEvent
    data class OpenExternalUri(val uri: Uri, val mimeType: String) : ManagerEvent
    data class LaunchVolumeTreePicker(val intent: Intent?) : ManagerEvent
}

@HiltViewModel
class FileManagerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val mediaRepository: MediaRepository,
    private val utilitiesManager: MediaUtilitiesManager
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val safSearchQuery = MutableStateFlow("")
    private val selectedFolder = MutableStateFlow<String?>(null)
    private val typeFilter = MutableStateFlow(FileTypeFilter.ALL)
    private val isGridView = MutableStateFlow(false)
    private val sortField = MutableStateFlow(FileSortField.DATE)
    private val sortAscending = MutableStateFlow(false)
    private val selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    private val storageStats = MutableStateFlow<StorageStats?>(null)
    private val safTreeUri = MutableStateFlow<Uri?>(null)
    private val safCanWrite = MutableStateFlow(false)
    private val safBreadcrumbs = MutableStateFlow<List<SafBreadcrumb>>(emptyList())
    private val savedSafRoots = MutableStateFlow<List<SafBreadcrumb>>(emptyList())
    private val safEntries = MutableStateFlow<List<SafEntry>>(emptyList())
    private val isLoadingSafEntries = MutableStateFlow(false)
    private val safError = MutableStateFlow<UiText?>(null)
    private val largeFiles = MutableStateFlow<List<MediaItem>>(emptyList())
    private val screenshots = MutableStateFlow<List<MediaItem>>(emptyList())
    private val hashInspectName = MutableStateFlow<String?>(null)
    private val activeFileHashes = MutableStateFlow<FileHashInfo?>(null)
    private val isComputingHashes = MutableStateFlow(false)
    private val hashError = MutableStateFlow<UiText?>(null)
    private val isBusy = MutableStateFlow(false)
    private var pendingDeleteToTrash: Boolean = true

    private val _events = MutableSharedFlow<ManagerEvent>()
    val events = _events.asSharedFlow()

    private val baseDataFlow = combine(
        mediaRepository.getMedia(filter = MediaFilter.ALL, includeHidden = true),
        mediaRepository.getRecentlyDeleted(),
        selectedFolder,
        combine(searchQuery, typeFilter, isGridView) { q, tf, grid -> Triple(q, tf, grid) }
    ) { items, trash, folder, filterMeta ->
        BaseDataBundle(items, trash, folder, filterMeta.first, filterMeta.second, filterMeta.third)
    }

    private val safFlow = combine(
        safTreeUri,
        safCanWrite,
        safBreadcrumbs,
        savedSafRoots,
        safEntries,
        safSearchQuery,
        isLoadingSafEntries,
        safError
    ) { vals ->
        @Suppress("UNCHECKED_CAST")
        SafStateBundle(
            treeUri = vals[0] as Uri?,
            canWrite = vals[1] as Boolean,
            crumbs = vals[2] as List<SafBreadcrumb>,
            roots = vals[3] as List<SafBreadcrumb>,
            entries = vals[4] as List<SafEntry>,
            query = vals[5] as String,
            isLoading = vals[6] as Boolean,
            error = vals[7] as UiText?
        )
    }

    val uiState: StateFlow<FileManagerUiState> = combine(
        baseDataFlow,
        combine(sortField, sortAscending, selectedIds, storageStats) { sf, asc, sel, st ->
            SortStatsBundle(sf, asc, sel, st)
        },
        safFlow,
        combine(largeFiles, screenshots) { large, shots -> large to shots },
        combine(isBusy, hashInspectName, activeFileHashes, isComputingHashes, hashError) { busy, hashName, hashes, hashing, hErr ->
            TailStateBundle(
                isBusy = busy,
                hashName = hashName,
                hashes = hashes,
                isHashing = hashing,
                hashError = hErr
            )
        }
    ) { base, mid, saf, filters, tail ->
        val largeIds = filters.first.mapTo(HashSet(filters.first.size)) { it.id }
        val screenshotIds = filters.second.mapTo(HashSet(filters.second.size)) { it.id }

        val folders = base.items.mapNotNull { item ->
            item.bucketName.takeIf { it.isNotBlank() }
        }.distinct().sorted()

        val formatBreakdown = base.items
            .groupBy { it.name.getFileExtension().uppercase(Locale.US).ifBlank { "OTHER" } }
            .map { (ext, list) ->
                FormatBreakdownUi(
                    extension = ext,
                    count = list.size,
                    totalBytes = list.sumOf { it.size.coerceAtLeast(0L) }
                )
            }
            .sortedByDescending { it.totalBytes }
            .take(6)

        val topFolders = base.items
            .filter { it.bucketName.isNotBlank() }
            .groupBy { it.bucketName }
            .map { (bucket, list) ->
                FolderUsageUi(
                    folderName = bucket,
                    itemCount = list.size,
                    totalBytes = list.sumOf { it.size.coerceAtLeast(0L) }
                )
            }
            .sortedByDescending { it.totalBytes }
            .take(6)

        val q = base.query.trim().lowercase(Locale.US)
        val filtered = base.items.filter { item ->
            val matchesType = when (base.typeFilter) {
                FileTypeFilter.ALL -> true
                FileTypeFilter.PHOTOS -> item.isImage
                FileTypeFilter.VIDEOS -> item.isVideo
                FileTypeFilter.LARGE -> item.id in largeIds
                FileTypeFilter.SCREENSHOTS -> item.id in screenshotIds
            }
            val matchesFolder = base.folder == null || item.bucketName == base.folder
            val matchesQuery = q.isEmpty() ||
                item.name.lowercase(Locale.US).contains(q) ||
                item.mimeType.lowercase(Locale.US).contains(q) ||
                item.name.getFileExtension().lowercase(Locale.US).contains(q)
            matchesType && matchesFolder && matchesQuery
        }.let { list ->
            val sorted = when (mid.sortField) {
                FileSortField.NAME -> list.sortedBy { it.name.lowercase(Locale.US) }
                FileSortField.SIZE -> list.sortedBy { it.size }
                FileSortField.DATE -> list.sortedBy { it.effectiveTimestampMillis }
                FileSortField.TYPE -> list.sortedBy { it.mimeType }
            }
            if (mid.sortAscending) sorted else sorted.reversed()
        }

        val safQ = saf.query.trim().lowercase(Locale.US)
        val filteredSaf = if (safQ.isEmpty()) {
            saf.entries
        } else {
            saf.entries.filter {
                it.name.lowercase(Locale.US).contains(safQ) ||
                    it.mimeType.lowercase(Locale.US).contains(safQ)
            }
        }

        FileManagerUiState(
            allItems = base.items,
            filteredFiles = filtered,
            folders = folders,
            selectedFolder = base.folder,
            typeFilter = base.typeFilter,
            isGridView = base.isGridView,
            searchQuery = base.query,
            safSearchQuery = saf.query,
            sortField = mid.sortField,
            sortAscending = mid.sortAscending,
            selectedIds = mid.selectedIds,
            storageStats = mid.storageStats,
            formatBreakdown = formatBreakdown,
            topFolders = topFolders,
            storageVolumes = readStorageVolumes(),
            safTreeUri = saf.treeUri,
            safCanWrite = saf.canWrite,
            safBreadcrumbs = saf.crumbs,
            savedSafRoots = saf.roots,
            safEntries = saf.entries,
            filteredSafEntries = filteredSaf,
            isLoadingSafEntries = saf.isLoading,
            safError = saf.error,
            trashItems = base.trash,
            trashTotalBytes = base.trash.sumOf { it.sizeBytes.coerceAtLeast(0L) },
            largeFiles = filters.first,
            screenshots = filters.second,
            hashInspectName = tail.hashName,
            activeFileHashes = tail.hashes,
            isComputingHashes = tail.isHashing,
            hashError = tail.hashError,
            isBusy = tail.isBusy
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = FileManagerUiState()
    )

    init {
        viewModelScope.launch {
            refreshSavedSafRoots()
            mediaRepository.getMedia(filter = MediaFilter.ALL, includeHidden = true).collectLatest { items ->
                storageStats.value = utilitiesManager.computeStorageStats(items)
                largeFiles.value = utilitiesManager.findLargeFiles(items)
                screenshots.value = utilitiesManager.findScreenshots(items)
            }
        }
    }

    private fun readStorageVolumes(): List<StorageVolumeUi> {
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager ?: return emptyList()
        val appDirs = runCatching { context.getExternalFilesDirs(null).filterNotNull() }.getOrDefault(emptyList())
        return sm.storageVolumes.map { vol ->
            val (total, free) = measureVolumeCapacity(sm, vol, appDirs)
            val state = vol.state
            StorageVolumeUi(
                description = vol.getDescription(context) ?: context.getString(UiR.string.storage_default_label),
                isRemovable = vol.isRemovable,
                state = state,
                isPrimary = vol.isPrimary,
                totalBytes = total,
                freeBytes = free,
                usedBytes = (total - free).coerceAtLeast(0L),
                uuid = vol.uuid,
                isMounted = state == Environment.MEDIA_MOUNTED || state == Environment.MEDIA_MOUNTED_READ_ONLY,
                isReadOnly = state == Environment.MEDIA_MOUNTED_READ_ONLY
            )
        }
    }

    private fun measureVolumeCapacity(sm: StorageManager, vol: StorageVolume, appDirs: List<File>): Pair<Long, Long> {
        val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            vol.directory
        } else {
            null
        } ?: appDirs.firstOrNull { candidate ->
            runCatching { sm.getStorageVolume(candidate) == vol }.getOrDefault(false)
        } ?: if (vol.isPrimary) Environment.getDataDirectory() else null

        if (dir == null || !dir.exists()) return 0L to 0L
        return runCatching {
            val stat = StatFs(dir.absolutePath)
            stat.totalBytes.coerceAtLeast(0L) to stat.availableBytes.coerceAtLeast(0L)
        }.getOrDefault(0L to 0L)
    }

    fun browseRemovableVolume(volume: StorageVolumeUi) {
        viewModelScope.launch {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
                val targetVol = sm?.storageVolumes?.firstOrNull { vol ->
                    (volume.uuid != null && vol.uuid == volume.uuid) ||
                        (vol.isRemovable == volume.isRemovable && vol.getDescription(context) == volume.description)
                }
                runCatching { targetVol?.createOpenDocumentTreeIntent() }.getOrNull()
            } else {
                null
            }
            _events.emit(ManagerEvent.LaunchVolumeTreePicker(intent))
        }
    }

    fun refreshStorageAnalysis() {
        viewModelScope.launch {
            val items = mediaRepository.getMedia(filter = MediaFilter.ALL, includeHidden = true).first()
            storageStats.value = utilitiesManager.computeStorageStats(items)
            largeFiles.value = utilitiesManager.findLargeFiles(items)
            screenshots.value = utilitiesManager.findScreenshots(items)
            refreshSavedSafRoots()
            safBreadcrumbs.value.lastOrNull()?.let { current ->
                loadSafEntries(current)
            }
        }
    }

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setSafSearchQuery(query: String) {
        safSearchQuery.value = query
    }

    fun setSelectedFolder(folder: String?) {
        selectedFolder.value = folder
    }

    fun setTypeFilter(filter: FileTypeFilter) {
        typeFilter.value = filter
    }

    fun toggleViewMode() {
        isGridView.value = !isGridView.value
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

    private fun refreshSavedSafRoots() {
        val roots = runCatching {
            context.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission }
                .map { perm ->
                    val doc = runCatching { DocumentFile.fromTreeUri(context, perm.uri) }.getOrNull()
                    val label = doc?.name?.takeIf { it.isNotBlank() }
                        ?: perm.uri.lastPathSegment
                        ?: context.getString(UiR.string.external_storage)
                    val writable = perm.isWritePermission && (doc?.canWrite() != false)
                    SafBreadcrumb(uri = perm.uri, label = label, canWrite = writable, pathSegments = emptyList())
                }
        }.getOrDefault(emptyList())
        savedSafRoots.value = roots
        if (safTreeUri.value == null && roots.isNotEmpty()) {
            val firstRoot = roots.first()
            safTreeUri.value = firstRoot.uri
            safCanWrite.value = firstRoot.canWrite
            safBreadcrumbs.value = listOf(firstRoot)
            loadSafEntries(firstRoot)
        }
    }

    fun onSafTreeSelected(uri: Uri) {
        viewModelScope.launch {
            val persistedRw = runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }.isSuccess
            if (!persistedRw) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
            val (label, canWrite) = withContext(ioDispatcher) {
                val doc = runCatching { DocumentFile.fromTreeUri(context, uri) }.getOrNull()
                val resolvedName = doc?.name?.takeIf { it.isNotBlank() }
                    ?: uri.lastPathSegment
                    ?: context.getString(UiR.string.external_storage)
                val writable = doc?.canWrite() ?: persistedRw
                resolvedName to writable
            }
            refreshSavedSafRoots()
            val rootCrumb = SafBreadcrumb(uri = uri, label = label, canWrite = canWrite, pathSegments = emptyList())
            safTreeUri.value = uri
            safCanWrite.value = canWrite
            safBreadcrumbs.value = listOf(rootCrumb)
            safSearchQuery.value = ""
            safError.value = null
            loadSafEntries(rootCrumb)
        }
    }

    fun openSavedSafRoot(root: SafBreadcrumb) {
        safTreeUri.value = root.uri
        safCanWrite.value = root.canWrite
        safBreadcrumbs.value = listOf(root)
        safSearchQuery.value = ""
        safError.value = null
        loadSafEntries(root)
    }

    fun openSafDirectory(entry: SafEntry) {
        if (!entry.isDirectory) return
        val parentCrumb = safBreadcrumbs.value.lastOrNull()
        val nextSegments = (parentCrumb?.pathSegments.orEmpty()) + entry.name
        val nextCrumb = SafBreadcrumb(
            uri = entry.uri,
            label = entry.name,
            canWrite = parentCrumb?.canWrite ?: safCanWrite.value,
            pathSegments = nextSegments
        )
        safBreadcrumbs.value = safBreadcrumbs.value + nextCrumb
        safSearchQuery.value = ""
        safError.value = null
        loadSafEntries(nextCrumb)
    }

    fun navigateSafToBreadcrumb(index: Int) {
        val crumbs = safBreadcrumbs.value
        if (index !in crumbs.indices) return
        val updated = crumbs.take(index + 1)
        safBreadcrumbs.value = updated
        safSearchQuery.value = ""
        safError.value = null
        updated.lastOrNull()?.let { loadSafEntries(it) }
    }

    fun navigateSafUp() {
        val crumbs = safBreadcrumbs.value
        if (crumbs.size <= 1) return
        navigateSafToBreadcrumb(crumbs.lastIndex - 1)
    }

    fun refreshActiveSafDirectory() {
        val active = safBreadcrumbs.value.lastOrNull()
            ?: safTreeUri.value?.let { uri ->
                SafBreadcrumb(
                    uri = uri,
                    label = savedSafRoots.value.firstOrNull { it.uri == uri }?.label
                        ?: context.getString(UiR.string.external_storage),
                    canWrite = safCanWrite.value
                )
            }
            ?: return
        loadSafEntries(active)
    }

    fun forgetSafRoot(treeUri: Uri) {
        viewModelScope.launch {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            if (safTreeUri.value == treeUri) {
                safTreeUri.value = null
                safCanWrite.value = false
                safBreadcrumbs.value = emptyList()
                safEntries.value = emptyList()
                safError.value = null
            }
            refreshSavedSafRoots()
        }
    }

    private fun loadSafEntries(breadcrumb: SafBreadcrumb) {
        viewModelScope.launch {
            isLoadingSafEntries.value = true
            safError.value = null
            val outcome = withContext(ioDispatcher) {
                readSafDirectoryEntries(breadcrumb)
            }
            isLoadingSafEntries.value = false
            outcome.onSuccess { list ->
                safEntries.value = list
                safError.value = null
            }.onFailure {
                safEntries.value = emptyList()
                safError.value = UiText.StringResource(UiR.string.saf_drive_unavailable_msg)
            }
        }
    }

    private fun readSafDirectoryEntries(breadcrumb: SafBreadcrumb): Result<List<SafEntry>> {
        val rootTreeUri = safTreeUri.value ?: breadcrumb.uri
        val docContractEntries = queryChildrenViaDocumentsContract(rootTreeUri, breadcrumb.uri)
        if (docContractEntries != null) {
            return Result.success(docContractEntries.sortedWith(SAF_ENTRY_COMPARATOR))
        }
        val dir = resolveSafDirectory(rootTreeUri, breadcrumb)
            ?.takeIf { it.exists() && it.isDirectory && it.canRead() }
            ?: return Result.failure(IllegalStateException("External folder is unavailable"))
        return runCatching {
            dir.listFiles().map { doc ->
                val rawName = doc.name ?: "Unnamed"
                val isDir = doc.isDirectory
                val resolvedMime = if (isDir) {
                    DocumentsContract.Document.MIME_TYPE_DIR
                } else {
                    inferSafMimeType(rawName, doc.type)
                }
                SafEntry(
                    uri = doc.uri,
                    name = rawName,
                    isDirectory = isDir,
                    sizeBytes = doc.length(),
                    mimeType = resolvedMime,
                    lastModified = doc.lastModified(),
                    canRename = doc.canWrite(),
                    canDelete = doc.canWrite(),
                    isMedia = !isDir && isSupportedSafMediaMime(resolvedMime)
                )
            }.sortedWith(SAF_ENTRY_COMPARATOR)
        }
    }

    private fun queryChildrenViaDocumentsContract(treeUri: Uri, targetUri: Uri): List<SafEntry>? {
        val docId = runCatching {
            if (targetUri == treeUri) {
                DocumentsContract.getTreeDocumentId(treeUri)
            } else {
                DocumentsContract.getDocumentId(targetUri)
            }
        }.getOrNull() ?: return null

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS
        )
        return runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val flagsIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                val items = ArrayList<SafEntry>(cursor.count.coerceAtLeast(0))
                while (cursor.moveToNext()) {
                    val childId = if (idIdx >= 0) cursor.getString(idIdx) else null
                    if (childId.isNullOrBlank()) continue
                    val rawName = (if (nameIdx >= 0) cursor.getString(nameIdx) else null).orEmpty().ifBlank { "Unnamed" }
                    val rawMime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                    val isDir = rawMime == DocumentsContract.Document.MIME_TYPE_DIR
                    val resolvedMime = if (isDir) rawMime else inferSafMimeType(rawName, rawMime)
                    val flags = if (flagsIdx >= 0) cursor.getInt(flagsIdx) else 0
                    val fallbackWrite = safCanWrite.value
                    items += SafEntry(
                        uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId),
                        name = rawName,
                        isDirectory = isDir,
                        sizeBytes = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx).coerceAtLeast(0L) else 0L,
                        mimeType = resolvedMime,
                        lastModified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx).coerceAtLeast(0L) else 0L,
                        canRename = fallbackWrite && (flags == 0 || (flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME) != 0),
                        canDelete = fallbackWrite && (flags == 0 || (flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0),
                        isMedia = !isDir && isSupportedSafMediaMime(resolvedMime)
                    )
                }
                items
            }
        }.getOrNull()
    }

    private fun resolveSafDirectory(rootTreeUri: Uri, breadcrumb: SafBreadcrumb): DocumentFile? {
        var current = runCatching { DocumentFile.fromTreeUri(context, rootTreeUri) }.getOrNull() ?: return null
        for (segment in breadcrumb.pathSegments) {
            current = current.findFile(segment) ?: return null
        }
        return current
    }

    private fun currentSafDocumentUri(): Uri? {
        val active = safBreadcrumbs.value.lastOrNull() ?: return safTreeUri.value?.let { root ->
            val rootId = runCatching { DocumentsContract.getTreeDocumentId(root) }.getOrNull()
            if (rootId != null) DocumentsContract.buildDocumentUriUsingTree(root, rootId) else root
        }
        val root = safTreeUri.value
        return if (root != null && active.uri == root) {
            val rootId = runCatching { DocumentsContract.getTreeDocumentId(root) }.getOrNull()
            if (rootId != null) DocumentsContract.buildDocumentUriUsingTree(root, rootId) else root
        } else {
            active.uri
        }
    }

    fun openSafEntry(entry: SafEntry) {
        if (entry.isDirectory) {
            openSafDirectory(entry)
            return
        }
        viewModelScope.launch {
            _events.emit(ManagerEvent.OpenExternalUri(entry.uri, entry.mimeType))
        }
    }

    fun shareSafEntry(entry: SafEntry) {
        if (entry.isDirectory) return
        viewModelScope.launch {
            _events.emit(ManagerEvent.ShareUris(listOf(entry.uri)))
        }
    }

    fun createSafFolder(folderName: String) {
        val cleanName = folderName.trim()
        val activeCrumb = safBreadcrumbs.value.lastOrNull() ?: return
        val parentDocUri = currentSafDocumentUri() ?: return
        val rootTreeUri = safTreeUri.value ?: activeCrumb.uri
        if (cleanName.isBlank()) return
        viewModelScope.launch {
            isBusy.value = true
            val created = withContext(ioDispatcher) {
                val createdViaContract = runCatching {
                    DocumentsContract.createDocument(
                        context.contentResolver,
                        parentDocUri,
                        DocumentsContract.Document.MIME_TYPE_DIR,
                        cleanName
                    ) != null
                }.getOrDefault(false)
                createdViaContract || (resolveSafDirectory(rootTreeUri, activeCrumb)?.createDirectory(cleanName) != null)
            }
            isBusy.value = false
            if (created) {
                loadSafEntries(activeCrumb)
                _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.saf_folder_created_msg, cleanName)))
            } else {
                _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.saf_action_failed_msg)))
            }
        }
    }

    fun renameSafEntry(entry: SafEntry, newName: String) {
        val cleanName = newName.trim()
        val activeCrumb = safBreadcrumbs.value.lastOrNull() ?: return
        if (cleanName.isBlank()) return
        viewModelScope.launch {
            isBusy.value = true
            val renamed = withContext(ioDispatcher) {
                val contractRenamed = runCatching {
                    DocumentsContract.renameDocument(context.contentResolver, entry.uri, cleanName) != null
                }.getOrDefault(false)
                contractRenamed ||
                    runCatching {
                        DocumentFile.fromSingleUri(context, entry.uri)?.renameTo(cleanName) ?: false
                    }.getOrDefault(false)
            }
            isBusy.value = false
            if (renamed) {
                loadSafEntries(activeCrumb)
                _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.renamed_success_msg)))
            } else {
                _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.saf_action_failed_msg)))
            }
        }
    }

    fun importSafEntryToGallery(entry: SafEntry) {
        if (entry.isDirectory) return
        viewModelScope.launch {
            isBusy.value = true
            val resolvedMime = inferSafMimeType(entry.name, entry.mimeType)
            val imported = withContext(ioDispatcher) {
                runCatching {
                    val isVideo = resolvedMime.startsWith("video/")
                    val collection = when {
                        isVideo && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        isVideo -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    }
                    val targetFolder = if (isVideo) {
                        "${Environment.DIRECTORY_MOVIES}/NizhalImported"
                    } else {
                        "${Environment.DIRECTORY_PICTURES}/NizhalImported"
                    }
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, entry.name)
                        put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.MediaColumns.RELATIVE_PATH, targetFolder)
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                    }
                    val destUri = context.contentResolver.insert(collection, values)
                        ?: error("Could not allocate MediaStore entry")
                    copyUriStream(entry.uri, destUri)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        context.contentResolver.update(destUri, values, null, null)
                    }
                    true
                }.getOrElse { err ->
                    if (err is CancellationException) throw err
                    false
                }
            }
            if (imported) {
                mediaRepository.refreshMedia()
                _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.saf_imported_msg, entry.name)))
            } else {
                _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.saf_action_failed_msg)))
            }
            isBusy.value = false
        }
    }

    fun exportSelectedToSaf() {
        val items = uiState.value.allItems.filter { it.id in selectedIds.value }
        val activeCrumb = safBreadcrumbs.value.lastOrNull() ?: return
        val targetParentUri = currentSafDocumentUri() ?: return
        val rootTreeUri = safTreeUri.value ?: activeCrumb.uri
        if (items.isEmpty()) return
        viewModelScope.launch {
            isBusy.value = true
            val exported = withContext(ioDispatcher) {
                val targetDirFallback by lazy { resolveSafDirectory(rootTreeUri, activeCrumb) }
                var count = 0
                for (item in items) {
                    val copied = runCatching {
                        val destUri = runCatching {
                            DocumentsContract.createDocument(
                                context.contentResolver,
                                targetParentUri,
                                item.mimeType.ifBlank { "application/octet-stream" },
                                item.name
                            )
                        }.getOrNull() ?: targetDirFallback?.createFile(item.mimeType, item.name)?.uri
                            ?: return@runCatching false
                        copyUriStream(item.uri, destUri)
                        true
                    }.getOrElse { err ->
                        if (err is CancellationException) throw err
                        false
                    }
                    if (copied) count++
                }
                count
            }
            selectedIds.value = emptySet()
            isBusy.value = false
            loadSafEntries(activeCrumb)
            _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.saf_exported_count_msg, exported)))
        }
    }

    private fun copyUriStream(sourceUri: Uri, destinationUri: Uri) {
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            context.contentResolver.openOutputStream(destinationUri)?.use { output ->
                input.copyTo(output)
            } ?: error("Cannot write destination stream")
        } ?: error("Cannot read source stream")
    }

    fun deleteSafEntry(entry: SafEntry) {
        val activeCrumb = safBreadcrumbs.value.lastOrNull() ?: return
        viewModelScope.launch {
            isBusy.value = true
            val deleted = withContext(ioDispatcher) {
                val contractDeleted = runCatching {
                    DocumentsContract.deleteDocument(context.contentResolver, entry.uri)
                }.getOrDefault(false)
                contractDeleted ||
                    runCatching {
                        DocumentFile.fromSingleUri(context, entry.uri)?.delete() ?: false
                    }.getOrDefault(false)
            }
            isBusy.value = false
            if (deleted) {
                loadSafEntries(activeCrumb)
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
                            if (detail != null) {
                                UiText.DynamicString(detail)
                            } else {
                                UiText.StringResource(UiR.string.copy_failed)
                            }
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
                            if (detail != null) {
                                UiText.DynamicString(detail)
                            } else {
                                UiText.StringResource(UiR.string.restore_failed_msg)
                            }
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
}

private val SAF_ENTRY_COMPARATOR = compareByDescending<SafEntry> { it.isDirectory }
    .thenBy { it.name.lowercase(Locale.US) }

internal fun inferSafMimeType(fileName: String, reportedMimeType: String?): String {
    val cleanReported = reportedMimeType?.trim()?.lowercase(Locale.US).orEmpty()
    if (cleanReported.isNotBlank() &&
        cleanReported != "application/octet-stream" &&
        cleanReported != "*/*"
    ) {
        return cleanReported
    }
    return when (fileName.getFileExtension().lowercase(Locale.US)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "heic" -> "image/heic"
        "heif" -> "image/heif"
        "avif" -> "image/avif"
        "bmp" -> "image/bmp"
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "avi" -> "video/x-msvideo"
        "webm" -> "video/webm"
        "3gp" -> "video/3gpp"
        "ts", "m2ts" -> "video/mp2t"
        "flv" -> "video/x-flv"
        "pdf" -> "application/pdf"
        else -> cleanReported.ifBlank { "application/octet-stream" }
    }
}

internal fun isSupportedSafMediaMime(mimeType: String): Boolean {
    val lower = mimeType.lowercase(Locale.US)
    return lower.startsWith("image/") || lower.startsWith("video/")
}

private data class BaseDataBundle(
    val items: List<MediaItem>,
    val trash: List<RecentlyDeletedEntity>,
    val folder: String?,
    val query: String,
    val typeFilter: FileTypeFilter,
    val isGridView: Boolean
)

private data class SortStatsBundle(
    val sortField: FileSortField,
    val sortAscending: Boolean,
    val selectedIds: Set<Long>,
    val storageStats: StorageStats?
)

private data class SafStateBundle(
    val treeUri: Uri?,
    val canWrite: Boolean,
    val crumbs: List<SafBreadcrumb>,
    val roots: List<SafBreadcrumb>,
    val entries: List<SafEntry>,
    val query: String,
    val isLoading: Boolean,
    val error: UiText?
)

private data class TailStateBundle(
    val isBusy: Boolean,
    val hashName: String?,
    val hashes: FileHashInfo?,
    val isHashing: Boolean,
    val hashError: UiText?
)
