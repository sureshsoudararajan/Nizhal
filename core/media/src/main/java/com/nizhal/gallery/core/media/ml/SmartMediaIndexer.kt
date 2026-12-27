package com.nizhal.gallery.core.media.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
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
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal data class MlTaskPlan(
    val needHash: Boolean,
    val needQuality: Boolean,
    val needVisualEmbed: Boolean,
    val needLabels: Boolean,
    val needFaces: Boolean
) {
    val hasWork: Boolean get() = needHash || needQuality || needVisualEmbed || needLabels || needFaces
}

internal object MlIndexSignature {
    fun parse(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        if (!raw.contains('|')) {
            // Legacy format: "${size}_${dateModified}_${capTag}"
            val idx = raw.lastIndexOf('_')
            if (idx <= 0) return emptyMap()
            val base = raw.substring(0, idx)
            val cap = raw.substring(idx + 1)
            val map = linkedMapOf("b" to base)
            if (cap.contains("F1")) map["F"] = "1"
            if (cap.contains("V1")) map["V"] = "1"
            if (cap.contains("L1")) map["L"] = "1"
            if (cap.contains("Q1")) map["Q"] = "1"
            return map
        }
        val map = linkedMapOf<String, String>()
        for (part in raw.split('|')) {
            val eq = part.indexOf('=')
            if (eq > 0 && eq < part.length - 1) {
                map[part.substring(0, eq)] = part.substring(eq + 1)
            }
        }
        return map
    }

    fun format(base: String, tokens: Map<String, String>): String {
        val sb = StringBuilder("b=").append(base)
        for ((k, v) in tokens) {
            if (k != "b" && v.isNotEmpty()) {
                sb.append('|').append(k).append('=').append(v)
            }
        }
        return sb.toString()
    }
}

internal class SmartMediaIndexer(
    private val context: Context,
    private val preferencesRepository: UserPreferencesRepository,
    private val mediaRepository: MediaRepository,
    private val mlModelManager: MlModelManager,
    private val mlEngine: MlTfliteInferenceEngine,
    private val mlIndexedMediaDao: MlIndexedMediaDao,
    private val mlPeopleClusterDao: MlPeopleClusterDao,
    private val mlFaceDao: MlFaceDao,
    private val encryptedFaceStore: EncryptedMlFaceStore,
    private val vaultMlMediaProvider: VaultMlMediaProvider,
    private val faceThumbsDir: File
) {
    @Suppress("LongParameterList")
    suspend fun runIncrementalIndexing(
        isPauseRequested: () -> Boolean,
        setPauseRequested: (Boolean) -> Unit,
        updateProgress: (MlIndexingProgress) -> Unit,
        currentProgress: () -> MlIndexingProgress,
        onProgress: suspend (processed: Int, total: Int) -> Unit
    ): Boolean {
        val initialPrefs = preferencesRepository.userPreferences.first()
        setPauseRequested(initialPrefs.mlIndexingPaused)
        if (initialPrefs.mlIndexingPaused) {
            updateProgress(currentProgress().copy(isRunning = false, isPaused = true))
            return true
        }

        if (!initialPrefs.mlIncludeVaultMedia) {
            withContext(Dispatchers.IO) {
                mlIndexedMediaDao.deleteVaultIndexed()
                encryptedFaceStore.deleteVaultFaces()
            }
        }

        val detectorSpec = resolveModelFileAndVersion(
            MlModelCatalog.MODEL_FACE_DETECTOR,
            MlModelCatalog.LEGACY_FACE_DETECTOR_FILE
        )
        val faceEmbedFile = mlModelManager.getInstalledModelFile(MlModelCatalog.MODEL_FACE_EMBEDDER)
        val visualEmbedFile = mlModelManager.getInstalledModelFile(MlModelCatalog.MODEL_VISUAL_EMBEDDER)
        val classifierSpec = resolveModelFileAndVersion(
            MlModelCatalog.MODEL_IMAGE_CLASSIFIER,
            MlModelCatalog.LEGACY_CLASSIFIER_FILE
        )

        val publicItems = mediaRepository.getMedia(
            filter = MediaFilter.ALL,
            sortOrder = MediaSortOrder.DATE_DESC,
            includeHidden = false
        ).first().filter { !it.isVideo }

        val vaultUnlockedForMl = initialPrefs.mlIncludeVaultMedia && vaultMlMediaProvider.isRealVaultUnlocked()
        val vaultSources = if (vaultUnlockedForMl) {
            vaultMlMediaProvider.listUnlockedRealVaultSources().filter { !it.isVideo }
        } else {
            emptyList()
        }

        val totalCount = publicItems.size + vaultSources.size
        updateProgress(
            MlIndexingProgress(
                isRunning = true,
                isPaused = false,
                processedCount = 0,
                totalCount = totalCount,
                skippedCount = 0,
                newlyProcessedCount = 0
            )
        )
        onProgress(0, totalCount)

        return withContext(Dispatchers.IO) {
            try {
                val existingMap = HashMap<String, MlIndexedMediaEntity>(
                    mlIndexedMediaDao.getAllIndexedSync().associateBy { it.mediaKey }
                )
                pruneStaleEntries(existingMap, publicItems, vaultSources, vaultUnlockedForMl)
                val existingFaceKeys = mlFaceDao.observeAllFaces().first().mapTo(HashSet()) { it.mediaKey }

                val screenshotIds = MlMediaDecodeHelpers.computeScreenshotIds(publicItems)
                val faceCapVersion = if (detectorSpec != null && faceEmbedFile != null) "${detectorSpec.second}_e2" else null
                val visualCapVersion = visualEmbedFile?.let {
                    MlModelCatalog.findById(MlModelCatalog.MODEL_VISUAL_EMBEDDER)?.modelVersion?.toString() ?: "1"
                }
                val labelCapVersion = classifierSpec?.second?.let { "${it}_d3" }

                var faceCentroidIndex: ClusterCentroidIndex? = null
                var nextPersonOrdinal = 1
                var anyFacesIndexed = false
                suspend fun ensureFaceIndex(): ClusterCentroidIndex {
                    faceCentroidIndex?.let { return it }
                    val existingFaces = encryptedFaceStore.getAllDecryptedFaces().map {
                        val qualityWeight = PeopleClusteringEngine.computeFaceQualityWeight(
                            DetectedFaceBox(it.boxLeft, it.boxTop, it.boxRight, it.boxBottom, it.confidence)
                        )
                        FaceClusterSample(it.faceId, it.clusterId, it.embedding, weight = qualityWeight)
                    }
                    nextPersonOrdinal = (mlPeopleClusterDao.getAllClustersSync().maxOfOrNull { it.clusterId }?.toInt() ?: 0) + 1
                    return ClusterCentroidIndex(existingFaces).also { faceCentroidIndex = it }
                }

                var processed = 0
                var skipped = 0
                var newlyProcessed = 0
                var lastReportMs = System.currentTimeMillis()
                var latestPrefs = initialPrefs

                suspend fun maybeEmitProgress(force: Boolean = false) {
                    val nowMs = System.currentTimeMillis()
                    if (force || (processed % PROGRESS_BATCH_ITEMS == 0) || (nowMs - lastReportMs >= PROGRESS_INTERVAL_MS)) {
                        lastReportMs = nowMs
                        updateProgress(
                            currentProgress().copy(
                                processedCount = processed,
                                skippedCount = skipped,
                                newlyProcessedCount = newlyProcessed
                            )
                        )
                        onProgress(processed, totalCount)
                    }
                }

                suspend fun checkPauseOrRefresh(checkVaultDisabled: Boolean): Boolean {
                    currentCoroutineContext().ensureActive()
                    if (isPauseRequested()) {
                        updateProgress(
                            currentProgress().copy(
                                isRunning = false,
                                isPaused = true,
                                processedCount = processed,
                                skippedCount = skipped,
                                newlyProcessedCount = newlyProcessed
                            )
                        )
                        return true
                    }
                    if (newlyProcessed > 0 && newlyProcessed % PREF_REFRESH_INTERVAL == 0) {
                        latestPrefs = preferencesRepository.userPreferences.first()
                        val vaultRevoked = checkVaultDisabled && !latestPrefs.mlIncludeVaultMedia
                        if (latestPrefs.mlIndexingPaused || vaultRevoked) {
                            if (latestPrefs.mlIndexingPaused) setPauseRequested(true)
                            updateProgress(
                                currentProgress().copy(
                                    isRunning = false,
                                    isPaused = latestPrefs.mlIndexingPaused,
                                    processedCount = processed,
                                    skippedCount = skipped,
                                    newlyProcessedCount = newlyProcessed
                                )
                            )
                            return true
                        }
                    }
                    return false
                }

                for (item in publicItems) {
                    if (checkPauseOrRefresh(checkVaultDisabled = false)) return@withContext true
                    val mediaKey = "pub:${item.id}"
                    val baseSig = "${item.size}_${item.dateModified}"
                    val existing = existingMap[mediaKey]
                    val plan = buildTaskPlan(existing, baseSig, latestPrefs, faceCapVersion, visualCapVersion, labelCapVersion)
                    if (!plan.hasWork) {
                        skipped++
                    } else {
                        val decodeMaxDim = if (plan.needFaces) FACE_BITMAP_MAX_DIM else INDEX_BITMAP_MAX_DIM
                        val bitmap = MlMediaDecodeHelpers.decodeOrientedBitmapFromUri(
                            context,
                            item.uri,
                            item.orientation,
                            decodeMaxDim
                        )
                        if (bitmap != null) {
                            try {
                                existingMap[mediaKey] = processBitmapEntry(
                                    mediaKey = mediaKey,
                                    mediaId = item.id,
                                    isVaultMedia = false,
                                    baseSig = baseSig,
                                    existing = existing,
                                    plan = plan,
                                    isKnownScreenshot = item.id in screenshotIds,
                                    bitmap = bitmap,
                                    faceCapVersion = faceCapVersion,
                                    visualCapVersion = visualCapVersion,
                                    labelCapVersion = labelCapVersion,
                                    detectorFile = detectorSpec?.first,
                                    faceEmbedFile = faceEmbedFile,
                                    visualEmbedFile = visualEmbedFile,
                                    classifierFile = classifierSpec?.first,
                                    faceIndexProvider = { ensureFaceIndex() },
                                    nextOrdinalProvider = { nextPersonOrdinal++ },
                                    existingFaceKeys = existingFaceKeys
                                )
                                if (plan.needFaces) anyFacesIndexed = true
                            } finally {
                                bitmap.recycle()
                            }
                        } else {
                            recordUnreadableEntry(mediaKey, item.id, isVaultMedia = false, baseSig = baseSig, existing = existing)
                        }
                        newlyProcessed++
                    }
                    processed++
                    maybeEmitProgress()
                }

                for (vaultSource in vaultSources) {
                    if (checkPauseOrRefresh(checkVaultDisabled = true)) return@withContext true
                    val mediaKey = "vault:${vaultSource.vaultId}"
                    val baseSig = vaultSource.contentSignature
                    val existing = existingMap[mediaKey]
                    val plan = buildTaskPlan(existing, baseSig, latestPrefs, faceCapVersion, visualCapVersion, labelCapVersion)
                    if (!plan.hasWork) {
                        skipped++
                    } else {
                        val decodeMaxDim = if (plan.needFaces) FACE_BITMAP_MAX_DIM else INDEX_BITMAP_MAX_DIM
                        val bytes = vaultSource.loadThumbnailBytes()
                        val bitmap = bytes?.let { MlMediaDecodeHelpers.decodeOrientedBitmapFromBytes(it, decodeMaxDim) }
                        if (bitmap != null) {
                            try {
                                existingMap[mediaKey] = processBitmapEntry(
                                    mediaKey = mediaKey,
                                    mediaId = vaultSource.vaultId,
                                    isVaultMedia = true,
                                    baseSig = baseSig,
                                    existing = existing,
                                    plan = plan,
                                    isKnownScreenshot = false,
                                    bitmap = bitmap,
                                    faceCapVersion = faceCapVersion,
                                    visualCapVersion = visualCapVersion,
                                    labelCapVersion = labelCapVersion,
                                    detectorFile = detectorSpec?.first,
                                    faceEmbedFile = faceEmbedFile,
                                    visualEmbedFile = visualEmbedFile,
                                    classifierFile = classifierSpec?.first,
                                    faceIndexProvider = { ensureFaceIndex() },
                                    nextOrdinalProvider = { nextPersonOrdinal++ },
                                    existingFaceKeys = existingFaceKeys
                                )
                                if (plan.needFaces) anyFacesIndexed = true
                            } finally {
                                bitmap.recycle()
                            }
                        } else {
                            recordUnreadableEntry(
                                mediaKey = mediaKey,
                                mediaId = vaultSource.vaultId,
                                isVaultMedia = true,
                                baseSig = baseSig,
                                existing = existing
                            )
                        }
                        newlyProcessed++
                    }
                    processed++
                    maybeEmitProgress()
                }

                if (anyFacesIndexed) {
                    consolidateUnnamedClusters(latestPrefs.mlIncludeVaultMedia)
                }

                maybeEmitProgress(force = true)
                updateProgress(
                    MlIndexingProgress(
                        isRunning = false,
                        isPaused = false,
                        processedCount = processed,
                        totalCount = totalCount,
                        skippedCount = skipped,
                        newlyProcessedCount = newlyProcessed,
                        lastCompletedAtMs = System.currentTimeMillis()
                    )
                )
                true
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                updateProgress(currentProgress().copy(isRunning = false, errorDetail = t.localizedMessage))
                false
            }
        }
    }

    private suspend fun pruneStaleEntries(
        existingMap: HashMap<String, MlIndexedMediaEntity>,
        publicItems: List<MediaItem>,
        vaultSources: List<VaultMlSource>,
        vaultUnlockedForMl: Boolean
    ) {
        val activePublicKeys = HashSet<String>(publicItems.size)
        publicItems.forEach { activePublicKeys.add("pub:${it.id}") }
        val activeVaultKeys = HashSet<String>(vaultSources.size)
        vaultSources.forEach { activeVaultKeys.add("vault:${it.vaultId}") }

        val staleKeys = existingMap.keys.filter { key ->
            when {
                key.startsWith("pub:") -> key !in activePublicKeys
                key.startsWith("vault:") -> vaultUnlockedForMl && key !in activeVaultKeys
                else -> false
            }
        }
        if (staleKeys.isNotEmpty()) {
            staleKeys.chunked(500).forEach { chunk ->
                mlIndexedMediaDao.deleteByMediaKeys(chunk)
            }
            encryptedFaceStore.deleteByMediaKeys(staleKeys)
            staleKeys.forEach { existingMap.remove(it) }
        }
    }

    fun resolveModelFileAndVersion(modelId: String, legacyFileName: String): Pair<File, String>? {
        val currentFile = mlModelManager.getInstalledModelFile(modelId)
        if (currentFile != null) {
            val ver = MlModelCatalog.findById(modelId)?.modelVersion?.toString() ?: "2"
            return currentFile to ver
        }
        val legacyFile = File(mlModelManager.modelsDir, legacyFileName)
        return if (legacyFile.isFile && legacyFile.length() > 0L) {
            legacyFile to "1"
        } else {
            null
        }
    }

    fun buildTaskPlan(
        existing: MlIndexedMediaEntity?,
        baseSig: String,
        prefs: UserPreferences,
        faceCapVersion: String?,
        visualCapVersion: String?,
        labelCapVersion: String?
    ): MlTaskPlan {
        val tokens = MlIndexSignature.parse(existing?.contentSignature)
        val baseMatches = existing != null && tokens["b"] == baseSig
        if (baseMatches && tokens["ERR"] == "1") {
            return MlTaskPlan(false, false, false, false, false)
        }
        val needHash = !baseMatches || existing.dHashHex.isNullOrEmpty()
        val wantQuality = prefs.mlQualityAndDocumentsEnabled || prefs.mlDuplicatesEnabled
        val needQuality = wantQuality && (!baseMatches || existing.blurScore == null || tokens["Q"] != QUALITY_ALGO_VERSION)
        val wantVisual = prefs.mlDuplicatesEnabled && visualCapVersion != null
        val needVisual = wantVisual && (!baseMatches || existing.visualEmbedding == null || tokens["V"] != visualCapVersion)
        val wantLabels = (prefs.mlLabelsEnabled || prefs.mlQualityAndDocumentsEnabled) && labelCapVersion != null
        val needLabels = wantLabels && (!baseMatches || tokens["L"] != labelCapVersion)
        val wantFaces = prefs.mlPeopleEnabled && faceCapVersion != null
        val needFaces = wantFaces && (!baseMatches || tokens["F"] != faceCapVersion)
        return MlTaskPlan(
            needHash = needHash,
            needQuality = needQuality,
            needVisualEmbed = needVisual,
            needLabels = needLabels,
            needFaces = needFaces
        )
    }

    suspend fun recordUnreadableEntry(
        mediaKey: String,
        mediaId: Long,
        isVaultMedia: Boolean,
        baseSig: String,
        existing: MlIndexedMediaEntity?
    ) {
        val sig = MlIndexSignature.format(baseSig, mapOf("ERR" to "1"))
        mlIndexedMediaDao.upsert(
            MlIndexedMediaEntity(
                mediaKey = mediaKey,
                mediaId = mediaId,
                isVaultMedia = isVaultMedia,
                contentSignature = sig,
                dHashHex = existing?.dHashHex,
                visualEmbedding = existing?.visualEmbedding,
                blurScore = existing?.blurScore,
                isDocumentOrScreenshot = existing?.isDocumentOrScreenshot ?: false,
                suggestionDismissed = existing?.suggestionDismissed ?: false,
                labelsCsv = existing?.labelsCsv.orEmpty(),
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    @Suppress("LongParameterList")
    suspend fun processBitmapEntry(
        mediaKey: String,
        mediaId: Long,
        isVaultMedia: Boolean,
        baseSig: String,
        existing: MlIndexedMediaEntity?,
        plan: MlTaskPlan,
        isKnownScreenshot: Boolean,
        bitmap: Bitmap,
        faceCapVersion: String?,
        visualCapVersion: String?,
        labelCapVersion: String?,
        detectorFile: File?,
        faceEmbedFile: File?,
        visualEmbedFile: File?,
        classifierFile: File?,
        faceIndexProvider: suspend () -> ClusterCentroidIndex,
        nextOrdinalProvider: () -> Int,
        existingFaceKeys: MutableSet<String>
    ): MlIndexedMediaEntity {
        val now = System.currentTimeMillis()
        val prevTokens = MlIndexSignature.parse(existing?.contentSignature)
        val tokens = if (prevTokens["b"] == baseSig) {
            LinkedHashMap(prevTokens)
        } else {
            linkedMapOf()
        }
        tokens.remove("ERR")

        val dHashHex = if (plan.needHash) {
            java.lang.Long.toHexString(MlTfliteInferenceEngine.computeDHash64(bitmap))
        } else {
            existing?.dHashHex
        }

        val blurScore = if (plan.needQuality) {
            tokens["Q"] = QUALITY_ALGO_VERSION
            MlTfliteInferenceEngine.computeLaplacianVariance(bitmap)
        } else {
            existing?.blurScore
        }

        val visualEmbedding = if (plan.needVisualEmbed && visualEmbedFile != null) {
            val vec = mlEngine.extractVisualEmbedding(bitmap, visualEmbedFile)?.let(MlMediaDecodeHelpers::floatArrayToBytes)
            if (vec != null && visualCapVersion != null) {
                tokens["V"] = visualCapVersion
            }
            vec ?: existing?.visualEmbedding
        } else {
            existing?.visualEmbedding
        }

        var hasFacesInPhoto = false
        if (plan.needFaces && detectorFile != null && faceEmbedFile != null) {
            val detectedCount = indexFacesForBitmap(
                mediaKey = mediaKey,
                mediaId = mediaId,
                isVaultMedia = isVaultMedia,
                bitmap = bitmap,
                detectorFile = detectorFile,
                faceEmbedFile = faceEmbedFile,
                faceIndex = faceIndexProvider(),
                nextOrdinalProvider = nextOrdinalProvider,
                photoBlurScore = blurScore,
                now = now
            )
            hasFacesInPhoto = detectedCount > 0
            if (hasFacesInPhoto) {
                existingFaceKeys.add(mediaKey)
            } else {
                existingFaceKeys.remove(mediaKey)
            }
            if (faceCapVersion != null) {
                tokens["F"] = faceCapVersion
            }
        } else if (plan.needLabels && !isKnownScreenshot) {
            hasFacesInPhoto = mediaKey in existingFaceKeys
        }

        var isDoc = existing?.isDocumentOrScreenshot ?: false
        var labelsCsv = existing?.labelsCsv.orEmpty()
        if (plan.needLabels && classifierFile != null) {
            val topLabels = mlEngine.classifyImage(bitmap, classifierFile, topK = 6)
            val labelResult = SemanticLabelMapper.expandLabels(topLabels)
            val tags = labelResult.searchableTags.toMutableSet()
            val hasPeopleTag = "people" in tags
            val blockVisualDoc = isVaultMedia || hasFacesInPhoto || hasPeopleTag
            val visualDoc = !blockVisualDoc && MlTfliteInferenceEngine.isVisualDocumentCandidate(bitmap)
            val labelDoc = labelResult.isDocumentCandidate && !hasFacesInPhoto
            if (isKnownScreenshot) {
                tags.add("screenshot")
                tags.add("document")
            } else if (visualDoc || labelDoc) {
                tags.add("document")
            } else if (hasFacesInPhoto) {
                tags.remove("document")
            }
            if (hasFacesInPhoto) {
                tags.add("people")
            }
            isDoc = isKnownScreenshot || labelDoc || visualDoc
            labelsCsv = SemanticLabelMapper.formatCsvForStorage(tags)
            if (labelCapVersion != null) {
                tokens["L"] = labelCapVersion
            }
        } else if (isKnownScreenshot && !isDoc) {
            isDoc = true
        }

        val entity = MlIndexedMediaEntity(
            mediaKey = mediaKey,
            mediaId = mediaId,
            isVaultMedia = isVaultMedia,
            contentSignature = MlIndexSignature.format(baseSig, tokens),
            dHashHex = dHashHex,
            visualEmbedding = visualEmbedding,
            blurScore = blurScore,
            isDocumentOrScreenshot = isDoc,
            suggestionDismissed = existing?.suggestionDismissed ?: false,
            labelsCsv = labelsCsv,
            updatedAtMs = now
        )
        mlIndexedMediaDao.upsert(entity)
        return entity
    }

    @Suppress("LongParameterList")
    private suspend fun indexFacesForBitmap(
        mediaKey: String,
        mediaId: Long,
        isVaultMedia: Boolean,
        bitmap: Bitmap,
        detectorFile: File,
        faceEmbedFile: File,
        faceIndex: ClusterCentroidIndex,
        nextOrdinalProvider: () -> Int,
        photoBlurScore: Double?,
        now: Long
    ): Int {
        encryptedFaceStore.deleteByMediaKey(mediaKey)
        val detections = mlEngine.detectFaces(bitmap, detectorFile)
        if (detections.isEmpty()) return 0

        val extracted = detections.mapNotNull { box ->
            val vec = mlEngine.extractFaceEmbedding(bitmap, box, faceEmbedFile)
            if (vec != null) box to vec else null
        }
        if (extracted.isEmpty()) return 0

        val createdClusterMap = mutableMapOf<Long, Long>()

        extracted.forEachIndexed { index, (box, embedding) ->
            val qualityWeight = PeopleClusteringEngine.computeFaceQualityWeight(box, photoBlurScore)
            val rawClusterKey = faceIndex.assign(
                rawEmbedding = embedding,
                weight = qualityWeight
            )
            val persistedClusterId = if (rawClusterKey > 0L) {
                rawClusterKey
            } else {
                createdClusterMap.getOrPut(rawClusterKey) {
                    val insertedClusterId = mlPeopleClusterDao.insert(
                        MlPersonClusterEntity(
                            name = "Person ${nextOrdinalProvider()}",
                            isHidden = false,
                            createdAtMs = now,
                            updatedAtMs = now
                        )
                    )
                    faceIndex.remapClusterId(rawClusterKey, insertedClusterId)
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
        return extracted.size
    }

    internal suspend fun consolidateUnnamedClusters(includeVaultMedia: Boolean): Int {
        val clusters = mlPeopleClusterDao.getAllClustersSync()
        if (clusters.size < 2) return 0
        val facesByCluster = encryptedFaceStore.getAllDecryptedFaces()
            .filter { (includeVaultMedia || !it.isVaultMedia) && it.embedding.isNotEmpty() }
            .groupBy { it.clusterId }
        val entries = clusters.mapNotNull { cluster ->
            val faces = facesByCluster[cluster.clusterId].orEmpty()
            if (faces.isEmpty()) return@mapNotNull null
            val dim = faces.first().embedding.size
            val sum = FloatArray(dim)
            for (face in faces) {
                if (face.embedding.size != dim) continue
                val w = PeopleClusteringEngine.computeFaceQualityWeight(
                    DetectedFaceBox(face.boxLeft, face.boxTop, face.boxRight, face.boxBottom, face.confidence)
                )
                val norm = MlVectorMath.l2Normalize(face.embedding)
                for (i in 0 until dim) {
                    sum[i] += norm[i] * w
                }
            }
            PeopleClusteringEngine.ClusterCentroidEntry(
                clusterId = cluster.clusterId,
                name = cluster.name,
                isHidden = cluster.isHidden,
                centroid = MlVectorMath.l2Normalize(sum),
                faceCount = faces.size
            )
        }
        val mergePairs = PeopleClusteringEngine.findUnnamedMergePairs(entries)
        if (mergePairs.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val clusterMap = clusters.associateBy { it.clusterId }
        for ((sourceId, targetId) in mergePairs) {
            encryptedFaceStore.reassignCluster(sourceId, targetId)
            val targetCover = clusterMap[targetId]?.coverFaceId
            val sourceCover = clusterMap[sourceId]?.coverFaceId
            if (targetCover == null && sourceCover != null) {
                mlPeopleClusterDao.updateCoverFace(targetId, sourceCover, now)
            }
            mlPeopleClusterDao.deleteById(sourceId)
        }
        return mergePairs.size
    }

    companion object {
        const val QUALITY_ALGO_VERSION = "2"
        private const val INDEX_BITMAP_MAX_DIM = 512
        private const val FACE_BITMAP_MAX_DIM = 1024
        private const val PROGRESS_BATCH_ITEMS = 10
        private const val PROGRESS_INTERVAL_MS = 250L
        private const val PREF_REFRESH_INTERVAL = 25
    }
}

internal object MlMediaDecodeHelpers {
    fun computeScreenshotIds(items: List<MediaItem>): Set<Long> {
        val ids = HashSet<Long>()
        for (item in items) {
            if (!item.isImage) continue
            val isFolderScreenshot = item.bucketName.contains("screenshot", ignoreCase = true) ||
                item.relativePath.contains("screenshot", ignoreCase = true)
            val isPathScreenshot = item.path.contains("/screenshots/", ignoreCase = true) ||
                item.name.startsWith("screenshot", ignoreCase = true)
            if (isFolderScreenshot || isPathScreenshot) {
                ids.add(item.id)
            }
        }
        return ids
    }

    fun decodeOrientedBitmapFromUri(context: Context, uri: Uri, mediaStoreOrientation: Int, maxDim: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return@runCatching null
        rotateBitmapIfNeeded(decoded, mediaStoreOrientation.toFloat())
    }.getOrNull()

    fun decodeOrientedBitmapFromBytes(bytes: ByteArray, maxDim: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return@runCatching null
        val exifDegrees = runCatching {
            val exif = ExifInterface(ByteArrayInputStream(bytes))
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        rotateBitmapIfNeeded(decoded, exifDegrees)
    }.getOrNull()

    private fun rotateBitmapIfNeeded(source: Bitmap, degrees: Float): Bitmap {
        val normalized = ((degrees % 360f) + 360f) % 360f
        if (normalized == 0f) return source
        val matrix = Matrix().apply { postRotate(normalized) }
        return runCatching {
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true).also {
                if (it !== source) source.recycle()
            }
        }.getOrDefault(source)
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        val maxSide = maxOf(width, height)
        while (maxSide / (sample * 2) >= maxDim) {
            sample *= 2
        }
        return sample
    }

    fun floatArrayToBytes(values: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(values.size * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach { buffer.putFloat(it) }
        return buffer.array()
    }

    fun bytesToFloatArray(bytes: ByteArray): FloatArray {
        if (bytes.isEmpty() || bytes.size % Float.SIZE_BYTES != 0) return FloatArray(0)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val count = bytes.size / Float.SIZE_BYTES
        return FloatArray(count) { buffer.float }
    }
}
