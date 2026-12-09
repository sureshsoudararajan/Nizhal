package com.nizhal.gallery.core.security

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import java.io.ByteArrayOutputStream
import java.io.File
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class Nzl4FormatTest {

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

    private fun testKey(): SecretKey = SecretKeySpec(ByteArray(32) { (it * 5 + 19).toByte() }, "AES")

    private fun cleanVaultDir(context: Context): File = File(context.filesDir, "nizhal_vault").apply {
        mkdirs()
        listFiles()?.forEach { it.delete() }
    }

    private fun buildEntity(name: String, plainSize: Long, isVideo: Boolean = true, id: Long = 100L): VaultMediaEntity = VaultMediaEntity(
        id = id,
        originalMediaId = id,
        originalPath = "/sdcard/Movies/$name",
        encryptedFileName = name,
        displayName = name,
        mimeType = if (isVideo) "video/mp4" else "image/jpeg",
        sizeBytes = plainSize,
        isVideo = isVideo,
        dateAdded = 1700000000L
    )

    @Test
    fun `nzl4 multi-chunk round trip seek to every chunk boundary and 0-byte archive succeed`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vaultDir = cleanVaultDir(context)
        VaultManager.wipePreviewCaches(context)
        val dao = MemoryVaultDao()
        val vault = VaultManager(context, dao, testKey())

        // 3 full chunks + 1 partial chunk at 65,536-byte chunk size = 200,000 bytes
        val chunkSize = 65_536
        val plain = ByteArray(chunkSize * 3 + 3_392) { ((it * 17 + it / 257) % 251).toByte() }
        val fileName = "multi_chunk_v4.nzl"
        val archiveFile = File(vaultDir, fileName)
        val meta = VaultArchiveMetadata(
            originalMediaId = 1L,
            originalPath = "/sdcard/Movies/clip.mp4",
            displayName = "clip.mp4",
            mimeType = "video/mp4",
            sizeBytes = plain.size.toLong(),
            isVideo = true,
            dateAdded = 1700000001L
        )
        vault.encryptNzl4ToFile(plain.inputStream(), archiveFile, meta, chunkPlainSize = chunkSize)
        val entity = buildEntity(fileName, plain.size.toLong(), isVideo = true)

        assertTrue(vault.isSeekableEncrypted(entity))
        assertEquals("NZL4", String(archiveFile.readBytes().copyOf(4), Charsets.US_ASCII))

        // Sequential preview round-trip
        val decrypted = vault.decryptToPreviewFile(entity).getOrThrow()
        assertArrayEquals(plain, decrypted.readBytes())

        // Random access seek to every chunk boundary (start, crossing boundaries, backwards seek, EOF)
        vault.openRandomAccessReader(entity).getOrThrow().use { reader ->
            assertEquals(plain.size.toLong(), reader.totalPlainSize)

            val checkpoints = listOf(
                0 to 512,
                chunkSize - 17 to 64, // crosses chunk 0 -> chunk 1 boundary via caller loop
                chunkSize to 1024,
                chunkSize * 2 - 1 to 1,
                chunkSize * 2 to 2048,
                chunkSize * 3 to 3392,
                chunkSize * 3 + 3390 to 100, // near EOF
                chunkSize + 123 to 256 // backward seek
            )
            for ((pos, len) in checkpoints) {
                val actual = ByteArray(len)
                var totalRead = 0
                while (totalRead < len && pos + totalRead < plain.size) {
                    val n = reader.readAt(
                        position = (pos + totalRead).toLong(),
                        dst = actual,
                        dstOffset = totalRead,
                        length = len - totalRead
                    )
                    if (n <= 0) break
                    totalRead += n
                }
                val expectedLen = minOf(len, plain.size - pos)
                assertEquals("Mismatch length at pos $pos", expectedLen, totalRead)
                assertArrayEquals(
                    "Mismatch bytes at pos $pos",
                    plain.copyOfRange(pos, pos + expectedLen),
                    actual.copyOf(expectedLen)
                )
            }
            assertEquals(-1, reader.readAt(plain.size.toLong(), ByteArray(16), 0, 16))
        }

        // 0-byte empty file NZL4 round trip (still carries authenticated final empty chunk)
        val emptyName = "empty_v4.nzl"
        val emptyFile = File(vaultDir, emptyName)
        val emptyMeta = meta.copy(displayName = "empty.jpg", mimeType = "image/jpeg", sizeBytes = 0L, isVideo = false)
        vault.encryptNzl4ToFile(ByteArray(0).inputStream(), emptyFile, emptyMeta, chunkPlainSize = chunkSize)
        val emptyEntity = buildEntity(emptyName, 0L, isVideo = false, id = 101L)
        assertEquals(0, vault.decryptToPreviewFile(emptyEntity).getOrThrow().length().toInt())
        vault.openRandomAccessReader(emptyEntity).getOrThrow().use { reader ->
            assertEquals(0L, reader.totalPlainSize)
            assertEquals(-1, reader.readAt(0L, ByteArray(8), 0, 8))
        }

        VaultManager.wipePreviewCaches(context)
        archiveFile.delete()
        emptyFile.delete()
    }

    @Test
    fun `nzl4 rejects any flipped header byte and any truncation at chunk boundary`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vaultDir = cleanVaultDir(context)
        VaultManager.wipePreviewCaches(context)
        val vault = VaultManager(context, MemoryVaultDao(), testKey())

        val chunkSize = 65_536
        val plain = ByteArray(chunkSize * 2 + 1000) { ((it * 11) % 239).toByte() }
        val origName = "nzl4_integrity.nzl"
        val origFile = File(vaultDir, origName)
        val meta = VaultArchiveMetadata(
            originalMediaId = 2L,
            originalPath = "/sdcard/Movies/integrity.mp4",
            displayName = "integrity.mp4",
            mimeType = "video/mp4",
            sizeBytes = plain.size.toLong(),
            isVideo = true,
            dateAdded = 1700000002L
        )
        vault.encryptNzl4ToFile(plain.inputStream(), origFile, meta, chunkPlainSize = chunkSize)
        val originalBytes = origFile.readBytes()

        // Measure header length by scanning up to chunk 0 offset (magic..encMetaLen..encMeta)
        val headerSize = run {
            val dis = java.io.DataInputStream(originalBytes.inputStream())
            dis.skipBytes(4 + 1) // magic + version
            val wrapIvLen = dis.readUnsignedByte()
            dis.skipBytes(wrapIvLen)
            val wrappedKeyLen = dis.readUnsignedShort()
            dis.skipBytes(wrappedKeyLen)
            dis.skipBytes(12 + 4 + 12) // baseNonce + chunkPlainSize + metaNonce
            val encMetaLen = dis.readInt()
            4 + 1 + 1 + wrapIvLen + 2 + wrappedKeyLen + 12 + 4 + 12 + 4 + encMetaLen
        }

        // Flip every byte of the header (sampled step or every byte: header is ~150-200 bytes -> test EVERY byte!)
        val tamperName = "tamper_test.nzl"
        val tamperFile = File(vaultDir, tamperName)
        val tamperEntity = buildEntity(tamperName, plain.size.toLong(), isVideo = true)
        for (idx in 0 until headerSize) {
            val mutated = originalBytes.copyOf()
            mutated[idx] = (mutated[idx].toInt() xor 0x01).toByte()
            tamperFile.writeBytes(mutated)
            VaultManager.wipePreviewCaches(context)
            assertTrue(
                "Header flip at byte $idx must be rejected by decryptToPreviewFile",
                vault.decryptToPreviewFile(tamperEntity).isFailure
            )
            assertTrue(
                "Header flip at byte $idx must be rejected by openRandomAccessReader",
                vault.openRandomAccessReader(tamperEntity).isFailure
            )
        }

        // Chunk-boundary truncation attacks:
        // Attack A: Keep header + chunk 0 + chunk 1 (drop final chunk + footer)
        val truncBoundaryOffset = headerSize + (chunkSize + 16) * 2
        tamperFile.writeBytes(originalBytes.copyOf(truncBoundaryOffset))
        VaultManager.wipePreviewCaches(context)
        assertTrue(
            "Truncation at chunk boundary must be rejected by decryptToPreviewFile",
            vault.decryptToPreviewFile(tamperEntity).isFailure
        )
        assertTrue(
            "Truncation at chunk boundary must be rejected by openRandomAccessReader",
            vault.openRandomAccessReader(tamperEntity).isFailure
        )

        // Attack B: Keep header + chunk 0 + stolen EOF footer attached directly after chunk 0 (mid-stream chunk removal!)
        val footerBytes = originalBytes.copyOfRange(originalBytes.size - 56, originalBytes.size)
        val baosShort = ByteArrayOutputStream()
        baosShort.write(originalBytes, 0, headerSize + chunkSize + 16)
        baosShort.write(footerBytes)
        tamperFile.writeBytes(baosShort.toByteArray())
        VaultManager.wipePreviewCaches(context)
        assertTrue("Mid-stream chunk removal with original footer must fail decrypt", vault.decryptToPreviewFile(tamperEntity).isFailure)
        assertTrue(
            "Mid-stream chunk removal with original footer must fail random access open",
            vault.openRandomAccessReader(tamperEntity).isFailure
        )

        // Attack C: Footer byte flip rejected
        for (offset in (originalBytes.size - 56) until originalBytes.size step 7) {
            val mutated = originalBytes.copyOf()
            mutated[offset] = (mutated[offset].toInt() xor 0x80).toByte()
            tamperFile.writeBytes(mutated)
            VaultManager.wipePreviewCaches(context)
            assertTrue("Footer tamper must fail decrypt", vault.decryptToPreviewFile(tamperEntity).isFailure)
            assertTrue("Footer tamper must fail reader", vault.openRandomAccessReader(tamperEntity).isFailure)
        }

        VaultManager.wipePreviewCaches(context)
        origFile.delete()
        tamperFile.delete()
    }

    @Test
    fun `legacy NZL3 NZL2 and v1 fixtures remain readable and NZL4 rebuilds metadata without sidecar`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vaultDir = cleanVaultDir(context)
        VaultManager.wipePreviewCaches(context)
        val key = testKey()
        val dao = MemoryVaultDao()
        val vault = VaultManager(context, dao, key)

        val videoBytes = ByteArray(140_000) { ((it * 3) % 233).toByte() }
        val photoBytes = ByteArray(4_096) { (it % 199).toByte() }

        // Old NZL3 fixture (65536 chunk size)
        val nzl3File = File(vaultDir, "legacy_v3.nzl")
        vault.encryptSeekableV3ToFile(videoBytes.inputStream(), nzl3File, chunkPlainSize = 65_536)
        val v3Entity = buildEntity("legacy_v3.nzl", videoBytes.size.toLong(), isVideo = true).copy(id = 1L)
        assertTrue(vault.isSeekableEncrypted(v3Entity))
        vault.openRandomAccessReader(v3Entity).getOrThrow().use { reader ->
            assertEquals(videoBytes.size.toLong(), reader.totalPlainSize)
            val probe = ByteArray(1000)
            val read = reader.readAt(65_536L, probe, 0, probe.size)
            assertEquals(1000, read)
            assertArrayEquals(videoBytes.copyOfRange(65_536, 66_536), probe)
        }
        assertArrayEquals(videoBytes, vault.decryptToPreviewFile(v3Entity).getOrThrow().readBytes())

        // Old NZL2 fixture
        val nzl2File = File(vaultDir, "legacy_v2.nzl")
        vault.encryptEnvelopeStreamToFile(photoBytes.inputStream(), nzl2File)
        val v2Entity = buildEntity("legacy_v2.nzl", photoBytes.size.toLong(), isVideo = false).copy(id = 2L)
        assertArrayEquals(photoBytes, vault.decryptToPreviewFile(v2Entity).getOrThrow().readBytes())

        // Old v1 keystore-direct fixture
        val v1File = File(vaultDir, "legacy_v1.nzl")
        val v1Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        v1File.outputStream().use { fos ->
            fos.write(v1Cipher.iv.size)
            fos.write(v1Cipher.iv)
            fos.write(v1Cipher.doFinal(photoBytes))
        }
        val v1Entity = buildEntity("legacy_v1.nzl", photoBytes.size.toLong(), isVideo = false).copy(id = 3L)
        assertArrayEquals(photoBytes, vault.decryptToPreviewFile(v1Entity).getOrThrow().readBytes())

        // NZL4 archive stored via encryptAndStore remains rebuildable from its own header even if .meta is absent
        val nzl4Src = File(context.cacheDir, "nzl4_self_desc.jpg").apply { writeBytes(photoBytes) }
        val storedV4 = vault.encryptAndStore(
            sourceUri = Uri.fromFile(nzl4Src),
            originalMediaId = 55L,
            originalPath = "/sdcard/DCIM/nzl4_self_desc.jpg",
            displayName = "nzl4_self_desc.jpg",
            mimeType = "image/jpeg",
            sizeBytes = photoBytes.size.toLong(),
            isVideo = false
        ).getOrThrow()

        // Delete .meta sidecar AND delete Room row, keep only .nzl file
        File(vaultDir, "${storedV4.encryptedFileName}.meta").delete()
        dao.deleteById(storedV4.id)
        val rebuildDao = MemoryVaultDao()
        val rebuildVault = VaultManager(context, rebuildDao, key)
        // Remove legacy test files first so rebuild inspects only NZL4
        nzl3File.delete()
        nzl2File.delete()
        v1File.delete()
        val summary = rebuildVault.rebuildVaultIndex().getOrThrow()
        assertEquals(1, summary.restoredCount)
        val rebuilt = rebuildDao.getAllVaultMedia().first().single()
        assertEquals("nzl4_self_desc.jpg", rebuilt.displayName)
        assertEquals("/sdcard/DCIM/nzl4_self_desc.jpg", rebuilt.originalPath)
        assertEquals("image/jpeg", rebuilt.mimeType)
        assertEquals(photoBytes.size.toLong(), rebuilt.sizeBytes)

        VaultManager.wipePreviewCaches(context)
        nzl4Src.delete()
        File(vaultDir, storedV4.encryptedFileName).delete()
        File(vaultDir, "${storedV4.encryptedFileName}.thumb").delete()
    }
}
