package com.nizhal.gallery.core.media

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.common.ShareFileHelper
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
import com.nizhal.gallery.core.media.repository.HIDDEN_FILES_ALBUM_ID
import com.nizhal.gallery.core.media.repository.MediaRepositoryImpl
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
class MediaRepositoryImplTest {

    private class FakeMediaStoreProvider(private val app: Application, private val sampleJpgWithGps: File) : ContentProvider() {
        val insertedFiles = mutableMapOf<Uri, File>()
        private var seq = 500L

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
            val nowSec = System.currentTimeMillis() / 1000L
            // 1. Photo in Camera
            cursor.addRow(
                arrayOf<Any?>(
                    1L, "alpha.jpg", "image/jpeg", nowSec - 10, nowSec - 10, (nowSec - 10) * 1000L,
                    sampleJpgWithGps.length(), 64, 64, 0L, 100L, "Camera", 0,
                    sampleJpgWithGps.absolutePath, "DCIM/Camera/",
                    MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
                )
            )
            // 2. Old photo in SecretBucket
            cursor.addRow(
                arrayOf<Any?>(
                    2L, "zulu.png", "image/png", 1000L, 1000L, 1000_000L,
                    50_000L, 800, 600, 0L, 200L, "ExcludedFolder", 0,
                    "/sdcard/ExcludedFolder/zulu.png", "ExcludedFolder/",
                    MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
                )
            )
            // 3. Video in Movies
            cursor.addRow(
                arrayOf<Any?>(
                    3L, "beta_clip.mp4", "video/mp4", nowSec - 5, nowSec - 5, (nowSec - 5) * 1000L,
                    200_000L, 1920, 1080, 12_000L, 300L, "Movies", 0,
                    "/sdcard/Movies/beta_clip.mp4", "Movies/",
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                )
            )
            return cursor
        }

        override fun getType(uri: Uri): String = "image/jpeg"

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            seq++
            val newUri = Uri.parse("content://media/external/images/media/$seq")
            val dest = File(app.cacheDir, "inserted_${seq}_${values?.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)}")
            dest.createNewFile()
            insertedFiles[newUri] = dest
            return newUri
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val file = insertedFiles[uri] ?: sampleJpgWithGps
            val pfdMode = if ("w" in mode) ParcelFileDescriptor.MODE_READ_WRITE else ParcelFileDescriptor.MODE_READ_ONLY
            return ParcelFileDescriptor.open(file, pfdMode)
        }

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 1
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 1
    }

    private fun createGpsJpeg(app: Application): File {
        val file = File(app.cacheDir, "repo_test_gps.jpg")
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bmp.recycle()
        val exif = ExifInterface(file.absolutePath)
        exif.setLatLong(13.0827, 80.2707)
        exif.saveAttributes()
        return file
    }

    private fun buildStatefulRepo(app: Application, gpsFile: File): Pair<FakeMediaStoreProvider, MediaRepositoryImpl> {
        val provider = FakeMediaStoreProvider(app, gpsFile)
        provider.attachInfo(app, ProviderInfo().apply { authority = MediaStore.AUTHORITY })
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)

        val favStore = MutableStateFlow<List<Long>>(emptyList())
        val pinStore = MutableStateFlow<List<Long>>(emptyList())
        val hiddenStore = MutableStateFlow<List<Long>>(emptyList())
        val excludedStore = MutableStateFlow<List<String>>(emptyList())
        val albumStore = MutableStateFlow<List<AlbumEntity>>(emptyList())
        val customMediaStore = MutableStateFlow<List<CustomAlbumMediaEntity>>(emptyList())
        val recentStore = MutableStateFlow<List<RecentlyViewedEntity>>(emptyList())
        var nextAlbumId = 10L

        val repo = MediaRepositoryImpl(
            context = app,
            ioDispatcher = Dispatchers.IO,
            favoriteDao = object : FavoriteDao {
                override fun getAllFavorites(): Flow<List<FavoriteEntity>> = flowOf(emptyList())
                override fun getFavoriteIds(): Flow<List<Long>> = favStore
                override fun isFavorite(mediaId: Long): Flow<Boolean> = favStore.map { mediaId in it }
                override suspend fun insert(favorite: FavoriteEntity) {
                    favStore.value = (favStore.value + favorite.mediaId).distinct()
                }
                override suspend fun deleteById(mediaId: Long) {
                    favStore.value = favStore.value.filterNot { it == mediaId }
                }
                override fun getCount(): Flow<Int> = favStore.map { it.size }
            },
            pinnedMediaDao = object : PinnedMediaDao {
                override fun getAllPinned(): Flow<List<PinnedMediaEntity>> = flowOf(emptyList())
                override fun getPinnedIds(): Flow<List<Long>> = pinStore
                override suspend fun insert(pinned: PinnedMediaEntity) {
                    pinStore.value = (pinStore.value + pinned.mediaId).distinct()
                }
                override suspend fun deleteById(mediaId: Long) {
                    pinStore.value = pinStore.value.filterNot { it == mediaId }
                }
            },
            hiddenMediaDao = object : HiddenMediaDao {
                override fun getAllHidden(): Flow<List<HiddenMediaEntity>> = flowOf(emptyList())
                override fun getHiddenIds(): Flow<List<Long>> = hiddenStore
                override suspend fun insert(hidden: HiddenMediaEntity) {
                    hiddenStore.value = (hiddenStore.value + hidden.mediaId).distinct()
                }
                override suspend fun deleteById(mediaId: Long) {
                    hiddenStore.value = hiddenStore.value.filterNot { it == mediaId }
                }
            },
            albumDao = object : AlbumDao {
                override fun getAllAlbums(): Flow<List<AlbumEntity>> = albumStore
                override fun getRootAlbums(): Flow<List<AlbumEntity>> = albumStore
                override fun getChildAlbums(parentId: Long): Flow<List<AlbumEntity>> = flowOf(emptyList())
                override fun getAlbumById(id: Long): Flow<AlbumEntity?> = albumStore.map { l -> l.find { it.id == id } }
                override suspend fun getAlbumByIdOnce(id: Long): AlbumEntity? = albumStore.value.find { it.id == id }
                override suspend fun insertAlbum(album: AlbumEntity): Long {
                    val id = nextAlbumId++
                    albumStore.value = albumStore.value + album.copy(id = id)
                    return id
                }
                override suspend fun updateAlbum(album: AlbumEntity) {}
                override suspend fun renameAlbum(id: Long, name: String) {
                    albumStore.value = albumStore.value.map { if (it.id == id) it.copy(name = name) else it }
                }
                override suspend fun setPinned(id: Long, isPinned: Boolean) {}
                override suspend fun setHidden(id: Long, isHidden: Boolean) {}
                override suspend fun setCoverUri(id: Long, coverUri: String?) {}
                override suspend fun deleteAlbum(id: Long) {
                    albumStore.value = albumStore.value.filterNot { it.id == id }
                }
            },
            customAlbumMediaDao = object : CustomAlbumMediaDao {
                override fun getAllEntries(): Flow<List<CustomAlbumMediaEntity>> = customMediaStore
                override fun getMediaForAlbum(albumId: Long): Flow<List<CustomAlbumMediaEntity>> =
                    customMediaStore.map { list -> list.filter { it.albumId == albumId } }
                override suspend fun getCountForAlbum(albumId: Long): Int = customMediaStore.value.count { it.albumId == albumId }
                override suspend fun insert(item: CustomAlbumMediaEntity) {
                    customMediaStore.value = customMediaStore.value + item
                }
                override suspend fun insertAll(items: List<CustomAlbumMediaEntity>) {
                    customMediaStore.value =
                        customMediaStore.value + items
                }
                override suspend fun removeFromAlbum(albumId: Long, mediaId: Long) {
                    customMediaStore.value = customMediaStore.value.filterNot { it.albumId == albumId && it.mediaId == mediaId }
                }
                override suspend fun clearAlbum(albumId: Long) {
                    customMediaStore.value = customMediaStore.value.filterNot { it.albumId == albumId }
                }
            },
            folderAlbumPrefDao = object : FolderAlbumPrefDao {
                override fun getAllPrefs(): Flow<List<FolderAlbumPrefEntity>> = flowOf(emptyList())
                override suspend fun getPref(bucketId: Long): FolderAlbumPrefEntity? = null
                override suspend fun upsert(pref: FolderAlbumPrefEntity) {}
            },
            excludedFolderDao = object : ExcludedFolderDao {
                override fun getAllExcluded(): Flow<List<ExcludedFolderEntity>> = flowOf(emptyList())
                override fun getExcludedPaths(): Flow<List<String>> = excludedStore
                override suspend fun insert(folder: ExcludedFolderEntity) {
                    excludedStore.value =
                        (excludedStore.value + folder.path).distinct()
                }
                override suspend fun deleteByPath(path: String) {
                    excludedStore.value = excludedStore.value.filterNot { it == path }
                }
            },
            recentlyViewedDao = object : RecentlyViewedDao {
                override fun getRecent(limit: Int): Flow<List<RecentlyViewedEntity>> = recentStore
                override suspend fun upsert(item: RecentlyViewedEntity) {
                    recentStore.value = listOf(item) + recentStore.value.filterNot { it.mediaId == item.mediaId }
                }
                override suspend fun pruneOld(keepLimit: Int) {}
                override suspend fun clearAll() {
                    recentStore.value = emptyList()
                }
            },
            recentlyDeletedDao = object : RecentlyDeletedDao {
                override fun getAllTrashed(): Flow<List<RecentlyDeletedEntity>> = flowOf(emptyList())
                override suspend fun getById(id: Long): RecentlyDeletedEntity? = null
                override suspend fun insert(item: RecentlyDeletedEntity): Long = 1L
                override suspend fun deleteById(id: Long) {}
                override suspend fun clearAll() {}
            }
        )
        return provider to repo
    }

    @Test
    fun `filters sorting custom albums exclude and gps stripping work end to end`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_EXTERNAL_STORAGE
        )
        val gpsFile = createGpsJpeg(app)
        val (provider, repo) = buildStatefulRepo(app, gpsFile)

        // All items & sorting
        val allDesc = repo.getMedia(MediaFilter.ALL, MediaSortOrder.DATE_DESC).first()
        assertEquals(listOf(3L, 1L, 2L), allDesc.map { it.id })
        assertEquals(listOf(1L, 3L, 2L), repo.getMedia(MediaFilter.ALL, MediaSortOrder.NAME_ASC).first().map { it.id })
        assertEquals(listOf(1L, 2L), repo.getMedia(MediaFilter.PHOTOS, MediaSortOrder.DATE_DESC).first().map { it.id })
        assertEquals(listOf(3L), repo.getMedia(MediaFilter.VIDEOS, MediaSortOrder.DATE_DESC).first().map { it.id })
        assertEquals(listOf(3L, 1L), repo.getMedia(MediaFilter.RECENTLY_ADDED, MediaSortOrder.DATE_DESC).first().map { it.id })

        // Favorites & pinned & recently viewed
        val item1 = allDesc.first { it.id == 1L }
        repo.toggleFavorite(item1)
        repo.togglePinned(item1)
        repo.recordViewed(item1)
        assertEquals(listOf(1L), repo.getMedia(MediaFilter.FAVORITES).first().map { it.id })
        assertEquals(listOf(1L), repo.getMedia(MediaFilter.PINNED).first().map { it.id })
        assertEquals(listOf(1L), repo.getMedia(MediaFilter.RECENTLY_VIEWED).first().map { it.id })

        // Folder exclusion hides bucket, include restores it
        repo.excludeFolder("ExcludedFolder/", 200L)
        assertEquals(listOf(1L, 3L), repo.getMedia(MediaFilter.ALL).first().map { it.id })
        repo.includeFolder("ExcludedFolder/")
        assertEquals(3, repo.getMedia(MediaFilter.ALL).first().size)

        // Hidden item excluded from regular timeline and shown in hidden files album
        repo.setMediaHidden(listOf(item1), true)
        assertEquals(listOf(3L, 2L), repo.getMedia(MediaFilter.ALL, includeHidden = false).first().map { it.id })
        assertEquals(listOf(1L), repo.getMediaByAlbum(HIDDEN_FILES_ALBUM_ID).first().map { it.id })

        // Custom album CRUD + album listing
        val cid = repo.createCustomAlbum("Favorites Mix")
        repo.addMediaToCustomAlbum(cid, listOf(allDesc.first { it.id == 3L }))
        assertEquals(listOf(3L), repo.getMediaByAlbum("custom_$cid").first().map { it.id })
        repo.renameCustomAlbum(cid, "Renamed Mix")
        val albums = repo.getAlbums(AlbumSortOrder.NAME_ASC).first()
        assertTrue(albums.any { it.name == "Renamed Mix" })
        repo.deleteCustomAlbum(cid)

        // GPS stripping removes EXIF coordinates
        val itemWithGpsUri = item1.copy(uri = Uri.fromFile(gpsFile))
        val strippedUri = repo.createGpsStrippedCopy(itemWithGpsUri).getOrThrow()
        val strippedOutFile = provider.insertedFiles[strippedUri]!!
        assertNull(ExifInterface(strippedOutFile.absolutePath).latLong)

        // Shareable URI strips GPS into cacheDir/share/
        ShareFileHelper.setUriProviderForTesting { ctx, auth, file ->
            Uri.parse("content://$auth/share/${file.name}")
        }
        val shareUri = try {
            repo.createShareableUri(itemWithGpsUri, stripGps = true).getOrThrow()
        } finally {
            ShareFileHelper.setUriProviderForTesting(null)
        }
        val sharedFile = File(File(app.cacheDir, "share"), shareUri.lastPathSegment!!)
        assertTrue(sharedFile.exists())
        assertNull(ExifInterface(sharedFile.absolutePath).latLong)

        // Metadata extraction
        val meta = repo.extractMetadata(itemWithGpsUri)
        assertNotNull(meta.gpsCoordinates)
        assertEquals("JPG", meta.fileExtension)
    }
}
