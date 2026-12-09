package com.nizhal.gallery.core.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import java.io.File
import java.security.KeyStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidKeyStoreKeyHardeningTest {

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

    @Test
    fun androidKeyStoreBackedVaultKeyEncryptsDecryptsAndRebuilds(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = VaultManager(context, MemoryVaultDao())
        val plain = "AndroidKeyStore instrumented round-trip payload".toByteArray()
        val vaultDir = File(context.filesDir, "nizhal_vault").apply { mkdirs() }
        val archiveFile = File(vaultDir, "keystore_instrumented_test.nzl")
        try {
            val meta = VaultArchiveMetadata(
                originalMediaId = 101L,
                originalPath = "/sdcard/DCIM/ks_test.jpg",
                displayName = "ks_test.jpg",
                mimeType = "image/jpeg",
                sizeBytes = plain.size.toLong(),
                isVideo = false,
                dateAdded = 1_700_000_000L
            )
            vault.encryptNzl4ToFile(plain.inputStream(), archiveFile, meta)
            assertTrue(archiveFile.exists())

            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val entry = keyStore.getEntry("nizhal_vault_aes256_gcm_key_v2", null)
            assertNotNull("AndroidKeyStore entry for vault key v2 must exist", entry)

            val entity = VaultMediaEntity(
                id = 1L,
                originalMediaId = 101L,
                originalPath = meta.originalPath,
                encryptedFileName = archiveFile.name,
                displayName = meta.displayName,
                mimeType = meta.mimeType,
                sizeBytes = plain.size.toLong(),
                isVideo = false,
                dateAdded = meta.dateAdded
            )
            val preview = vault.decryptToPreviewFile(entity).getOrThrow()
            assertArrayEquals(plain, preview.readBytes())
            assertEquals("ks_test.jpg", entity.displayName)
        } finally {
            archiveFile.delete()
            VaultManager.wipePreviewCaches(context)
        }
    }
}
