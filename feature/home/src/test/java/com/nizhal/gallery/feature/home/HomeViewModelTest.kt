package com.nizhal.gallery.feature.home

import android.content.Context
import android.net.Uri
import androidx.paging.testing.asSnapshot
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.ExcludedFolderEntity
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.model.Album
import com.nizhal.gallery.core.media.model.FileHashInfo
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.model.MediaMetadataInfo
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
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

    private val repo = object : MediaRepository {
        private val itemsFlow = MutableStateFlow(sampleItems)
        override fun getMedia(filter: MediaFilter, sortOrder: MediaSortOrder, includeHidden: Boolean): Flow<List<MediaItem>> =
            itemsFlow.map { list ->
                when (filter) {
                    MediaFilter.PHOTOS -> list.filter { it.isImage }
                    MediaFilter.VIDEOS -> list.filter { it.isVideo }
                    else -> list
                }
            }
        override fun getMediaById(id: Long): Flow<MediaItem?> = flowOf(sampleItems.find { it.id == id })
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
}
