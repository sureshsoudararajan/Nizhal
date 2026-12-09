package com.nizhal.gallery.core.security

import android.app.Application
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
import kotlinx.coroutines.flow.first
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
class DecoyPinIsolationTest {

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

    @Test
    fun `decoy PIN never unwraps real VMK, cannot verify real settings, and preserves real vault intact`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        File(app.filesDir, "nizhal_vault").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        VaultManager.wipePreviewCaches(app)

        val prefs = app.getSharedPreferences("decoy_isolation_prefs", 0).apply { edit().clear().commit() }
        var now = 1_000L
        val lock = AppLockManager.createForTesting(
            context = app,
            overridePrefs = prefs,
            elapsedRealtimeProvider = { now },
            bootCountProvider = { 1 },
            targetPbkdf2Iterations = 10_000
        )
        lock.setPin("258014")
        val dao = MemoryVaultDao()
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val vault = VaultManager(app, dao, null, FakeKeyStore(key), { 34 }, appLockManager = lock)

        val realSrc = File(app.cacheDir, "real_doc.jpg").apply {
            writeBytes("TOP_SECRET_REAL_VAULT_CONTENT".repeat(20).toByteArray())
        }
        val realItem = vault.encryptAndStore(
            Uri.fromFile(realSrc),
            1L,
            "/DCIM/real_doc.jpg",
            "real_doc.jpg",
            "image/jpeg",
            realSrc.length(),
            isVideo = false
        ).getOrThrow()

        // Decoy PIN cannot equal real PIN
        assertTrue(runCatching { lock.setDecoyPin("258014") }.isFailure)

        lock.setDecoyPin("000000")
        assertTrue(lock.hasDecoyPinConfigured())

        // Lock vault and unlock with Decoy PIN
        lock.lockVault()
        assertEquals(VaultSessionMode.LOCKED, lock.vaultSessionMode.value)
        assertTrue(lock.verifyPin("000000", LockTarget.VAULT))
        assertTrue(lock.isVaultUnlocked.value)
        assertEquals(VaultSessionMode.DECOY, lock.vaultSessionMode.value)

        // CRITICAL: Real VMK must stay NULL in decoy mode and real items cannot decrypt
        assertNull(lock.getActiveVaultMasterKey())
        assertNull(lock.getActiveVaultMasterKeyBytesCopy())
        assertTrue(vault.decryptToPreviewFile(realItem).isFailure)

        // Decoy PIN must NOT pass checkCurrentPin (settings / PIN change / recovery verification)
        assertFalse(lock.checkCurrentPin("000000"))

        // Attempting real vault writes in decoy mode fails closed without touching real vault
        assertTrue(
            vault.encryptAndStore(
                Uri.fromFile(realSrc),
                2L,
                "/DCIM/decoy_attempt.jpg",
                "decoy_attempt.jpg",
                "image/jpeg",
                realSrc.length(),
                isVideo = false
            ).isFailure
        )
        assertEquals(1, dao.getAllVaultMedia().first().size)

        // Lock and unlock with REAL PIN -> real VMK and archive intact!
        lock.lockVault()
        assertTrue(lock.verifyPin("258014", LockTarget.VAULT))
        assertEquals(VaultSessionMode.REAL, lock.vaultSessionMode.value)
        assertNotNull(lock.getActiveVaultMasterKey())
        assertArrayEquals(realSrc.readBytes(), vault.decryptToPreviewFile(realItem).getOrThrow().readBytes())

        // Clearing Decoy PIN via real auth removes decoy access
        lock.clearDecoyPin()
        assertFalse(lock.hasDecoyPinConfigured())
        lock.lockVault()
        assertFalse(lock.verifyPin("000000", LockTarget.VAULT))

        realSrc.delete()
        VaultManager.wipePreviewCaches(app)
    }
}
