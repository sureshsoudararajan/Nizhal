package com.nizhal.gallery.core.media

import android.Manifest
import android.app.Application
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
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

@RunWith(RobolectricTestRunner::class)
class RecoveryExclusionMediaTest {

    @Test
    fun `isExcludedRecoveryFile filters only recovery files inside Pictures Nizhal`() {
        assertTrue(
            MediaRepositoryImpl.isExcludedRecoveryFile(
                name = "nizhal_recovery_20261128_120000.png",
                relativePath = "Pictures/Nizhal/",
                path = "/storage/emulated/0/Pictures/Nizhal/nizhal_recovery_20261128_120000.png"
            )
        )
        assertTrue(
            MediaRepositoryImpl.isExcludedRecoveryFile(
                name = "nizhal_recovery_20261128_120000.png",
                relativePath = "",
                path = "/storage/emulated/0/Pictures/Nizhal/nizhal_recovery_20261128_120000.png"
            )
        )
        assertFalse(
            MediaRepositoryImpl.isExcludedRecoveryFile(
                name = "collage_20261128.jpg",
                relativePath = "Pictures/Nizhal/",
                path = "/storage/emulated/0/Pictures/Nizhal/collage_20261128.jpg"
            )
        )
        assertFalse(
            MediaRepositoryImpl.isExcludedRecoveryFile(
                name = "IMG_1234.jpg",
                relativePath = "DCIM/Camera/",
                path = "/storage/emulated/0/DCIM/Camera/IMG_1234.jpg"
            )
        )
    }

    @Test
    fun `refreshMedia excludes legacy Pictures Nizhal recovery image from timeline`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Shadows.shadowOf(app).grantPermissions(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO
            )
        } else {
            Shadows.shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

        val fakeProvider = object : android.content.ContentProvider() {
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
                return MatrixCursor(cols).apply {
                    addRow(
                        arrayOf<Any?>(
                            1L,
                            "nizhal_recovery_20261128_100000.png",
                            "image/png",
                            1700000000L,
                            1700000000L,
                            1700000000000L,
                            2048L,
                            960,
                            480,
                            0L,
                            11L,
                            "Nizhal",
                            0,
                            "/storage/emulated/0/Pictures/Nizhal/nizhal_recovery_20261128_100000.png",
                            "Pictures/Nizhal/",
                            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
                        )
                    )
                    addRow(
                        arrayOf<Any?>(
                            2L,
                            "vacation_photo.jpg",
                            "image/jpeg",
                            1700000100L,
                            1700000100L,
                            1700000100000L,
                            4096L,
                            1200,
                            800,
                            0L,
                            11L,
                            "Nizhal",
                            0,
                            "/storage/emulated/0/Pictures/Nizhal/vacation_photo.jpg",
                            "Pictures/Nizhal/",
                            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
                        )
                    )
                }
            }

            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
        }
        fakeProvider.attachInfo(app, ProviderInfo().apply { authority = MediaStore.AUTHORITY })
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(
            MediaStore.AUTHORITY,
            fakeProvider
        )

        val repo = MediaRepositoryImpl(
            context = app,
            ioDispatcher = Dispatchers.IO,
            favoriteDao = emptyFavoriteDao(),
            pinnedMediaDao = emptyPinnedDao(),
            hiddenMediaDao = emptyHiddenDao(),
            albumDao = emptyAlbumDao(),
            customAlbumMediaDao = emptyCustomAlbumMediaDao(),
            folderAlbumPrefDao = emptyFolderPrefDao(),
            excludedFolderDao = emptyExcludedFolderDao(),
            recentlyViewedDao = emptyRecentlyViewedDao(),
            recentlyDeletedDao = emptyRecentlyDeletedDao()
        )
        repo.refreshMedia()
        val items = repo.getMedia(MediaFilter.ALL, includeHidden = true).first()
        assertEquals(listOf("vacation_photo.jpg"), items.map { it.name })
    }

    private fun emptyFavoriteDao() = object : FavoriteDao {
        override fun getAllFavorites(): Flow<List<FavoriteEntity>> = flowOf(emptyList())
        override fun getFavoriteIds(): Flow<List<Long>> = flowOf(emptyList())
        override fun isFavorite(mediaId: Long): Flow<Boolean> = flowOf(false)
        override suspend fun insert(favorite: FavoriteEntity) {}
        override suspend fun deleteById(mediaId: Long) {}
        override fun getCount(): Flow<Int> = flowOf(0)
    }

    private fun emptyPinnedDao() = object : PinnedMediaDao {
        override fun getAllPinned(): Flow<List<PinnedMediaEntity>> = flowOf(emptyList())
        override fun getPinnedIds(): Flow<List<Long>> = flowOf(emptyList())
        override suspend fun insert(pinned: PinnedMediaEntity) {}
        override suspend fun deleteById(mediaId: Long) {}
    }

    private fun emptyHiddenDao() = object : HiddenMediaDao {
        override fun getAllHidden(): Flow<List<HiddenMediaEntity>> = flowOf(emptyList())
        override fun getHiddenIds(): Flow<List<Long>> = flowOf(emptyList())
        override suspend fun insert(hidden: HiddenMediaEntity) {}
        override suspend fun deleteById(mediaId: Long) {}
    }

    private fun emptyAlbumDao() = object : AlbumDao {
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
    }

    private fun emptyCustomAlbumMediaDao() = object : CustomAlbumMediaDao {
        override fun getAllEntries(): Flow<List<CustomAlbumMediaEntity>> = flowOf(emptyList())
        override fun getMediaForAlbum(albumId: Long): Flow<List<CustomAlbumMediaEntity>> = flowOf(emptyList())
        override suspend fun getCountForAlbum(albumId: Long): Int = 0
        override suspend fun insert(item: CustomAlbumMediaEntity) {}
        override suspend fun insertAll(items: List<CustomAlbumMediaEntity>) {}
        override suspend fun removeFromAlbum(albumId: Long, mediaId: Long) {}
        override suspend fun clearAlbum(albumId: Long) {}
    }

    private fun emptyFolderPrefDao() = object : FolderAlbumPrefDao {
        override fun getAllPrefs(): Flow<List<FolderAlbumPrefEntity>> = flowOf(emptyList())
        override suspend fun getPref(bucketId: Long): FolderAlbumPrefEntity? = null
        override suspend fun upsert(pref: FolderAlbumPrefEntity) {}
    }

    private fun emptyExcludedFolderDao() = object : ExcludedFolderDao {
        override fun getAllExcluded(): Flow<List<ExcludedFolderEntity>> = flowOf(emptyList())
        override fun getExcludedPaths(): Flow<List<String>> = flowOf(emptyList())
        override suspend fun insert(folder: ExcludedFolderEntity) {}
        override suspend fun deleteByPath(path: String) {}
    }

    private fun emptyRecentlyViewedDao() = object : RecentlyViewedDao {
        override fun getRecent(limit: Int): Flow<List<RecentlyViewedEntity>> = flowOf(emptyList())
        override suspend fun upsert(item: RecentlyViewedEntity) {}
        override suspend fun pruneOld(keepLimit: Int) {}
        override suspend fun clearAll() {}
    }

    private fun emptyRecentlyDeletedDao() = object : RecentlyDeletedDao {
        override fun getAllTrashed(): Flow<List<RecentlyDeletedEntity>> = flowOf(emptyList())
        override suspend fun getById(id: Long): RecentlyDeletedEntity? = null
        override suspend fun insert(item: RecentlyDeletedEntity): Long = 1L
        override suspend fun deleteById(id: Long) {}
        override suspend fun clearAll() {}
    }
}
