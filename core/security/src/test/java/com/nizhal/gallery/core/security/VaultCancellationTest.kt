package com.nizhal.gallery.core.security

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.suspendRunCatching
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import java.io.File
import javax.crypto.KeyGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VaultCancellationTest {

    @Test
    fun `suspendRunCatching rethrows CancellationException`(): Unit = runBlocking {
        var threwCancellation = false
        try {
            suspendRunCatching {
                throw CancellationException("coroutine cancelled")
            }
        } catch (_: CancellationException) {
            threwCancellation = true
        }
        assertTrue("suspendRunCatching must propagate CancellationException", threwCancellation)
    }

    @Test
    fun `cancelling coroutine during encryptAndStore propagates CancellationException and cleans temp and partial files`(): Unit =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val vaultDir = File(context.filesDir, "nizhal_vault").apply {
                mkdirs()
                listFiles()?.forEach { it.delete() }
            }
            val insertedItems = mutableListOf<VaultMediaEntity>()
            val dao = object : VaultMediaDao {
                private val flow = MutableStateFlow<List<VaultMediaEntity>>(emptyList())
                override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = flow
                override suspend fun getById(id: Long): VaultMediaEntity? = insertedItems.find { it.id == id }
                override suspend fun insert(item: VaultMediaEntity): Long {
                    val stored = item.copy(id = 1L)
                    insertedItems.add(stored)
                    flow.value = insertedItems.toList()
                    return stored.id
                }
                override suspend fun deleteById(id: Long) {}
            }

            val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            val vault = VaultManager(context, dao, key)
            val plain = ByteArray(16_384) { (it % 199).toByte() }
            val srcFile = File(context.cacheDir, "cancel_src.jpg").apply { writeBytes(plain) }

            val reachedMidEncrypt = CompletableDeferred<Unit>()
            val cancelCompleted = CompletableDeferred<Unit>()
            vault.midEncryptTestHook = {
                reachedMidEncrypt.complete(Unit)
                runBlocking { cancelCompleted.await() }
            }

            var resultReturned = false
            val encryptJob = launch(Dispatchers.Default) {
                vault.encryptAndStore(
                    sourceUri = Uri.fromFile(srcFile),
                    originalMediaId = 88L,
                    originalPath = srcFile.absolutePath,
                    displayName = "cancel_src.jpg",
                    mimeType = "image/jpeg",
                    sizeBytes = plain.size.toLong(),
                    isVideo = false
                )
                resultReturned = true
            }

            reachedMidEncrypt.await()
            encryptJob.cancel(CancellationException("User cancelled vault import"))
            cancelCompleted.complete(Unit)
            encryptJob.join()

            assertTrue("Encryption job must be cancelled cleanly", encryptJob.isCancelled)
            assertFalse("encryptAndStore must not swallow cancellation into Result return", resultReturned)
            assertTrue("DAO must have zero rows after cancellation", dao.getAllVaultMedia().first().isEmpty())
            assertTrue(
                "Vault directory must contain zero .tmp/.nzl/.thumb/.meta files after cancellation",
                vaultDir.listFiles().orEmpty().isEmpty()
            )
            srcFile.delete()
        }
}
