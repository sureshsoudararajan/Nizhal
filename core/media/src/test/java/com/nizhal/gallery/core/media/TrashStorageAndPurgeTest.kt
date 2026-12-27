package com.nizhal.gallery.core.media

import android.app.Application
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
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
import com.nizhal.gallery.core.media.repository.TrashCryptoEnvelope
import com.nizhal.gallery.core.media.repository.TrashPurgeScheduler
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TrashStorageAndPurgeTest {

    private class MemoryRecentlyDeletedDao : RecentlyDeletedDao {
        private val items = mutableListOf<RecentlyDeletedEntity>()
        private val flow = MutableStateFlow<List<RecentlyDeletedEntity>>(emptyList())
        private var nextId = 1L

        override fun getAllTrashed(): Flow<List<RecentlyDeletedEntity>> = flow
        override suspend fun getById(id: Long): RecentlyDeletedEntity? = items.find { it.id == id }
        override suspend fun insert(item: RecentlyDeletedEntity): Long {
            val id = nextId++
            val stored = item.copy(id = id)
            items.add(stored)
            flow.value = items.toList()
            return id
        }
        override suspend fun deleteById(id: Long) {
            items.removeAll { it.id == id }
            flow.value = items.toList()
        }
        override suspend fun clearAll() {
            items.clear()
            flow.value = emptyList()
        }
    }

    private fun buildRepo(app: Application, trashDao: RecentlyDeletedDao): MediaRepositoryImpl = MediaRepositoryImpl(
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
        recentlyDeletedDao = trashDao
    )

    @Test
    fun `trash copies are encrypted NZLT without plaintext bytes and respect quota and permanent delete`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val trashDir = File(app.filesDir, "nizhal_trash").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        // Fake JPEG signature + secret plaintext pattern
        val plaintext = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) +
            "TOP_SECRET_TRASH_IMAGE_PAYLOAD_1234567890".toByteArray() +
            ByteArray(2048) { (it % 251).toByte() }
        val srcFile = File(app.cacheDir, "private_trash_src.jpg").apply { writeBytes(plaintext) }
        val trashDao = MemoryRecentlyDeletedDao()
        val repo = buildRepo(app, trashDao)

        val item = MediaItem(
            id = 404L,
            uri = Uri.fromFile(srcFile),
            name = "private_trash_src.jpg",
            path = srcFile.absolutePath,
            mimeType = "image/jpeg",
            dateAdded = 1700000000L,
            dateModified = 1700000000L,
            dateTaken = 1700000000000L,
            size = plaintext.size.toLong(),
            width = 100,
            height = 100
        )

        // Register dummy provider so direct/legacy contentResolver.delete returns 0 cleanly instead of throwing
        val dummyAuthority = android.provider.MediaStore.AUTHORITY
        val dummyProvider = object : android.content.ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor =
                MatrixCursor(arrayOf("_id"))
            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 1
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun call(method: String, arg: String?, extras: Bundle?): Bundle = Bundle().apply {
                putParcelable(
                    "result",
                    PendingIntent.getActivity(app, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
                )
            }
        }
        dummyProvider.attachInfo(app, ProviderInfo().apply { authority = dummyAuthority })
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(dummyAuthority, dummyProvider)

        // Test quota rejection before copying plaintext
        repo.trashQuotaBytesOverride = 512L
        val quotaOutcome = repo.backupToLocalTrashAndCreateDeleteIntent(listOf(item), moveToTrash = true)
        assertTrue("Quota exceeded must fail", quotaOutcome is DeleteRequestOutcome.Failed)
        assertTrue(trashDir.listFiles().isNullOrEmpty())
        assertTrue(trashDao.getAllTrashed().first().isEmpty())

        // Now allow normal quota and verify encrypted backup in nizhal_trash
        repo.trashQuotaBytesOverride = 10_000_000L
        val outcome = repo.backupToLocalTrashAndCreateDeleteIntent(listOf(item), moveToTrash = true)
        assertFalse(outcome is DeleteRequestOutcome.Failed)

        val storedEntities = trashDao.getAllTrashed().first()
        assertEquals(1, storedEntities.size)
        val storedEntity = storedEntities.single()
        val storedFile = File(storedEntity.trashFilePath)
        assertTrue(storedFile.exists())
        assertFalse("Disk file name must not leak original name", storedFile.name.contains("private_trash_src"))

        val storedBytes = storedFile.readBytes()
        assertEquals("NZLT", String(storedBytes.copyOf(4), Charsets.US_ASCII))
        assertFalse(
            "Trash file must NOT contain readable JPEG signature or plaintext",
            String(storedBytes, Charsets.ISO_8859_1).contains("TOP_SECRET_TRASH_IMAGE_PAYLOAD")
        )

        // Decrypt stream reproduces original plaintext identically
        val baos = ByteArrayOutputStream()
        TrashCryptoEnvelope.decryptFileToStream(storedFile, baos)
        assertArrayEquals(plaintext, baos.toByteArray())

        // Permanently delete now wipes file from disk and removes Room row
        repo.permanentlyRemoveTrashItem(storedEntity)
        assertFalse(storedFile.exists())
        assertTrue(trashDao.getAllTrashed().first().isEmpty())
        srcFile.delete()
    }

    @Test
    fun `purgeExpiredTrash deletes entries older than 30 days and WorkManager scheduler enqueues job`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val trashDir = File(app.filesDir, "nizhal_trash").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val trashDao = MemoryRecentlyDeletedDao()
        val repo = buildRepo(app, trashDao)
        val nowMs = 2_000_000_000_000L

        val expiredFile = File(trashDir, "expired.nzlt").apply {
            TrashCryptoEnvelope.encryptStreamToFile(byteArrayOf(1, 2, 3, 4).inputStream(), this)
            setLastModified(nowMs - TimeUnit.DAYS.toMillis(35))
        }
        val recentFile = File(trashDir, "recent.nzlt").apply {
            TrashCryptoEnvelope.encryptStreamToFile(byteArrayOf(5, 6, 7, 8).inputStream(), this)
            setLastModified(nowMs - TimeUnit.DAYS.toMillis(5))
        }

        trashDao.insert(
            RecentlyDeletedEntity(
                displayName = "old.jpg",
                originalPath = "/sdcard/old.jpg",
                trashFilePath = expiredFile.absolutePath,
                mimeType = "image/jpeg",
                sizeBytes = 4L,
                isVideo = false,
                deletedAt = nowMs - TimeUnit.DAYS.toMillis(31)
            )
        )
        trashDao.insert(
            RecentlyDeletedEntity(
                displayName = "fresh.jpg",
                originalPath = "/sdcard/fresh.jpg",
                trashFilePath = recentFile.absolutePath,
                mimeType = "image/jpeg",
                sizeBytes = 4L,
                isVideo = false,
                deletedAt = nowMs - TimeUnit.DAYS.toMillis(5)
            )
        )

        val purged = repo.purgeExpiredTrash(nowMs = nowMs, maxAgeDays = 30)
        assertEquals(1, purged)
        assertFalse("31-day-old file must be purged", expiredFile.exists())
        assertTrue("5-day-old file must remain", recentFile.exists())
        assertEquals(listOf("fresh.jpg"), trashDao.getAllTrashed().first().map { it.displayName })

        // Verify WorkManager periodic purge job schedules cleanly
        runCatching {
            WorkManager.initialize(
                app,
                Configuration.Builder()
                    .setExecutor(Executors.newSingleThreadExecutor())
                    .build()
            )
        }
        TrashPurgeScheduler.enqueuePeriodicPurge(app)
        val infos = WorkManager.getInstance(app)
            .getWorkInfosForUniqueWork(TrashPurgeScheduler.TRASH_PURGE_WORK_NAME)
            .get(5, TimeUnit.SECONDS)
        assertEquals(1, infos.size)
        assertTrue(infos.first().state == WorkInfo.State.ENQUEUED || infos.first().state == WorkInfo.State.RUNNING)

        TrashCryptoEnvelope.secureDeleteFile(recentFile)
    }

    @Test
    fun `chunked nzlt v2 streams multi-megabyte payloads and rejects tampering without corrupting originals`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val trashDir = File(app.filesDir, "nizhal_trash").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        // 2.6 MiB payload spans 3 distinct 1 MiB chunks in NZLT v2
        val payloadSize = 2_650_000
        val payload = ByteArray(payloadSize) { idx -> ((idx * 31 + 7) and 0xFF).toByte() }
        val encFile = File(trashDir, "multi_chunk.nzlt")

        val plainWritten = TrashCryptoEnvelope.encryptStreamToFile(payload.inputStream(), encFile)
        assertEquals(payloadSize.toLong(), plainWritten)
        assertTrue(encFile.length() > payloadSize.toLong())

        val restoredOut = ByteArrayOutputStream()
        TrashCryptoEnvelope.decryptFileToStream(encFile, restoredOut)
        assertArrayEquals(payload, restoredOut.toByteArray())

        // Flip a byte in the middle chunk and ensure GCM rejects tampering
        val bytes = encFile.readBytes()
        val midOffset = bytes.size / 2
        bytes[midOffset] = (bytes[midOffset].toInt() xor 0x5A).toByte()
        encFile.writeBytes(bytes)

        val tamperedFailed = runCatching {
            TrashCryptoEnvelope.decryptFileToStream(encFile, ByteArrayOutputStream())
        }.isFailure
        assertTrue("Tampered NZLT v2 chunk must fail authentication", tamperedFailed)
        TrashCryptoEnvelope.secureDeleteFile(encFile)
    }

    @Test
    fun `failed trash encryption cleans up temp files and preserves original`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val trashDir = File(app.filesDir, "nizhal_trash").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val trashDao = MemoryRecentlyDeletedDao()
        val repo = buildRepo(app, trashDao)

        val missingSrc = File(app.cacheDir, "does_not_exist_large.mkv")
        val item = MediaItem(
            id = 909L,
            uri = Uri.fromFile(missingSrc),
            name = "missing_large.mkv",
            path = missingSrc.absolutePath,
            mimeType = "video/x-matroska",
            dateAdded = 1700000000L,
            dateModified = 1700000000L,
            dateTaken = 1700000000000L,
            size = 50_000_000L,
            width = 1920,
            height = 816
        )

        val outcome = repo.backupToLocalTrashAndCreateDeleteIntent(listOf(item), moveToTrash = true)
        assertTrue("Missing/unreadable source must fail cleanly", outcome is DeleteRequestOutcome.Failed)
        assertTrue("No partial or .tmp files may remain in trashDir", trashDir.listFiles().isNullOrEmpty())
        assertTrue(trashDao.getAllTrashed().first().isEmpty())
    }

    @Test
    fun `dynamic trash quota scales for multi-gb movies and separates quota vs free-space errors`(): Unit = runBlocking {
        val gib = 1_073_741_824L
        assertEquals(gib, TrashCryptoEnvelope.computeTrashQuotaBytes(0L))
        assertEquals(gib, TrashCryptoEnvelope.computeTrashQuotaBytes(2L * gib))
        assertEquals(8L * gib, TrashCryptoEnvelope.computeTrashQuotaBytes(32L * gib))
        assertEquals(16L * gib, TrashCryptoEnvelope.computeTrashQuotaBytes(64L * gib))
        assertEquals(16L * gib, TrashCryptoEnvelope.computeTrashQuotaBytes(256L * gib))
        assertEquals(512L, TrashCryptoEnvelope.computeTrashQuotaBytes(128L * gib, overrideBytes = 512L))
        assertEquals(
            TrashCryptoEnvelope.MIN_TRASH_FREE_BUFFER_BYTES,
            TrashCryptoEnvelope.computeRequiredFreeBufferBytes(10_000_000L)
        )
        assertEquals(
            TrashCryptoEnvelope.LARGE_TRASH_FREE_BUFFER_BYTES,
            TrashCryptoEnvelope.computeRequiredFreeBufferBytes(100_000_000L)
        )

        val app = ApplicationProvider.getApplicationContext<Application>()
        val trashDao = MemoryRecentlyDeletedDao()
        val repo = buildRepo(app, trashDao)
        val movie = MediaItem(
            id = 777L,
            uri = Uri.parse("file:///nonexistent_movie.mkv"),
            name = "movie_1080p.mkv",
            path = "/nonexistent_movie.mkv",
            mimeType = "video/x-matroska",
            dateAdded = 1700000000L,
            dateModified = 1700000000L,
            dateTaken = 1700000000000L,
            size = 2_500_000_000L,
            width = 1920,
            height = 1080
        )

        repo.trashQuotaBytesOverride = 1_000_000_000L
        repo.availableTrashStorageProvider = { 50_000_000_000L }
        val quotaFail = repo.backupToLocalTrashAndCreateDeleteIntent(listOf(movie), moveToTrash = true)
            as DeleteRequestOutcome.Failed
        val quotaMsg = (quotaFail.error as com.nizhal.gallery.core.common.UiText.StringResource).resId
        assertEquals(com.nizhal.gallery.core.media.R.string.repo_trash_quota_exceeded_detail, quotaMsg)

        repo.trashQuotaBytesOverride = 16L * gib
        repo.availableTrashStorageProvider = { 1_000_000_000L }
        val spaceFail = repo.backupToLocalTrashAndCreateDeleteIntent(listOf(movie), moveToTrash = true)
            as DeleteRequestOutcome.Failed
        val spaceMsg = (spaceFail.error as com.nizhal.gallery.core.common.UiText.StringResource).resId
        assertEquals(com.nizhal.gallery.core.media.R.string.repo_trash_free_space_exceeded, spaceMsg)
    }

    @Test
    fun `video trash thumbnail sidecar avoids full video decrypt and is cleaned up on delete and purge`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val trashDir = File(app.filesDir, "nizhal_trash").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val trashDao = MemoryRecentlyDeletedDao()
        val repo = buildRepo(app, trashDao)
        val nowMs = 2_000_000_000_000L

        val largeVideo = File(trashDir, "large_movie.nzlt").apply {
            TrashCryptoEnvelope.encryptStreamToFile(byteArrayOf(10, 20, 30).inputStream(), this)
            setLastModified(nowMs - TimeUnit.DAYS.toMillis(2))
        }
        val sidecar = TrashCryptoEnvelope.sidecarThumbFileFor(largeVideo).apply {
            TrashCryptoEnvelope.encryptStreamToFile(byteArrayOf(1, 2, 3, 4, 5).inputStream(), this)
            setLastModified(nowMs - TimeUnit.DAYS.toMillis(2))
        }
        val largeEntity = RecentlyDeletedEntity(
            displayName = "large_movie.mkv",
            originalPath = "/sdcard/large_movie.mkv",
            trashFilePath = largeVideo.absolutePath,
            mimeType = "video/x-matroska",
            sizeBytes = 2_500_000_000L,
            isVideo = true,
            deletedAt = nowMs - TimeUnit.DAYS.toMillis(2)
        )
        val rowId = trashDao.insert(largeEntity)
        val stored = largeEntity.copy(id = rowId)

        // Sidecar decrypt feeds through JPEG decode/scale path (Robolectric synthesizes a Bitmap and compresses JPEG)
        val loaded = repo.decryptTrashThumbnailBytes(stored, maxDim = 256)
        assertTrue("Expected thumbnail bytes from encrypted sidecar", loaded != null && loaded.isNotEmpty())
        assertEquals(0xFF.toByte(), loaded!![0])
        assertEquals(0xD8.toByte(), loaded[1])

        // Active sidecar survives purgeExpiredTrash
        val purgedActive = repo.purgeExpiredTrash(nowMs = nowMs, maxAgeDays = 30)
        assertEquals(0, purgedActive)
        assertTrue(sidecar.exists())

        // Without sidecar, large >64 MiB video must NOT trigger full decryption
        TrashCryptoEnvelope.secureDeleteFile(sidecar)
        assertEquals(null, repo.decryptTrashThumbnailBytes(stored, maxDim = 256))

        // Low-space preview guard fails cleanly before touching disk
        repo.availableTrashStorageProvider = { 1_000_000L }
        val previewOut = File(app.cacheDir, "tmp_large_preview.mkv")
        val previewResult = repo.decryptTrashToTempFile(stored, previewOut)
        assertTrue(previewResult.isFailure)
        assertFalse(previewOut.exists())

        // Recreate sidecar and ensure permanentlyRemoveTrashItem deletes both files
        TrashCryptoEnvelope.encryptStreamToFile(byteArrayOf(9, 8, 7).inputStream(), sidecar)
        repo.permanentlyRemoveTrashItem(stored)
        assertFalse(largeVideo.exists())
        assertFalse(sidecar.exists())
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
}
