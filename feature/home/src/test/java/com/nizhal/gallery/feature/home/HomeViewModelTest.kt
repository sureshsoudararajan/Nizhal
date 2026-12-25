package com.nizhal.gallery.feature.home

import android.content.Context
import android.net.Uri
import androidx.paging.testing.asSnapshot
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.common.download.NetworkTransport
import com.nizhal.gallery.core.common.download.ResumableDownloader
import com.nizhal.gallery.core.database.dao.FavoriteDao
import com.nizhal.gallery.core.database.dao.HiddenMediaDao
import com.nizhal.gallery.core.database.dao.MlFaceDao
import com.nizhal.gallery.core.database.dao.MlIndexedMediaDao
import com.nizhal.gallery.core.database.dao.MlPeopleClusterDao
import com.nizhal.gallery.core.database.dao.OcrIndexedTextDao
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.ExcludedFolderEntity
import com.nizhal.gallery.core.database.entity.FavoriteEntity
import com.nizhal.gallery.core.database.entity.HiddenMediaEntity
import com.nizhal.gallery.core.database.entity.MlFaceEntity
import com.nizhal.gallery.core.database.entity.MlIndexedMediaEntity
import com.nizhal.gallery.core.database.entity.MlPersonClusterEntity
import com.nizhal.gallery.core.database.entity.OcrIndexedTextEntity
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import com.nizhal.gallery.core.database.security.EncryptedMlFaceStore
import com.nizhal.gallery.core.database.security.EncryptedOcrTextStore
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.ml.MlModelManager
import com.nizhal.gallery.core.media.ml.MlTfliteInferenceEngine
import com.nizhal.gallery.core.media.ml.SmartMediaRepository
import com.nizhal.gallery.core.media.ml.VaultMlMediaProvider
import com.nizhal.gallery.core.media.ml.VaultMlSource
import com.nizhal.gallery.core.media.model.Album
import com.nizhal.gallery.core.media.model.FileHashInfo
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.model.MediaMetadataInfo
import com.nizhal.gallery.core.media.ocr.OcrLanguageManager
import com.nizhal.gallery.core.media.ocr.OcrSearchIndexer
import com.nizhal.gallery.core.media.ocr.OfflineOcrManager
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.media.repository.MediaUtilitiesManager
import com.nizhal.gallery.core.media.repository.MoveOutcome
import com.nizhal.gallery.core.media.repository.RenameOutcome
import com.nizhal.gallery.core.security.VaultManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class HomeViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val sampleItems = listOf(
        MediaItem(
            1L,
            Uri.parse("content://m/1"),
            "IMG_001.jpg",
            "/sdcard/DCIM/IMG_001.jpg",
            "DCIM/",
            "image/jpeg",
            2000L,
            2000L,
            2000_000L,
            5000L,
            1000,
            1000,
            bucketId = 1L,
            bucketName = "Camera"
        ),
        MediaItem(
            2L,
            Uri.parse("content://m/2"),
            "VID_002.mp4",
            "/sdcard/Movies/VID_002.mp4",
            "Movies/",
            "video/mp4",
            3000L,
            3000L,
            3000_000L,
            9000L,
            1920,
            1080,
            duration = 5000L,
            bucketId = 2L,
            bucketName = "Movies"
        )
    )

    private val repo = createFakeRepo(sampleItems)

    private fun createFakeRepo(items: List<MediaItem>): MediaRepository = object : MediaRepository {
        private val itemsFlow = MutableStateFlow(items)
        override fun getMedia(filter: MediaFilter, sortOrder: MediaSortOrder, includeHidden: Boolean): Flow<List<MediaItem>> =
            itemsFlow.map { list ->
                when (filter) {
                    MediaFilter.PHOTOS -> list.filter { it.isImage }
                    MediaFilter.VIDEOS -> list.filter { it.isVideo }
                    else -> list
                }
            }
        override fun getMediaById(id: Long): Flow<MediaItem?> = flowOf(items.find { it.id == id })
        override fun getMediaByAlbum(albumId: String, sortOrder: MediaSortOrder, includeHidden: Boolean): Flow<List<MediaItem>> =
            flowOf(emptyList())
        override fun searchMedia(query: String, includeHidden: Boolean): Flow<List<MediaItem>> = flowOf(emptyList())
        override fun getAlbums(sortOrder: AlbumSortOrder, includeHidden: Boolean): Flow<List<Album>> = flowOf(emptyList())
        override fun getAlbumById(albumId: String): Flow<Album?> = flowOf(null)
        override fun getExcludedFolders(): Flow<List<ExcludedFolderEntity>> = flowOf(emptyList())
        override fun getRecentlyDeleted(): Flow<List<RecentlyDeletedEntity>> = flowOf(emptyList())
        override suspend fun refreshMedia() {}
        override suspend fun recordViewed(item: MediaItem) {}
        override suspend fun toggleFavorite(item: MediaItem) {}
        override suspend fun togglePinned(item: MediaItem) {}
        override suspend fun setMediaHidden(items: List<MediaItem>, hidden: Boolean) {}
        override suspend fun createCustomAlbum(name: String, parentAlbumId: Long?): Long = 0L
        override suspend fun renameCustomAlbum(albumId: Long, newName: String) {}
        override suspend fun deleteCustomAlbum(albumId: Long) {}
        override suspend fun addMediaToCustomAlbum(albumId: Long, items: List<MediaItem>) {}
        override suspend fun removeMediaFromCustomAlbum(albumId: Long, mediaId: Long) {}
        override suspend fun setAlbumPinned(album: Album, pinned: Boolean) {}
        override suspend fun setAlbumHidden(album: Album, hidden: Boolean) {}
        override suspend fun setAlbumCover(album: Album, coverUri: String?) {}
        override suspend fun excludeFolder(path: String, bucketId: Long?) {}
        override suspend fun includeFolder(path: String) {}
        override suspend fun copyMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String, stripGps: Boolean): Result<Int> =
            Result.success(0)
        override suspend fun moveMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String): MoveOutcome = MoveOutcome.Completed(0)
        override suspend fun renameMediaItem(item: MediaItem, newName: String): RenameOutcome = RenameOutcome.Success
        override suspend fun backupToLocalTrashAndCreateDeleteIntent(items: List<MediaItem>, moveToTrash: Boolean): DeleteRequestOutcome =
            DeleteRequestOutcome.Completed(0)
        override suspend fun restoreFromLocalTrash(entity: RecentlyDeletedEntity): Result<Uri> = Result.failure(IllegalStateException())
        override suspend fun permanentlyRemoveTrashItem(entity: RecentlyDeletedEntity) {}
        override suspend fun purgeExpiredTrash(nowMs: Long, maxAgeDays: Int): Int = 0
        override suspend fun extractMetadata(item: MediaItem): MediaMetadataInfo = MediaMetadataInfo(item, "JPG", "1:1")
        override suspend fun createGpsStrippedCopy(item: MediaItem): Result<Uri> = Result.failure(IllegalStateException())
        override suspend fun createShareableUri(item: MediaItem, stripGps: Boolean): Result<Uri> = Result.failure(IllegalStateException())
        override suspend fun computeFileHashes(uri: Uri): FileHashInfo? = null
    }

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `home viewModel filters searches and multi-selects properly`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        val fakeVaultDao = object : VaultMediaDao {
            private val store = MutableStateFlow<List<VaultMediaEntity>>(emptyList())
            override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = store
            override suspend fun getById(id: Long): VaultMediaEntity? = store.value.find { it.id == id }
            override suspend fun insert(item: VaultMediaEntity): Long = 1L
            override suspend fun deleteById(id: Long) {}
        }
        val vault = VaultManager(context, fakeVaultDao)
        val vm = HomeViewModel(repo, prefs, vault)

        val initialMedia = vm.pagedTimeline.asSnapshot().filterIsInstance<HomeTimelineItem.Media>()
        assertEquals(2, initialMedia.size)
        assertTrue(vm.pagedTimeline.asSnapshot().any { it is HomeTimelineItem.Header })

        vm.setFilter(MediaFilter.VIDEOS)
        vm.uiState.first { it.activeFilter == MediaFilter.VIDEOS }
        val videoMedia = vm.pagedTimeline.asSnapshot().filterIsInstance<HomeTimelineItem.Media>()
        assertEquals(1, videoMedia.size)
        assertEquals("VID_002.mp4", videoMedia.first().item.name)

        vm.setFilter(MediaFilter.ALL)
        vm.toggleSearch(true)
        vm.updateSearchQuery("IMG_001")
        vm.uiState.first { it.searchQuery == "IMG_001" && it.activeFilter == MediaFilter.ALL }
        val searchMedia = vm.pagedTimeline.asSnapshot().filterIsInstance<HomeTimelineItem.Media>()
        assertEquals(1, searchMedia.size)
        assertEquals("IMG_001.jpg", searchMedia.first().item.name)

        vm.toggleSearch(false)
        vm.uiState.first { !it.isSearchActive }
        val restoredMedia = vm.pagedTimeline.asSnapshot().filterIsInstance<HomeTimelineItem.Media>()
        assertEquals(2, restoredMedia.size)
        vm.selectAll()
        val selectedState = vm.uiState.first { it.selectedIds.size == 2 }
        assertTrue(selectedState.inSelectionMode)

        vm.clearSelection()
        val clearedState = vm.uiState.first { it.selectedIds.isEmpty() }
        assertFalse(clearedState.inSelectionMode)
    }

    @Test
    fun `moveSelectedToVault never deletes public original when encryption verification fails`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        val deletedBatches = mutableListOf<List<MediaItem>>()
        val spyRepo = object : MediaRepository by repo {
            override suspend fun backupToLocalTrashAndCreateDeleteIntent(
                items: List<MediaItem>,
                moveToTrash: Boolean
            ): DeleteRequestOutcome {
                deletedBatches.add(items)
                return DeleteRequestOutcome.Completed(items.size)
            }
        }
        val fakeVaultDao = object : VaultMediaDao {
            private val store = MutableStateFlow<List<VaultMediaEntity>>(emptyList())
            override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = store
            override suspend fun getById(id: Long): VaultMediaEntity? = store.value.find { it.id == id }
            override suspend fun insert(item: VaultMediaEntity): Long = 1L
            override suspend fun deleteById(id: Long) {}
        }
        val vault = VaultManager(context, fakeVaultDao)
        val vm = HomeViewModel(spyRepo, prefs, vault)

        val firstError = CompletableDeferred<String>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            vm.events.collect { event ->
                if (event is HomeEvent.ShowMessage && !firstError.isCompleted) {
                    firstError.complete(event.message.asString(context))
                }
            }
        }
        try {
            val loaded = vm.pagedTimeline.asSnapshot().filterIsInstance<HomeTimelineItem.Media>()
            assertTrue(loaded.isNotEmpty())
            vm.toggleSelect(loaded.first { it.item.id == 1L }.item)
            vm.uiState.first { 1L in it.selectedIds }
            vm.moveSelectedToVault()

            val msg = withContext(Dispatchers.Default) {
                withTimeout(5_000L) { firstError.await() }
            }
            assertTrue("Original media must NOT be deleted when vaulting fails", deletedBatches.isEmpty())
            assertTrue("Failure message must be surfaced, got: $msg", msg.contains("Vault", ignoreCase = true))
        } finally {
            job.cancel()
        }
    }

    @Test
    fun `renameSelected renames single selected media item and emits confirmation`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        val renamedCalls = mutableListOf<Pair<Long, String>>()
        val spyRepo = object : MediaRepository by repo {
            override suspend fun renameMediaItem(item: MediaItem, newName: String): com.nizhal.gallery.core.media.repository.RenameOutcome {
                renamedCalls.add(item.id to newName)
                return com.nizhal.gallery.core.media.repository.RenameOutcome.Success
            }
        }
        val fakeVaultDao = object : VaultMediaDao {
            private val store = MutableStateFlow<List<VaultMediaEntity>>(emptyList())
            override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = store
            override suspend fun getById(id: Long): VaultMediaEntity? = store.value.find { it.id == id }
            override suspend fun insert(item: VaultMediaEntity): Long = 1L
            override suspend fun deleteById(id: Long) {}
        }
        val vm = HomeViewModel(spyRepo, prefs, VaultManager(context, fakeVaultDao))
        val renameDialogDeferred = CompletableDeferred<HomeEvent.ShowRenameDialog>()
        val renameMessageDeferred = CompletableDeferred<HomeEvent.ShowMessage>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            vm.events.collect { event ->
                when (event) {
                    is HomeEvent.ShowRenameDialog -> if (!renameDialogDeferred.isCompleted) {
                        renameDialogDeferred.complete(event)
                    }
                    is HomeEvent.ShowMessage -> if (!renameMessageDeferred.isCompleted) {
                        renameMessageDeferred.complete(event)
                    }
                    else -> Unit
                }
            }
        }
        try {
            val loaded = vm.pagedTimeline.asSnapshot().filterIsInstance<HomeTimelineItem.Media>()
            val firstPhoto = loaded.first { it.item.id == 1L }.item
            vm.toggleSelect(firstPhoto)
            vm.uiState.first { 1L in it.selectedIds }

            vm.requestRenameSelected()
            val promptEvent = withContext(Dispatchers.Default) {
                withTimeout(5_000L) { renameDialogDeferred.await() }
            }
            assertEquals("IMG_001.jpg", promptEvent.initialName)

            vm.renameSelected("Holiday_Sunset.jpg")
            vm.uiState.first { it.selectedIds.isEmpty() }
            val confirmMsg = withContext(Dispatchers.Default) {
                withTimeout(5_000L) { renameMessageDeferred.await() }
            }
            assertEquals(listOf(1L to "Holiday_Sunset.jpg"), renamedCalls)
            assertTrue(confirmMsg.message.asString(context).isNotBlank())
        } finally {
            job.cancel()
        }
    }

    @Test
    fun `search scopes isolate name ocr and ml and recommendations come only from model`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        val scopedItems = listOf(
            sampleItems[0],
            sampleItems[1].copy(name = "beach_clip.mp4"),
            MediaItem(
                3L,
                Uri.parse("content://m/3"),
                "IMG_003.jpg",
                "/sdcard/DCIM/IMG_003.jpg",
                "DCIM/",
                "image/jpeg",
                4000L,
                4000L,
                4000_000L,
                6000L,
                1000,
                1000,
                bucketId = 1L,
                bucketName = "Camera"
            )
        )
        val scopedRepo = createFakeRepo(scopedItems)
        val fakeVaultDao = object : VaultMediaDao {
            override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = flowOf(emptyList())
            override suspend fun getById(id: Long): VaultMediaEntity? = null
            override suspend fun insert(item: VaultMediaEntity): Long = 1L
            override suspend fun deleteById(id: Long) {}
        }
        val indexedDao = HomeFakeMlIndexedMediaDao()
        val clusterDao = HomeFakeMlPeopleClusterDao()
        val faceDao = HomeFakeMlFaceDao()
        val ocrDao = HomeFakeOcrIndexedTextDao()
        val ocrStore = EncryptedOcrTextStore(ocrDao)
        val downloader = ResumableDownloader(networkProvider = { NetworkTransport.UNMETERED })
        val utilities = MediaUtilitiesManager(
            context = context,
            ioDispatcher = Dispatchers.Unconfined,
            mediaRepository = scopedRepo,
            favoriteDao = HomeFakeFavoriteDao(),
            hiddenMediaDao = HomeFakeHiddenMediaDao()
        )
        val smartRepo = SmartMediaRepository(
            context = context,
            preferencesRepository = prefs,
            mediaRepository = scopedRepo,
            utilitiesManager = utilities,
            mlModelManager = MlModelManager(context, prefs, downloader),
            mlEngine = MlTfliteInferenceEngine(),
            mlIndexedMediaDao = indexedDao,
            mlPeopleClusterDao = clusterDao,
            mlFaceDao = faceDao,
            encryptedFaceStore = EncryptedMlFaceStore(faceDao),
            vaultMlMediaProvider = object : VaultMlMediaProvider {
                override suspend fun isRealVaultUnlocked(): Boolean = false
                override suspend fun listUnlockedRealVaultSources(): List<VaultMlSource> = emptyList()
            }
        )
        val ocrIndexer = OcrSearchIndexer(
            context = context,
            preferencesRepository = prefs,
            mediaRepository = scopedRepo,
            ocrManager = OfflineOcrManager(context, OcrLanguageManager(context, prefs, downloader)),
            ocrTextStore = ocrStore
        )
        val vm = HomeViewModel(
            mediaRepository = scopedRepo,
            preferencesRepository = prefs,
            vaultManager = VaultManager(context, fakeVaultDao),
            smartMediaRepository = smartRepo,
            mlModelManager = null,
            ocrSearchIndexer = ocrIndexer
        )

        val initialState = vm.uiState.first()
        assertTrue(initialState.recommendedSearchCategories.isEmpty())

        ocrStore.savePublicOcrText("pub:1", 1L, "sig1", "beach receipt total")
        indexedDao.upsert(
            MlIndexedMediaEntity(
                mediaKey = "pub:3",
                mediaId = 3L,
                isVaultMedia = false,
                contentSignature = "sig3",
                labelsCsv = "|beach|seashore|",
                updatedAtMs = 1L
            )
        )
        val populatedState = vm.uiState.first { it.recommendedSearchCategories.isNotEmpty() }
        assertEquals(listOf("beach"), populatedState.recommendedSearchCategories)

        vm.toggleSearch(true)
        vm.updateSearchQuery("beach")
        vm.uiState.first { it.isSearchActive && it.searchQuery == "beach" && it.searchScope == SearchScope.ALL }
        val allIds = vm.pagedTimeline.asSnapshot().filterIsInstance<HomeTimelineItem.Media>().map { it.item.id }.toSet()
        assertEquals(setOf(1L, 2L, 3L), allIds)

        vm.setSearchScope(SearchScope.NAME)
        vm.uiState.first { it.searchScope == SearchScope.NAME }
        val nameIds = vm.pagedTimeline.asSnapshot().filterIsInstance<HomeTimelineItem.Media>().map { it.item.id }.toSet()
        assertEquals(setOf(2L), nameIds)

        vm.setSearchScope(SearchScope.OCR)
        vm.uiState.first { it.searchScope == SearchScope.OCR }
        val ocrIds = vm.pagedTimeline.asSnapshot().filterIsInstance<HomeTimelineItem.Media>().map { it.item.id }.toSet()
        assertEquals(setOf(1L), ocrIds)

        vm.setSearchScope(SearchScope.ML)
        vm.uiState.first { it.searchScope == SearchScope.ML }
        val mlIds = vm.pagedTimeline.asSnapshot().filterIsInstance<HomeTimelineItem.Media>().map { it.item.id }.toSet()
        assertEquals(setOf(3L), mlIds)

        vm.toggleSearch(false)
        val resetState = vm.uiState.first { !it.isSearchActive }
        assertEquals(SearchScope.ALL, resetState.searchScope)
    }
}

private class HomeFakeFavoriteDao : FavoriteDao {
    override fun getAllFavorites(): Flow<List<FavoriteEntity>> = flowOf(emptyList())
    override fun getFavoriteIds(): Flow<List<Long>> = flowOf(emptyList())
    override fun isFavorite(mediaId: Long): Flow<Boolean> = flowOf(false)
    override suspend fun insert(favorite: FavoriteEntity) = Unit
    override suspend fun deleteById(mediaId: Long) = Unit
    override fun getCount(): Flow<Int> = flowOf(0)
}

private class HomeFakeHiddenMediaDao : HiddenMediaDao {
    override fun getAllHidden(): Flow<List<HiddenMediaEntity>> = flowOf(emptyList())
    override fun getHiddenIds(): Flow<List<Long>> = flowOf(emptyList())
    override suspend fun insert(hidden: HiddenMediaEntity) = Unit
    override suspend fun deleteById(mediaId: Long) = Unit
}

private class HomeFakeMlIndexedMediaDao : MlIndexedMediaDao {
    private val rows = MutableStateFlow<List<MlIndexedMediaEntity>>(emptyList())
    override fun observeAllIndexed(): Flow<List<MlIndexedMediaEntity>> = rows
    override fun observePublicIndexed(): Flow<List<MlIndexedMediaEntity>> = rows.map { list -> list.filter { !it.isVaultMedia } }
    override suspend fun getAllIndexedSync(): List<MlIndexedMediaEntity> = rows.value
    override suspend fun getByMediaKey(mediaKey: String): MlIndexedMediaEntity? = rows.value.firstOrNull { it.mediaKey == mediaKey }
    override suspend fun upsert(entity: MlIndexedMediaEntity) {
        rows.value = rows.value.filterNot { it.mediaKey == entity.mediaKey } + entity
    }
    override suspend fun searchPublicByLabel(query: String): List<MlIndexedMediaEntity> {
        val needle = query.lowercase()
        return rows.value.filter { !it.isVaultMedia && it.labelsCsv.lowercase().contains("|$needle|") }
    }
    override suspend fun markVaultSuggestionDismissed(mediaKey: String) = Unit
    override suspend fun deleteByMediaKey(mediaKey: String) {
        rows.value = rows.value.filterNot { it.mediaKey == mediaKey }
    }
    override suspend fun deleteByMediaKeys(mediaKeys: List<String>) {
        val keys = mediaKeys.toSet()
        rows.value = rows.value.filterNot { it.mediaKey in keys }
    }
    override suspend fun deleteVaultIndexed() {
        rows.value = rows.value.filterNot { it.isVaultMedia }
    }
    override suspend fun clearAll() {
        rows.value = emptyList()
    }
}

private class HomeFakeMlPeopleClusterDao : MlPeopleClusterDao {
    override fun observeAllClusters(): Flow<List<MlPersonClusterEntity>> = flowOf(emptyList())
    override suspend fun getAllClustersSync(): List<MlPersonClusterEntity> = emptyList()
    override suspend fun getClusterById(clusterId: Long): MlPersonClusterEntity? = null
    override suspend fun insert(cluster: MlPersonClusterEntity): Long = 1L
    override suspend fun renameCluster(clusterId: Long, name: String, updatedAtMs: Long) = Unit
    override suspend fun setClusterHidden(clusterId: Long, isHidden: Boolean, updatedAtMs: Long) = Unit
    override suspend fun updateCoverFace(clusterId: Long, coverFaceId: Long?, updatedAtMs: Long) = Unit
    override suspend fun deleteById(clusterId: Long) = Unit
    override suspend fun clearAll() = Unit
}

private class HomeFakeMlFaceDao : MlFaceDao {
    override fun observeAllFaces(): Flow<List<MlFaceEntity>> = flowOf(emptyList())
    override suspend fun getAllFacesSync(): List<MlFaceEntity> = emptyList()
    override suspend fun getFacesByCluster(clusterId: Long): List<MlFaceEntity> = emptyList()
    override suspend fun getFacesByMediaKey(mediaKey: String): List<MlFaceEntity> = emptyList()
    override suspend fun insert(face: MlFaceEntity): Long = 1L
    override suspend fun reassignCluster(oldClusterId: Long, newClusterId: Long) = Unit
    override suspend fun reassignFacesCluster(faceIds: List<Long>, newClusterId: Long) = Unit
    override suspend fun deleteByMediaKey(mediaKey: String) = Unit
    override suspend fun deleteByMediaKeys(mediaKeys: List<String>) = Unit
    override suspend fun deleteVaultFaces() = Unit
    override suspend fun clearAll() = Unit
}

private class HomeFakeOcrIndexedTextDao : OcrIndexedTextDao {
    private val rows = MutableStateFlow<List<OcrIndexedTextEntity>>(emptyList())
    override fun observeAllPublic(): Flow<List<OcrIndexedTextEntity>> = rows
    override suspend fun getAllPublicSync(): List<OcrIndexedTextEntity> = rows.value
    override suspend fun getPublicWithTextSync(): List<OcrIndexedTextEntity> = rows.value.filter { it.hasText }
    override suspend fun getByMediaKey(mediaKey: String): OcrIndexedTextEntity? = rows.value.firstOrNull { it.mediaKey == mediaKey }
    override suspend fun upsert(entity: OcrIndexedTextEntity) {
        rows.value = rows.value.filterNot { it.mediaKey == entity.mediaKey } + entity
    }
    override suspend fun deleteByMediaKey(mediaKey: String) {
        rows.value = rows.value.filterNot { it.mediaKey == mediaKey }
    }
    override suspend fun deleteByMediaId(mediaId: Long) {
        rows.value = rows.value.filterNot { it.mediaId == mediaId }
    }
    override suspend fun deleteByMediaKeys(mediaKeys: List<String>) {
        val keys = mediaKeys.toSet()
        rows.value = rows.value.filterNot { it.mediaKey in keys }
    }
    override suspend fun clearAll() {
        rows.value = emptyList()
    }
}
