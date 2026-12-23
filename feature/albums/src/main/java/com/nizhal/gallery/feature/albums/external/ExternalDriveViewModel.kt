package com.nizhal.gallery.feature.albums.external

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MountedExternalVolume(
    val description: String,
    val uuid: String?,
    val totalBytes: Long,
    val freeBytes: Long,
    val usedBytes: Long,
    val isReadOnly: Boolean
)

data class ExternalEntry(val documentUri: Uri, val name: String, val isDirectory: Boolean, val sizeBytes: Long, val mimeType: String)

data class ExternalBreadcrumb(val treeUri: Uri, val documentId: String, val label: String)

data class ExternalDriveUiState(
    val volumes: List<MountedExternalVolume> = emptyList(),
    val breadcrumbs: List<ExternalBreadcrumb> = emptyList(),
    val entries: List<ExternalEntry> = emptyList(),
    val isLoading: Boolean = false,
    val error: UiText? = null
)

sealed interface ExternalDriveEvent {
    data class LaunchTreePicker(val intent: Intent?) : ExternalDriveEvent
    data class ShowMessage(val message: UiText) : ExternalDriveEvent
    data class OpenFile(val uri: Uri, val mimeType: String) : ExternalDriveEvent
}

@HiltViewModel
class ExternalDriveViewModel @Inject constructor(@ApplicationContext private val context: Context) : ViewModel() {

    private val _uiState = MutableStateFlow(ExternalDriveUiState())
    val uiState: StateFlow<ExternalDriveUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<ExternalDriveEvent>()
    val events = _events.asSharedFlow()

    init {
        refreshVolumes()
    }

    fun refreshVolumes() {
        val vols = readMountedRemovableVolumes(context)
        _uiState.value = _uiState.value.copy(volumes = vols)
    }

    fun browseVolume(volume: MountedExternalVolume) {
        viewModelScope.launch {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
                val targetVol = sm?.storageVolumes?.firstOrNull { vol ->
                    (volume.uuid != null && vol.uuid == volume.uuid) ||
                        (vol.isRemovable && vol.getDescription(context) == volume.description)
                }
                runCatching { targetVol?.createOpenDocumentTreeIntent() }.getOrNull()
            } else {
                null
            }
            _events.emit(ExternalDriveEvent.LaunchTreePicker(intent))
        }
    }

    fun onTreeSelected(treeUri: Uri) {
        viewModelScope.launch {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val label = rootDocId.substringAfter(':').ifBlank {
                context.getString(UiR.string.external_drive_explorer_title)
            }
            val root = ExternalBreadcrumb(treeUri, rootDocId, label)
            _uiState.value = _uiState.value.copy(breadcrumbs = listOf(root))
            loadFolder(root)
        }
    }

    fun openEntry(entry: ExternalEntry) {
        if (entry.isDirectory) {
            val current = _uiState.value.breadcrumbs.lastOrNull() ?: return
            val docId = DocumentsContract.getDocumentId(entry.documentUri)
            val crumb = ExternalBreadcrumb(current.treeUri, docId, entry.name)
            val updated = _uiState.value.breadcrumbs + crumb
            _uiState.value = _uiState.value.copy(breadcrumbs = updated)
            viewModelScope.launch { loadFolder(crumb) }
        } else {
            viewModelScope.launch { _events.emit(ExternalDriveEvent.OpenFile(entry.documentUri, entry.mimeType)) }
        }
    }

    fun navigateUp() {
        val current = _uiState.value.breadcrumbs
        if (current.size <= 1) {
            _uiState.value = _uiState.value.copy(breadcrumbs = emptyList(), entries = emptyList())
            return
        }
        val next = current.dropLast(1)
        _uiState.value = _uiState.value.copy(breadcrumbs = next)
        viewModelScope.launch { loadFolder(next.last()) }
    }

    fun navigateToBreadcrumb(index: Int) {
        val current = _uiState.value.breadcrumbs
        if (index !in current.indices) return
        val next = current.take(index + 1)
        _uiState.value = _uiState.value.copy(breadcrumbs = next)
        viewModelScope.launch { loadFolder(next.last()) }
    }

    fun deleteEntry(entry: ExternalEntry) {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, entry.documentUri) }
                    .getOrDefault(false)
            }
            if (deleted) {
                _uiState.value.breadcrumbs.lastOrNull()?.let { loadFolder(it) }
            } else {
                _events.emit(ExternalDriveEvent.ShowMessage(UiText.StringResource(UiR.string.saf_drive_unavailable_msg)))
            }
        }
    }

    private suspend fun loadFolder(crumb: ExternalBreadcrumb) {
        _uiState.value = _uiState.value.copy(isLoading = true, error = null)
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(crumb.treeUri, crumb.documentId)
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
                )
                val items = mutableListOf<ExternalEntry>()
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (cursor.moveToNext()) {
                        val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else docId
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else "application/octet-stream"
                        val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx).coerceAtLeast(0L) else 0L
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(crumb.treeUri, docId)
                        val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                        items.add(ExternalEntry(docUri, name, isDir, size, mime))
                    }
                }
                items.sortedWith(compareByDescending<ExternalEntry> { it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
            }
        }
        result.onSuccess { list ->
            _uiState.value = _uiState.value.copy(entries = list, isLoading = false, error = null)
        }.onFailure {
            _uiState.value = _uiState.value.copy(
                entries = emptyList(),
                isLoading = false,
                error = UiText.StringResource(UiR.string.saf_drive_unavailable_msg)
            )
        }
    }

    companion object {
        fun readMountedRemovableVolumes(context: Context): List<MountedExternalVolume> {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager ?: return emptyList()
            val appDirs = runCatching { context.getExternalFilesDirs(null).filterNotNull() }.getOrDefault(emptyList())
            return sm.storageVolumes.filter { vol ->
                vol.isRemovable && (vol.state == Environment.MEDIA_MOUNTED || vol.state == Environment.MEDIA_MOUNTED_READ_ONLY)
            }.map { vol ->
                val (total, free) = measureCapacity(sm, vol, appDirs)
                MountedExternalVolume(
                    description = vol.getDescription(context) ?: context.getString(UiR.string.storage_default_label),
                    uuid = vol.uuid,
                    totalBytes = total,
                    freeBytes = free,
                    usedBytes = (total - free).coerceAtLeast(0L),
                    isReadOnly = vol.state == Environment.MEDIA_MOUNTED_READ_ONLY
                )
            }
        }

        private fun measureCapacity(sm: StorageManager, vol: StorageVolume, appDirs: List<File>): Pair<Long, Long> {
            val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                vol.directory
            } else {
                null
            } ?: appDirs.firstOrNull { candidate ->
                runCatching { sm.getStorageVolume(candidate) == vol }.getOrDefault(false)
            }
            if (dir == null || !dir.exists()) return 0L to 0L
            return runCatching {
                val stat = StatFs(dir.absolutePath)
                stat.totalBytes.coerceAtLeast(0L) to stat.availableBytes.coerceAtLeast(0L)
            }.getOrDefault(0L to 0L)
        }
    }
}
