package com.nizhal.gallery.core.security

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VaultMasterKeyHierarchyTest {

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

    private fun generateAes256Key(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun `default pin length is 6 and PIN changes recovery and passphrase preserve same 256-bit VMK`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("vmk_hierarchy_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        var now = 1_000L
        val manager = AppLockManager.createForTesting(
            context = context,
            overridePrefs = prefs,
            elapsedRealtimeProvider = { now },
            bootCountProvider = { 1 },
            targetPbkdf2Iterations = 10_000
        )

        // New setup defaults to 6-digit PIN
        assertEquals(6, manager.getConfiguredPinLength())

        val recoveryCode = manager.setPin("258014")
        assertEquals(CredentialMode.PIN, manager.getCredentialMode())
        assertEquals(6, manager.getConfiguredPinLength())
        val initialVmk = manager.getActiveVaultMasterKeyBytesCopy()
        assertNotNull(initialVmk)
        assertEquals(32, initialVmk!!.size)

        // Setup security questions
        manager.setSecurityQuestions("First school?", "GuindySchool", "First pet?", "KaveriPet")
        assertTrue(manager.hasSecurityQuestionsConfigured())

        // Reset PIN using initial Recovery Code first, OR capture latest issued code after setPassphrase:
        assertFalse(recoveryCode.isBlank())
        val latestRecoveryCode = manager.setPassphrase("obsidian-nizhal-passphrase")
        assertEquals(CredentialMode.PASSPHRASE, manager.getCredentialMode())
        assertArrayEquals(initialVmk, manager.getActiveVaultMasterKeyBytesCopy())

        // Locking clears in-memory VMK
        manager.lockVault()
        assertNull(manager.getActiveVaultMasterKeyBytesCopy())
        assertNull(manager.getActiveVaultMasterKey())

        // Wrong passphrase increments failed attempts and rate limits after 5 failures
        repeat(4) { assertFalse(manager.verifyPin("wrong-pass", LockTarget.VAULT)) }
        assertFalse(manager.isLockedOut())
        assertFalse(manager.verifyPin("wrong-pass", LockTarget.VAULT))
        assertTrue(manager.isLockedOut())
        assertFalse(manager.verifyPin("obsidian-nizhal-passphrase", LockTarget.VAULT))

        // Advance past lockout window, verify passphrase -> exact VMK restored
        now += 61_000L
        assertTrue(manager.verifyPin("obsidian-nizhal-passphrase", LockTarget.VAULT))
        assertArrayEquals(initialVmk, manager.getActiveVaultMasterKeyBytesCopy())

        // Reset PIN using Recovery Code while locked preserves exact VMK
        manager.lockVault()
        assertTrue(manager.checkRecoveryCode(latestRecoveryCode))
        manager.setPin("987654")
        assertEquals(CredentialMode.PIN, manager.getCredentialMode())
        assertArrayEquals(initialVmk, manager.getActiveVaultMasterKeyBytesCopy())

        // Reset PIN using Security Questions while locked preserves exact VMK
        manager.lockVault()
        assertTrue(manager.checkSecurityAnswers("guindyschool", "kaveripet"))
        manager.setPin("135790")
        assertArrayEquals(initialVmk, manager.getActiveVaultMasterKeyBytesCopy())

        initialVmk.fill(0)
    }

    @Test
    fun `legacy 4-digit PIN keeps 4-digit config and migrates legacy archives to VMK`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        File(context.filesDir, "nizhal_vault").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        VaultManager.wipePreviewCaches(context)

        val prefs = context.getSharedPreferences("vmk_legacy_migration_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val manager = AppLockManager.createForTesting(
            context = context,
            overridePrefs = prefs,
            elapsedRealtimeProvider = { 10_000L },
            bootCountProvider = { 1 },
            targetPbkdf2Iterations = 10_000
        )

        // Configure legacy 4-digit PIN
        manager.setPin("2580")
        assertEquals(4, manager.getConfiguredPinLength())
        assertTrue(manager.verifyPin("2580", LockTarget.VAULT))
        assertEquals(4, manager.getConfiguredPinLength())

        val dao = MemoryVaultDao()
        val legacyKey = generateAes256Key()
        val keyStore = FakeKeyStore(legacyKey)

        // Legacy archive created WITHOUT AppLockManager (keyed solely by legacy Keystore key)
        val sourceFile = File(context.cacheDir, "legacy_secret.bin").apply {
            writeBytes("PIN_BOUND_VAULT_MASTER_KEY_PAYLOAD_2026".repeat(200).toByteArray())
        }
        val legacyVault = VaultManager(
            context = context,
            vaultMediaDao = dao,
            keyOverride = null,
            masterKeyStore = keyStore,
            sdkIntProvider = { 34 },
            appLockManager = null
        )
        val stored = legacyVault.encryptAndStore(
            sourceUri = Uri.fromFile(sourceFile),
            originalMediaId = 101L,
            originalPath = "/storage/emulated/0/DCIM/legacy_secret.bin",
            displayName = "legacy_secret.bin",
            mimeType = "application/octet-stream",
            sizeBytes = sourceFile.length(),
            isVideo = false
        ).getOrThrow()

        // Hardened VaultManager bound to AppLockManager
        val hardenedVault = VaultManager(
            context = context,
            vaultMediaDao = dao,
            keyOverride = null,
            masterKeyStore = keyStore,
            sdkIntProvider = { 34 },
            appLockManager = manager
        )

        // Locked vault MUST fail closed on encrypt and decrypt
        manager.lockVault()
        assertTrue(hardenedVault.decryptToPreviewFile(stored).isFailure)
        assertTrue(
            hardenedVault.encryptAndStore(
                sourceUri = Uri.fromFile(sourceFile),
                originalMediaId = 102L,
                originalPath = "/storage/emulated/0/DCIM/blocked.bin",
                displayName = "blocked.bin",
                mimeType = "application/octet-stream",
                sizeBytes = sourceFile.length(),
                isVideo = false
            ).isFailure
        )

        // Unlock with 4-digit PIN and migrate legacy archive + sidecars (.nzl, .thumb, .meta) to PIN-bound VMK
        assertTrue(manager.verifyPin("2580", LockTarget.VAULT))
        val migratedCount = hardenedVault.migrateLegacyArchivesToActiveKey()
        assertEquals(3, migratedCount)
        assertEquals(0, hardenedVault.migrateLegacyArchivesToActiveKey())

        // Rotate underlying Keystore key (simulating hardware keystore loss) -> PIN-bound VMK still decrypts!
        keyStore.key = generateAes256Key()
        val preview = hardenedVault.decryptToPreviewFile(stored).getOrThrow()
        assertArrayEquals(sourceFile.readBytes(), preview.readBytes())

        sourceFile.delete()
        VaultManager.wipePreviewCaches(context)
    }
}
