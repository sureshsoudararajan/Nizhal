package com.nizhal.gallery.core.media.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.database.dao.MlFaceDao
import com.nizhal.gallery.core.database.dao.MlIndexedMediaDao
import com.nizhal.gallery.core.database.dao.MlPeopleClusterDao
import com.nizhal.gallery.core.database.entity.MlIndexedMediaEntity
import com.nizhal.gallery.core.database.entity.MlPersonClusterEntity
import com.nizhal.gallery.core.database.security.EncryptedMlFaceStore
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.media.repository.MediaUtilitiesManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class MlIndexingProgress(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val processedCount: Int = 0,
    val totalCount: Int = 0,
    val lastCompletedAtMs: Long = 0L,
    val errorDetail: String? = null
)

data class PersonGroupUi(
    val clusterId: Long,
    val name: String,
    val isHidden: Boolean,
    val faceCount: Int,
    val mediaIds: List<Long>,
    val thumbnailPath: String?
)

data class PersonFaceUi(val faceId: Long, val mediaId: Long, val isVaultMedia: Boolean, val thumbnailPath: String?, val confidence: Float)

data class SmartReviewItemUi(
    val mediaKey: String,
    val item: MediaItem,
    val blurScore: Double?,
    val isBlurry: Boolean,
    val isDocumentOrScreenshot: Boolean,
    val suggestionDismissed: Boolean,
    val labels: List<String>
)

@Singleton
@Suppress("TooManyFunctions", "LongParameterList")
class SmartMediaRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: UserPreferencesRepository,
    private val mediaRepository: MediaRepository,
    private val utilitiesManager: MediaUtilitiesManager,
    private val mlModelManager: MlModelManager,
    private val mlEngine: MlTfliteInferenceEngine,
    private val mlIndexedMediaDao: MlIndexedMediaDao,
    private val mlPeopleClusterDao: MlPeopleClusterDao,
    private val mlFaceDao: MlFaceDao,
    private val encryptedFaceStore: EncryptedMlFaceStore,
    private val vaultMlMediaProvider: VaultMlMediaProvider
) {
    private val indexMutex = Mutex()
    private val faceThumbsDir = File(context.noBackupFilesDir, "ml_face_thumbs")

    private val _indexingProgress = MutableStateFlow(MlIndexingProgress())
    val indexingProgress: StateFlow<MlIndexingProgress> = _indexingProgress.asStateFlow()

    fun observeIndexedCount(): Flow<Int> = mlIndexedMediaDao.observeAllIndexed().map { it.size }

    fun observePeopleGroups(includeHidden: Boolean): Flow<List<PersonGroupUi>> {
        return combine(
            mlPeopleClusterDao.observeAllClusters(),
            mlFaceDao.observeAllFaces(),
            preferencesRepository.userPreferences
        ) { clusters, faces, prefs ->
            val allowedFaces = if (prefs.mlIncludeVaultMedia) {
                faces
            } else {
                faces.filter { !it.isVaultMedia }
            }
            val facesByCluster = allowedFaces.groupBy { it.clusterId }
            clusters
                .filter { includeHidden || !it.isHidden }
                .mapNotNull { cluster ->
                    val clusterFaces = facesByCluster[cluster.clusterId].orEmpty()
                    if (clusterFaces.isEmpty()) return@mapNotNull null
                    val cover = cluster.coverFaceId?.let { cov ->
                        clusterFaces.firstOrNull { it.faceId == cov }
                    } ?: clusterFaces.first()
                    PersonGroupUi(
                        clusterId = cluster.clusterId,
                        name = cluster.name,
                        isHidden = cluster.isHidden,
                        faceCount = clusterFaces.size,
                        mediaIds = clusterFaces.filter { !it.isVaultMedia }.map { it.mediaId }.distinct(),
                        thumbnailPath = cover.thumbnailPath
                    )
                }
        }
    }

    suspend fun getFacesForPerson(clusterId: Long): List<PersonFaceUi> = withContext(Dispatchers.IO) {
        val prefs = preferencesRepository.userPreferences.first()
        mlFaceDao.getFacesByCluster(clusterId)
            .filter { prefs.mlIncludeVaultMedia || !it.isVaultMedia }
            .map { face ->
                PersonFaceUi(
                    faceId = face.faceId,
                    mediaId = face.mediaId,
                    isVaultMedia = face.isVaultMedia,
                    thumbnailPath = face.thumbnailPath,
                    confidence = face.confidence
                )
            }
    }

    suspend fun renamePerson(clusterId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        mlPeopleClusterDao.renameCluster(clusterId, trimmed, System.currentTimeMillis())
    }

    suspend fun setPersonHidden(clusterId: Long, hidden: Boolean) {
        mlPeopleClusterDao.setClusterHidden(clusterId, hidden, System.currentTimeMillis())
    }

    suspend fun mergePeople(clusterIds: List<Long>, targetName: String?) {
        val distinct = clusterIds.distinct()
        if (distinct.size < 2) return
        val primaryId = distinct.first()
        val now = System.currentTimeMillis()
        targetName?.trim()?.takeIf { it.isNotEmpty() }?.let { name ->
            mlPeopleClusterDao.renameCluster(primaryId, name, now)
        }
        distinct.drop(1).forEach { sourceId ->
            encryptedFaceStore.reassignCluster(sourceId, primaryId)
            mlPeopleClusterDao.deleteById(sourceId)
        }
    }

    suspend fun splitFacesFromPerson(sourceClusterId: Long, faceIdsToSplit: List<Long>, newName: String): Long? {
        if (faceIdsToSplit.isEmpty()) return null
        val existingFaces = mlFaceDao.getFacesByCluster(sourceClusterId)
        if (faceIdsToSplit.size >= existingFaces.size) return null
        val now = System.currentTimeMillis()
        val newClusterId = mlPeopleClusterDao.insert(
            MlPersonClusterEntity(
                name = newName.trim(),
                isHidden = false,
                coverFaceId = faceIdsToSplit.firstOrNull(),
                createdAtMs = now,
                updatedAtMs = now
            )
        )
        encryptedFaceStore.reassignFacesCluster(faceIdsToSplit, newClusterId)
        val remaining = mlFaceDao.getFacesByCluster(sourceClusterId)
        mlPeopleClusterDao.updateCoverFace(sourceClusterId, remaining.firstOrNull()?.faceId, now)
        return newClusterId
    }

    suspend fun dismissVaultSuggestion(mediaKey: String) {
        mlIndexedMediaDao.markVaultSuggestionDismissed(mediaKey)
    }

    fun observeSmartReviewItems(): Flow<List<SmartReviewItemUi>> {
        val mediaFlow = mediaRepository.getMedia(MediaFilter.ALL, MediaSortOrder.DATE_DESC, includeHidden = false)
        return combine(
            mediaFlow,
            mlIndexedMediaDao.observePublicIndexed()
        ) { mediaList, indexedRows ->
            val byId = mediaList.associateBy { it.id }
            val screenshotIds = utilitiesManager.findScreenshots(mediaList).mapTo(HashSet()) { it.id }
            indexedRows.mapNotNull { row ->
                val item = byId[row.mediaId] ?: return@mapNotNull null
                if (item.isVideo) return@mapNotNull null
                val blur = row.blurScore
                val isBlurry = blur != null && blur < BLUR_VARIANCE_THRESHOLD
                val isDoc = row.isDocumentOrScreenshot || item.id in screenshotIds
                val labels = row.labelsCsv.split('|').filter { it.isNotBlank() }
                SmartReviewItemUi(
                    mediaKey = row.mediaKey,
                    item = item,
                    blurScore = blur,
                    isBlurry = isBlurry,
                    isDocumentOrScreenshot = isDoc,
                    suggestionDismissed = row.suggestionDismissed,
                    labels = labels
                )
            }
        }
    }

    suspend fun findSmartDuplicates(items: List<MediaItem>): List<SmartDuplicateGroup> = withContext(Dispatchers.IO) {
        val photos = items.filter { !it.isVideo }
        if (photos.size < 2) return@withContext emptyList()
        val byId = photos.associateBy { it.id }
        val indexedById = mlIndexedMediaDao.getAllIndexedSync()
            .filter { !it.isVaultMedia }
            .associateBy { it.mediaId }

        val exactPairs = mutableListOf<Pair<Long, Long>>()
        runCatching {
            utilitiesManager.findExactDuplicates(photos).forEach { group ->
                val firstId = group.items.firstOrNull()?.id ?: return@forEach
                group.items.drop(1).forEach { dup -> exactPairs.add(firstId to dup.id) }
            }
        }

        val candidates = photos.map { item ->
            val indexed = indexedById[item.id]
            val parsedDHash = indexed?.dHashHex?.toULongOrNull(16)?.toLong()
                ?: utilitiesManager.computeDHash(item.uri)
            val embed = indexed?.visualEmbedding?.let { bytesToFloatArray(it) }
            SmartDuplicateCandidate(
                mediaId = item.id,
                width = item.width,
                height = item.height,
                sizeBytes = item.size,
                dHash = parsedDHash,
                visualEmbedding = embed,
                sharpnessScore = indexed?.blurScore
            )
        }

        val candidateMap = candidates.associateBy { it.mediaId }
        SmartDuplicateDetector.groupNearDuplicates(
            candidates = candidates,
            exactMatchPairs = exactPairs
        ).mapNotNull { (reason, groupIds) ->
            val groupItems = groupIds.mapNotNull { byId[it] }
            if (groupItems.size < 2) return@mapNotNull null
            val groupCandidates = groupIds.mapNotNull { candidateMap[it] }
            val bestId = SmartDuplicateDetector.pickBestCandidateId(groupCandidates)
            val bestSize = groupItems.firstOrNull { it.id == bestId }?.size ?: 0L
            val wasted = (groupItems.sumOf { it.size } - bestSize).coerceAtLeast(0L)
            SmartDuplicateGroup(
                key = "${reason.name}:${bestId}_${groupItems.size}",
                items = groupItems.sortedByDescending { if (it.id == bestId) Long.MAX_VALUE else it.size },
                bestMediaId = bestId,
                reason = reason,
                wastedBytes = wasted
            )
        }.sortedByDescending { it.wastedBytes }
    }

    suspend fun searchMatchingPublicMediaIds(query: String): Set<Long> = withContext(Dispatchers.IO) {
        val clean = query.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return@withContext emptySet()
        val labelMatchedIds = mlIndexedMediaDao.searchPublicByLabel(clean)
            .mapTo(HashSet()) { it.mediaId }
        val matchingClusters = mlPeopleClusterDao.getAllClustersSync()
            .filter { !it.isHidden && it.name.lowercase(Locale.ROOT).contains(clean) }
            .map { it.clusterId }
        for (clusterId in matchingClusters) {
            mlFaceDao.getFacesByCluster(clusterId)
                .filter { !it.isVaultMedia }
                .forEach { labelMatchedIds.add(it.mediaId) }
        }
        labelMatchedIds
    }

    fun scheduleBackgroundIndexing() {
        val constraints = Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .build()
        val request = OneTimeWorkRequestBuilder<MlIndexWorker>()
            .setConstraints(constraints)
            .addTag(WORK_NAME)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    suspend fun pauseIndexing() {
        preferencesRepository.updateMlIndexingPaused(true)
        _indexingProgress.value = _indexingProgress.value.copy(isRunning = false, isPaused = true)
    }

    suspend fun resumeIndexing() {
        preferencesRepository.updateMlIndexingPaused(false)
        _indexingProgress.value = _indexingProgress.value.copy(isPaused = false)
        scheduleBackgroundIndexing()
    }

    suspend fun clearAllMlData() {
        indexMutex.withLock {
            withContext(Dispatchers.IO) {
                mlIndexedMediaDao.clearAll()
                encryptedFaceStore.clearAll()
                mlPeopleClusterDao.clearAll()
                faceThumbsDir.deleteRecursively()
                _indexingProgress.value = MlIndexingProgress(isPaused = false)
            }
        }
    }

    suspend fun runIncrementalIndexing(onProgress: suspend (processed: Int, total: Int) -> Unit = { _, _ -> }): Boolean =
        indexMutex.withLock {
            val initialPrefs = preferencesRepository.userPreferences.first()
            if (initialPrefs.mlIndexingPaused) {
                _indexingProgress.value = _indexingProgress.value.copy(isRunning = false, isPaused = true)
                return@withLock true
            }

            if (!initialPrefs.mlIncludeVaultMedia) {
                withContext(Dispatchers.IO) {
                    mlIndexedMediaDao.deleteVaultIndexed()
                    encryptedFaceStore.deleteVaultFaces()
                }
            }

            val detectorFile = mlModelManager.getInstalledModelFile(MlModelCatalog.MODEL_FACE_DETECTOR)
            val faceEmbedFile = mlModelManager.getInstalledModelFile(MlModelCatalog.MODEL_FACE_EMBEDDER)
            val visualEmbedFile = mlModelManager.getInstalledModelFile(MlModelCatalog.MODEL_VISUAL_EMBEDDER)
            val classifierFile = mlModelManager.getInstalledModelFile(MlModelCatalog.MODEL_IMAGE_CLASSIFIER)

            val publicItems = mediaRepository.getMedia(
                filter = MediaFilter.ALL,
                sortOrder = MediaSortOrder.DATE_DESC,
                includeHidden = false
            ).first().filter { !it.isVideo }

            val vaultSources = if (initialPrefs.mlIncludeVaultMedia && vaultMlMediaProvider.isRealVaultUnlocked()) {
                vaultMlMediaProvider.listUnlockedRealVaultSources().filter { !it.isVideo }
            } else {
                emptyList()
            }

            val totalCount = publicItems.size + vaultSources.size
            _indexingProgress.value = MlIndexingProgress(
                isRunning = true,
                isPaused = false,
                processedCount = 0,
                totalCount = totalCount
            )
            onProgress(0, totalCount)

            return@withLock withContext(Dispatchers.IO) {
                try {
                    val screenshotIds = utilitiesManager.findScreenshots(publicItems).mapTo(HashSet()) { it.id }
                    var processed = 0

                    for (item in publicItems) {
                        currentCoroutineContext().ensureActive()
                        val latestPrefs = preferencesRepository.userPreferences.first()
                        if (latestPrefs.mlIndexingPaused) {
                            _indexingProgress.value = MlIndexingProgress(
                                isRunning = false,
                                isPaused = true,
                                processedCount = processed,
                                totalCount = totalCount
                            )
                            return@withContext true
                        }

                        val mediaKey = "pub:${item.id}"
                        val capTag = capabilitySignature(latestPrefs, detectorFile, faceEmbedFile, visualEmbedFile, classifierFile)
                        val sig = "${item.size}_${item.dateModified}_$capTag"
                        val existing = mlIndexedMediaDao.getByMediaKey(mediaKey)
                        if (existing?.contentSignature != sig) {
                            val bitmap = decodeSampledBitmapFromUri(item.uri, INDEX_BITMAP_MAX_DIM)
                            if (bitmap != null) {
                                try {
                                    processBitmapEntry(
                                        mediaKey = mediaKey,
                                        mediaId = item.id,
                                        isVaultMedia = false,
                                        signature = sig,
                                        isKnownScreenshot = item.id in screenshotIds,
                                        bitmap = bitmap,
                                        prefs = latestPrefs,
                                        detectorFile = detectorFile,
                                        faceEmbedFile = faceEmbedFile,
                                        visualEmbedFile = visualEmbedFile,
                                        classifierFile = classifierFile
                                    )
                                } finally {
                                    bitmap.recycle()
                                }
                            }
                        }
                        processed++
                        _indexingProgress.value = _indexingProgress.value.copy(processedCount = processed)
                        onProgress(processed, totalCount)
                    }

                    for (vaultSource in vaultSources) {
                        currentCoroutineContext().ensureActive()
                        val latestPrefs = preferencesRepository.userPreferences.first()
                        if (latestPrefs.mlIndexingPaused || !latestPrefs.mlIncludeVaultMedia) {
                            _indexingProgress.value = MlIndexingProgress(
                                isRunning = false,
                                isPaused = latestPrefs.mlIndexingPaused,
                                processedCount = processed,
                                totalCount = totalCount
                            )
                            return@withContext true
                        }

                        val mediaKey = "vault:${vaultSource.vaultId}"
                        val capTag = capabilitySignature(latestPrefs, detectorFile, faceEmbedFile, visualEmbedFile, classifierFile)
                        val sig = "${vaultSource.contentSignature}_$capTag"
                        val existing = mlIndexedMediaDao.getByMediaKey(mediaKey)
                        if (existing?.contentSignature != sig) {
                            val bytes = vaultSource.loadThumbnailBytes()
                            val bitmap = bytes?.let { decodeSampledBitmapFromBytes(it, INDEX_BITMAP_MAX_DIM) }
                            if (bitmap != null) {
                                try {
                                    processBitmapEntry(
                                        mediaKey = mediaKey,
                                        mediaId = vaultSource.vaultId,
                                        isVaultMedia = true,
                                        signature = sig,
                                        isKnownScreenshot = false,
                                        bitmap = bitmap,
                                        prefs = latestPrefs,
                                        detectorFile = detectorFile,
                                        faceEmbedFile = faceEmbedFile,
                                        visualEmbedFile = visualEmbedFile,
                                        classifierFile = classifierFile
                                    )
                                } finally {
                                    bitmap.recycle()
                                }
                            }
                        }
                        processed++
                        _indexingProgress.value = _indexingProgress.value.copy(processedCount = processed)
                        onProgress(processed, totalCount)
                    }

                    _indexingProgress.value = MlIndexingProgress(
                        isRunning = false,
                        isPaused = false,
                        processedCount = processed,
                        totalCount = totalCount,
                        lastCompletedAtMs = System.currentTimeMillis()
                    )
                    true
                } catch (t: Throwable) {
                    if (t is kotlinx.coroutines.CancellationException) throw t
                    _indexingProgress.value = _indexingProgress.value.copy(
                        isRunning = false,
                        errorDetail = t.localizedMessage
                    )
                    false
                }
            }
        }

    @Suppress("LongParameterList")
    private suspend fun processBitmapEntry(
        mediaKey: String,
        mediaId: Long,
        isVaultMedia: Boolean,
        signature: String,
        isKnownScreenshot: Boolean,
        bitmap: Bitmap,
        prefs: UserPreferences,
        detectorFile: File?,
        faceEmbedFile: File?,
        visualEmbedFile: File?,
        classifierFile: File?
    ) {
        val now = System.currentTimeMillis()
        val dHashHex = java.lang.Long.toHexString(MlTfliteInferenceEngine.computeDHash64(bitmap))
        val blurScore = if (prefs.mlQualityAndDocumentsEnabled || prefs.mlDuplicatesEnabled) {
            MlTfliteInferenceEngine.computeLaplacianVariance(bitmap)
        } else {
            null
        }
        val visualEmbedding = if (prefs.mlDuplicatesEnabled && visualEmbedFile != null) {
            mlEngine.extractVisualEmbedding(bitmap, visualEmbedFile)?.let(::floatArrayToBytes)
        } else {
            null
        }
        val labelResult = if ((prefs.mlLabelsEnabled || prefs.mlQualityAndDocumentsEnabled) && classifierFile != null) {
            val topLabels = mlEngine.classifyImage(bitmap, classifierFile, topK = 5)
            SemanticLabelMapper.expandLabels(topLabels)
        } else {
            MappedLabelsResult(emptySet(), false)
        }
        val tags = labelResult.searchableTags.toMutableSet()
        if (isKnownScreenshot) {
            tags.add("screenshot")
            tags.add("document")
        }
        val isDoc = isKnownScreenshot || labelResult.isDocumentCandidate

        mlIndexedMediaDao.upsert(
            MlIndexedMediaEntity(
                mediaKey = mediaKey,
                mediaId = mediaId,
                isVaultMedia = isVaultMedia,
                contentSignature = signature,
                dHashHex = dHashHex,
                visualEmbedding = visualEmbedding,
                blurScore = blurScore,
                isDocumentOrScreenshot = isDoc,
                suggestionDismissed = false,
                labelsCsv = SemanticLabelMapper.formatCsvForStorage(tags),
                updatedAtMs = now
            )
        )

        if (prefs.mlPeopleEnabled && detectorFile != null && faceEmbedFile != null) {
            indexFacesForBitmap(
                mediaKey = mediaKey,
                mediaId = mediaId,
                isVaultMedia = isVaultMedia,
                bitmap = bitmap,
                detectorFile = detectorFile,
                faceEmbedFile = faceEmbedFile,
                now = now
            )
        }
    }

    private suspend fun indexFacesForBitmap(
        mediaKey: String,
        mediaId: Long,
        isVaultMedia: Boolean,
        bitmap: Bitmap,
        detectorFile: File,
        faceEmbedFile: File,
        now: Long
    ) {
        encryptedFaceStore.deleteByMediaKey(mediaKey)
        val detections = mlEngine.detectFaces(bitmap, detectorFile)
        if (detections.isEmpty()) return

        val extracted = detections.mapNotNull { box ->
            val vec = mlEngine.extractFaceEmbedding(bitmap, box, faceEmbedFile)
            if (vec != null) box to vec else null
        }
        if (extracted.isEmpty()) return

        val existingFaces = encryptedFaceStore.getAllDecryptedFaces().map {
            FaceClusterSample(it.faceId, it.clusterId, it.embedding)
        }
        val assignedClusterKeys = PeopleClusteringEngine.assignClustersIncremental(
            existingFaces = existingFaces,
            newEmbeddings = extracted.map { it.second }
        )

        val existingCount = mlPeopleClusterDao.getAllClustersSync().size
        var nextPersonOrdinal = existingCount + 1
        val createdClusterMap = mutableMapOf<Long, Long>()

        extracted.forEachIndexed { index, (box, embedding) ->
            val rawClusterKey = assignedClusterKeys[index]
            val persistedClusterId = if (rawClusterKey > 0L) {
                rawClusterKey
            } else {
                createdClusterMap.getOrPut(rawClusterKey) {
                    val insertedClusterId = mlPeopleClusterDao.insert(
                        MlPersonClusterEntity(
                            name = "Person ${nextPersonOrdinal++}",
                            isHidden = false,
                            createdAtMs = now,
                            updatedAtMs = now
                        )
                    )
                    insertedClusterId
                }
            }
            val thumbFile = File(faceThumbsDir, "face_${mediaKey.replace(':', '_')}_$index.jpg")
            val thumbPath = if (!isVaultMedia) {
                mlEngine.cropFaceToJpegBytes(bitmap, box, thumbFile)
            } else {
                null
            }
            val faceId = encryptedFaceStore.insertFace(
                mediaKey = mediaKey,
                mediaId = mediaId,
                isVaultMedia = isVaultMedia,
                clusterId = persistedClusterId,
                confidence = box.confidence,
                boxLeft = box.left,
                boxTop = box.top,
                boxRight = box.right,
                boxBottom = box.bottom,
                embedding = embedding,
                thumbnailPath = thumbPath,
                createdAtMs = now
            )
            if (rawClusterKey < 0L) {
                mlPeopleClusterDao.updateCoverFace(persistedClusterId, faceId, now)
            }
        }
    }

    private fun capabilitySignature(
        prefs: UserPreferences,
        detectorFile: File?,
        faceEmbedFile: File?,
        visualEmbedFile: File?,
        classifierFile: File?
    ): String {
        val fFlag = if (prefs.mlPeopleEnabled && detectorFile != null && faceEmbedFile != null) "F1" else "F0"
        val vFlag = if (prefs.mlDuplicatesEnabled && visualEmbedFile != null) "V1" else "V0"
        val lFlag = if (prefs.mlLabelsEnabled && classifierFile != null) "L1" else "L0"
        val qFlag = if (prefs.mlQualityAndDocumentsEnabled) "Q1" else "Q0"
        return "$fFlag$vFlag$lFlag$qFlag"
    }

    private fun decodeSampledBitmapFromUri(uri: Uri, maxDim: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }.getOrNull()

    private fun decodeSampledBitmapFromBytes(bytes: ByteArray, maxDim: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        val maxSide = maxOf(width, height)
        while (maxSide / sample > maxDim * 2) {
            sample *= 2
        }
        return sample
    }

    private fun floatArrayToBytes(values: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(values.size * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach { buffer.putFloat(it) }
        return buffer.array()
    }

    private fun bytesToFloatArray(bytes: ByteArray): FloatArray {
        if (bytes.isEmpty() || bytes.size % Float.SIZE_BYTES != 0) return FloatArray(0)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val count = bytes.size / Float.SIZE_BYTES
        return FloatArray(count) { buffer.float }
    }

    companion object {
        const val WORK_NAME = "nizhal_smart_ml_indexer"
        const val BLUR_VARIANCE_THRESHOLD = 85.0
        private const val INDEX_BITMAP_MAX_DIM = 512
    }
}
