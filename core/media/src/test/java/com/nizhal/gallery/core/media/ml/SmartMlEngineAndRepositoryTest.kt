package com.nizhal.gallery.core.media.ml

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.common.download.DownloadItemState
import com.nizhal.gallery.core.common.download.DownloadTransport
import com.nizhal.gallery.core.common.download.NetworkTransport
import com.nizhal.gallery.core.common.download.OpenedDownloadStream
import com.nizhal.gallery.core.common.download.ResumableDownloader
import com.nizhal.gallery.core.database.dao.FavoriteDao
import com.nizhal.gallery.core.database.dao.HiddenMediaDao
import com.nizhal.gallery.core.database.dao.MlFaceDao
import com.nizhal.gallery.core.database.dao.MlIndexedMediaDao
import com.nizhal.gallery.core.database.dao.MlPeopleClusterDao
import com.nizhal.gallery.core.database.entity.ExcludedFolderEntity
import com.nizhal.gallery.core.database.entity.FavoriteEntity
import com.nizhal.gallery.core.database.entity.HiddenMediaEntity
import com.nizhal.gallery.core.database.entity.MlFaceEntity
import com.nizhal.gallery.core.database.entity.MlIndexedMediaEntity
import com.nizhal.gallery.core.database.entity.MlPersonClusterEntity
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.database.security.EncryptedMlFaceStore
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.model.Album
import com.nizhal.gallery.core.media.model.FileHashInfo
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.model.MediaMetadataInfo
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.media.repository.MediaUtilitiesManager
import com.nizhal.gallery.core.media.repository.MoveOutcome
import com.nizhal.gallery.core.media.repository.RenameOutcome
import com.nizhal.gallery.core.media.repository.TrashCryptoEnvelope
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmartMlEngineAndRepositoryTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var prefsRepo: UserPreferencesRepository
    private lateinit var indexedDao: FakeMlIndexedMediaDao
    private lateinit var clusterDao: FakeMlPeopleClusterDao
    private lateinit var faceDao: FakeMlFaceDao
    private lateinit var encryptedFaceStore: EncryptedMlFaceStore

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        prefsRepo = UserPreferencesRepository(context)
        prefsRepo.updateMlIncludeVaultMedia(false)
        prefsRepo.updateMlIndexingPaused(false)
        prefsRepo.updateMlPeopleEnabled(true)
        prefsRepo.updateMlDuplicatesEnabled(true)
        prefsRepo.updateMlLabelsEnabled(true)
        prefsRepo.updateMlQualityAndDocumentsEnabled(true)
        prefsRepo.updateMlWifiOnlyDownload(false)
        indexedDao = FakeMlIndexedMediaDao()
        clusterDao = FakeMlPeopleClusterDao()
        faceDao = FakeMlFaceDao()
        encryptedFaceStore = EncryptedMlFaceStore(faceDao)
    }

    @Test
    fun modelCatalogEntriesUseHttpsWithValidSha256AndMissingDetection() {
        assertEquals(4, MlModelCatalog.models.size)
        MlModelCatalog.models.forEach { model ->
            assertTrue(model.downloadUrl.startsWith("https://"))
            assertTrue(model.sizeBytes > 0L)
            assertEquals(64, model.sha256.length)
        }
        val modelDir = tempFolder.newFolder("ml_models")
        val manager = MlModelManager(
            modelsDir = modelDir,
            preferencesRepository = prefsRepo,
            downloader = ResumableDownloader(networkProvider = { NetworkTransport.UNMETERED })
        )
        assertEquals(2, manager.missingModelsFor(SmartFeatureKind.PEOPLE_AND_FACES).size)
        assertEquals(1, manager.missingModelsFor(SmartFeatureKind.IMAGE_LABELS).size)
    }

    @Test
    fun modelManagerDownloadsVerifiesAndDeletesViaResumableDownloader() = runBlocking {
        val fakeBytes = "fake-tflite-model-weights".toByteArray()
        val sha = MessageDigest.getInstance("SHA-256")
            .digest(fakeBytes)
            .joinToString("") { "%02x".format(it) }
        val modelDir = tempFolder.newFolder("ml_dl")
        val downloader = ResumableDownloader(
            networkProvider = { NetworkTransport.UNMETERED },
            transport = object : DownloadTransport {
                override fun open(url: String, rangeStartBytes: Long): OpenedDownloadStream {
                    val stream = ByteArrayInputStream(fakeBytes)
                    return object : OpenedDownloadStream {
                        override val statusCode: Int = 200
                        override val contentLength: Long = fakeBytes.size.toLong()
                        override val isPartialContent: Boolean = false
                        override val inputStream: InputStream = stream
                        override fun close() = stream.close()
                    }
                }
            },
            availableStorageProvider = { 500L * 1024L * 1024L }
        )
        val manager = MlModelManager(
            modelsDir = modelDir,
            preferencesRepository = prefsRepo,
            downloader = downloader
        )
        val model = MlModelCatalog.findById(MlModelCatalog.MODEL_FACE_DETECTOR)!!
        val customSpec = manager.assetSpecFor(model).copy(
            expectedBytes = fakeBytes.size.toLong(),
            expectedSha256 = sha
        )
        downloader.enqueue(customSpec, requireWifiOnly = false, allowMobileDataConfirmed = false)
        val deadline = System.currentTimeMillis() + 5_000L
        while (downloader.states.value[customSpec.id] !is DownloadItemState.Installed &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(15)
        }
        assertNotNull(manager.getInstalledModelFile(MlModelCatalog.MODEL_FACE_DETECTOR))
        manager.deleteModel(MlModelCatalog.MODEL_FACE_DETECTOR)
        assertEquals(null, manager.getInstalledModelFile(MlModelCatalog.MODEL_FACE_DETECTOR))
    }

    @Test
    fun semanticLabelMapperExpandsBeachFoodAndDocumentSearchConcepts() {
        val mapped = SemanticLabelMapper.expandLabels(
            listOf(
                ScoredImageLabel("seashore", 0.65f),
                ScoredImageLabel("pizza", 0.42f),
                ScoredImageLabel("menu", 0.30f),
                ScoredImageLabel("noise", 0.05f)
            )
        )
        assertTrue("beach" in mapped.searchableTags)
        assertTrue("food" in mapped.searchableTags)
        assertTrue("document" in mapped.searchableTags)
        assertFalse("noise" in mapped.searchableTags)
        assertTrue(mapped.isDocumentCandidate)

        val csv = SemanticLabelMapper.formatCsvForStorage(mapped.searchableTags)
        assertTrue(csv.contains("|beach|"))
    }

    @Test
    fun extractLabelsFromModelFileHandlesFlatBufferPrefixedZip() {
        val zipBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("notes.txt"))
                zos.write("ignore me".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("labels_without_background.txt"))
                zos.write(
                    """
                    tench
                    goldfish

                    seashore
                    """.trimIndent().toByteArray(Charsets.UTF_8)
                )
                zos.closeEntry()
            }
            baos.toByteArray()
        }
        val flatBufferPrefix = ByteArray(128) { idx ->
            when (idx) {
                4 -> 'T'.code.toByte()
                5 -> 'F'.code.toByte()
                6 -> 'L'.code.toByte()
                7 -> '3'.code.toByte()
                else -> 0x42
            }
        }
        val tfliteFile = tempFolder.newFile("efficientnet_meta.tflite")
        tfliteFile.writeBytes(flatBufferPrefix + zipBytes)

        val labels = MlTfliteInferenceEngine.extractLabelsFromModelFile(tfliteFile)
        assertEquals(listOf("tench", "goldfish", "seashore"), labels)

        val plainFile = tempFolder.newFile("plain_no_zip.tflite")
        plainFile.writeBytes(flatBufferPrefix)
        assertTrue(MlTfliteInferenceEngine.extractLabelsFromModelFile(plainFile).isEmpty())
    }

    @Test
    fun blazeFaceDecoderNmsAndIncrementalFaceClusteringWork() {
        val anchors = PeopleClusteringEngine.generateBlazeFaceShortRangeAnchors()
        assertEquals(896, anchors.size)

        val regressors = Array(896) { FloatArray(16) }
        val classificators = Array(896) { FloatArray(1) { -10f } }
        classificators[0][0] = 6f
        regressors[0][0] = 0f
        regressors[0][1] = 0f
        regressors[0][2] = 40f
        regressors[0][3] = 40f
        classificators[1][0] = 4f
        regressors[1][0] = 1f
        regressors[1][1] = 1f
        regressors[1][2] = 40f
        regressors[1][3] = 40f

        val decoded = PeopleClusteringEngine.decodeBlazeFaceDetections(regressors, classificators)
        assertEquals(1, decoded.size)

        val faceA1 = floatArrayOf(1f, 0f, 0f, 0f)
        val faceA2 = floatArrayOf(0.96f, 0.12f, 0f, 0f)
        val faceB = floatArrayOf(0f, 1f, 0f, 0f)
        val assignments = PeopleClusteringEngine.assignClustersIncremental(
            existingFaces = listOf(FaceClusterSample(1L, 10L, faceA1)),
            newEmbeddings = listOf(faceA2, faceB)
        )
        assertEquals(10L, assignments[0])
        assertTrue(assignments[1] < 0L)
    }

    @Test
    fun blazeFaceFullRangeDecoderKeypointsLetterboxAndCentroidIndexWork() {
        val fullAnchors = PeopleClusteringEngine.generateBlazeFaceFullRangeAnchors()
        assertEquals(2304, fullAnchors.size)

        val regressors = Array(2304) { FloatArray(16) }
        val classificators = Array(2304) { FloatArray(1) { -10f } }
        classificators[100][0] = 6f
        regressors[100][0] = 0f
        regressors[100][1] = 0f
        regressors[100][2] = 38.4f
        regressors[100][3] = 38.4f
        regressors[100][4] = -8f
        regressors[100][5] = -6f
        regressors[100][6] = 8f
        regressors[100][7] = -6f

        val decoded = PeopleClusteringEngine.decodeBlazeFaceDetections(
            regressors = regressors,
            classificators = classificators,
            letterboxPadX = 0f,
            letterboxPadY = 0.125f
        )
        assertEquals(1, decoded.size)
        assertNotNull(decoded.first().rightEye)
        assertNotNull(decoded.first().leftEye)

        val index = ClusterCentroidIndex(listOf(FaceClusterSample(1L, 10L, floatArrayOf(1f, 0f, 0f, 0f), weight = 0.9f)))
        assertEquals(10L, index.assign(floatArrayOf(0.96f, 0.12f, 0f, 0f), weight = 0.85f))
        val tempId = index.assign(floatArrayOf(0f, 1f, 0f, 0f), weight = 0.9f)
        assertTrue(tempId < 0L)
        index.remapClusterId(tempId, 20L)
        assertEquals(20L, index.assign(floatArrayOf(0.05f, 0.99f, 0f, 0f), weight = 0.8f))
    }

    @Test
    fun indexSignatureParsesLegacyAndPerCapabilityFormatAndSeparatesTechFromDocs() {
        val legacy = MlIndexSignature.parse("500000_1700000000_F1V0L1Q1")
        assertEquals("500000_1700000000", legacy["b"])
        assertEquals("1", legacy["F"])
        assertEquals(null, legacy["V"])
        assertEquals("1", legacy["L"])
        assertEquals("1", legacy["Q"])

        val formatted = MlIndexSignature.format("500000_1700000000", mapOf("L" to "2", "F" to "2"))
        assertEquals("b=500000_1700000000|L=2|F=2", formatted)
        val reparsed = MlIndexSignature.parse(formatted)
        assertEquals("2", reparsed["L"])
        assertEquals("2", reparsed["F"])

        val laptopResult = SemanticLabelMapper.expandLabels(listOf(ScoredImageLabel("laptop", 0.82f)))
        assertTrue("tech" in laptopResult.searchableTags)
        assertFalse(laptopResult.isDocumentCandidate)
    }

    @Test
    fun duplicateDetectorCombinesHashAndEmbeddingsAndPicksBestQuality() {
        val embSimilarA = FloatArray(8) { if (it == 0) 1f else 0f }
        val embSimilarB = FloatArray(8) { idx ->
            when (idx) {
                0 -> 0.99f
                1 -> 0.14f
                else -> 0f
            }
        }
        val embDifferent = FloatArray(8) { if (it == 7) 1f else 0f }

        val candidates = listOf(
            SmartDuplicateCandidate(1L, 1200, 1000, 500_000L, 0x0L, embSimilarA, 95.0),
            SmartDuplicateCandidate(2L, 2000, 1500, 900_000L, 0xFFFF0000L, embSimilarB, 140.0),
            SmartDuplicateCandidate(3L, 800, 600, 200_000L, 0x12345678L, embDifferent, 50.0),
            SmartDuplicateCandidate(4L, 1000, 2500, 400_000L, 0x0F0F0F0FL, embSimilarA, 110.0)
        )
        val groups = SmartDuplicateDetector.groupNearDuplicates(candidates)
        assertEquals(1, groups.size)
        assertEquals(SmartDuplicateReason.VISUAL_EMBEDDING, groups.first().first)
        assertEquals(listOf(1L, 2L), groups.first().second.sorted())
        assertEquals(2L, SmartDuplicateDetector.pickBestCandidateId(candidates.subList(0, 2)))
    }

    @Test
    fun peopleRenameMergeSplitHideSearchVaultExclusionAndClearWork() = runBlocking {
        val fakeItems = listOf(
            sampleMedia(101L, "IMG_101.jpg"),
            sampleMedia(102L, "IMG_102.jpg"),
            sampleMedia(103L, "IMG_103.jpg")
        )
        val vaultCalledCount = intArrayOf(0)
        val repo = createSmartRepo(fakeItems, vaultUnlocked = true) {
            vaultCalledCount[0]++
        }

        val now = System.currentTimeMillis()
        val clusterA = clusterDao.insert(MlPersonClusterEntity(name = "Person 1", createdAtMs = now, updatedAtMs = now))
        val clusterB = clusterDao.insert(MlPersonClusterEntity(name = "Person 2", createdAtMs = now, updatedAtMs = now))
        val f1 = encryptedFaceStore.insertFace("pub:101", 101L, false, clusterA, 0.9f, 0f, 0f, 1f, 1f, floatArrayOf(1f, 0f), null, now)
        val f2 = encryptedFaceStore.insertFace("pub:102", 102L, false, clusterA, 0.9f, 0f, 0f, 1f, 1f, floatArrayOf(1f, 0f), null, now)
        encryptedFaceStore.insertFace("pub:103", 103L, false, clusterB, 0.9f, 0f, 0f, 1f, 1f, floatArrayOf(0f, 1f), null, now)

        indexedDao.upsert(
            MlIndexedMediaEntity(
                mediaKey = "pub:101",
                mediaId = 101L,
                isVaultMedia = false,
                contentSignature = "sig101",
                labelsCsv = "|beach|seashore|",
                blurScore = 120.0,
                updatedAtMs = now
            )
        )
        indexedDao.upsert(
            MlIndexedMediaEntity(
                mediaKey = "vault:99",
                mediaId = 99L,
                isVaultMedia = true,
                contentSignature = "sig99",
                labelsCsv = "|beach|",
                updatedAtMs = now
            )
        )

        repo.renamePerson(clusterA, "Alice")
        assertEquals(setOf(101L, 102L), repo.searchMatchingPublicMediaIds("alice"))
        assertEquals(setOf(101L), repo.searchMatchingPublicMediaIds("beach"))

        val splitCluster = repo.splitFacesFromPerson(clusterA, listOf(f2), "Bob")
        assertNotNull(splitCluster)
        assertEquals(1, repo.getFacesForPerson(clusterA).size)
        assertEquals(1, repo.getFacesForPerson(splitCluster!!).size)
        assertEquals(f1, repo.getFacesForPerson(clusterA).first().faceId)

        repo.mergePeople(listOf(splitCluster, clusterB), "Merged Friends")
        assertEquals(2, repo.getFacesForPerson(splitCluster).size)
        assertEquals(0, repo.getFacesForPerson(clusterB).size)

        repo.setPersonHidden(clusterA, true)
        val visibleGroups = repo.observePeopleGroups(includeHidden = false).first()
        assertEquals(1, visibleGroups.size)
        val allGroups = repo.observePeopleGroups(includeHidden = true).first()
        assertEquals(2, allGroups.size)

        prefsRepo.updateMlIncludeVaultMedia(false)
        prefsRepo.updateMlIndexingPaused(false)
        repo.runIncrementalIndexing()
        assertEquals(0, vaultCalledCount[0])
        assertFalse(indexedDao.getAllIndexedSync().any { it.isVaultMedia })

        repo.clearAllMlData()
        assertTrue(indexedDao.getAllIndexedSync().isEmpty())
        assertTrue(faceDao.getAllFacesSync().isEmpty())
        assertTrue(clusterDao.getAllClustersSync().isEmpty())
    }

    @Test
    fun enhancedFaceDetectionQualityWeightingAlignmentAndUnnamedConsolidationWork() {
        // 1) Tiny degenerate box (< 2.5% fraction) rejected; group photo cap supports > 10 faces
        val regressors = Array(2304) { FloatArray(16) }
        val classificators = Array(2304) { FloatArray(1) { -10f } }
        // Tiny noise box at anchor 0
        classificators[0][0] = 6f
        regressors[0][2] = 2f
        regressors[0][3] = 2f
        // 15 well-separated valid faces across the 48x48 grid
        for (idx in 0 until 15) {
            val anchorIdx = (idx / 4) * 10 * 48 + (idx % 4) * 10 + 48 * 2 + 2
            classificators[anchorIdx][0] = 5f
            regressors[anchorIdx][2] = 24f
            regressors[anchorIdx][3] = 24f
        }
        val detected = PeopleClusteringEngine.decodeBlazeFaceDetections(regressors, classificators)
        assertEquals(15, detected.size)

        // 2) Quality weighting favors large sharp frontal face over tiny blurry profile
        val sharpFrontal = DetectedFaceBox(
            left = 0.3f,
            top = 0.2f,
            right = 0.6f,
            bottom = 0.6f,
            confidence = 0.95f,
            rightEye = FaceKeypoint(0.38f, 0.35f),
            leftEye = FaceKeypoint(0.52f, 0.35f),
            noseTip = FaceKeypoint(0.45f, 0.43f)
        )
        val tinyProfile = DetectedFaceBox(
            left = 0.1f,
            top = 0.1f,
            right = 0.15f,
            bottom = 0.15f,
            confidence = 0.60f,
            rightEye = FaceKeypoint(0.11f, 0.12f),
            leftEye = FaceKeypoint(0.14f, 0.12f),
            noseTip = FaceKeypoint(0.16f, 0.13f)
        )
        val wGood = PeopleClusteringEngine.computeFaceQualityWeight(sharpFrontal, sharpnessScore = 180.0)
        val wWeak = PeopleClusteringEngine.computeFaceQualityWeight(tinyProfile, sharpnessScore = 25.0)
        assertTrue("Expected frontal sharp weight ($wGood) > tiny profile weight ($wWeak)", wGood > wWeak * 2f)

        // 3) Swapped eye keypoints stay upright (small angle instead of ~180 deg) and mouth adjusts scale
        val swappedWithMouth = DetectedFaceBox(
            left = 0.2f,
            top = 0.2f,
            right = 0.8f,
            bottom = 0.8f,
            confidence = 0.9f,
            rightEye = FaceKeypoint(0.6f, 0.38f),
            leftEye = FaceKeypoint(0.4f, 0.38f),
            mouthCenter = FaceKeypoint(0.5f, 0.58f)
        )
        val params = MlTfliteInferenceEngine.computeFaceAlignmentParams(1000, 1000, swappedWithMouth, 112)
        assertNotNull(params)
        assertEquals(0f, params!!.angleDeg, 0.1f)

        // 4) Flip-TTA combiner returns L2-normalized vector
        val combined = MlTfliteInferenceEngine.combineFlippedEmbeddings(
            floatArrayOf(1f, 0f, 0f),
            floatArrayOf(0f, 1f, 0f)
        )
        assertEquals(1f, MlVectorMath.dotProduct(combined, combined), 1e-4f)

        // 5) Unnamed consolidation merges duplicate "Person N" clusters, never renamed or hidden clusters
        val pairs = PeopleClusteringEngine.findUnnamedMergePairs(
            listOf(
                PeopleClusteringEngine.ClusterCentroidEntry(1L, "Person 1", false, floatArrayOf(1f, 0f, 0f), 5),
                PeopleClusteringEngine.ClusterCentroidEntry(2L, "Person 2", false, floatArrayOf(0.95f, 0.31f, 0f), 2),
                PeopleClusteringEngine.ClusterCentroidEntry(3L, "Alice", false, floatArrayOf(1f, 0f, 0f), 10),
                PeopleClusteringEngine.ClusterCentroidEntry(4L, "Person 4", true, floatArrayOf(1f, 0f, 0f), 3),
                PeopleClusteringEngine.ClusterCentroidEntry(5L, "Person 5", false, floatArrayOf(0f, 1f, 0f), 4)
            )
        )
        assertEquals(listOf(2L to 1L), pairs)
    }

    private fun createSmartRepo(mediaItems: List<MediaItem>, vaultUnlocked: Boolean, onVaultQuery: () -> Unit): SmartMediaRepository {
        val fakeRepo = object : MediaRepository {
            private val flow = MutableStateFlow(mediaItems)
            override fun getMedia(filter: MediaFilter, sortOrder: MediaSortOrder, includeHidden: Boolean): Flow<List<MediaItem>> = flow
            override fun getMediaById(id: Long): Flow<MediaItem?> = flowOf(mediaItems.firstOrNull { it.id == id })
            override fun getMediaByAlbum(albumId: String, sortOrder: MediaSortOrder, includeHidden: Boolean): Flow<List<MediaItem>> =
                flowOf(emptyList())
            override fun searchMedia(query: String, includeHidden: Boolean): Flow<List<MediaItem>> = flowOf(emptyList())
            override fun getAlbums(sortOrder: AlbumSortOrder, includeHidden: Boolean): Flow<List<Album>> = flowOf(emptyList())
            override fun getAlbumById(albumId: String): Flow<Album?> = flowOf(null)
            override fun getExcludedFolders(): Flow<List<ExcludedFolderEntity>> = flowOf(emptyList())
            override fun getRecentlyDeleted(): Flow<List<RecentlyDeletedEntity>> = flowOf(emptyList())
            override suspend fun refreshMedia() = Unit
            override suspend fun recordViewed(item: MediaItem) = Unit
            override suspend fun toggleFavorite(item: MediaItem) = Unit
            override suspend fun togglePinned(item: MediaItem) = Unit
            override suspend fun setMediaHidden(items: List<MediaItem>, hidden: Boolean) = Unit
            override suspend fun createCustomAlbum(name: String, parentAlbumId: Long?): Long = 0L
            override suspend fun renameCustomAlbum(albumId: Long, newName: String) = Unit
            override suspend fun deleteCustomAlbum(albumId: Long) = Unit
            override suspend fun addMediaToCustomAlbum(albumId: Long, items: List<MediaItem>) = Unit
            override suspend fun removeMediaFromCustomAlbum(albumId: Long, mediaId: Long) = Unit
            override suspend fun setAlbumPinned(album: Album, pinned: Boolean) = Unit
            override suspend fun setAlbumHidden(album: Album, hidden: Boolean) = Unit
            override suspend fun setAlbumCover(album: Album, coverUri: String?) = Unit
            override suspend fun excludeFolder(path: String, bucketId: Long?) = Unit
            override suspend fun includeFolder(path: String) = Unit
            override suspend fun copyMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String, stripGps: Boolean): Result<Int> {
                return Result.success(0)
            }

            override suspend fun moveMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String): MoveOutcome =
                MoveOutcome.Completed(0)

            override suspend fun renameMediaItem(item: MediaItem, newName: String): RenameOutcome = RenameOutcome.Success

            override suspend fun backupToLocalTrashAndCreateDeleteIntent(
                items: List<MediaItem>,
                moveToTrash: Boolean
            ): DeleteRequestOutcome {
                return DeleteRequestOutcome.Completed(0)
            }

            override suspend fun restoreFromLocalTrash(entity: RecentlyDeletedEntity): Result<Uri> {
                return Result.failure(IllegalStateException())
            }

            override suspend fun permanentlyRemoveTrashItem(entity: RecentlyDeletedEntity) = Unit

            override suspend fun purgeExpiredTrash(nowMs: Long, maxAgeDays: Int): Int {
                return TrashCryptoEnvelope.DEFAULT_TRASH_RETENTION_DAYS * 0
            }

            override suspend fun extractMetadata(item: MediaItem): MediaMetadataInfo = MediaMetadataInfo(item, "JPG", "4:3")

            override suspend fun createGpsStrippedCopy(item: MediaItem): Result<Uri> = Result.failure(IllegalStateException())

            override suspend fun createShareableUri(item: MediaItem, stripGps: Boolean): Result<Uri> {
                return Result.failure(IllegalStateException())
            }

            override suspend fun computeFileHashes(uri: Uri): FileHashInfo? = null
        }
        val fakeFavDao = object : FavoriteDao {
            override fun getAllFavorites(): Flow<List<FavoriteEntity>> = flowOf(emptyList())
            override fun getFavoriteIds(): Flow<List<Long>> = flowOf(emptyList())
            override fun isFavorite(mediaId: Long): Flow<Boolean> = flowOf(false)
            override suspend fun insert(favorite: FavoriteEntity) = Unit
            override suspend fun deleteById(mediaId: Long) = Unit
            override fun getCount(): Flow<Int> = flowOf(0)
        }
        val fakeHiddenDao = object : HiddenMediaDao {
            override fun getAllHidden(): Flow<List<HiddenMediaEntity>> = flowOf(emptyList())
            override fun getHiddenIds(): Flow<List<Long>> = flowOf(emptyList())
            override suspend fun insert(hidden: HiddenMediaEntity) = Unit
            override suspend fun deleteById(mediaId: Long) = Unit
        }
        val utilities = MediaUtilitiesManager(
            context = context,
            ioDispatcher = Dispatchers.IO,
            mediaRepository = fakeRepo,
            favoriteDao = fakeFavDao,
            hiddenMediaDao = fakeHiddenDao
        )
        val modelManager = MlModelManager(
            modelsDir = tempFolder.newFolder("repo_models"),
            preferencesRepository = prefsRepo,
            downloader = ResumableDownloader(networkProvider = { NetworkTransport.UNMETERED })
        )
        return SmartMediaRepository(
            context = context,
            preferencesRepository = prefsRepo,
            mediaRepository = fakeRepo,
            utilitiesManager = utilities,
            mlModelManager = modelManager,
            mlEngine = MlTfliteInferenceEngine(),
            mlIndexedMediaDao = indexedDao,
            mlPeopleClusterDao = clusterDao,
            mlFaceDao = faceDao,
            encryptedFaceStore = encryptedFaceStore,
            vaultMlMediaProvider = object : VaultMlMediaProvider {
                override suspend fun isRealVaultUnlocked(): Boolean {
                    onVaultQuery()
                    return vaultUnlocked
                }
                override suspend fun listUnlockedRealVaultSources(): List<VaultMlSource> {
                    onVaultQuery()
                    return emptyList()
                }
            }
        )
    }

    private fun sampleMedia(id: Long, name: String): MediaItem = MediaItem(
        id = id,
        uri = Uri.parse("content://media/external/images/media/$id"),
        name = name,
        path = "/storage/emulated/0/DCIM/$name",
        mimeType = "image/jpeg",
        dateAdded = 1_700_000_000L,
        dateModified = 1_700_000_000L,
        dateTaken = 1_700_000_000_000L,
        size = 500_000L,
        width = 1920,
        height = 1080,
        duration = 0L,
        bucketId = 1L,
        bucketName = "Camera"
    )
}

private class FakeMlIndexedMediaDao : MlIndexedMediaDao {
    private val rows = MutableStateFlow<List<MlIndexedMediaEntity>>(emptyList())
    override fun observeAllIndexed(): Flow<List<MlIndexedMediaEntity>> = rows
    override fun observePublicIndexed(): Flow<List<MlIndexedMediaEntity>> = rows.map { list -> list.filter { !it.isVaultMedia } }
    override suspend fun getAllIndexedSync(): List<MlIndexedMediaEntity> = rows.value
    override suspend fun getByMediaKey(mediaKey: String): MlIndexedMediaEntity? = rows.value.firstOrNull { it.mediaKey == mediaKey }
    override suspend fun upsert(entity: MlIndexedMediaEntity) {
        rows.value = rows.value.filterNot { it.mediaKey == entity.mediaKey } + entity
    }
    override suspend fun searchPublicByLabel(query: String): List<MlIndexedMediaEntity> {
        val q = query.lowercase()
        return rows.value.filter {
            val csv = it.labelsCsv.lowercase()
            !it.isVaultMedia && (csv.contains("|$q|") || csv.contains("|$q ") || csv.contains(" $q|"))
        }
    }
    override suspend fun markVaultSuggestionDismissed(mediaKey: String) {
        rows.value = rows.value.map { if (it.mediaKey == mediaKey) it.copy(suggestionDismissed = true) else it }
    }
    override suspend fun deleteByMediaKey(mediaKey: String) {
        rows.value = rows.value.filterNot { it.mediaKey == mediaKey }
    }
    override suspend fun deleteByMediaKeys(mediaKeys: List<String>) {
        val keySet = mediaKeys.toSet()
        rows.value = rows.value.filterNot { it.mediaKey in keySet }
    }
    override suspend fun deleteVaultIndexed() {
        rows.value = rows.value.filterNot { it.isVaultMedia }
    }
    override suspend fun clearAll() {
        rows.value = emptyList()
    }
}

private class FakeMlPeopleClusterDao : MlPeopleClusterDao {
    private val rows = MutableStateFlow<List<MlPersonClusterEntity>>(emptyList())
    private var nextId = 1L
    override fun observeAllClusters(): Flow<List<MlPersonClusterEntity>> = rows
    override suspend fun getAllClustersSync(): List<MlPersonClusterEntity> = rows.value
    override suspend fun getClusterById(clusterId: Long): MlPersonClusterEntity? = rows.value.firstOrNull { it.clusterId == clusterId }
    override suspend fun insert(cluster: MlPersonClusterEntity): Long {
        val id = if (cluster.clusterId > 0L) cluster.clusterId else nextId++
        rows.value = rows.value.filterNot { it.clusterId == id } + cluster.copy(clusterId = id)
        return id
    }
    override suspend fun renameCluster(clusterId: Long, name: String, updatedAtMs: Long) {
        rows.value = rows.value.map { if (it.clusterId == clusterId) it.copy(name = name, updatedAtMs = updatedAtMs) else it }
    }
    override suspend fun setClusterHidden(clusterId: Long, isHidden: Boolean, updatedAtMs: Long) {
        rows.value = rows.value.map { if (it.clusterId == clusterId) it.copy(isHidden = isHidden, updatedAtMs = updatedAtMs) else it }
    }
    override suspend fun updateCoverFace(clusterId: Long, coverFaceId: Long?, updatedAtMs: Long) {
        rows.value = rows.value.map { if (it.clusterId == clusterId) it.copy(coverFaceId = coverFaceId, updatedAtMs = updatedAtMs) else it }
    }
    override suspend fun deleteById(clusterId: Long) {
        rows.value = rows.value.filterNot { it.clusterId == clusterId }
    }
    override suspend fun clearAll() {
        rows.value = emptyList()
    }
}

private class FakeMlFaceDao : MlFaceDao {
    private val rows = MutableStateFlow<List<MlFaceEntity>>(emptyList())
    private var nextId = 1L
    override fun observeAllFaces(): Flow<List<MlFaceEntity>> = rows
    override suspend fun getAllFacesSync(): List<MlFaceEntity> = rows.value
    override suspend fun getFacesByCluster(clusterId: Long): List<MlFaceEntity> = rows.value.filter { it.clusterId == clusterId }
    override suspend fun getFacesByMediaKey(mediaKey: String): List<MlFaceEntity> = rows.value.filter { it.mediaKey == mediaKey }
    override suspend fun insert(face: MlFaceEntity): Long {
        val id = if (face.faceId > 0L) face.faceId else nextId++
        rows.value = rows.value.filterNot { it.faceId == id } + face.copy(faceId = id)
        return id
    }
    override suspend fun reassignCluster(oldClusterId: Long, newClusterId: Long) {
        rows.value = rows.value.map { if (it.clusterId == oldClusterId) it.copy(clusterId = newClusterId) else it }
    }
    override suspend fun reassignFacesCluster(faceIds: List<Long>, newClusterId: Long) {
        rows.value = rows.value.map { if (it.faceId in faceIds) it.copy(clusterId = newClusterId) else it }
    }
    override suspend fun deleteByMediaKey(mediaKey: String) {
        rows.value = rows.value.filterNot { it.mediaKey == mediaKey }
    }
    override suspend fun deleteByMediaKeys(mediaKeys: List<String>) {
        val keySet = mediaKeys.toSet()
        rows.value = rows.value.filterNot { it.mediaKey in keySet }
    }
    override suspend fun deleteVaultFaces() {
        rows.value = rows.value.filterNot { it.isVaultMedia }
    }
    override suspend fun clearAll() {
        rows.value = emptyList()
    }
}
