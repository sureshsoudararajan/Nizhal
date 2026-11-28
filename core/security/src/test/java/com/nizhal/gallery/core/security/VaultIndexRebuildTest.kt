package com.nizhal.gallery.core.security

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.database.NizhalDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
class VaultIndexRebuildTest {

    private fun testKey(): SecretKey =
        SecretKeySpec(ByteArray(32) { (it * 3 + 7).toByte() }, "AES")

    @Test
    fun `deleting room database and calling rebuildVaultIndex restores vault items with names types and sizes`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        VaultManager.wipePreviewCaches(context)
        val dbName = "rebuild_vault_recovery_test.db"
        context.deleteDatabase(dbName)

        val photoBytes = ByteArray(1536) { (it % 251).toByte() }
        val videoBytes = ByteArray(4096) { ((it * 5) % 241).toByte() }
        val photoSrc = File(context.cacheDir, "secret_beach.jpg").apply { writeBytes(photoBytes) }
        val videoSrc = File(context.cacheDir, "secret_clip.mp4").apply { writeBytes(videoBytes) }

        val initialDb = Room.databaseBuilder(context, NizhalDatabase::class.java, dbName)
            .addMigrations(*NizhalDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val initialVault = VaultManager(context, initialDb.vaultMediaDao(), testKey())

        val storedPhoto = initialVault.encryptAndStore(
            sourceUri = Uri.fromFile(photoSrc),
            originalMediaId = 101L,
            originalPath = "/storage/emulated/0/DCIM/secret_beach.jpg",
            displayName = "secret_beach.jpg",
            mimeType = "image/jpeg",
            sizeBytes = photoBytes.size.toLong(),
            isVideo = false
        ).getOrThrow()

        val storedVideo = initialVault.encryptAndStore(
            sourceUri = Uri.fromFile(videoSrc),
            originalMediaId = 102L,
            originalPath = "/storage/emulated/0/Movies/secret_clip.mp4",
            displayName = "secret_clip.mp4",
            mimeType = "video/mp4",
            sizeBytes = videoBytes.size.toLong(),
            isVideo = true
        ).getOrThrow()

        assertEquals(2, initialDb.vaultMediaDao().getAllVaultMedia().first().size)
        initialDb.close()

        // Completely destroy Room DB files on disk
        assertTrue(context.deleteDatabase(dbName))

        val freshDb = Room.databaseBuilder(context, NizhalDatabase::class.java, dbName)
            .addMigrations(*NizhalDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(0, freshDb.vaultMediaDao().getAllVaultMedia().first().size)
            val recoveryVault = VaultManager(context, freshDb.vaultMediaDao(), testKey())

            val summary = recoveryVault.rebuildVaultIndex().getOrThrow()
            assertEquals(2, summary.scannedArchives)
            assertEquals(2, summary.restoredCount)
            assertEquals(0, summary.alreadyIndexedCount)

            val restoredItems = freshDb.vaultMediaDao().getAllVaultMedia().first()
            assertEquals(2, restoredItems.size)

            val recoveredPhoto = restoredItems.first { it.encryptedFileName == storedPhoto.encryptedFileName }
            assertEquals("secret_beach.jpg", recoveredPhoto.displayName)
            assertEquals("/storage/emulated/0/DCIM/secret_beach.jpg", recoveredPhoto.originalPath)
            assertEquals("image/jpeg", recoveredPhoto.mimeType)
            assertEquals(false, recoveredPhoto.isVideo)
            assertEquals(photoBytes.size.toLong(), recoveredPhoto.sizeBytes)

            val recoveredVideo = restoredItems.first { it.encryptedFileName == storedVideo.encryptedFileName }
            assertEquals("secret_clip.mp4", recoveredVideo.displayName)
            assertEquals("/storage/emulated/0/Movies/secret_clip.mp4", recoveredVideo.originalPath)
            assertEquals("video/mp4", recoveredVideo.mimeType)
            assertEquals(true, recoveredVideo.isVideo)
            assertEquals(videoBytes.size.toLong(), recoveredVideo.sizeBytes)

            assertArrayEquals(photoBytes, recoveryVault.decryptToPreviewFile(recoveredPhoto).getOrThrow().readBytes())
            assertArrayEquals(videoBytes, recoveryVault.decryptToPreviewFile(recoveredVideo).getOrThrow().readBytes())

            // Running rebuild a second time is idempotent
            val secondSummary = recoveryVault.rebuildVaultIndex().getOrThrow()
            assertEquals(0, secondSummary.restoredCount)
            assertEquals(2, secondSummary.alreadyIndexedCount)

            recoveryVault.deleteVaultItem(recoveredPhoto.id)
            recoveryVault.deleteVaultItem(recoveredVideo.id)
        } finally {
            freshDb.close()
            context.deleteDatabase(dbName)
            photoSrc.delete()
            videoSrc.delete()
            VaultManager.wipePreviewCaches(context)
        }
    }
}
