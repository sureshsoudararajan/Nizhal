package com.nizhal.gallery.core.media

import android.content.Context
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
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MediaUtilitiesTest {

    private lateinit var context: Context
    private lateinit var utilities: MediaUtilitiesManager

    private val fakeRepo = object : MediaRepository {
        override fun getMedia(filter: MediaFilter, sortOrder: MediaSortOrder, includeHidden: Boolean): Flow<List<MediaItem>> =
            flowOf(emptyList())
        override fun getMediaById(id: Long): Flow<MediaItem?> = flowOf(null)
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

    private val fakeFavoriteDao = object : FavoriteDao {
        override fun getAllFavorites(): Flow<List<FavoriteEntity>> = flowOf(emptyList())
        override fun getFavoriteIds(): Flow<List<Long>> = flowOf(listOf(1L))
        override fun isFavorite(mediaId: Long): Flow<Boolean> = flowOf(mediaId == 1L)
        override suspend fun insert(favorite: FavoriteEntity) {}
        override suspend fun deleteById(mediaId: Long) {}
        override fun getCount(): Flow<Int> = flowOf(1)
    }

    private val fakeHiddenDao = object : HiddenMediaDao {
        override fun getAllHidden(): Flow<List<HiddenMediaEntity>> = flowOf(emptyList())
        override fun getHiddenIds(): Flow<List<Long>> = flowOf(emptyList())
        override suspend fun insert(hidden: HiddenMediaEntity) {}
        override suspend fun deleteById(mediaId: Long) {}
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        utilities = MediaUtilitiesManager(
            context = context,
            ioDispatcher = Dispatchers.IO,
            mediaRepository = fakeRepo,
            favoriteDao = fakeFavoriteDao,
            hiddenMediaDao = fakeHiddenDao
        )
    }

    @Test
    fun `utilities manager detects large files empty albums duplicates and computes stats`() = runTest {
        val small = MediaItem(
            id = 1L,
            uri = Uri.parse("content://media/1"),
            name = "small.jpg",
            path = "/sdcard/small.jpg",
            mimeType = "image/jpeg",
            dateAdded = 100L,
            dateModified = 100L,
            dateTaken = 100L,
            size = 1_000_000L,
            width = 1000,
            height = 1000
        )
        val large = small.copy(id = 2L, name = "video.mp4", mimeType = "video/mp4", size = 50L * 1024L * 1024L)
        val emptyAlbum = Album(id = "custom_1", name = "Empty", coverUri = null, mediaCount = 0, lastModified = 0L, isCustom = true)
        val populatedAlbum = emptyAlbum.copy(id = "custom_2", name = "Trip", mediaCount = 10)

        assertEquals(listOf(large), utilities.findLargeFiles(listOf(small, large)))
        assertEquals(listOf(emptyAlbum), utilities.findEmptyAlbums(listOf(emptyAlbum, populatedAlbum)))

        val summary = utilities.computeStatisticsSummary(listOf(small, large), listOf(emptyAlbum, populatedAlbum))
        assertEquals(2, summary.totalItems)
        assertEquals(1, summary.totalPhotos)
        assertEquals(1, summary.totalVideos)
        assertEquals(1, summary.favoriteCount)
        assertEquals(2, summary.albumCount)
        assertEquals(large, summary.largestItem)

        val storageStats = utilities.computeStorageStats(listOf(small, large))
        assertEquals(1_000_000L, storageStats.photosBytes)
        assertEquals(50L * 1024L * 1024L, storageStats.videosBytes)

        // Exact SHA-256 duplicate detection on real files
        val dup1 = File(context.cacheDir, "dup1.jpg").apply { writeText("identical-image-payload") }
        val dup2 = File(context.cacheDir, "dup2.jpg").apply { writeText("identical-image-payload") }
        val uniq = File(context.cacheDir, "uniq.jpg").apply { writeText("different-image-payload") }

        val fileItems = listOf(
            small.copy(id = 10L, uri = Uri.fromFile(dup1), name = "dup1.jpg", size = dup1.length(), dateTaken = 10L),
            small.copy(id = 11L, uri = Uri.fromFile(dup2), name = "dup2.jpg", size = dup2.length(), dateTaken = 20L),
            small.copy(id = 12L, uri = Uri.fromFile(uniq), name = "uniq.jpg", size = uniq.length(), dateTaken = 30L)
        )
        val dupGroups = utilities.findExactDuplicates(fileItems)
        assertEquals(1, dupGroups.size)
        assertEquals(2, dupGroups.first().items.size)
        assertTrue(dupGroups.first().wastedBytes == dup2.length())

        val zeroByteItem = small.copy(id = 13L, name = "broken.jpg", size = 0L)
        assertEquals(listOf(zeroByteItem), utilities.findZeroByteOrBrokenMedia(listOf(small, zeroByteItem)))

        val hashSample = FileHashInfo(
            md5 = "d41d8cd98f00b204e9800998ecf8427e",
            sha1 = "da39a3ee5e6b4b0d3255bfef95601890afd80709",
            sha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            sha512 = "cf83e1357eefb8bdf1542850d66d8007d620e4050b5715dc83f4a921d36ce9ce"
        )
        assertEquals("SHA-256", hashSample.verifyMatch(hashSample.sha256.uppercase()))
        assertEquals("MD5", hashSample.verifyMatch(hashSample.md5))
        assertEquals(null, hashSample.verifyMatch("0000deadbeef"))
    }

    @Test
    fun `blurry detector separates uniform low-frequency image from sharp high-contrast image`() = runTest {
        val blurryBmp = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
        for (y in 0 until 64) {
            for (x in 0 until 64) {
                val v = 120 + ((x + y) / 16)
                blurryBmp.setPixel(x, y, android.graphics.Color.rgb(v, v, v))
            }
        }
        val blurryFile = File(context.cacheDir, "blurry_sample.png").apply {
            outputStream().use { blurryBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        blurryBmp.recycle()

        val sharpBmp = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
        for (y in 0 until 64) {
            for (x in 0 until 64) {
                val c = if ((x + y) % 2 == 0) android.graphics.Color.WHITE else android.graphics.Color.BLACK
                sharpBmp.setPixel(x, y, c)
            }
        }
        val sharpFile = File(context.cacheDir, "sharp_sample.png").apply {
            outputStream().use { sharpBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        sharpBmp.recycle()

        val base = MediaItem(
            id = 1L,
            uri = Uri.fromFile(blurryFile),
            name = "blurry.png",
            path = blurryFile.absolutePath,
            mimeType = "image/png",
            dateAdded = 100L,
            dateModified = 100L,
            dateTaken = 100L,
            size = blurryFile.length(),
            width = 64,
            height = 64
        )
        val sharpItem = base.copy(
            id = 2L,
            uri = Uri.fromFile(sharpFile),
            name = "sharp.png",
            path = sharpFile.absolutePath,
            size = sharpFile.length()
        )
        val videoItem = base.copy(id = 3L, name = "clip.mp4", mimeType = "video/mp4")

        val blurryResults = utilities.findBlurryImages(listOf(base, sharpItem, videoItem), varianceThreshold = 45.0)
        assertEquals(listOf(base.id), blurryResults.map { it.item.id })
        assertTrue(blurryResults.single().sharpnessVariance < 45.0)
    }

    @Test
    fun `screenshot manager filters screenshots across bucket relativePath and filename`() {
        val base = MediaItem(
            id = 1L,
            uri = Uri.parse("content://media/1"),
            name = "IMG_001.jpg",
            path = "/sdcard/DCIM/Camera/IMG_001.jpg",
            relativePath = "DCIM/Camera/",
            mimeType = "image/jpeg",
            dateAdded = 100L,
            dateModified = 100L,
            dateTaken = 100L,
            size = 1024L,
            width = 1000,
            height = 1000,
            bucketName = "Camera"
        )
        val ssBucket = base.copy(id = 2L, name = "capture.png", mimeType = "image/png", bucketName = "Screenshots", dateTaken = 200L)
        val ssRel = base.copy(id = 3L, name = "img.png", mimeType = "image/png", relativePath = "Pictures/Screenshots/", dateTaken = 300L)
        val ssName = base.copy(id = 4L, name = "Screenshot_20261129.png", mimeType = "image/png", dateTaken = 250L)
        val ssVideo = base.copy(
            id = 5L,
            name = "Screenshot_record.mp4",
            mimeType = "video/mp4",
            bucketName = "Screenshots",
            dateTaken = 400L
        )

        val found = utilities.findScreenshots(listOf(base, ssBucket, ssRel, ssName, ssVideo))
        assertEquals(listOf(3L, 4L, 2L), found.map { it.id })
    }
}
