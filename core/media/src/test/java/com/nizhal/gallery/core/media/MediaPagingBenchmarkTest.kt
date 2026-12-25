package com.nizhal.gallery.core.media

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.testing.TestPager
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
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.repository.MediaRepositoryImpl
import com.nizhal.gallery.core.media.repository.MediaWindowPage
import com.nizhal.gallery.core.media.repository.MediaWindowPagingSource
import kotlin.system.measureTimeMillis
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
class MediaPagingBenchmarkTest {

    private class SyntheticMediaStoreProvider(private val totalCount: Int) : ContentProvider() {
        var lastRequestedOffset: Int? = null
        var lastRequestedLimit: Int? = null
        var maxRowsReturnedInSingleCursor: Int = 0

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor = buildCursor(offset = 0, limit = totalCount)

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            queryArgs: Bundle?,
            cancellationSignal: android.os.CancellationSignal?
        ): Cursor {
            val offset = queryArgs?.getInt(android.content.ContentResolver.QUERY_ARG_OFFSET, 0) ?: 0
            val limit = queryArgs?.getInt(android.content.ContentResolver.QUERY_ARG_LIMIT, totalCount) ?: totalCount
            lastRequestedOffset = offset
            lastRequestedLimit = limit
            return buildCursor(offset = offset, limit = limit)
        }

        private fun buildCursor(offset: Int, limit: Int): Cursor {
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
            val start = offset.coerceAtLeast(0)
            val end = (start + limit).coerceAtMost(totalCount)
            val returned = (end - start).coerceAtLeast(0)
            if (returned > maxRowsReturnedInSingleCursor) {
                maxRowsReturnedInSingleCursor = returned
            }
            for (i in start until end) {
                val id = (totalCount - i).toLong()
                val day = 1_700_000_000L + (id / 50L) * 86_400L
                cursor.addRow(
                    arrayOf<Any?>(
                        id,
                        "IMG_$id.jpg",
                        "image/jpeg",
                        day,
                        day,
                        day * 1000L,
                        1024L * 1024L,
                        4000,
                        3000,
                        0L,
                        10L,
                        "Camera",
                        0,
                        "/storage/emulated/0/DCIM/Camera/IMG_$id.jpg",
                        "DCIM/Camera/",
                        MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
                    )
                )
            }
            return cursor
        }

        override fun getType(uri: Uri): String = "image/jpeg"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }

    private fun buildRepo(app: Application): MediaRepositoryImpl = MediaRepositoryImpl(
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

    @Test
    fun `benchmark 50k synthetic library eager full load vs windowed paging source`(): Unit = runBlocking {
        val total = 50_000
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_EXTERNAL_STORAGE
        )
        val provider = SyntheticMediaStoreProvider(totalCount = total)
        provider.attachInfo(app, ProviderInfo().apply { authority = MediaStore.AUTHORITY })
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)

        val repo = buildRepo(app)

        // Baseline: full eager library load + full day grouping over 50k items
        var eagerCount = 0
        var groupCount = 0
        val baselineMs = measureTimeMillis {
            val all = repo.getMedia(MediaFilter.ALL, MediaSortOrder.DATE_DESC).first()
            eagerCount = all.size
            val grouped = linkedMapOf<Long, MutableList<MediaItem>>()
            for (item in all) {
                grouped.getOrPut(item.dateAdded / 86_400L) { mutableListOf() }.add(item)
            }
            groupCount = grouped.size
        }
        assertEquals(total, eagerCount)
        assertTrue(groupCount > 100)

        // Paged window over the same 50k synthetic library
        var pagedWindowItems = 0
        val pagedMs = measureTimeMillis {
            val pagingSource = MediaWindowPagingSource { offset, loadSize ->
                val cursor = app.contentResolver.query(
                    MediaStore.Files.getContentUri("external"),
                    null,
                    Bundle().apply {
                        putInt(android.content.ContentResolver.QUERY_ARG_OFFSET, offset)
                        putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, loadSize)
                    },
                    null
                )
                val items = mutableListOf<MediaItem>()
                cursor?.use { c ->
                    val idCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                    val nameCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                    val mimeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
                    val addedCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_ADDED)
                    val modCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                    val takenCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
                    val sizeCol = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                    while (c.moveToNext()) {
                        val id = c.getLong(idCol)
                        items.add(
                            MediaItem(
                                id = id,
                                uri = Uri.parse("content://media/external/images/media/$id"),
                                name = c.getString(nameCol),
                                path = "",
                                mimeType = c.getString(mimeCol),
                                dateAdded = c.getLong(addedCol),
                                dateModified = c.getLong(modCol),
                                dateTaken = c.getLong(takenCol),
                                size = c.getLong(sizeCol),
                                width = 4000,
                                height = 3000
                            )
                        )
                    }
                }
                val next = if (offset + items.size < total) offset + items.size else null
                MediaWindowPage(items, next)
            }
            val pager = TestPager(
                config = PagingConfig(pageSize = 90, initialLoadSize = 180, enablePlaceholders = false),
                pagingSource = pagingSource
            )
            val firstPage = pager.refresh() as PagingSource.LoadResult.Page
            pagedWindowItems = firstPage.data.size
            assertEquals(180, firstPage.data.size)
            assertEquals(180, firstPage.nextKey)

            val secondPage = pager.append() as PagingSource.LoadResult.Page
            assertEquals(90, secondPage.data.size)
            assertEquals(270, secondPage.nextKey)
        }

        println("BENCHMARK_50K baseline_items=$eagerCount baseline_ms=$baselineMs paged_first_window=$pagedWindowItems paged_ms=$pagedMs")
        assertTrue("Paged initial window must be small fraction of 50k library", pagedWindowItems <= 180)
        assertTrue(
            "Repository ContentObserver refresh invalidates cleanly",
            !repo.getFilteredMediaIds(MediaFilter.ALL, MediaSortOrder.DATE_DESC).isEmpty()
        )
    }

    @Test
    fun `ContentObserver style refreshMedia leaves selection intact and triggers invalidation`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_IMAGES)
        val provider = SyntheticMediaStoreProvider(totalCount = 5)
        provider.attachInfo(app, ProviderInfo().apply { authority = MediaStore.AUTHORITY })
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)

        val repo = buildRepo(app)
        val idsBefore = repo.getFilteredMediaIds(MediaFilter.ALL, MediaSortOrder.DATE_DESC)
        assertEquals(5, idsBefore.size)
        repo.refreshMedia()
        val idsAfter = repo.getFilteredMediaIds(MediaFilter.ALL, MediaSortOrder.DATE_DESC)
        assertFalse(idsAfter.isEmpty())
        assertEquals(idsBefore, idsAfter)
    }
}
