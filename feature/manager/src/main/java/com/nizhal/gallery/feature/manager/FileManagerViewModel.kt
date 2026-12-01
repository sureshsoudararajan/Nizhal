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
import android.provider.MediaStore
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
    val lastModified: Long
)

data class SafBreadcrumb(val uri: Uri, val label: String)

data class StorageVolumeUi(
    val description: String,
    val isRemovable: Boolean,
    val state: String,
    val isPrimary: Boolean = false,
    val totalBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val usedBytes: Long = 0L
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
    val statsSummary: MediaStatisticsSummary? = null,
    val formatBreakdown: List<FormatBreakdownUi> = emptyList(),
    val topFolders: List<FolderUsageUi> = emptyList(),
    val storageVolumes: List<StorageVolumeUi> = emptyList(),
    val safTreeUri: Uri? = null,
    val safBreadcrumbs: List<SafBreadcrumb> = emptyList(),
    val savedSafRoots: List<SafBreadcrumb> = emptyList(),
    val safEntries: List<SafEntry> = emptyList(),
    val filteredSafEntries: List<SafEntry> = emptyList(),
    val trashItems: List<RecentlyDeletedEntity> = emptyList(),
    val trashTotalBytes: Long = 0L,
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
    private val safSearchQuery = MutableStateFlow("")
    private val selectedFolder = MutableStateFlow<String?>(null)
    private val typeFilter = MutableStateFlow(FileTypeFilter.ALL)
    private val isGridView = MutableStateFlow(false)
    private val sortField = MutableStateFlow(FileSortField.DATE)
    private val sortAscending = MutableStateFlow(false)
    private val selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    private val storageStats = MutableStateFlow<StorageStats?>(null)
    private val statsSummary = MutableStateFlow<MediaStatisticsSummary?>(null)
    private val safTreeUri = MutableStateFlow<Uri?>(null)
    private val safBreadcrumbs = MutableStateFlow<List<SafBreadcrumb>>(emptyList())
    private val savedSafRoots = MutableStateFlow<List<SafBreadcrumb>>(emptyList())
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
        combine(searchQuery, typeFilter, isGridView) { q, tf, grid -> Triple(q, tf, grid) }
    ) { items, albums, trash, folder, filterMeta ->
        BaseDataBundle(items, albums, trash, folder, filterMeta.first, filterMeta.second, filterMeta.third)
    }

    private val safFlow = combine(
        safTreeUri,
        safBreadcrumbs,
        savedSafRoots,
        safEntries,
        safSearchQuery
    ) { tree, crumbs, roots, entries, query ->
        SafStateBundle(tree, crumbs, roots, entries, query)
    }

    val uiState: StateFlow<FileManagerUiState> = combine(
        baseDataFlow,
        combine(sortField, sortAscending, selectedIds, storageStats, statsSummary) { sf, asc, sel, st, sum ->
            SortStatsBundle(sf, asc, sel, st, sum)
        },
        safFlow,
        combine(exactDuplicates, similarImages, largeFiles, emptyAlbums, brokenFiles) { dup, sim, large, emptyAlb, broken ->
            DiagnosticBundle(dup, sim, large, emptyAlb, broken)
        },
        combine(
            blurryImages,
            screenshots,
            isScanningUtilities,
            isBusy,
            hashInspectName,
            activeFileHashes,
            isComputingHashes,
            hashError
        ) { vals ->
            @Suppress("UNCHECKED_CAST")
            TailStateBundle(
                blurry = vals[0] as List<BlurryImageResult>,
                screenshots = vals[1] as List<MediaItem>,
                isScanning = vals[2] as Boolean,
                isBusy = vals[3] as Boolean,
                hashName = vals[4] as String?,
                hashes = vals[5] as FileHashInfo?,
                isHashing = vals[6] as Boolean,
                hashError = vals[7] as UiText?
            )
        }
    ) { base, mid, saf, diag, tail ->
        val screenshotIds = tail.screenshots.mapTo(HashSet(tail.screenshots.size)) { it.id }
        val largeIds = diag.large.mapTo(HashSet(diag.large.size)) { it.id }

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
            statsSummary = mid.statsSummary,
            formatBreakdown = formatBreakdown,
            topFolders = topFolders,
            storageVolumes = readStorageVolumes(),
            safTreeUri = saf.treeUri,
            safBreadcrumbs = saf.crumbs,
            savedSafRoots = saf.roots,
            safEntries = saf.entries,
            filteredSafEntries = filteredSaf,
            trashItems = base.trash,
            trashTotalBytes = base.trash.sumOf { it.sizeBytes.coerceAtLeast(0L) },
            exactDuplicates = diag.exactDuplicates,
            similarImages = diag.similarImages,
            largeFiles = diag.large,
            emptyAlbums = diag.emptyAlbums,
            brokenFiles = diag.broken,
            blurryImages = tail.blurry,
            screenshots = tail.screenshots,
            hashInspectName = tail.hashName,
            activeFileHashes = tail.hashes,
            isComputingHashes = tail.isHashing,
            hashError = tail.hashError,
            isScanningUtilities = tail.isScanning,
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
                brokenFiles.value = utilitiesManager.findZeroByteOrBrokenMedia(items)
                screenshots.value = utilitiesManager.findScreenshots(items)
            }
        }
    }

    private fun readStorageVolumes(): List<StorageVolumeUi> {
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager ?: return emptyList()
        val appDirs = runCatching { context.getExternalFilesDirs(null).filterNotNull() }.getOrDefault(emptyList())
        return sm.storageVolumes.map { vol ->
            val (total, free) = measureVolumeCapacity(sm, vol, appDirs)
            StorageVolumeUi(
                description = vol.getDescription(context) ?: context.getString(UiR.string.storage_default_label),
                isRemovable = vol.isRemovable,
                state = vol.state,
                isPrimary = vol.isPrimary,
                totalBytes = total,
                freeBytes = free,
                usedBytes = (total - free).coerceAtLeast(0L)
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

    fun refreshStorageAnalysis() {
        viewModelScope.launch {
            val items = mediaRepository.getMedia(filter = MediaFilter.ALL, includeHidden = true).first()
            storageStats.value = utilitiesManager.computeStorageStats(items)
            largeFiles.value = utilitiesManager.findLargeFiles(items)
            brokenFiles.value = utilitiesManager.findZeroByteOrBrokenMedia(items)
            screenshots.value = utilitiesManager.findScreenshots(items)
            refreshSavedSafRoots()
            safBreadcrumbs.value.lastOrNull()?.let { current ->
                loadSafEntries(current.uri)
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
                    val label = runCatching {
                        DocumentFile.fromTreeUri(context, perm.uri)?.name
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                        ?: perm.uri.lastPathSegment
                        ?: context.getString(UiR.string.external_storage)
                    SafBreadcrumb(uri = perm.uri, label = label)
                }
        }.getOrDefault(emptyList())
        savedSafRoots.value = roots
        if (safTreeUri.value == null && roots.isNotEmpty()) {
            val firstRoot = roots.first()
            safTreeUri.value = firstRoot.uri
            safBreadcrumbs.value = listOf(firstRoot)
            loadSafEntries(firstRoot.uri)
        }
    }

    fun onSafTreeSelected(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val label = withContext(ioDispatcher) {
                DocumentFile.fromTreeUri(context, uri)?.name
            }?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: context.getString(UiR.string.external_storage)
            refreshSavedSafRoots()
            val rootCrumb = SafBreadcrumb(uri = uri, label = label)
            safTreeUri.value = uri
            safBreadcrumbs.value = listOf(rootCrumb)
            safSearchQuery.value = ""
            loadSafEntries(uri)
        }
    }

    fun openSavedSafRoot(root: SafBreadcrumb) {
        safTreeUri.value = root.uri
        safBreadcrumbs.value = listOf(root)
        safSearchQuery.value = ""
        loadSafEntries(root.uri)
    }

    fun openSafDirectory(entry: SafEntry) {
        if (!entry.isDirectory) return
        val nextCrumb = SafBreadcrumb(uri = entry.uri, label = entry.name)
        safBreadcrumbs.value = safBreadcrumbs.value + nextCrumb
        safSearchQuery.value = ""
        loadSafEntries(entry.uri)
    }

    fun navigateSafToBreadcrumb(index: Int) {
        val crumbs = safBreadcrumbs.value
        if (index !in crumbs.indices) return
        val updated = crumbs.take(index + 1)
        safBreadcrumbs.value = updated
        safSearchQuery.value = ""
        updated.lastOrNull()?.let { loadSafEntries(it.uri) }
    }

    fun navigateSafUp() {
        val crumbs = safBreadcrumbs.value
        if (crumbs.size <= 1) return
        navigateSafToBreadcrumb(crumbs.lastIndex - 1)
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
                safBreadcrumbs.value = emptyList()
                safEntries.value = emptyList()
            }
            refreshSavedSafRoots()
        }
    }

    private fun loadSafEntries(directoryUri: Uri) {
        viewModelScope.launch {
            val entries = withContext(ioDispatcher) {
                val dir = resolveSafDirectory(directoryUri) ?: return@withContext emptyList()
                dir.listFiles().map { doc ->
                    SafEntry(
                        uri = doc.uri,
                        name = doc.name ?: "Unnamed",
                        isDirectory = doc.isDirectory,
                        sizeBytes = doc.length(),
                        mimeType = doc.type ?: (if (doc.isDirectory) "inode/directory" else "application/octet-stream"),
                        lastModified = doc.lastModified()
                    )
                }.sortedWith(compareByDescending<SafEntry> { it.isDirectory }.thenBy { it.name.lowercase(Locale.US) })
            }
            safEntries.value = entries
        }
    }

    private fun resolveSafDirectory(uri: Uri): DocumentFile? {
        val tree = safTreeUri.value
        if (tree != null && uri == tree) {
            return DocumentFile.fromTreeUri(context, tree)
        }
        return DocumentFile.fromTreeUri(context, uri)
    }

    fun createSafFolder(folderName: String) {
        val cleanName = folderName.trim()
        val currentUri = safBreadcrumbs.value.lastOrNull()?.uri ?: safTreeUri.value
        if (cleanName.isBlank() || currentUri == null) return
        viewModelScope.launch {
            isBusy.value = true
            val created = withContext(ioDispatcher) {
                resolveSafDirectory(currentUri)?.createDirectory(cleanName) != null
            }
            isBusy.value = false
            if (created) {
                loadSafEntries(currentUri)
                _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.saf_folder_created_msg, cleanName)))
            } else {
                _events.emit(ManagerEvent.ShowMessage(UiText.StringResource(UiR.string.saf_action_failed_msg)))
            }
        }
    }

    fun renameSafEntry(entry: SafEntry, newName: String) {
        val cleanName = newName.trim()
        val currentUri = safBreadcrumbs.value.lastOrNull()?.uri ?: safTreeUri.value
        if (cleanName.isBlank() || currentUri == null) return
        viewModelScope.launch {
            isBusy.value = true
            val renamed = withContext(ioDispatcher) {
                DocumentFile.fromSingleUri(context, entry.uri)?.renameTo(cleanName) ?: false
            }
            isBusy.value = false
            if (renamed) {
                loadSafEntries(currentUri)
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
            val imported = withContext(ioDispatcher) {
                runCatching {
                    val isVideo = entry.mimeType.startsWith("video/")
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
                        put(MediaStore.MediaColumns.MIME_TYPE, entry.mimeType)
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
        val targetDirUri = safBreadcrumbs.value.lastOrNull()?.uri ?: safTreeUri.value
        if (items.isEmpty() || targetDirUri == null) return
        viewModelScope.launch {
            isBusy.value = true
            val exported = withContext(ioDispatcher) {
                val targetDir = resolveSafDirectory(targetDirUri) ?: return@withContext 0
                var count = 0
                for (item in items) {
                    val copied = runCatching {
                        val destDoc = targetDir.createFile(item.mimeType, item.name)
                            ?: return@runCatching false
                        copyUriStream(item.uri, destDoc.uri)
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
            loadSafEntries(targetDirUri)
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
        val currentUri = safBreadcrumbs.value.lastOrNull()?.uri ?: safTreeUri.value ?: return
        viewModelScope.launch {
            val deleted = withContext(ioDispatcher) {
                DocumentFile.fromSingleUri(context, entry.uri)?.delete() ?: false
            }
            if (deleted) {
                loadSafEntries(currentUri)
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
                            if (detail != null) {
                                UiText.DynamicString(detail)
                            } else {
                                UiText.StringResource(UiR.string.collage_failed_msg)
                            }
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
                            if (detail != null) {
                                UiText.DynamicString(detail)
                            } else {
                                UiText.StringResource(UiR.string.pdf_export_failed_msg)
                            }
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

private data class BaseDataBundle(
    val items: List<MediaItem>,
    val albums: List<Album>,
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
    val storageStats: StorageStats?,
    val statsSummary: MediaStatisticsSummary?
)

private data class SafStateBundle(
    val treeUri: Uri?,
    val crumbs: List<SafBreadcrumb>,
    val roots: List<SafBreadcrumb>,
    val entries: List<SafEntry>,
    val query: String
)

private data class DiagnosticBundle(
    val exactDuplicates: List<DuplicateGroup>,
    val similarImages: List<DuplicateGroup>,
    val large: List<MediaItem>,
    val emptyAlbums: List<Album>,
    val broken: List<MediaItem>
)

private data class TailStateBundle(
    val blurry: List<BlurryImageResult>,
    val screenshots: List<MediaItem>,
    val isScanning: Boolean,
    val isBusy: Boolean,
    val hashName: String?,
    val hashes: FileHashInfo?,
    val isHashing: Boolean,
    val hashError: UiText?
)
