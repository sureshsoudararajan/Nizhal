package com.nizhal.gallery.core.security

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.RandomAccessFile
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
class VaultWriteVerificationTest {

    private class MemoryVaultDao : VaultMediaDao {
        private val items = mutableListOf<VaultMediaEntity>()
        private val flow = MutableStateFlow<List<VaultMediaEntity>>(emptyList())
        private var nextId = 1L

        override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = flow
        override suspend fun getById(id: Long): VaultMediaEntity? = items.find { it.id == id }
        override suspend fun insert(item: VaultMediaEntity): Long {
            val id = nextId++
            items.add(item.copy(id = id))
            flow.value = items.toList()
            return id
        }
        override suspend fun deleteById(id: Long) {
            items.removeAll { it.id == id }
            flow.value = items.toList()
        }
    }

    private fun testKey(): SecretKey = SecretKeySpec(ByteArray(32) { (it * 7 + 3).toByte() }, "AES")

    @Test
    fun `bit flip in written photo archive fails verification deletes bad archive and keeps source`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vaultDir = File(context.filesDir, "nizhal_vault").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val plain = ByteArray(2048) { (it % 173).toByte() }
        val srcFile = File(context.cacheDir, "verify_photo_src.jpg").apply { writeBytes(plain) }
        val dao = MemoryVaultDao()
        val vault = VaultManager(context, dao, testKey()).apply {
            postWriteTestHook = { archive ->
                RandomAccessFile(archive, "rw").use { raf ->
                    val pos = (raf.length() - 10L).coerceAtLeast(0L)
                    raf.seek(pos)
                    val b = raf.readByte().toInt()
                    raf.seek(pos)
                    raf.writeByte(b xor 0xFF)
                }
            }
        }

        val result = vault.encryptAndStore(
            sourceUri = Uri.fromFile(srcFile),
            originalMediaId = 10L,
            originalPath = srcFile.absolutePath,
            displayName = "verify_photo_src.jpg",
            mimeType = "image/jpeg",
            sizeBytes = plain.size.toLong(),
            isVideo = false
        )

        assertTrue("Corrupted archive must fail verification", result.isFailure)
        assertTrue("Corrupt archive must be removed", vaultDir.listFiles().isNullOrEmpty())
        assertTrue("DAO must remain empty on verification failure", dao.getAllVaultMedia().first().isEmpty())
        assertArrayEquals("Original file must remain untouched", plain, srcFile.readBytes())
        srcFile.delete()
    }

    @Test
    fun `truncating written archive fails verification for photo and video`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vaultDir = File(context.filesDir, "nizhal_vault").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val plainVideo = ByteArray(100_000) { ((it * 13) % 251).toByte() }
        val videoSrc = File(context.cacheDir, "verify_video_src.mp4").apply { writeBytes(plainVideo) }
        val dao = MemoryVaultDao()
        val vault = VaultManager(context, dao, testKey()).apply {
            postWriteTestHook = { archive ->
                RandomAccessFile(archive, "rw").use { raf ->
                    raf.setLength((raf.length() - 32L).coerceAtLeast(1L))
                }
            }
        }

        val batch = vault.encryptBatchDetailed(
            listOf(
                VaultSourceDescriptor(
                    sourceUri = Uri.fromFile(videoSrc),
                    originalMediaId = 20L,
                    originalPath = videoSrc.absolutePath,
                    displayName = "verify_video_src.mp4",
                    mimeType = "video/mp4",
                    sizeBytes = plainVideo.size.toLong(),
                    isVideo = true
                )
            )
        )

        assertTrue("Truncated archive must not report success ID", batch.succeededIds.isEmpty())
        assertTrue("Failure reason must be reported", batch.failures.containsKey(20L))
        assertTrue("Corrupt archive and sidecars must be deleted", vaultDir.listFiles().isNullOrEmpty())
        assertArrayEquals(plainVideo, videoSrc.readBytes())
        videoSrc.delete()
    }

    @Test
    fun `insufficient free storage fails early without writing corrupt archive`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vaultDir = File(context.filesDir, "nizhal_vault").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val plain = ByteArray(4096) { (it % 101).toByte() }
        val srcFile = File(context.cacheDir, "low_space_src.jpg").apply { writeBytes(plain) }
        val vault = VaultManager(
            context = context,
            vaultMediaDao = MemoryVaultDao(),
            keyOverride = testKey(),
            masterKeyStore = object : VaultMasterKeyStore {
                override fun getExistingKey(alias: String): SecretKey? = null
                override fun generateKey(spec: android.security.keystore.KeyGenParameterSpec): SecretKey = testKey()
            },
            sdkIntProvider = { android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE },
            availableStorageBytesProvider = { 512L }
        )

        val result = vault.encryptAndStore(
            sourceUri = Uri.fromFile(srcFile),
            originalMediaId = 30L,
            originalPath = srcFile.absolutePath,
            displayName = "low_space_src.jpg",
            mimeType = "image/jpeg",
            sizeBytes = plain.size.toLong(),
            isVideo = false
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message?.contains("Insufficient", ignoreCase = true) == true)
        assertTrue(vaultDir.listFiles().isNullOrEmpty())
        srcFile.delete()
    }
}
