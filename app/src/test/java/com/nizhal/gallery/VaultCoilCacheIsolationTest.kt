package com.nizhal.gallery

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import com.nizhal.gallery.core.security.LockTarget
import com.nizhal.gallery.core.security.VaultManager
import com.nizhal.gallery.core.security.VaultThumbnailRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
class VaultCoilCacheIsolationTest {

    private class FakeVaultDao : VaultMediaDao {
        private val items = mutableListOf<VaultMediaEntity>()
        private val flow = MutableStateFlow<List<VaultMediaEntity>>(emptyList())
        private var nextId = 1L

        override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = flow
        override suspend fun getById(id: Long): VaultMediaEntity? = items.find { it.id == id }
        override suspend fun insert(item: VaultMediaEntity): Long {
            val stored = item.copy(id = nextId++)
            items.add(stored)
            flow.value = items.toList()
            return stored.id
        }
        override suspend fun deleteById(id: Long) {
            items.removeAll { it.id == id }
            flow.value = items.toList()
        }
    }

    @Test
    fun `vault thumbnail and preview requests never write to Coil image_cache and clear memory cache on lock`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<NizhalApplication>()
        val imageCacheDir = File(app.cacheDir, "image_cache").apply { deleteRecursively() }
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val vault = VaultManager.createForTesting(app, FakeVaultDao(), key)
        val imageLoader = app.installTestImageLoader(vault)

        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val pngBytes = ByteArrayOutputStream().use { baos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
            baos.toByteArray()
        }
        bmp.recycle()
        val srcFile = File(app.cacheDir, "vault_coil_src.png").apply { writeBytes(pngBytes) }

        app.appLockManager.warmUp()
        app.appLockManager.setPin("2580")
        assertTrue(app.appLockManager.verifyPin("2580", LockTarget.VAULT))

        val stored = vault.encryptAndStore(
            sourceUri = Uri.fromFile(srcFile),
            originalMediaId = 500L,
            originalPath = srcFile.absolutePath,
            displayName = "coil_secret.png",
            mimeType = "image/png",
            sizeBytes = pngBytes.size.toLong(),
            isVideo = false
        ).getOrThrow()

        val thumbReq = ImageRequest.Builder(app)
            .data(VaultThumbnailRequest(stored))
            .diskCachePolicy(CachePolicy.DISABLED)
            .build()
        val thumbResult = imageLoader.execute(thumbReq)
        assertTrue("Expected thumbnail load success but was $thumbResult", thumbResult is SuccessResult)

        val previewFile = vault.decryptToPreviewFile(stored).getOrThrow()
        val previewReq = ImageRequest.Builder(app)
            .data(previewFile)
            .diskCachePolicy(CachePolicy.DISABLED)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
        val previewResult = imageLoader.execute(previewReq)
        assertTrue("Expected preview load success but was $previewResult", previewResult is SuccessResult)

        assertEquals(0L, imageLoader.diskCache?.size ?: 0L)
        val nonJournalFiles = imageCacheDir.walkTopDown()
            .filter { it.isFile && it.name != "journal" && !it.name.endsWith(".tmp") }
            .toList()
        assertTrue("Expected zero vault files in Coil image_cache, found: $nonJournalFiles", nonJournalFiles.isEmpty())

        app.appLockManager.lockVault()
        for (i in 0 until 20) {
            if ((imageLoader.memoryCache?.size ?: 0) == 0) break
            delay(25L)
        }
        assertEquals(0, imageLoader.memoryCache?.size ?: 0)

        vault.deleteVaultItem(stored.id)
        app.appLockManager.clearPin()
        srcFile.delete()
    }
}
