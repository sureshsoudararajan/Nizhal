package com.nizhal.gallery.core.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import java.io.File
import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AutoLockAndUpgradeSafetyTest {

    @Test
    fun `monotonic auto-lock locks conservatively on negative elapsed delta`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_monotonic_autolock", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        var monotonicNow = 500_000L
        val lockManager = AppLockManager(
            context = context,
            overridePrefs = prefs,
            elapsedRealtimeProvider = { monotonicNow },
            bootCountProvider = { 1 }
        )
        lockManager.setPin("2580")
        assertTrue(lockManager.verifyPin("2580", LockTarget.VAULT))
        assertTrue(lockManager.isVaultUnlocked.value)

        // Leave vault at 500s with 60s timeout
        lockManager.onVaultScreenLeft(autoLockSeconds = 60)
        assertTrue(lockManager.isVaultUnlocked.value)

        // Advance forward by 30s -> still unlocked
        monotonicNow = 530_000L
        lockManager.enforceVaultTimeoutIfExpired(autoLockSeconds = 60)
        assertTrue(lockManager.isVaultUnlocked.value)

        // Simulated backward clock delta (negative elapsed) -> must lock immediately
        monotonicNow = 400_000L
        lockManager.enforceVaultTimeoutIfExpired(autoLockSeconds = 60)
        assertFalse(lockManager.isVaultUnlocked.value)

        // Re-unlock and verify onAppBackgrounded/onAppForegrounded also locks on negative delta
        assertTrue(lockManager.verifyPin("2580", LockTarget.VAULT))
        monotonicNow = 600_000L
        lockManager.onAppBackgrounded(autoLockSeconds = 60)
        monotonicNow = 550_000L
        lockManager.onAppForegrounded(appLockEnabled = false, autoLockSeconds = 60)
        assertFalse(lockManager.isVaultUnlocked.value)
    }

    @Test
    fun `failed legacy v1 upgrade leaves original encrypted archive byte-identical without bak leftovers`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        VaultManager.wipePreviewCaches(context)
        val vaultDir = File(context.filesDir, "nizhal_vault").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val dao = object : VaultMediaDao {
            private val flow = MutableStateFlow<List<VaultMediaEntity>>(emptyList())
            override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = flow
            override suspend fun getById(id: Long): VaultMediaEntity? = null
            override suspend fun insert(item: VaultMediaEntity): Long = 1L
            override suspend fun deleteById(id: Long) {}
        }

        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val vault = VaultManager(context, dao, key)
        val plain = ByteArray(12_345) { (it % 233).toByte() }
        val legacyFileName = "legacy_crash_safe.nzl"
        val legacyFile = File(vaultDir, legacyFileName)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key)
        }
        val iv = cipher.iv
        val enc = cipher.doFinal(plain)
        legacyFile.outputStream().use { fos ->
            fos.write(iv.size)
            fos.write(iv)
            fos.write(enc)
        }
        val originalLegacyBytes = legacyFile.readBytes()

        vault.upgradeLegacyPreMoveHookForTest = {
            throw IOException("Simulated crash before atomic legacy swap")
        }

        val entity = VaultMediaEntity(
            id = 42L,
            originalMediaId = 42L,
            originalPath = "/sdcard/DCIM/legacy.jpg",
            encryptedFileName = legacyFileName,
            displayName = "legacy.jpg",
            mimeType = "image/jpeg",
            sizeBytes = plain.size.toLong(),
            isVideo = false,
            dateAdded = 1700000000L
        )
        val preview = vault.decryptToPreviewFile(entity).getOrThrow()
        assertArrayEquals(plain, preview.readBytes())
        // Original archive must remain intact and byte-identical, with no leftover .bak or .v2tmp files
        assertArrayEquals(originalLegacyBytes, legacyFile.readBytes())
        assertTrue(vaultDir.listFiles()?.none { it.name.contains(".bak_") || it.name.contains(".v2tmp_") } == true)

        VaultManager.wipePreviewCaches(context)
        legacyFile.delete()
    }
}
