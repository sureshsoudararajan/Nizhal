package com.nizhal.gallery.core.security

import android.app.Application
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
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
class VaultBackupManagerTest {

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

    private class FakeKeyStore(var key: SecretKey) : VaultMasterKeyStore {
        override fun getExistingKey(alias: String): SecretKey = key
        override fun generateKey(spec: KeyGenParameterSpec): SecretKey = key
    }

    private fun generateKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun `encrypted backup restores small and multi-chunk files cleanly on fresh reinstall with different PIN and Keystore`(): Unit =
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val vaultDir = File(app.filesDir, "nizhal_vault").apply {
                mkdirs()
                listFiles()?.forEach { it.delete() }
            }
            VaultManager.wipePreviewCaches(app)

            // Device A / Install A
            val prefsA = app.getSharedPreferences("backup_test_a", 0).apply { edit().clear().commit() }
            val lockA = AppLockManager.createForTesting(app, prefsA, targetPbkdf2Iterations = 10_000)
            lockA.setPin("112233")
            val daoA = MemoryVaultDao()
            val ksA = FakeKeyStore(generateKey())
            val vaultA = VaultManager(app, daoA, null, ksA, { 34 }, appLockManager = lockA)

            val smallSrc = File(app.cacheDir, "small_photo.jpg").apply {
                writeBytes("SMALL_JPEG_BYTES_2026".repeat(50).toByteArray())
            }
            // >2.3 MiB multi-chunk payload to exercise streaming chunker
            val largePayload = ByteArray(2_350_000) { (it * 31 + 7).toByte() }
            val largeSrc = File(app.cacheDir, "big_video.mkv").apply {
                writeBytes(largePayload)
            }

            val item1 = vaultA.encryptAndStore(
                Uri.fromFile(smallSrc),
                10L,
                "/DCIM/small_photo.jpg",
                "small_photo.jpg",
                "image/jpeg",
                smallSrc.length(),
                isVideo = false
            ).getOrThrow()
            val item2 = vaultA.encryptAndStore(
                Uri.fromFile(largeSrc),
                20L,
                "/Movies/big_video.mkv",
                "big_video.mkv",
                "video/x-matroska",
                largeSrc.length(),
                isVideo = true
            ).getOrThrow()

            val backupManagerA = VaultBackupManager(app, vaultA, lockA, kdfIterations = 10_000)
            val backupBaos = ByteArrayOutputStream()
            val exportSummary = backupManagerA.writeEncryptedBackupStream(
                passphrase = "backup-passphrase-2026!".toCharArray(),
                output = backupBaos
            )
            assertEquals(2, exportSummary.entryCount)
            assertEquals(smallSrc.length() + largeSrc.length(), exportSummary.totalPlainBytes)
            val backupBytes = backupBaos.toByteArray()

            // Ensure raw backup contains no plaintext leakage
            val rawBackupString = backupBytes.toString(Charsets.ISO_8859_1)
            assertFalse(rawBackupString.contains("SMALL_JPEG_BYTES_2026"))
            assertFalse(rawBackupString.contains("small_photo.jpg"))
            assertFalse(rawBackupString.contains("big_video.mkv"))

            // Simulate uninstall + reinstall on Device B (wipe old vault dir, brand-new Keystore & PIN)
            vaultDir.listFiles()?.forEach { it.delete() }
            VaultManager.wipePreviewCaches(app)

            val prefsB = app.getSharedPreferences("backup_test_b", 0).apply { edit().clear().commit() }
            val lockB = AppLockManager.createForTesting(app, prefsB, targetPbkdf2Iterations = 10_000)
            lockB.setPin("998877")
            val daoB = MemoryVaultDao()
            val ksB = FakeKeyStore(generateKey())
            val vaultB = VaultManager(app, daoB, null, ksB, { 34 }, appLockManager = lockB)
            val backupManagerB = VaultBackupManager(app, vaultB, lockB, kdfIterations = 10_000)

            // Wrong passphrase must fail cleanly
            val wrongResult = runCatching {
                backupManagerB.restoreFromStreamInternal(
                    DataInputStream(ByteArrayInputStream(backupBytes)),
                    "wrong-passphrase".toCharArray()
                )
            }
            assertTrue(wrongResult.isFailure)
            assertTrue(daoB.getAllVaultMedia().first().isEmpty())

            // Correct passphrase restores both items accurately
            val restoreSummary = backupManagerB.restoreFromStreamInternal(
                DataInputStream(ByteArrayInputStream(backupBytes)),
                "backup-passphrase-2026!".toCharArray()
            )
            assertEquals(2, restoreSummary.entryCount)
            val restoredItems = daoB.getAllVaultMedia().first()
            assertEquals(2, restoredItems.size)
            val restoredSmall = restoredItems.first { it.displayName == "small_photo.jpg" }
            val restoredLarge = restoredItems.first { it.displayName == "big_video.mkv" }
            assertArrayEquals(smallSrc.readBytes(), vaultB.decryptToPreviewFile(restoredSmall).getOrThrow().readBytes())
            assertArrayEquals(largePayload, vaultB.decryptToPreviewFile(restoredLarge).getOrThrow().readBytes())

            // Unsupported version rejected cleanly
            val badVersionBytes = backupBytes.copyOf().apply {
                // Magic = bytes 0..3, version = bytes 4..7
                this[7] = 99.toByte()
            }
            assertTrue(
                runCatching {
                    backupManagerB.restoreFromStreamInternal(
                        DataInputStream(ByteArrayInputStream(badVersionBytes)),
                        "backup-passphrase-2026!".toCharArray()
                    )
                }.isFailure
            )

            // Truncated backup rolls back newly staged items while preserving existing vault items!
            val truncatedBytes = backupBytes.copyOf(backupBytes.size - 16)
            val preTruncateCount = daoB.getAllVaultMedia().first().size
            assertTrue(
                runCatching {
                    backupManagerB.restoreFromStreamInternal(
                        DataInputStream(ByteArrayInputStream(truncatedBytes)),
                        "backup-passphrase-2026!".toCharArray()
                    )
                }.isFailure
            )
            assertEquals(preTruncateCount, daoB.getAllVaultMedia().first().size)

            // Insufficient storage fails cleanly before writing anything
            val lowSpaceVault = VaultManager(
                context = app,
                vaultMediaDao = daoB,
                keyOverride = null,
                masterKeyStore = ksB,
                sdkIntProvider = { 34 },
                availableStorageBytesProvider = { 1024L },
                appLockManager = lockB
            )
            val lowSpaceBackup = VaultBackupManager(app, lowSpaceVault, lockB, kdfIterations = 10_000)
            assertTrue(
                runCatching {
                    lowSpaceBackup.restoreFromStreamInternal(
                        DataInputStream(ByteArrayInputStream(backupBytes)),
                        "backup-passphrase-2026!".toCharArray()
                    )
                }.isFailure
            )
            assertEquals(preTruncateCount, daoB.getAllVaultMedia().first().size)

            smallSrc.delete()
            largeSrc.delete()
            VaultManager.wipePreviewCaches(app)
            assertTrue(item1.displayName == "small_photo.jpg" && item2.displayName == "big_video.mkv")
        }
}
