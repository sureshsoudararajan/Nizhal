package com.nizhal.gallery.core.media.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.database.security.EncryptedOcrTextStore
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.repository.MediaRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class OcrIndexingProgress(
    val isRunning: Boolean = false,
    val processedCount: Int = 0,
    val totalCount: Int = 0,
    val skippedCount: Int = 0,
    val newlyIndexedCount: Int = 0,
    val lastCompletedAtMs: Long = 0L,
    val errorDetail: String? = null
)

/**
 * Incrementally extracts text from public non-hidden, non-excluded photos using offline
 * Tesseract4Android and stores results AES-256-GCM encrypted in Room (`ocr_indexed_text`).
 *
 * Vault media, hidden media, excluded folders, trash, and videos are strictly excluded.
 */
@Singleton
class OcrSearchIndexer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: UserPreferencesRepository,
    private val mediaRepository: MediaRepository,
    private val ocrManager: OfflineOcrManager,
    private val ocrTextStore: EncryptedOcrTextStore
) {
    private val indexMutex = Mutex()
    private val _progress = MutableStateFlow(OcrIndexingProgress())
    val progress: StateFlow<OcrIndexingProgress> = _progress.asStateFlow()

    fun observeIndexedCount(): Flow<Int> = ocrTextStore.observePublicIndexedCount()

    fun observeCountWithText(): Flow<Int> = ocrTextStore.observePublicWithTextCount()

    suspend fun searchMatchingPublicMediaIds(query: String): Set<Long> = withContext(Dispatchers.IO) {
        ocrTextStore.searchPublicMediaIds(query)
    }

    suspend fun removeDeletedMedia(mediaIds: Collection<Long>) = withContext(Dispatchers.IO) {
        ocrTextStore.deleteByMediaIds(mediaIds)
    }

    suspend fun clearAllOcrIndex() = withContext(Dispatchers.IO) {
        indexMutex.withLock {
            ocrTextStore.clearAll()
            _progress.value = OcrIndexingProgress()
        }
    }

    fun evictMemoryCache() {
        ocrTextStore.evictMemoryCache()
    }

    fun scheduleBackgroundIndexing(forceRestart: Boolean = false, delaySeconds: Long = 0L) {
        scheduleBackgroundIndexing(context, forceRestart = forceRestart, delaySeconds = delaySeconds)
    }

    suspend fun runIncrementalIndexing(
        forceRescan: Boolean = false,
        onProgress: suspend (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): Boolean = indexMutex.withLock {
        val prefs = preferencesRepository.userPreferences.first()
        if (!prefs.ocrAutoIndexEnabled && !forceRescan) {
            _progress.value = _progress.value.copy(isRunning = false)
            return@withLock true
        }

        val selectedLangs = prefs.selectedOcrLanguages.ifEmpty { setOf(OcrLanguageCatalog.BUNDLED_LANGUAGE_CODE) }
        val langSig = selectedLangs.map { it.trim() }.filter { it.isNotEmpty() }.sorted().joinToString("+")

        val publicImages = mediaRepository.getMedia(
            filter = MediaFilter.PHOTOS,
            sortOrder = MediaSortOrder.DATE_DESC,
            includeHidden = false
        ).first().filter { it.isImage }

        return@withLock withContext(Dispatchers.IO) {
            try {
                val existingSigs = ocrTextStore.getAllPublicSignatureMap()
                pruneStaleEntries(existingSigs.keys, publicImages)

                val total = publicImages.size
                var processed = 0
                var skipped = 0
                var newlyIndexed = 0
                var lastEmitMs = System.currentTimeMillis()
                _progress.value = OcrIndexingProgress(
                    isRunning = true,
                    processedCount = 0,
                    totalCount = total
                )
                onProgress(0, total)

                for (item in publicImages) {
                    currentCoroutineContext().ensureActive()
                    if (!forceRescan && newlyIndexed > 0 && newlyIndexed % PREF_CHECK_INTERVAL == 0) {
                        val latestEnabled = preferencesRepository.userPreferences.first().ocrAutoIndexEnabled
                        if (!latestEnabled) {
                            _progress.value = _progress.value.copy(
                                isRunning = false,
                                processedCount = processed,
                                skippedCount = skipped,
                                newlyIndexedCount = newlyIndexed
                            )
                            return@withContext true
                        }
                    }

                    val mediaKey = "pub:${item.id}"
                    val signature = buildSignature(item, langSig)
                    val prevSig = existingSigs[mediaKey]
                    if (!forceRescan && prevSig == signature) {
                        skipped++
                    } else {
                        indexSinglePhoto(mediaKey, item, signature, selectedLangs)
                        newlyIndexed++
                    }
                    processed++
                    val nowMs = System.currentTimeMillis()
                    if (processed % PROGRESS_BATCH_SIZE == 0 || (nowMs - lastEmitMs) >= PROGRESS_INTERVAL_MS || processed == total) {
                        lastEmitMs = nowMs
                        _progress.value = _progress.value.copy(
                            processedCount = processed,
                            totalCount = total,
                            skippedCount = skipped,
                            newlyIndexedCount = newlyIndexed
                        )
                        onProgress(processed, total)
                    }
                }

                _progress.value = OcrIndexingProgress(
                    isRunning = false,
                    processedCount = processed,
                    totalCount = total,
                    skippedCount = skipped,
                    newlyIndexedCount = newlyIndexed,
                    lastCompletedAtMs = System.currentTimeMillis()
                )
                true
            } catch (ce: CancellationException) {
                _progress.value = _progress.value.copy(isRunning = false)
                throw ce
            } catch (t: Throwable) {
                _progress.value = _progress.value.copy(
                    isRunning = false,
                    errorDetail = t.localizedMessage
                )
                false
            }
        }
    }

    private suspend fun pruneStaleEntries(existingKeys: Set<String>, activePublicImages: List<MediaItem>) {
        if (existingKeys.isEmpty()) return
        val activeKeys = HashSet<String>(activePublicImages.size)
        activePublicImages.forEach { activeKeys.add("pub:${it.id}") }
        val staleKeys = existingKeys.filter { it !in activeKeys }
        if (staleKeys.isNotEmpty()) {
            ocrTextStore.deleteByMediaKeys(staleKeys)
        }
    }

    private suspend fun indexSinglePhoto(mediaKey: String, item: MediaItem, signature: String, selectedLangs: Set<String>) {
        val bitmap = decodeOrientedBitmap(context, item.uri, item.orientation, OCR_BITMAP_MAX_DIM)
        if (bitmap == null) {
            // Mark unreadable with ERR=1 so broken files aren't decoded endlessly on every scan
            ocrTextStore.savePublicOcrText(
                mediaKey = mediaKey,
                mediaId = item.id,
                contentSignature = "$signature|ERR=1",
                plainText = ""
            )
            return
        }
        try {
            val extracted = ocrManager.extractText(bitmap, selectedLangs).getOrElse { "" }
            ocrTextStore.savePublicOcrText(
                mediaKey = mediaKey,
                mediaId = item.id,
                contentSignature = signature,
                plainText = extracted
            )
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    companion object {
        const val WORK_NAME = "nizhal_ocr_search_indexer"
        private const val OCR_ALGO_VERSION = "1"
        private const val OCR_BITMAP_MAX_DIM = 1600
        private const val PROGRESS_BATCH_SIZE = 5
        private const val PROGRESS_INTERVAL_MS = 350L
        private const val PREF_CHECK_INTERVAL = 15

        fun buildSignature(item: MediaItem, langSig: String): String = "${item.size}_${item.dateModified}|lang=$langSig|v=$OCR_ALGO_VERSION"

        fun scheduleBackgroundIndexing(context: Context, forceRestart: Boolean = false, delaySeconds: Long = 0L) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()
            val builder = OneTimeWorkRequestBuilder<OcrIndexWorker>()
                .setConstraints(constraints)
                .addTag(WORK_NAME)
            if (delaySeconds > 0L) {
                builder.setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            }
            val policy = if (forceRestart) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            runCatching {
                WorkManager.getInstance(context).enqueueUniqueWork(
                    WORK_NAME,
                    policy,
                    builder.build()
                )
            }
        }

        private fun decodeOrientedBitmap(context: Context, uri: Uri, orientation: Int, maxDim: Int): Bitmap? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sample = 1
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxSide / (sample * 2) >= maxDim) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return@runCatching null
            val normDeg = ((orientation % 360) + 360) % 360
            if (normDeg == 0) {
                decoded
            } else {
                val matrix = Matrix().apply { postRotate(normDeg.toFloat()) }
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            }
        }.getOrNull()
    }
}
