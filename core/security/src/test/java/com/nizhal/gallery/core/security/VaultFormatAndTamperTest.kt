package com.nizhal.gallery.core.security

import android.content.Context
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
class VaultFormatAndTamperTest {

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

    private fun testKey(seed: Int = 7): SecretKey =
        SecretKeySpec(ByteArray(32) { (it * 11 + seed).toByte() }, "AES")

    private fun cleanVaultDir(context: Context): File =
        File(context.filesDir, "nizhal_vault").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }

    private fun buildEntity(name: String, plainSize: Long, isVideo: Boolean, id: Long): VaultMediaEntity =
        VaultMediaEntity(
            id = id,
            originalMediaId = id,
            originalPath = "/sdcard/Media/$name",
            encryptedFileName = name,
            displayName = name,
            mimeType = if (isVideo) "video/mp4" else "image/jpeg",
            sizeBytes = plainSize,
            isVideo = isVideo,
            dateAdded = 1_700_000_000L
        )

    @Test
    fun `nzl2 rejects every header byte flip ciphertext bit flip and truncation`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vaultDir = cleanVaultDir(context)
        VaultManager.wipePreviewCaches(context)
        val vault = VaultManager(context, MemoryVaultDao(), testKey())

        val plain = ByteArray(16_384) { (it % 239).toByte() }
        val fileName = "tamper_v2.nzl"
        val origFile = File(vaultDir, fileName)
        vault.encryptEnvelopeStreamToFile(plain.inputStream(), origFile)
        val originalBytes = origFile.readBytes()

        // Header layout: magic(4) + wrapIvLen(1) + wrapIv(N) + wrappedKeyLen(2) + wrappedKey(M) + dataIvLen(1) + dataIv(K)
        val dis = DataInputStream(ByteArrayInputStream(originalBytes))
        dis.skipBytes(4)
        val wrapIvLen = dis.readUnsignedByte()
        dis.skipBytes(wrapIvLen)
        val wrappedLen = dis.readUnsignedShort()
        dis.skipBytes(wrappedLen)
        val dataIvLen = dis.readUnsignedByte()
        val headerSize = 4 + 1 + wrapIvLen + 2 + wrappedLen + 1 + dataIvLen

        val entity = buildEntity(fileName, plain.size.toLong(), isVideo = false, id = 11L)
        assertArrayEquals(plain, vault.decryptToPreviewFile(entity).getOrThrow().readBytes())

        // Flip every byte of the NZL2 header
        for (idx in 0 until headerSize) {
            val mutated = originalBytes.copyOf()
            mutated[idx] = (mutated[idx].toInt() xor 0xFF).toByte()
            origFile.writeBytes(mutated)
            VaultManager.wipePreviewCaches(context)
            assertTrue("NZL2 header byte $idx flip must fail", vault.decryptToPreviewFile(entity).isFailure)
        }

        // Flip ciphertext payload & GCM tag bytes
        for (offset in headerSize until originalBytes.size step 1024) {
            val mutated = originalBytes.copyOf()
            mutated[offset] = (mutated[offset].toInt() xor 0x01).toByte()
            origFile.writeBytes(mutated)
            VaultManager.wipePreviewCaches(context)
            assertTrue("NZL2 ciphertext byte $offset flip must fail", vault.decryptToPreviewFile(entity).isFailure)
        }

        // Truncate payload & tag
        for (truncLen in listOf(0, 3, headerSize, originalBytes.size - 1)) {
            origFile.writeBytes(originalBytes.copyOf(truncLen))
            VaultManager.wipePreviewCaches(context)
            assertTrue("NZL2 truncation to $truncLen must fail", vault.decryptToPreviewFile(entity).isFailure)
        }
        VaultManager.wipePreviewCaches(context)
    }

    @Test
    fun `nzl3 rejects every header byte flip ciphertext flip truncation and verifies boundary seeks`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vaultDir = cleanVaultDir(context)
        VaultManager.wipePreviewCaches(context)
        val vault = VaultManager(context, MemoryVaultDao(), testKey())

        val chunkSize = 65_536
        val plain = ByteArray(chunkSize * 2 + 1_024) { ((it * 13) % 241).toByte() }
        val fileName = "tamper_v3.nzl"
        val origFile = File(vaultDir, fileName)
        vault.encryptSeekableV3ToFile(plain.inputStream(), origFile, chunkPlainSize = chunkSize)
        val originalBytes = origFile.readBytes()

        val dis = DataInputStream(ByteArrayInputStream(originalBytes))
        dis.skipBytes(4)
        val wrapIvLen = dis.readUnsignedByte()
        dis.skipBytes(wrapIvLen)
        val wrappedLen = dis.readUnsignedShort()
        val headerSize = 4 + 1 + wrapIvLen + 2 + wrappedLen + 12 + 4 + 8

        val entity = buildEntity(fileName, plain.size.toLong(), isVideo = true, id = 22L)

        // Check chunk-boundary reads across chunkSize - 1, chunkSize, and chunkSize + 1
        vault.openRandomAccessReader(entity).getOrThrow().use { reader ->
            val buf = ByteArray(3)
            val atBoundary = chunkSize - 1
            var read = 0
            while (read < 3) {
                val n = reader.readAt((atBoundary + read).toLong(), buf, read, 3 - read)
                assertTrue(n > 0)
                read += n
            }
            assertArrayEquals(plain.copyOfRange(chunkSize - 1, chunkSize + 2), buf)
        }

        // Flip every byte of NZL3 header
        for (idx in 0 until headerSize) {
            val mutated = originalBytes.copyOf()
            mutated[idx] = (mutated[idx].toInt() xor 0xFF).toByte()
            origFile.writeBytes(mutated)
            VaultManager.wipePreviewCaches(context)
            assertTrue("NZL3 header byte $idx flip must fail preview", vault.decryptToPreviewFile(entity).isFailure)
            val readerAttempt = vault.openRandomAccessReader(entity)
            if (readerAttempt.isSuccess) {
                readerAttempt.getOrThrow().use { reader ->
                    val dst = ByteArray(64)
                    val readResult = runCatching { reader.readAt(0L, dst, 0, dst.size) }
                    assertTrue("NZL3 header byte $idx flip must fail read", readResult.isFailure)
                }
            }
        }

        // Flip a ciphertext byte inside chunk 0 and chunk 1
        for (offset in listOf(headerSize + 10, headerSize + chunkSize + 16 + 10, originalBytes.size - 1)) {
            val mutated = originalBytes.copyOf()
            mutated[offset] = (mutated[offset].toInt() xor 0x40).toByte()
            origFile.writeBytes(mutated)
            VaultManager.wipePreviewCaches(context)
            assertTrue("NZL3 ciphertext tamper at $offset must fail preview", vault.decryptToPreviewFile(entity).isFailure)
        }

        // Truncate inside tail chunk
        origFile.writeBytes(originalBytes.copyOf(originalBytes.size - 32))
        VaultManager.wipePreviewCaches(context)
        assertTrue("NZL3 tail truncation must fail", vault.decryptToPreviewFile(entity).isFailure)
        VaultManager.wipePreviewCaches(context)
    }

    @Test
    fun `legacy v1 archive rejects wrong key and ciphertext tamper`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vaultDir = cleanVaultDir(context)
        VaultManager.wipePreviewCaches(context)
        val key = testKey(seed = 3)
        val wrongKey = testKey(seed = 99)

        val plain = ByteArray(2048) { (it % 193).toByte() }
        val fileName = "legacy_v1_tamper.nzl"
        val file = File(vaultDir, fileName)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val out = ByteArrayOutputStream().apply {
            write(cipher.iv.size)
            write(cipher.iv)
            write(cipher.doFinal(plain))
        }.toByteArray()
        file.writeBytes(out)

        val entity = buildEntity(fileName, plain.size.toLong(), isVideo = false, id = 33L)
        val wrongVault = VaultManager(context, MemoryVaultDao(), wrongKey)
        assertTrue("Wrong key must fail v1 decrypt", wrongVault.decryptToPreviewFile(entity).isFailure)

        val mutated = out.copyOf()
        mutated[mutated.lastIndex] = (mutated[mutated.lastIndex].toInt() xor 0xFF).toByte()
        file.writeBytes(mutated)
        val rightVault = VaultManager(context, MemoryVaultDao(), key)
        VaultManager.wipePreviewCaches(context)
        assertTrue("Tampered v1 ciphertext must fail GCM auth", rightVault.decryptToPreviewFile(entity).isFailure)
        VaultManager.wipePreviewCaches(context)
    }
}
