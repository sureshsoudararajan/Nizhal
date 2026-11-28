package com.nizhal.gallery.core.security

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
class VaultCacheCleanupTest {

    private class FakeVaultDao : VaultMediaDao {
        private val list = mutableListOf<VaultMediaEntity>()
        private val flow = MutableStateFlow<List<VaultMediaEntity>>(emptyList())
        private var nextId = 1L

        override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = flow

        override suspend fun getById(id: Long): VaultMediaEntity? = list.find { it.id == id }

        override suspend fun insert(item: VaultMediaEntity): Long {
            val id = nextId++
            val stored = item.copy(id = id)
            list.add(stored)
            flow.value = list.toList()
            return id
        }

        override suspend fun deleteById(id: Long) {
            list.removeAll { it.id == id }
            flow.value = list.toList()
        }
    }

    private fun testAesKey(): SecretKey =
        SecretKeySpec(ByteArray(32) { (it + 11).toByte() }, "AES")

    private fun sampleJpegBytes(): ByteArray {
        val bmp = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(0xFF336699.toInt())
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        bmp.recycle()
        return out.toByteArray()
    }

    @Test
    fun `encrypt and memory thumbnail decryption leave zero plaintext files in vault_thumb`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        VaultManager.wipePreviewCaches(context)
        val previewDir = File(context.cacheDir, "vault_preview")
        val thumbDir = File(context.cacheDir, "vault_thumb")

        val plainBytes = sampleJpegBytes()
        val srcFile = File(context.cacheDir, "thumb_src_test.jpg").apply { writeBytes(plainBytes) }

        val vaultManager = VaultManager(context, FakeVaultDao(), testAesKey())
        val entity = vaultManager.encryptAndStore(
            sourceUri = Uri.fromFile(srcFile),
            originalMediaId = 501L,
            originalPath = srcFile.absolutePath,
            displayName = "thumb_src_test.jpg",
            mimeType = "image/jpeg",
            sizeBytes = plainBytes.size.toLong(),
            isVideo = false
        ).getOrThrow()

        assertTrue("vault_thumb must remain empty after encryptAndStore", thumbDir.listFiles().isNullOrEmpty())

        val thumbBytes = vaultManager.decryptThumbnailBytes(entity).getOrThrow()
        assertTrue(thumbBytes.isNotEmpty())
        assertTrue("vault_thumb must remain empty after decryptThumbnailBytes", thumbDir.listFiles().isNullOrEmpty())
        assertTrue("vault_preview must remain empty after decryptThumbnailBytes", previewDir.listFiles().isNullOrEmpty())

        // Legacy fallback without .thumb sidecar also leaves both preview dirs clean
        File(context.filesDir, "nizhal_vault/${entity.encryptedFileName}.thumb").delete()
        val legacyThumbBytes = vaultManager.decryptThumbnailBytes(entity).getOrThrow()
        assertTrue(legacyThumbBytes.isNotEmpty())
        assertTrue(thumbDir.listFiles().isNullOrEmpty())
        assertTrue(previewDir.listFiles().isNullOrEmpty())

        vaultManager.deleteVaultItem(entity.id)
        srcFile.delete()
    }

    @Test
    fun `lockVault lockApp and timeout expiry wipe both vault_preview and vault_thumb`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val previewDir = File(context.cacheDir, "vault_preview").apply { mkdirs() }
        val thumbDir = File(context.cacheDir, "vault_thumb").apply { mkdirs() }
        val prefs = context.getSharedPreferences("lock_cleanup_test_prefs", Context.MODE_PRIVATE).apply {
            edit().clear().commit()
        }

        val plainBytes = sampleJpegBytes()
        val srcFile = File(context.cacheDir, "lock_wipe_src.jpg").apply { writeBytes(plainBytes) }
        val vaultManager = VaultManager(context, FakeVaultDao(), testAesKey())
        val stored = vaultManager.encryptAndStore(
            sourceUri = Uri.fromFile(srcFile),
            originalMediaId = 502L,
            originalPath = srcFile.absolutePath,
            displayName = "lock_wipe_src.jpg",
            mimeType = "image/jpeg",
            sizeBytes = plainBytes.size.toLong(),
            isVideo = false
        ).getOrThrow()

        val previewFile = vaultManager.decryptToPreviewFile(stored).getOrThrow()
        assertArrayEquals(plainBytes, previewFile.readBytes())
        assertTrue(!previewDir.listFiles().isNullOrEmpty())
        val staleThumb = File(thumbDir, "stale_thumb.jpg").apply { writeText("stale") }
        assertTrue(staleThumb.exists())

        val lockManager = AppLockManager(context, prefs)
        lockManager.setPin("1234")
        assertTrue(lockManager.verifyPin("1234", LockTarget.VAULT))

        lockManager.lockVault()
        assertEquals(false, lockManager.isVaultUnlocked.value)
        assertTrue("vault_preview must be empty after lockVault()", previewDir.listFiles().isNullOrEmpty())
        assertTrue("vault_thumb must be empty after lockVault()", thumbDir.listFiles().isNullOrEmpty())

        // Recreate decrypted files and verify lockApp() also wipes both directories
        File(previewDir, "leftover.jpg").writeText("secret")
        File(thumbDir, "leftover_thumb.jpg").writeText("secret")
        assertTrue(lockManager.verifyPin("1234", LockTarget.VAULT))
        lockManager.lockApp()
        assertEquals(false, lockManager.isVaultUnlocked.value)
        assertTrue("vault_preview must be empty after lockApp()", previewDir.listFiles().isNullOrEmpty())
        assertTrue("vault_thumb must be empty after lockApp()", thumbDir.listFiles().isNullOrEmpty())

        // Recreate decrypted files and verify enforceVaultTimeoutIfExpired wipes both directories
        assertTrue(lockManager.verifyPin("1234", LockTarget.VAULT))
        File(previewDir, "timeout.jpg").writeText("secret")
        File(thumbDir, "timeout_thumb.jpg").writeText("secret")
        lockManager.onAppBackgrounded(autoLockSeconds = 0)
        assertEquals(false, lockManager.isVaultUnlocked.value)
        assertTrue(previewDir.listFiles().isNullOrEmpty())
        assertTrue(thumbDir.listFiles().isNullOrEmpty())

        vaultManager.deleteVaultItem(stored.id)
        srcFile.delete()
    }
}
