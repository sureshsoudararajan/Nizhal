package com.nizhal.gallery.feature.albums

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.LruCache
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

enum class TrashFilter {
    ALL,
    PHOTOS,
    VIDEOS
}

const val TRASH_RETENTION_DAYS = 30

fun computeTrashDaysRemaining(deletedAtMs: Long, nowMs: Long = System.currentTimeMillis(), retentionDays: Int = TRASH_RETENTION_DAYS): Int {
    val dayMs = TimeUnit.DAYS.toMillis(1L)
    val retentionMs = TimeUnit.DAYS.toMillis(retentionDays.coerceAtLeast(1).toLong())
    val elapsedMs = (nowMs - deletedAtMs).coerceAtLeast(0L)
    val remainingMs = (retentionMs - elapsedMs).coerceAtLeast(0L)
    return if (remainingMs == 0L) {
        0
    } else {
        ((remainingMs + dayMs - 1L) / dayMs).toInt().coerceIn(1, retentionDays)
    }
}

data class TrashUiState(
    val items: List<RecentlyDeletedEntity> = emptyList(),
    val filteredItems: List<RecentlyDeletedEntity> = emptyList(),
    val photoCount: Int = 0,
    val videoCount: Int = 0,
    val totalBytes: Long = 0L,
    val quotaBytes: Long = 1_073_741_824L,
    val filter: TrashFilter = TrashFilter.ALL,
    val selectedIds: Set<Long> = emptySet(),
    val isBusy: Boolean = false,
    val isGridView: Boolean = true
)

sealed interface TrashPreviewContent {
    data object Loading : TrashPreviewContent
    data class Photo(val bitmap: Bitmap) : TrashPreviewContent
    data class Video(val tempFile: File) : TrashPreviewContent
    data class Unavailable(val reason: String? = null) : TrashPreviewContent
}

@HiltViewModel
class TrashViewModel @Inject constructor(@ApplicationContext private val context: Context, private val mediaRepository: MediaRepository) :
    ViewModel() {

    private val isBusy = MutableStateFlow(false)
    private val isGridView = MutableStateFlow(true)
    private val activeFilter = MutableStateFlow(TrashFilter.ALL)
    private val selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    private val _messages = MutableSharedFlow<UiText>()
    val messages = _messages.asSharedFlow()

    // Strict in-memory thumbnail cache so decrypted trash previews never hit disk cache
    private val thumbSemaphore = Semaphore(2)
    private val thumbCache = object : LruCache<Long, ByteArray>(12 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: ByteArray): Int = value.size
    }

    private val controlsFlow = combine(
        isBusy,
        isGridView,
        activeFilter,
        selectedIds
    ) { busy, grid, filter, selected ->
        TrashControls(busy, grid, filter, selected)
    }

    val uiState: StateFlow<TrashUiState> = combine(
        mediaRepository.getRecentlyDeleted(),
        controlsFlow
    ) { items, controls ->
        val validIds = items.mapTo(HashSet()) { it.id }
        val prunedSelection = controls.selectedIds.filterTo(HashSet()) { it in validIds }
        val filtered = when (controls.filter) {
            TrashFilter.ALL -> items
            TrashFilter.PHOTOS -> items.filter { !it.isVideo }
            TrashFilter.VIDEOS -> items.filter { it.isVideo }
        }
        val videoCount = items.count { it.isVideo }
        val photoCount = items.size - videoCount
        TrashUiState(
            items = items,
            filteredItems = filtered,
            photoCount = photoCount,
            videoCount = videoCount,
            totalBytes = items.sumOf { it.sizeBytes.coerceAtLeast(0L) },
            quotaBytes = mediaRepository.getTrashQuotaBytes(),
            filter = controls.filter,
            selectedIds = prunedSelection,
            isBusy = controls.isBusy,
            isGridView = controls.isGridView
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TrashUiState()
    )

    private data class TrashControls(val isBusy: Boolean, val isGridView: Boolean, val filter: TrashFilter, val selectedIds: Set<Long>)

    fun toggleViewMode() {
        isGridView.value = !isGridView.value
    }

    fun setFilter(filter: TrashFilter) {
        activeFilter.value = filter
    }

    fun toggleSelect(id: Long) {
        val current = selectedIds.value
        selectedIds.value = if (id in current) current - id else current + id
    }

    fun selectAllVisible() {
        val visible = uiState.value.filteredItems.mapTo(HashSet()) { it.id }
        selectedIds.value = if (visible.isNotEmpty() && selectedIds.value.containsAll(visible)) {
            emptySet()
        } else {
            visible
        }
    }

    fun clearSelection() {
        selectedIds.value = emptySet()
    }

    suspend fun loadThumbnail(entity: RecentlyDeletedEntity): ByteArray? {
        thumbCache.get(entity.id)?.let { return it }
        return thumbSemaphore.withPermit {
            thumbCache.get(entity.id)?.let { return@withPermit it }
            val bytes = mediaRepository.decryptTrashThumbnailBytes(entity, maxDim = 360)
            if (bytes != null) {
                thumbCache.put(entity.id, bytes)
            }
            bytes
        }
    }

    suspend fun loadPreviewContent(entity: RecentlyDeletedEntity): TrashPreviewContent = withContext(Dispatchers.IO) {
        val tmpDir = File(context.cacheDir, "trash_preview_tmp").apply { mkdirs() }
        val ext = entity.displayName.substringAfterLast('.', if (entity.isVideo) "mp4" else "jpg")
        val targetFile = File(tmpDir, "preview_${entity.id}_${System.nanoTime()}.$ext")
        val decryptResult = mediaRepository.decryptTrashToTempFile(entity, targetFile)
        val file = decryptResult.getOrElse { err ->
            return@withContext TrashPreviewContent.Unavailable(err.message)
        }

        if (entity.isVideo) {
            TrashPreviewContent.Video(file)
        } else {
            try {
                val bitmap = decodeOrientedBitmap(file, maxDim = 2048)
                if (bitmap != null) {
                    TrashPreviewContent.Photo(bitmap)
                } else {
                    TrashPreviewContent.Unavailable()
                }
            } finally {
                mediaRepository.secureDeleteTrashTempFile(file)
            }
        }
    }

    fun releasePreviewTempFile(file: File) {
        viewModelScope.launch(Dispatchers.IO) {
            mediaRepository.secureDeleteTrashTempFile(file)
        }
    }

    fun restoreItem(entity: RecentlyDeletedEntity) {
        viewModelScope.launch {
            isBusy.value = true
            mediaRepository.restoreFromLocalTrash(entity)
                .onSuccess {
                    thumbCache.remove(entity.id)
                    selectedIds.value = selectedIds.value - entity.id
                    _messages.emit(UiText.StringResource(UiR.string.restored_file_msg, entity.displayName))
                }
                .onFailure { err ->
                    val detail = err.message
                    _messages.emit(
                        if (detail != null) {
                            UiText.DynamicString(detail)
                        } else {
                            UiText.StringResource(UiR.string.restore_failed_msg)
                        }
                    )
                }
            isBusy.value = false
        }
    }

    fun restoreSelected() {
        val targets = uiState.value.items.filter { it.id in selectedIds.value }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            isBusy.value = true
            var restoredCount = 0
            var lastError: String? = null
            targets.forEach { entity ->
                mediaRepository.restoreFromLocalTrash(entity)
                    .onSuccess {
                        thumbCache.remove(entity.id)
                        restoredCount++
                    }
                    .onFailure { err -> lastError = err.message }
            }
            selectedIds.value = emptySet()
            if (restoredCount > 0) {
                _messages.emit(UiText.StringResource(UiR.string.trash_restored_batch_msg, restoredCount))
            } else {
                _messages.emit(
                    if (lastError != null) {
                        UiText.DynamicString(lastError)
                    } else {
                        UiText.StringResource(UiR.string.restore_failed_msg)
                    }
                )
            }
            isBusy.value = false
        }
    }

    fun permanentlyDelete(entity: RecentlyDeletedEntity) {
        viewModelScope.launch {
            isBusy.value = true
            thumbCache.remove(entity.id)
            selectedIds.value = selectedIds.value - entity.id
            mediaRepository.permanentlyRemoveTrashItem(entity)
            _messages.emit(UiText.StringResource(UiR.string.permanently_deleted_file_msg, entity.displayName))
            isBusy.value = false
        }
    }

    fun deleteSelectedForever() {
        val targets = uiState.value.items.filter { it.id in selectedIds.value }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            isBusy.value = true
            targets.forEach { entity ->
                thumbCache.remove(entity.id)
                mediaRepository.permanentlyRemoveTrashItem(entity)
            }
            selectedIds.value = emptySet()
            _messages.emit(UiText.StringResource(UiR.string.trash_deleted_batch_msg, targets.size))
            isBusy.value = false
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            isBusy.value = true
            thumbCache.evictAll()
            selectedIds.value = emptySet()
            uiState.value.items.forEach { mediaRepository.permanentlyRemoveTrashItem(it) }
            _messages.emit(UiText.StringResource(UiR.string.trash_emptied_msg))
            isBusy.value = false
        }
    }

    private fun decodeOrientedBitmap(file: File, maxDim: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return@runCatching null
        val exifDegrees = runCatching {
            val exif = ExifInterface(file.absolutePath)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (exifDegrees == 0f) return@runCatching decoded
        val matrix = Matrix().apply { postRotate(exifDegrees) }
        runCatching {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        }.getOrDefault(decoded)
    }.getOrNull()
}
