package com.nizhal.gallery.feature.manager

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.database.dao.FavoriteDao
import com.nizhal.gallery.core.database.dao.HiddenMediaDao
import com.nizhal.gallery.core.database.entity.ExcludedFolderEntity
import com.nizhal.gallery.core.database.entity.FavoriteEntity
import com.nizhal.gallery.core.database.entity.HiddenMediaEntity
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
class FileManagerViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun sampleMedia(): List<MediaItem> = listOf(
        MediaItem(
            id = 1L,
            uri = Uri.parse("content://media/external/images/media/1"),
            name = "sunset.jpg",
            path = "/sdcard/DCIM/Camera/sunset.jpg",
            relativePath = "DCIM/Camera/",
            mimeType = "image/jpeg",
            dateAdded = 200L,
            dateModified = 200L,
            dateTaken = 200L,
            size = 5_000_000L,
            width = 4000,
            height = 3000,
            bucketId = 10L,
            bucketName = "Camera"
        ),
        MediaItem(
            id = 2L,
            uri = Uri.parse("content://media/external/video/media/2"),
            name = "clip.mp4",
            path = "/sdcard/Movies/clip.mp4",
            relativePath = "Movies/",
            mimeType = "video/mp4",
            dateAdded = 300L,
            dateModified = 300L,
            dateTaken = 300L,
            size = 30_000_000L,
            width = 1920,
            height = 1080,
            duration = 12_000L,
            bucketId = 20L,
            bucketName = "Movies"
        ),
        MediaItem(
            id = 3L,
            uri = Uri.parse("content://media/external/images/media/3"),
            name = "Screenshot_2026.png",
            path = "/sdcard/Pictures/Screenshots/Screenshot_2026.png",
            relativePath = "Pictures/Screenshots/",
            mimeType = "image/png",
            dateAdded = 100L,
            dateModified = 100L,
            dateTaken = 100L,
            size = 1_200_000L,
            width = 1080,
            height = 2400,
            bucketId = 30L,
            bucketName = "Screenshots"
        )
    )

    private fun fakeMediaRepo(items: List<MediaItem>, trash: List<RecentlyDeletedEntity>): MediaRepository = object : MediaRepository {
        override fun getMedia(filter: MediaFilter, sortOrder: MediaSortOrder, includeHidden: Boolean) = flowOf(items)
        override fun getMediaById(id: Long): Flow<MediaItem?> = flowOf(items.find { it.id == id })
        override fun getMediaByAlbum(albumId: String, sortOrder: MediaSortOrder, includeHidden: Boolean) = flowOf(emptyList<MediaItem>())
        override fun searchMedia(query: String, includeHidden: Boolean) = flowOf(emptyList<MediaItem>())
        override fun getAlbums(sortOrder: AlbumSortOrder, includeHidden: Boolean) = flowOf(emptyList<Album>())
        override fun getAlbumById(albumId: String): Flow<Album?> = flowOf(null)
        override fun getExcludedFolders() = flowOf(emptyList<ExcludedFolderEntity>())
        override fun getRecentlyDeleted() = flowOf(trash)
        override suspend fun refreshMedia() { /* no-op */ }
        override suspend fun recordViewed(item: MediaItem) { /* no-op */ }
        override suspend fun toggleFavorite(item: MediaItem) { /* no-op */ }
        override suspend fun togglePinned(item: MediaItem) { /* no-op */ }
        override suspend fun setMediaHidden(items: List<MediaItem>, hidden: Boolean) { /* no-op */ }
        override suspend fun createCustomAlbum(name: String, parentAlbumId: Long?) = 0L
        override suspend fun renameCustomAlbum(albumId: Long, newName: String) { /* no-op */ }
        override suspend fun deleteCustomAlbum(albumId: Long) { /* no-op */ }
        override suspend fun addMediaToCustomAlbum(albumId: Long, items: List<MediaItem>) { /* no-op */ }
        override suspend fun removeMediaFromCustomAlbum(albumId: Long, mediaId: Long) { /* no-op */ }
        override suspend fun setAlbumPinned(album: Album, pinned: Boolean) { /* no-op */ }
        override suspend fun setAlbumHidden(album: Album, hidden: Boolean) { /* no-op */ }
        override suspend fun setAlbumCover(album: Album, coverUri: String?) { /* no-op */ }
        override suspend fun excludeFolder(path: String, bucketId: Long?) { /* no-op */ }
        override suspend fun includeFolder(path: String) { /* no-op */ }
        override suspend fun copyMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String, stripGps: Boolean) = Result.success(0)
        override suspend fun moveMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String) = MoveOutcome.Completed(0)
        override suspend fun renameMediaItem(item: MediaItem, newName: String) = RenameOutcome.Success
        override suspend fun backupToLocalTrashAndCreateDeleteIntent(items: List<MediaItem>, moveToTrash: Boolean) =
            DeleteRequestOutcome.Completed(0)
        override suspend fun restoreFromLocalTrash(entity: RecentlyDeletedEntity) = Result.failure<Uri>(IllegalStateException())
        override suspend fun permanentlyRemoveTrashItem(entity: RecentlyDeletedEntity) { /* no-op */ }
        override suspend fun purgeExpiredTrash(nowMs: Long, maxAgeDays: Int) = 0
        override suspend fun extractMetadata(item: MediaItem) = MediaMetadataInfo(item, "JPG", "4:3")
        override suspend fun createGpsStrippedCopy(item: MediaItem) = Result.failure<Uri>(IllegalStateException())
        override suspend fun createShareableUri(item: MediaItem, stripGps: Boolean) = Result.failure<Uri>(IllegalStateException())
        override suspend fun computeFileHashes(uri: Uri): FileHashInfo? = null
    }

    @Test
    fun `storage analytics format breakdown type filters and view toggle update uiState`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val items = sampleMedia()
        val trash = listOf(
            RecentlyDeletedEntity(
                id = 9L,
                displayName = "old.jpg",
                originalPath = "/sdcard/DCIM/old.jpg",
                trashFilePath = "/tmp/90.nzlt",
                mimeType = "image/jpeg",
                sizeBytes = 512_000L,
                isVideo = false,
                deletedAt = 1_000L
            )
        )
        val repo = fakeMediaRepo(items, trash)
        val favDao = object : FavoriteDao {
            override fun getAllFavorites() = flowOf(emptyList<FavoriteEntity>())
            override fun getFavoriteIds() = flowOf(emptyList<Long>())
            override fun isFavorite(mediaId: Long) = flowOf(false)
            override suspend fun insert(favorite: FavoriteEntity) { /* no-op */ }
            override suspend fun deleteById(mediaId: Long) { /* no-op */ }
            override fun getCount() = flowOf(0)
        }
        val hiddenDao = object : HiddenMediaDao {
            override fun getAllHidden() = flowOf(emptyList<HiddenMediaEntity>())
            override fun getHiddenIds() = flowOf(emptyList<Long>())
            override suspend fun insert(hidden: HiddenMediaEntity) { /* no-op */ }
            override suspend fun deleteById(mediaId: Long) { /* no-op */ }
        }
        val utilities = MediaUtilitiesManager(app, testDispatcher, repo, favDao, hiddenDao)
        val vm = FileManagerViewModel(app, testDispatcher, repo, utilities)

        val initial = vm.uiState.first { it.allItems.size == 3 }
        assertEquals(listOf("MP4", "JPG", "PNG"), initial.formatBreakdown.map { it.extension })
        assertEquals(listOf("Movies", "Camera", "Screenshots"), initial.topFolders.map { it.folderName })
        assertEquals(512_000L, initial.trashTotalBytes)

        vm.setTypeFilter(FileTypeFilter.PHOTOS)
        assertEquals(listOf(1L, 3L), vm.uiState.first { it.typeFilter == FileTypeFilter.PHOTOS }.filteredFiles.map { it.id })

        vm.setTypeFilter(FileTypeFilter.VIDEOS)
        assertEquals(listOf(2L), vm.uiState.first { it.typeFilter == FileTypeFilter.VIDEOS }.filteredFiles.map { it.id })

        vm.setTypeFilter(FileTypeFilter.LARGE)
        assertEquals(listOf(2L), vm.uiState.first { it.typeFilter == FileTypeFilter.LARGE }.filteredFiles.map { it.id })

        vm.setTypeFilter(FileTypeFilter.SCREENSHOTS)
        assertEquals(listOf(3L), vm.uiState.first { it.typeFilter == FileTypeFilter.SCREENSHOTS }.filteredFiles.map { it.id })

        assertFalse(vm.uiState.value.isGridView)
        vm.toggleViewMode()
        assertTrue(vm.uiState.first { it.isGridView }.isGridView)
    }

    @Test
    fun `inferSafMimeType resolves media extensions when usb drive reports octet stream`() {
        assertEquals("video/x-matroska", inferSafMimeType("movie.mkv", "application/octet-stream"))
        assertEquals("image/jpeg", inferSafMimeType("IMG_001.JPG", null))
        assertEquals("image/heic", inferSafMimeType("shot.heic", "*/*"))
        assertEquals("video/mp4", inferSafMimeType("clip.MP4", ""))
        assertEquals("image/png", inferSafMimeType("unknown", "IMAGE/PNG"))
        assertTrue(isSupportedSafMediaMime(inferSafMimeType("movie.mkv", "application/octet-stream")))
        assertFalse(isSupportedSafMediaMime(inferSafMimeType("readme.txt", "text/plain")))
    }

    @Test
    fun `openSafEntry emits OpenExternalUri for files and search filters saf entries`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = fakeMediaRepo(sampleMedia(), emptyList())
        val favDao = object : FavoriteDao {
            override fun getAllFavorites() = flowOf(emptyList<FavoriteEntity>())
            override fun getFavoriteIds() = flowOf(emptyList<Long>())
            override fun isFavorite(mediaId: Long) = flowOf(false)
            override suspend fun insert(favorite: FavoriteEntity) { /* no-op */ }
            override suspend fun deleteById(mediaId: Long) { /* no-op */ }
            override fun getCount() = flowOf(0)
        }
        val hiddenDao = object : HiddenMediaDao {
            override fun getAllHidden() = flowOf(emptyList<HiddenMediaEntity>())
            override fun getHiddenIds() = flowOf(emptyList<Long>())
            override suspend fun insert(hidden: HiddenMediaEntity) { /* no-op */ }
            override suspend fun deleteById(mediaId: Long) { /* no-op */ }
        }
        val utilities = MediaUtilitiesManager(app, testDispatcher, repo, favDao, hiddenDao)
        val vm = FileManagerViewModel(app, testDispatcher, repo, utilities)

        val uri = Uri.parse("content://external.usb/tree/1234/document/clip.mkv")
        val entry = SafEntry(
            uri = uri,
            name = "clip.mkv",
            isDirectory = false,
            sizeBytes = 1024L,
            mimeType = "video/x-matroska",
            lastModified = 10_000L,
            isMedia = true
        )
        val nextEvent = async(testDispatcher) { vm.events.first() }
        vm.openSafEntry(entry)
        val event = nextEvent.await()
        assertTrue(event is ManagerEvent.OpenExternalUri)
        val openEvent = event as ManagerEvent.OpenExternalUri
        assertEquals(uri, openEvent.uri)
        assertEquals("video/x-matroska", openEvent.mimeType)
    }
}
