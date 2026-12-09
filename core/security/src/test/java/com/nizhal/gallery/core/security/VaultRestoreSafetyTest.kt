package com.nizhal.gallery.core.security

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import java.io.File
import java.io.RandomAccessFile
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VaultRestoreSafetyTest {

    private class MemoryVaultDao : VaultMediaDao {
        private val items = mutableListOf<VaultMediaEntity>()
        private val flow = MutableStateFlow<List<VaultMediaEntity>>(emptyList())
        private var nextId = 1L

        override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = flow
        override suspend fun getById(id: Long): VaultMediaEntity? = items.find { it.id == id }
        override suspend fun insert(item: VaultMediaEntity): Long {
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
    }

    private class FakeMediaStoreProvider(private val storageRoot: File) : ContentProvider() {
        data class Entry(
            val uri: Uri,
            val file: File,
            val displayName: String,
            val relativePath: String,
            var isPending: Int,
            var dateTaken: Long = 0L,
            var dateModified: Long = 0L,
            var dateAdded: Long = 0L
        )

        val entries = linkedMapOf<Uri, Entry>()
        var nextId = 1L
        var corruptNextReadBack = false
        var insertCount = 0
        var deleteCount = 0

        override fun onCreate(): Boolean = true

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            insertCount++
            val id = nextId++
            val itemUri = Uri.withAppendedPath(uri, id.toString())
            val name = values?.getAsString(MediaStore.MediaColumns.DISPLAY_NAME) ?: "item_$id"
            val rel = values?.getAsString(MediaStore.MediaColumns.RELATIVE_PATH) ?: "Pictures"
            val pending = values?.getAsInteger(MediaStore.MediaColumns.IS_PENDING) ?: 0
            val outFile = File(storageRoot, "${id}_$name").apply { parentFile?.mkdirs() }
            entries[itemUri] = Entry(
                uri = itemUri,
                file = outFile,
                displayName = name,
                relativePath = rel,
                isPending = pending,
                dateTaken = values?.getAsLong(MediaStore.MediaColumns.DATE_TAKEN) ?: 0L,
                dateModified = values?.getAsLong(MediaStore.MediaColumns.DATE_MODIFIED) ?: 0L,
                dateAdded = values?.getAsLong(MediaStore.MediaColumns.DATE_ADDED) ?: 0L
            )
            return itemUri
        }

        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
            val e = entries[uri] ?: return 0
            values?.getAsInteger(MediaStore.MediaColumns.IS_PENDING)?.let { e.isPending = it }
            values?.getAsLong(MediaStore.MediaColumns.DATE_TAKEN)?.let { e.dateTaken = it }
            values?.getAsLong(MediaStore.MediaColumns.DATE_MODIFIED)?.let { e.dateModified = it }
            values?.getAsLong(MediaStore.MediaColumns.DATE_ADDED)?.let { e.dateAdded = it }
            return 1
        }

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            deleteCount++
            val removed = entries.remove(uri) ?: return 0
            removed.file.delete()
            return 1
        }

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val cursor = MatrixCursor(arrayOf(MediaStore.MediaColumns._ID))
            val wantedName = selectionArgs?.getOrNull(0)
            val wantedRelSlash = selectionArgs?.getOrNull(1)
            val wantedRel = selectionArgs?.getOrNull(2)
            for ((u, entry) in entries) {
                val relMatch = wantedRel == null || entry.relativePath == wantedRel || entry.relativePath == wantedRelSlash
                if ((wantedName == null || entry.displayName == wantedName) && relMatch) {
                    cursor.addRow(arrayOf(u.lastPathSegment?.toLongOrNull() ?: 1L))
                }
            }
            return cursor
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val entry = entries[uri] ?: error("Missing entry for $uri")
            return if (mode.contains("w")) {
                ParcelFileDescriptor.open(
                    entry.file,
                    ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_WRITE_ONLY
                )
            } else {
                if (corruptNextReadBack) {
                    corruptNextReadBack = false
                    val badFile = File(storageRoot, "corrupt_readback.tmp").apply { writeText("corrupt") }
                    return ParcelFileDescriptor.open(badFile, ParcelFileDescriptor.MODE_READ_ONLY)
                }
                ParcelFileDescriptor.open(entry.file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }

        override fun getType(uri: Uri): String? = null
    }

    private fun testKey(): SecretKey = SecretKeySpec(ByteArray(32) { (it + 77).toByte() }, "AES")

    @Test
    fun `restore from corrupted archive leaves zero MediaStore rows and retains vault item`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vaultDir = File(app.filesDir, "nizhal_vault").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val fakeStoreRoot = File(app.cacheDir, "fake_mediastore").apply {
            deleteRecursively()
            mkdirs()
        }
        val provider = FakeMediaStoreProvider(fakeStoreRoot).apply {
            attachInfo(app, ProviderInfo().apply { authority = MediaStore.AUTHORITY })
        }
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)

        val plain = ByteArray(8192) { (it % 211).toByte() }
        val src = File(app.cacheDir, "restore_corrupt_src.jpg").apply { writeBytes(plain) }
        val dao = MemoryVaultDao()
        val vault = VaultManager(app, dao, testKey())
        val stored = vault.encryptAndStore(
            sourceUri = Uri.fromFile(src),
            originalMediaId = 1L,
            originalPath = src.absolutePath,
            displayName = "restore_corrupt_src.jpg",
            mimeType = "image/jpeg",
            sizeBytes = plain.size.toLong(),
            isVideo = false
        ).getOrThrow()

        // Flip a ciphertext byte inside the archived .nzl file after storage
        val archive = File(vaultDir, stored.encryptedFileName)
        RandomAccessFile(archive, "rw").use { raf ->
            val pos = (raf.length() - 80L).coerceAtLeast(10L)
            raf.seek(pos)
            val b = raf.readByte().toInt()
            raf.seek(pos)
            raf.writeByte(b xor 0xFF)
        }

        val outcome = vault.exportBackToGallery(stored)
        assertTrue("Corrupt archive restore must fail", outcome.isFailure)
        assertEquals("No MediaStore insert must occur on failed authentication", 0, provider.insertCount)
        assertTrue(provider.entries.isEmpty())
        assertTrue("Vault archive must be retained", archive.exists())
        assertEquals(1, dao.getAllVaultMedia().first().size)

        VaultManager.wipePreviewCaches(app)
        src.delete()
        vault.deleteVaultItem(stored.id)
    }

    @Test
    fun `restore deletes pending MediaStore row on verification failure and handles name collisions`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        File(app.filesDir, "nizhal_vault").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val fakeStoreRoot = File(app.cacheDir, "fake_mediastore_verify").apply {
            deleteRecursively()
            mkdirs()
        }
        val provider = FakeMediaStoreProvider(fakeStoreRoot).apply {
            attachInfo(app, ProviderInfo().apply { authority = MediaStore.AUTHORITY })
        }
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)

        val plain1 = ByteArray(4096) { (it % 157).toByte() }
        val plain2 = ByteArray(5120) { (it % 179).toByte() }
        val src1 = File(app.cacheDir, "holiday.jpg").apply { writeBytes(plain1) }
        val src2 = File(app.cacheDir, "holiday2.jpg").apply { writeBytes(plain2) }

        val dao = MemoryVaultDao()
        val vault = VaultManager(app, dao, testKey())
        val originalTimestampMs = 1_700_123_456_000L
        val item1 = vault.encryptAndStore(
            sourceUri = Uri.fromFile(src1),
            originalMediaId = 10L,
            originalPath = "/storage/emulated/0/DCIM/Camera/holiday.jpg",
            displayName = "holiday.jpg",
            mimeType = "image/jpeg",
            sizeBytes = plain1.size.toLong(),
            isVideo = false,
            originalTimestampMs = originalTimestampMs
        ).getOrThrow()
        val item2 = vault.encryptAndStore(
            sourceUri = Uri.fromFile(src2),
            originalMediaId = 11L,
            originalPath = "/storage/emulated/0/DCIM/Camera/holiday.jpg",
            displayName = "holiday.jpg",
            mimeType = "image/jpeg",
            sizeBytes = plain2.size.toLong(),
            isVideo = false,
            originalTimestampMs = originalTimestampMs
        ).getOrThrow()

        // First attempt triggers verification readback mismatch -> outUri must be deleted and item1 kept
        provider.corruptNextReadBack = true
        val failedRestore = vault.exportBackToGallery(item1)
        assertTrue(failedRestore.isFailure)
        assertEquals(1, provider.deleteCount)
        assertTrue("Pending/bad MediaStore entry must be deleted", provider.entries.isEmpty())
        assertTrue("Vault item1 must still exist after failed verification", dao.getById(item1.id) != null)

        // Retry item1 succeeds cleanly in its original directory ("DCIM/Camera") with preserved timestamps
        val uri1 = vault.exportBackToGallery(item1).getOrThrow()
        val restoredEntry1 = provider.entries[uri1]!!
        assertEquals("holiday.jpg", restoredEntry1.displayName)
        assertEquals("DCIM/Camera", restoredEntry1.relativePath)
        assertEquals(originalTimestampMs, restoredEntry1.dateTaken)
        assertEquals(originalTimestampMs / 1000L, restoredEntry1.dateModified)
        assertEquals(originalTimestampMs / 1000L, restoredEntry1.dateAdded)
        assertEquals(0, restoredEntry1.isPending)
        assertArrayEquals(plain1, restoredEntry1.file.readBytes())
        assertFalse("Vault item1 deleted after verified restore", File(app.filesDir, "nizhal_vault/${item1.encryptedFileName}").exists())

        // Restoring item2 with colliding displayName in DCIM/Camera resolves to "holiday (1).jpg"
        val uri2 = vault.exportBackToGallery(item2).getOrThrow()
        assertEquals("holiday (1).jpg", provider.entries[uri2]?.displayName)
        assertEquals("DCIM/Camera", provider.entries[uri2]?.relativePath)
        assertArrayEquals(plain2, provider.entries[uri2]?.file?.readBytes())
        assertTrue(dao.getAllVaultMedia().first().isEmpty())

        VaultManager.wipePreviewCaches(app)
        src1.delete()
        src2.delete()
    }
}
