package com.nizhal.gallery.core.media

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.database.dao.AlbumDao
import com.nizhal.gallery.core.database.dao.CustomAlbumMediaDao
import com.nizhal.gallery.core.database.dao.ExcludedFolderDao
import com.nizhal.gallery.core.database.dao.FavoriteDao
import com.nizhal.gallery.core.database.dao.FolderAlbumPrefDao
import com.nizhal.gallery.core.database.dao.HiddenMediaDao
import com.nizhal.gallery.core.database.dao.PinnedMediaDao
import com.nizhal.gallery.core.database.dao.RecentlyDeletedDao
import com.nizhal.gallery.core.database.dao.RecentlyViewedDao
import com.nizhal.gallery.core.database.entity.AlbumEntity
import com.nizhal.gallery.core.database.entity.CustomAlbumMediaEntity
import com.nizhal.gallery.core.database.entity.ExcludedFolderEntity
import com.nizhal.gallery.core.database.entity.FavoriteEntity
import com.nizhal.gallery.core.database.entity.FolderAlbumPrefEntity
import com.nizhal.gallery.core.database.entity.HiddenMediaEntity
import com.nizhal.gallery.core.database.entity.PinnedMediaEntity
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.database.entity.RecentlyViewedEntity
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.repository.MediaRepositoryImpl
import com.nizhal.gallery.core.media.repository.buildMediaStoreQuerySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
class MkvVideoDiscoveryTest {

    private class MixedVideoMediaProvider : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val cols = arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.MIME_TYPE,
                MediaStore.Files.FileColumns.DATE_ADDED,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.DATE_TAKEN,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.MediaColumns.WIDTH,
                MediaStore.MediaColumns.HEIGHT,
                MediaStore.Video.VideoColumns.DURATION,
                MediaStore.MediaColumns.BUCKET_ID,
                MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
                MediaStore.MediaColumns.ORIENTATION,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.RELATIVE_PATH,
                MediaStore.Files.FileColumns.MEDIA_TYPE
            )
            val cursor = MatrixCursor(cols)
            // 1. Standard MKV classified as MEDIA_TYPE_VIDEO
            cursor.addRow(
                arrayOf<Any?>(
                    10L, "movie_avc_eac3_subs.mkv", "video/x-matroska", 1000L, 1000L, 1000_000L,
                    150_000_000L, 1920, 816, 5_400_000L, 1L, "Movies", 0,
                    "/sdcard/Movies/movie_avc_eac3_subs.mkv", "Movies/",
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                )
            )
            // 2. MKV classified as MEDIA_TYPE_NONE with application/x-matroska
            cursor.addRow(
                arrayOf<Any?>(
                    11L, "anime_dual_audio.mkv", "application/x-matroska", 990L, 990L, 990_000L,
                    220_000_000L, 1920, 816, 1_440_000L, 1L, "Movies", 0,
                    "/sdcard/Movies/anime_dual_audio.mkv", "Movies/",
                    MediaStore.Files.FileColumns.MEDIA_TYPE_NONE
                )
            )
            // 3. MKV classified as MEDIA_TYPE_NONE with missing/null MIME type
            cursor.addRow(
                arrayOf<Any?>(
                    12L, "home_clip.MKV", null, 980L, 980L, 980_000L,
                    45_000_000L, 0, 0, 0L, 2L, "Download", 0,
                    "/sdcard/Download/home_clip.MKV", "Download/",
                    MediaStore.Files.FileColumns.MEDIA_TYPE_NONE
                )
            )
            // 4. Duplicate path row with different MediaStore ID must be deduplicated
            cursor.addRow(
                arrayOf<Any?>(
                    13L, "home_clip.MKV", "video/x-matroska", 980L, 980L, 980_000L,
                    45_000_000L, 0, 0, 0L, 2L, "Download", 0,
                    "/sdcard/Download/home_clip.MKV", "Download/",
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                )
            )
            // 5. AVI / MOV / WebM classified with generic MIME
            cursor.addRow(
                arrayOf<Any?>(
                    14L, "camcorder.avi", "application/octet-stream", 970L, 970L, 970_000L,
                    12_000_000L, 1280, 720, 60_000L, 2L, "Download", 0,
                    "/sdcard/Download/camcorder.avi", "Download/",
                    MediaStore.Files.FileColumns.MEDIA_TYPE_NONE
                )
            )
            cursor.addRow(
                arrayOf<Any?>(
                    15L, "iphone_clip.mov", "video/quicktime", 960L, 960L, 960_000L,
                    8_000_000L, 1080, 1920, 30_000L, 2L, "Download", 0,
                    "/sdcard/Download/iphone_clip.mov", "Download/",
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                )
            )
            cursor.addRow(
                arrayOf<Any?>(
                    16L, "vp9_sample.webm", "video/webm", 950L, 950L, 950_000L,
                    6_000_000L, 1920, 1080, 20_000L, 2L, "Download", 0,
                    "/sdcard/Download/vp9_sample.webm", "Download/",
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                )
            )
            // 6. Audio .mka & TypeScript .ts text file must NOT appear as videos
            cursor.addRow(
                arrayOf<Any?>(
                    17L, "soundtrack.mka", "audio/x-matroska", 940L, 940L, 940_000L,
                    5_000_000L, 0, 0, 120_000L, 3L, "Music", 0,
                    "/sdcard/Music/soundtrack.mka", "Music/",
                    MediaStore.Files.FileColumns.MEDIA_TYPE_NONE
                )
            )
            cursor.addRow(
                arrayOf<Any?>(
                    18L, "app.ts", "text/plain", 930L, 930L, 930_000L,
                    1_200L, 0, 0, 0L, 4L, "Docs", 0,
                    "/sdcard/Docs/app.ts", "Docs/",
                    MediaStore.Files.FileColumns.MEDIA_TYPE_NONE
                )
            )
            return cursor
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }

    @Test
    fun `query spec includes mkv and video container fallbacks`() {
        val spec = buildMediaStoreQuerySpec(
            filter = MediaFilter.VIDEOS,
            sortOrder = MediaSortOrder.DATE_DESC,
            searchQuery = "",
            sdkInt = 34
        )
        assertTrue(spec.selectionArgs.contains("%.mkv"))
        assertTrue(spec.selectionArgs.contains("video/%"))
        assertTrue(spec.selectionArgs.contains("application/x-matroska"))
        assertTrue(spec.selectionArgs.contains("%.avi"))
        assertTrue(spec.selectionArgs.contains("%.mov"))
        assertTrue(spec.selectionArgs.contains("%.webm"))
    }

    @Test
    fun `repository discovers mkv with missing or none media type and deduplicates entries`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_EXTERNAL_STORAGE
        )
        val provider = MixedVideoMediaProvider()
        provider.attachInfo(app, ProviderInfo().apply { authority = MediaStore.AUTHORITY })
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)

        @Suppress("EmptyFunctionBlock")
        val repo = MediaRepositoryImpl(
            context = app,
            ioDispatcher = Dispatchers.IO,
            favoriteDao = object : FavoriteDao {
                override fun getAllFavorites(): Flow<List<FavoriteEntity>> = flowOf(emptyList())
                override fun getFavoriteIds(): Flow<List<Long>> = flowOf(emptyList())
                override fun isFavorite(mediaId: Long): Flow<Boolean> = flowOf(false)
                override suspend fun insert(favorite: FavoriteEntity) {}
                override suspend fun deleteById(mediaId: Long) {}
                override fun getCount(): Flow<Int> = flowOf(0)
            },
            pinnedMediaDao = object : PinnedMediaDao {
                override fun getAllPinned(): Flow<List<PinnedMediaEntity>> = flowOf(emptyList())
                override fun getPinnedIds(): Flow<List<Long>> = flowOf(emptyList())
                override suspend fun insert(pinned: PinnedMediaEntity) {}
                override suspend fun deleteById(mediaId: Long) {}
            },
            hiddenMediaDao = object : HiddenMediaDao {
                override fun getAllHidden(): Flow<List<HiddenMediaEntity>> = flowOf(emptyList())
                override fun getHiddenIds(): Flow<List<Long>> = flowOf(emptyList())
                override suspend fun insert(hidden: HiddenMediaEntity) {}
                override suspend fun deleteById(mediaId: Long) {}
            },
            albumDao = object : AlbumDao {
                override fun getAllAlbums(): Flow<List<AlbumEntity>> = flowOf(emptyList())
                override fun getRootAlbums(): Flow<List<AlbumEntity>> = flowOf(emptyList())
                override fun getChildAlbums(parentId: Long): Flow<List<AlbumEntity>> = flowOf(emptyList())
                override fun getAlbumById(id: Long): Flow<AlbumEntity?> = flowOf(null)
                override suspend fun getAlbumByIdOnce(id: Long): AlbumEntity? = null
                override suspend fun insertAlbum(album: AlbumEntity): Long = 1L
                override suspend fun updateAlbum(album: AlbumEntity) {}
                override suspend fun renameAlbum(id: Long, name: String) {}
                override suspend fun setPinned(id: Long, isPinned: Boolean) {}
                override suspend fun setHidden(id: Long, isHidden: Boolean) {}
                override suspend fun setCoverUri(id: Long, coverUri: String?) {}
                override suspend fun deleteAlbum(id: Long) {}
            },
            customAlbumMediaDao = object : CustomAlbumMediaDao {
                override fun getAllEntries(): Flow<List<CustomAlbumMediaEntity>> = flowOf(emptyList())
                override fun getMediaForAlbum(albumId: Long): Flow<List<CustomAlbumMediaEntity>> = flowOf(emptyList())
                override suspend fun getCountForAlbum(albumId: Long): Int = 0
                override suspend fun insert(item: CustomAlbumMediaEntity) {}
                override suspend fun insertAll(items: List<CustomAlbumMediaEntity>) {}
                override suspend fun removeFromAlbum(albumId: Long, mediaId: Long) {}
                override suspend fun clearAlbum(albumId: Long) {}
            },
            folderAlbumPrefDao = object : FolderAlbumPrefDao {
                override fun getAllPrefs(): Flow<List<FolderAlbumPrefEntity>> = flowOf(emptyList())
                override suspend fun getPref(bucketId: Long): FolderAlbumPrefEntity? = null
                override suspend fun upsert(pref: FolderAlbumPrefEntity) {}
            },
            excludedFolderDao = object : ExcludedFolderDao {
                override fun getAllExcluded(): Flow<List<ExcludedFolderEntity>> = flowOf(emptyList())
                override fun getExcludedPaths(): Flow<List<String>> = flowOf(emptyList())
                override suspend fun insert(folder: ExcludedFolderEntity) {}
                override suspend fun deleteByPath(path: String) {}
            },
            recentlyViewedDao = object : RecentlyViewedDao {
                override fun getRecent(limit: Int): Flow<List<RecentlyViewedEntity>> = flowOf(emptyList())
                override suspend fun upsert(item: RecentlyViewedEntity) {}
                override suspend fun pruneOld(keepLimit: Int) {}
                override suspend fun clearAll() {}
            },
            recentlyDeletedDao = object : RecentlyDeletedDao {
                override fun getAllTrashed(): Flow<List<RecentlyDeletedEntity>> = flowOf(emptyList())
                override suspend fun getById(id: Long): RecentlyDeletedEntity? = null
                override suspend fun insert(item: RecentlyDeletedEntity): Long = 1L
                override suspend fun deleteById(id: Long) {}
                override suspend fun clearAll() {}
            }
        )

        val videos = repo.getMedia(MediaFilter.VIDEOS, MediaSortOrder.DATE_DESC).first()
        val names = videos.map { it.name }
        assertEquals(6, videos.size)
        assertTrue(names.contains("movie_avc_eac3_subs.mkv"))
        assertTrue(names.contains("anime_dual_audio.mkv"))
        assertTrue(names.contains("home_clip.MKV"))
        assertTrue(names.contains("camcorder.avi"))
        assertTrue(names.contains("iphone_clip.mov"))
        assertTrue(names.contains("vp9_sample.webm"))
        assertFalse(names.contains("soundtrack.mka"))
        assertFalse(names.contains("app.ts"))

        // MEDIA_TYPE_NONE rows must use MediaStore.Files content URI so streams can open
        val mkvNone = videos.first { it.id == 11L }
        assertTrue(mkvNone.isVideo)
        assertEquals("video/x-matroska", mkvNone.mimeType)
        assertTrue(mkvNone.uri.toString().contains("/file/11"))
    }
}
