package com.nizhal.gallery.core.media.ml

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.database.dao.MlFaceDao
import com.nizhal.gallery.core.database.dao.MlIndexedMediaDao
import com.nizhal.gallery.core.database.dao.MlPeopleClusterDao
import com.nizhal.gallery.core.database.entity.MlPersonClusterEntity
import com.nizhal.gallery.core.database.security.EncryptedMlFaceStore
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.media.repository.MediaUtilitiesManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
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
    val skippedCount: Int = 0,
    val newlyProcessedCount: Int = 0,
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

data class SmartCategorySummary(val category: String, val count: Int, val coverMediaId: Long?)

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
    private val indexer = SmartMediaIndexer(
        context = context,
        preferencesRepository = preferencesRepository,
        mediaRepository = mediaRepository,
        mlModelManager = mlModelManager,
        mlEngine = mlEngine,
        mlIndexedMediaDao = mlIndexedMediaDao,
        mlPeopleClusterDao = mlPeopleClusterDao,
        mlFaceDao = mlFaceDao,
        encryptedFaceStore = encryptedFaceStore,
        vaultMlMediaProvider = vaultMlMediaProvider,
        faceThumbsDir = faceThumbsDir
    )

    @Volatile
    private var pauseRequested: Boolean = false

    private val _indexingProgress = MutableStateFlow(MlIndexingProgress())
    val indexingProgress: StateFlow<MlIndexingProgress> = _indexingProgress.asStateFlow()

    fun observeIndexedCount(): Flow<Int> = mlIndexedMediaDao.observeAllIndexed().map { it.size }

    fun observeSmartCategoryCounts(): Flow<List<SmartCategorySummary>> {
        return mlIndexedMediaDao.observePublicIndexed().map { rows ->
            val counts = LinkedHashMap<String, Int>()
            val covers = LinkedHashMap<String, Long>()
            for (cat in SemanticLabelMapper.PRIMARY_CATEGORIES) {
                counts[cat] = 0
            }
            for (row in rows) {
                val csv = row.labelsCsv.lowercase(Locale.ROOT)
                for (cat in SemanticLabelMapper.PRIMARY_CATEGORIES) {
                    val matched = if (cat == "document") {
                        row.isDocumentOrScreenshot || csv.contains("|document|")
                    } else {
                        csv.contains("|$cat|")
                    }
                    if (matched) {
                        counts[cat] = (counts[cat] ?: 0) + 1
                        if (cat !in covers) {
                            covers[cat] = row.mediaId
                        }
                    }
                }
            }
            SemanticLabelMapper.PRIMARY_CATEGORIES.mapNotNull { cat ->
                val count = counts[cat] ?: 0
                if (count > 0) SmartCategorySummary(cat, count, covers[cat]) else null
            }.sortedByDescending { it.count }
        }
    }

    suspend fun getPublicMediaIdsForCategory(category: String): Set<Long> = withContext(Dispatchers.IO) {
        val clean = category.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return@withContext emptySet()
        if (clean == "document") {
            mlIndexedMediaDao.getAllIndexedSync()
                .filter { !it.isVaultMedia && (it.isDocumentOrScreenshot || it.labelsCsv.contains("|document|", ignoreCase = true)) }
                .mapTo(HashSet()) { it.mediaId }
        } else {
            mlIndexedMediaDao.searchPublicByLabel(clean)
                .mapTo(HashSet()) { it.mediaId }
        }
    }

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
            val embed = indexed?.visualEmbedding?.let { MlMediaDecodeHelpers.bytesToFloatArray(it) }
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

    fun scheduleBackgroundIndexing(forceRestart: Boolean = false) {
        val constraints = Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .build()
        val request = OneTimeWorkRequestBuilder<MlIndexWorker>()
            .setConstraints(constraints)
            .addTag(WORK_NAME)
            .build()
        val policy = if (forceRestart) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_NAME,
            policy,
            request
        )
    }

    suspend fun pauseIndexing() {
        pauseRequested = true
        preferencesRepository.updateMlIndexingPaused(true)
        _indexingProgress.value = _indexingProgress.value.copy(isRunning = false, isPaused = true)
    }

    suspend fun resumeIndexing() {
        pauseRequested = false
        preferencesRepository.updateMlIndexingPaused(false)
        _indexingProgress.value = _indexingProgress.value.copy(isPaused = false)
        scheduleBackgroundIndexing()
    }

    suspend fun clearAllMlData() {
        pauseRequested = true
        indexMutex.withLock {
            withContext(Dispatchers.IO) {
                mlIndexedMediaDao.clearAll()
                encryptedFaceStore.clearAll()
                mlPeopleClusterDao.clearAll()
                faceThumbsDir.deleteRecursively()
                _indexingProgress.value = MlIndexingProgress(isPaused = false)
            }
        }
        pauseRequested = false
    }

    suspend fun runIncrementalIndexing(onProgress: suspend (processed: Int, total: Int) -> Unit = { _, _ -> }): Boolean =
        indexMutex.withLock {
            indexer.runIncrementalIndexing(
                isPauseRequested = { pauseRequested },
                setPauseRequested = { pauseRequested = it },
                updateProgress = { _indexingProgress.value = it },
                currentProgress = { _indexingProgress.value },
                onProgress = onProgress
            )
        }

    companion object {
        const val WORK_NAME = "nizhal_smart_ml_indexer"
        const val BLUR_VARIANCE_THRESHOLD = 70.0
    }
}
