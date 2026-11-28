package com.nizhal.gallery.core.security

import android.content.Context
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.StrongBoxUnavailableException
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
class VaultManagerKeyHardeningTest {

    private fun newFakeDao(): VaultMediaDao {
        val store = MutableStateFlow<List<VaultMediaEntity>>(emptyList())
        var nextId = 1L
        return object : VaultMediaDao {
            override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = store
            override suspend fun getById(id: Long): VaultMediaEntity? = store.value.find { it.id == id }
            override suspend fun insert(item: VaultMediaEntity): Long {
                val id = nextId++
                store.value = store.value + item.copy(id = id)
                return id
            }
            override suspend fun deleteById(id: Long) {
                store.value = store.value.filterNot { it.id == id }
            }
        }
    }

    private fun aes256Key(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun `new v2 key requests unlockedDeviceRequired and falls back from StrongBoxUnavailableException`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val generatedSpecs = mutableListOf<KeyGenParameterSpec>()
        val keys = mutableMapOf<String, SecretKey>()
        val fallbackKey = aes256Key()

        val fakeKeyStore = object : VaultMasterKeyStore {
            override fun getExistingKey(alias: String): SecretKey? = keys[alias]
            override fun generateKey(spec: KeyGenParameterSpec): SecretKey {
                generatedSpecs += spec
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && spec.isStrongBoxBacked) {
                    throw StrongBoxUnavailableException("No StrongBox in test")
                }
                keys[spec.keystoreAlias] = fallbackKey
                return fallbackKey
            }
        }

        val vault = VaultManager(
            context = context,
            vaultMediaDao = newFakeDao(),
            keyOverride = null,
            masterKeyStore = fakeKeyStore,
            sdkIntProvider = { Build.VERSION_CODES.UPSIDE_DOWN_CAKE }
        )

        val key = vault.getOrCreateMasterKey()
        assertSame(fallbackKey, key)
        assertEquals(2, generatedSpecs.size)
        assertEquals("nizhal_vault_aes256_gcm_key_v2", generatedSpecs[0].keystoreAlias)
        assertTrue(generatedSpecs[0].isUnlockedDeviceRequired)
        assertTrue(generatedSpecs[0].isStrongBoxBacked)
        assertFalse(generatedSpecs[0].isUserAuthenticationRequired)

        assertEquals("nizhal_vault_aes256_gcm_key_v2", generatedSpecs[1].keystoreAlias)
        assertTrue(generatedSpecs[1].isUnlockedDeviceRequired)
        assertFalse(generatedSpecs[1].isStrongBoxBacked)
        assertFalse(generatedSpecs[1].isUserAuthenticationRequired)

        // Calling again reuses persisted key without regenerating
        assertSame(fallbackKey, vault.getOrCreateMasterKey())
        assertEquals(2, generatedSpecs.size)
    }

    @Test
    fun `existing v1 key decrypts legacy and NZL2 archives even after v2 key exists`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val v1Key = aes256Key()
        val v2Key = aes256Key()
        val keys = linkedMapOf(
            "nizhal_vault_aes256_gcm_key" to v1Key
        )
        val fakeKeyStore = object : VaultMasterKeyStore {
            override fun getExistingKey(alias: String): SecretKey? = keys[alias]
            override fun generateKey(spec: KeyGenParameterSpec): SecretKey {
                keys[spec.keystoreAlias] = v2Key
                return v2Key
            }
        }

        val dao = newFakeDao()
        // Simulate older release wrapping an archive using keyOverride = v1Key
        val oldVault = VaultManager(context, dao, v1Key)
        val plainV1Wrapped = ByteArray(4096) { (it * 7 % 251).toByte() }
        val srcFile = File(context.cacheDir, "legacy_wrapped_src.jpg").apply { writeBytes(plainV1Wrapped) }
        val oldStored = oldVault.encryptAndStore(
            sourceUri = Uri.fromFile(srcFile),
            originalMediaId = 11L,
            originalPath = srcFile.absolutePath,
            displayName = "legacy_wrapped_src.jpg",
            mimeType = "image/jpeg",
            sizeBytes = plainV1Wrapped.size.toLong(),
            isVideo = false
        ).getOrThrow()

        // Also write a legacy v1 direct-key archive encrypted with v1Key
        val legacyDirectName = "direct_v1_with_v2_present.nzl"
        val legacyDirectFile = File(File(context.filesDir, "nizhal_vault"), legacyDirectName)
        val legacyCipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, v1Key) }
        legacyDirectFile.outputStream().use { fos ->
            fos.write(legacyCipher.iv.size)
            fos.write(legacyCipher.iv)
            fos.write(legacyCipher.doFinal(plainV1Wrapped))
        }

        // Upgraded VaultManager creates v2 key for new writes while keeping v1 key intact for reads
        val upgradedVault = VaultManager(
            context = context,
            vaultMediaDao = dao,
            keyOverride = null,
            masterKeyStore = fakeKeyStore,
            sdkIntProvider = { Build.VERSION_CODES.UPSIDE_DOWN_CAKE }
        )

        // New write uses v2
        val plainNew = ByteArray(2048) { (it % 199).toByte() }
        val newSrcFile = File(context.cacheDir, "new_v2_src.jpg").apply { writeBytes(plainNew) }
        val newStored = upgradedVault.encryptAndStore(
            sourceUri = Uri.fromFile(newSrcFile),
            originalMediaId = 12L,
            originalPath = newSrcFile.absolutePath,
            displayName = "new_v2_src.jpg",
            mimeType = "image/jpeg",
            sizeBytes = plainNew.size.toLong(),
            isVideo = false
        ).getOrThrow()

        // Both v1-wrapped NZL2, direct-v1, and v2-wrapped NZL2 decrypt cleanly
        assertSame(v1Key, keys["nizhal_vault_aes256_gcm_key"])
        assertSame(v2Key, keys["nizhal_vault_aes256_gcm_key_v2"])
        assertArrayEquals(plainV1Wrapped, upgradedVault.decryptToPreviewFile(oldStored).getOrThrow().readBytes())
        assertArrayEquals(
            plainV1Wrapped,
            upgradedVault.decryptToPreviewFile(oldStored.copy(id = 888L, encryptedFileName = legacyDirectName)).getOrThrow().readBytes()
        )
        assertArrayEquals(plainNew, upgradedVault.decryptToPreviewFile(newStored).getOrThrow().readBytes())

        // keyOverride seam continues to isolate test keys
        val overrideKey = aes256Key()
        val overrideVault = VaultManager(context, newFakeDao(), overrideKey)
        assertSame(overrideKey, overrideVault.getOrCreateMasterKey())

        upgradedVault.clearDecryptedPreviews()
        upgradedVault.deleteVaultItem(oldStored.id)
        upgradedVault.deleteVaultItem(newStored.id)
        legacyDirectFile.delete()
        srcFile.delete()
        newSrcFile.delete()
    }
}
