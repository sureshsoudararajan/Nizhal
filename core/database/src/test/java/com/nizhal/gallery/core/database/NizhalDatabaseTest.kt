package com.nizhal.gallery.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.database.entity.AlbumEntity
import com.nizhal.gallery.core.database.entity.CustomAlbumMediaEntity
import com.nizhal.gallery.core.database.entity.ExcludedFolderEntity
import com.nizhal.gallery.core.database.entity.FavoriteEntity
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.database.entity.RecentlyViewedEntity
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NizhalDatabaseTest {

    private lateinit var db: NizhalDatabase

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, NizhalDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `favorites dao inserts queries and deletes`() = runTest {
        val favDao = db.favoriteDao()
        favDao.insert(FavoriteEntity(mediaId = 42L, uri = "content://media/42", dateAdded = 1000L))
        assertTrue(favDao.isFavorite(42L).first())
        assertEquals(1, favDao.getCount().first())

        favDao.deleteById(42L)
        assertEquals(0, favDao.getCount().first())
    }

    @Test
    fun `custom albums and nested albums work cleanly`() = runTest {
        val albumDao = db.albumDao()
        val albumMediaDao = db.customAlbumMediaDao()

        val parentId = albumDao.insertAlbum(AlbumEntity(name = "Trips"))
        val childId = albumDao.insertAlbum(AlbumEntity(name = "2026", parentAlbumId = parentId))

        assertEquals(2, albumDao.getAllAlbums().first().size)
        assertEquals(1, albumDao.getChildAlbums(parentId).first().size)

        albumMediaDao.insert(CustomAlbumMediaEntity(albumId = childId, mediaId = 7L, uri = "content://media/7"))
        assertEquals(1, albumMediaDao.getCountForAlbum(childId))

        albumDao.renameAlbum(childId, "Chennai 2026")
        assertEquals("Chennai 2026", albumDao.getAlbumByIdOnce(childId)?.name)
    }

    @Test
    fun `vault trash excluded and recently viewed daos persist accurately`() = runTest {
        db.excludedFolderDao().insert(ExcludedFolderEntity(path = "/storage/emulated/0/WhatsApp Stickers"))
        assertEquals(1, db.excludedFolderDao().getAllExcluded().first().size)

        db.recentlyViewedDao().upsert(RecentlyViewedEntity(mediaId = 99L, uri = "content://media/99", lastViewed = 5000L))
        assertEquals(1, db.recentlyViewedDao().getRecent().first().size)

        val vaultId = db.vaultMediaDao().insert(
            VaultMediaEntity(
                originalMediaId = 10L,
                originalPath = "/sdcard/DCIM/a.jpg",
                encryptedFileName = "abc.nzl",
                displayName = "a.jpg",
                mimeType = "image/jpeg",
                sizeBytes = 2048L,
                isVideo = false,
                dateAdded = 1234L
            )
        )
        assertEquals("a.jpg", db.vaultMediaDao().getById(vaultId)?.displayName)
        assertEquals("/sdcard/DCIM/a.jpg", db.vaultMediaDao().getById(vaultId)?.originalPath)

        // Verify SQLite row does not store displayName or originalPath in plaintext
        db.openHelper.readableDatabase.query(
            "SELECT displayName, originalPath FROM vault_media WHERE id = ?",
            arrayOf(vaultId)
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertTrue(cursor.getString(0).startsWith("NZLENC1:"))
            assertTrue(cursor.getString(1).startsWith("NZLENC1:"))
        }

        val trashId = db.recentlyDeletedDao().insert(
            RecentlyDeletedEntity(
                displayName = "old.jpg",
                originalPath = "/sdcard/old.jpg",
                trashFilePath = "/data/user/0/trash/old.jpg",
                mimeType = "image/jpeg",
                sizeBytes = 1024L,
                isVideo = false
            )
        )
        assertEquals(1, db.recentlyDeletedDao().getAllTrashed().first().size)
        db.recentlyDeletedDao().deleteById(trashId)
        assertEquals(0, db.recentlyDeletedDao().getAllTrashed().first().size)
    }
}
