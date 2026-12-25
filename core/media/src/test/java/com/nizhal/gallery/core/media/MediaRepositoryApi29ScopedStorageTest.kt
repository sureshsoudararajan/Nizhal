package com.nizhal.gallery.core.media

import android.app.Application
import android.app.PendingIntent
import android.app.RecoverableSecurityException
import android.app.RemoteAction
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.ParcelFileDescriptor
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
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepositoryImpl
import com.nizhal.gallery.core.media.repository.MoveOutcome
import com.nizhal.gallery.core.media.repository.RenameOutcome
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
class MediaRepositoryApi29ScopedStorageTest {

    private class FakeScopedMediaProvider(private val app: Application, private val sourceFile: File) : ContentProvider() {
        val grantedUris = mutableSetOf<Uri>()
        val deletedUris = mutableListOf<Uri>()
        val renamedTo = mutableMapOf<Uri, String>()
        var throwRecoverableOnQ: Boolean = true
        private var insertSeq = 900L

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor = MatrixCursor(arrayOf("_id"))

        override fun getType(uri: Uri): String = "image/jpeg"

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            insertSeq++
            return Uri.parse("content://media/external/images/media/$insertSeq")
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val file = if ("w" in mode) {
                File(app.cacheDir, "dest_${uri.lastPathSegment}.jpg").apply { createNewFile() }
            } else {
                sourceFile
            }
            val pfdMode = if ("w" in mode) ParcelFileDescriptor.MODE_READ_WRITE else ParcelFileDescriptor.MODE_READ_ONLY
            return ParcelFileDescriptor.open(file, pfdMode)
        }

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            if (uri !in grantedUris) {
                if (throwRecoverableOnQ && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    throw buildRecoverable(uri)
                }
                throw SecurityException("Permission denied for $uri")
            }
            deletedUris.add(uri)
            return 1
        }

        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
            val pendingFlag = values?.getAsInteger(MediaStore.MediaColumns.IS_PENDING)
            if (pendingFlag == 0) return 1
            if (uri !in grantedUris) {
                if (throwRecoverableOnQ && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    throw buildRecoverable(uri)
                }
                throw SecurityException("Write denied for $uri")
            }
            values?.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)?.let { name ->
                renamedTo[uri] = name
            }
            return 1
        }

        private fun buildRecoverable(uri: Uri): RecoverableSecurityException {
            val pi = PendingIntent.getActivity(app, uri.hashCode(), Intent(), PendingIntent.FLAG_IMMUTABLE)
            val icon = Icon.createWithBitmap(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
            val action = RemoteAction(icon, "Allow", "Allow write", pi)
            return RecoverableSecurityException(SecurityException("Needs consent for $uri"), "Allow access", action)
        }
    }

    private fun setupProvider(app: Application): Pair<FakeScopedMediaProvider, MediaRepositoryImpl> {
        val sampleFile = File(app.cacheDir, "scoped_source_sample.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4))
        }
        val provider = FakeScopedMediaProvider(app, sampleFile)
        provider.attachInfo(app, ProviderInfo().apply { authority = MediaStore.AUTHORITY })
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)
        return provider to MediaRepositoryImpl(
            context = app,
            ioDispatcher = Dispatchers.IO,
            favoriteDao = noopFavoriteDao(),
            pinnedMediaDao = noopPinnedDao(),
            hiddenMediaDao = noopHiddenDao(),
            albumDao = noopAlbumDao(),
            customAlbumMediaDao = noopCustomAlbumMediaDao(),
            folderAlbumPrefDao = noopFolderPrefDao(),
            excludedFolderDao = noopExcludedFolderDao(),
            recentlyViewedDao = noopRecentlyViewedDao(),
            recentlyDeletedDao = noopRecentlyDeletedDao()
        )
    }

    @Test
    @Config(sdk = [29])
    fun `api 29 delete catches RecoverableSecurityException and completes multi-item confirmations`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val (provider, repo) = setupProvider(app)
        val uri1 = Uri.parse("content://media/external/images/media/101")
        val uri2 = Uri.parse("content://media/external/images/media/102")
        val items = listOf(
            MediaItem(
                id = 101L, uri = uri1, name = "a.jpg", path = "",
                mimeType = "image/jpeg", dateAdded = 0L, dateModified = 0L, dateTaken = 0L,
                size = 8L, width = 10, height = 10
            ),
            MediaItem(
                id = 102L, uri = uri2, name = "b.jpg", path = "",
                mimeType = "image/jpeg", dateAdded = 0L, dateModified = 0L, dateTaken = 0L,
                size = 8L, width = 10, height = 10
            )
        )

        val step1 = repo.backupToLocalTrashAndCreateDeleteIntent(items, moveToTrash = false)
        assertTrue(step1 is DeleteRequestOutcome.RequiresConfirmation)
        assertTrue(provider.deletedUris.isEmpty())

        // Simulate user approving first URI prompt
        provider.grantedUris.add(uri1)
        val step2 = repo.completePendingSystemConfirmation()
        assertEquals(listOf(uri1), provider.deletedUris)
        assertTrue("Second protected item should request confirmation", step2 is DeleteRequestOutcome.RequiresConfirmation)

        // Simulate user approving second URI prompt
        provider.grantedUris.add(uri2)
        val step3 = repo.completePendingSystemConfirmation()
        assertTrue(step3 is DeleteRequestOutcome.Completed)
        assertEquals(1, (step3 as DeleteRequestOutcome.Completed).deletedCount)
        assertEquals(listOf(uri1, uri2), provider.deletedUris)
    }

    @Test
    @Config(sdk = [29])
    fun `api 29 move and rename return confirmation intent sender and retry write on grant`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val (provider, repo) = setupProvider(app)

        val moveUri = Uri.parse("content://media/external/images/media/201")
        val moveItem = MediaItem(
            id = 201L, uri = moveUri, name = "move_me.jpg", path = "",
            mimeType = "image/jpeg", dateAdded = 0L, dateModified = 0L, dateTaken = 0L,
            size = 8L, width = 10, height = 10
        )
        val moveOutcome = repo.moveMediaToFolder(listOf(moveItem), "Pictures/NizhalMoved")
        assertTrue(moveOutcome is MoveOutcome.CopiedPendingSourceDelete)
        assertNotNull((moveOutcome as MoveOutcome.CopiedPendingSourceDelete).deleteIntentSender)

        provider.grantedUris.add(moveUri)
        val postMoveDelete = repo.completePendingSystemConfirmation()
        assertTrue(postMoveDelete is DeleteRequestOutcome.Completed)
        assertEquals(listOf(moveUri), provider.deletedUris)

        val renameUri = Uri.parse("content://media/external/images/media/202")
        val renameItem = MediaItem(
            id = 202L, uri = renameUri, name = "old_name.jpg", path = "",
            mimeType = "image/jpeg", dateAdded = 0L, dateModified = 0L, dateTaken = 0L,
            size = 8L, width = 10, height = 10
        )
        val renameOutcome = repo.renameMediaItem(renameItem, "new_name")
        assertTrue(renameOutcome is RenameOutcome.RequiresWritePermission)

        provider.grantedUris.add(renameUri)
        val postRename = repo.completePendingSystemConfirmation()
        assertTrue(postRename is DeleteRequestOutcome.Completed)
        assertEquals("new_name.jpg", provider.renamedTo[renameUri])
    }

    @Test
    @Config(sdk = [28])
    fun `api 28 non-recoverable SecurityException surfaces Failed cleanly`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val (provider, repo) = setupProvider(app)
        provider.throwRecoverableOnQ = false
        val uri = Uri.parse("content://media/external/images/media/301")
        val item = MediaItem(
            id = 301L, uri = uri, name = "locked.jpg", path = "",
            mimeType = "image/jpeg", dateAdded = 0L, dateModified = 0L, dateTaken = 0L,
            size = 8L, width = 10, height = 10
        )

        val deleteOutcome = repo.backupToLocalTrashAndCreateDeleteIntent(listOf(item), moveToTrash = false)
        assertTrue(deleteOutcome is DeleteRequestOutcome.Failed)

        val renameOutcome = repo.renameMediaItem(item, "other_name")
        assertTrue(renameOutcome is RenameOutcome.Failed)
    }

    private fun noopFavoriteDao() = object : FavoriteDao {
        override fun getAllFavorites(): Flow<List<FavoriteEntity>> = flowOf(emptyList())
        override fun getFavoriteIds(): Flow<List<Long>> = flowOf(emptyList())
        override fun isFavorite(mediaId: Long): Flow<Boolean> = flowOf(false)
        override suspend fun insert(favorite: FavoriteEntity) {}
        override suspend fun deleteById(mediaId: Long) {}
        override fun getCount(): Flow<Int> = flowOf(0)
    }

    private fun noopPinnedDao() = object : PinnedMediaDao {
        override fun getAllPinned(): Flow<List<PinnedMediaEntity>> = flowOf(emptyList())
        override fun getPinnedIds(): Flow<List<Long>> = flowOf(emptyList())
        override suspend fun insert(pinned: PinnedMediaEntity) {}
        override suspend fun deleteById(mediaId: Long) {}
    }

    private fun noopHiddenDao() = object : HiddenMediaDao {
        override fun getAllHidden(): Flow<List<HiddenMediaEntity>> = flowOf(emptyList())
        override fun getHiddenIds(): Flow<List<Long>> = flowOf(emptyList())
        override suspend fun insert(hidden: HiddenMediaEntity) {}
        override suspend fun deleteById(mediaId: Long) {}
    }

    private fun noopAlbumDao() = object : AlbumDao {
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

    private fun noopCustomAlbumMediaDao() = object : CustomAlbumMediaDao {
        override fun getAllEntries(): Flow<List<CustomAlbumMediaEntity>> = flowOf(emptyList())
        override fun getMediaForAlbum(albumId: Long): Flow<List<CustomAlbumMediaEntity>> = flowOf(emptyList())
        override suspend fun getCountForAlbum(albumId: Long): Int = 0
        override suspend fun insert(item: CustomAlbumMediaEntity) {}
        override suspend fun insertAll(items: List<CustomAlbumMediaEntity>) {}
        override suspend fun removeFromAlbum(albumId: Long, mediaId: Long) {}
        override suspend fun clearAlbum(albumId: Long) {}
    }

    private fun noopFolderPrefDao() = object : FolderAlbumPrefDao {
        override fun getAllPrefs(): Flow<List<FolderAlbumPrefEntity>> = flowOf(emptyList())
        override suspend fun getPref(bucketId: Long): FolderAlbumPrefEntity? = null
        override suspend fun upsert(pref: FolderAlbumPrefEntity) {}
    }

    private fun noopExcludedFolderDao() = object : ExcludedFolderDao {
        override fun getAllExcluded(): Flow<List<ExcludedFolderEntity>> = flowOf(emptyList())
        override fun getExcludedPaths(): Flow<List<String>> = flowOf(emptyList())
        override suspend fun insert(folder: ExcludedFolderEntity) {}
        override suspend fun deleteByPath(path: String) {}
    }

    private fun noopRecentlyViewedDao() = object : RecentlyViewedDao {
        override fun getRecent(limit: Int): Flow<List<RecentlyViewedEntity>> = flowOf(emptyList())
        override suspend fun upsert(item: RecentlyViewedEntity) {}
        override suspend fun pruneOld(keepLimit: Int) {}
        override suspend fun clearAll() {}
    }

    private fun noopRecentlyDeletedDao() = object : RecentlyDeletedDao {
        override fun getAllTrashed(): Flow<List<RecentlyDeletedEntity>> = flowOf(emptyList())
        override suspend fun getById(id: Long): RecentlyDeletedEntity? = null
        override suspend fun insert(item: RecentlyDeletedEntity): Long = 1L
        override suspend fun deleteById(id: Long) {}
        override suspend fun clearAll() {}
    }
}
