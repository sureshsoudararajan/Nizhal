package com.nizhal.gallery.core.security

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import javax.crypto.AEADBadTagException

@RunWith(RobolectricTestRunner::class)
class LockStoreRecoveryTest {

    @Test
    fun `corrupted legacy EncryptedSharedPreferences throws recovery cleanly resets lock and shows notice`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataRoot = context.applicationInfo?.dataDir?.let { File(it) }
            ?: context.filesDir.parentFile
            ?: context.filesDir
        val sharedPrefsDir = File(dataRoot, "shared_prefs").apply { mkdirs() }
        val legacyFile = File(sharedPrefsDir, "${SecureLockStore.LEGACY_PREFS_NAME}.xml").apply {
            writeText("<map><string name=\"pin_hash\">corrupt</string></map>")
        }
        assertTrue(legacyFile.exists())

        val manager = AppLockManager(context)
        val store = manager.secureStore!!
        store.resetInMemoryStateForTest()
        store.legacyPrefsProvider = { _, _ ->
            throw AEADBadTagException("Simulated Keystore master key invalidation")
        }

        // Warm off main thread -> must NOT crash, clears corrupt file and exposes lock-reset notice
        manager.warmUp()
        assertFalse("Corrupted legacy XML must be removed on recovery", legacyFile.exists())
        assertFalse(manager.hasPinConfigured())
        assertTrue(manager.lockResetRequiredNotice.value)

        // User can set a fresh PIN which clears notice and persists cleanly
        manager.setPin("2468")
        assertTrue(manager.hasPinConfigured())
        assertFalse(manager.lockResetRequiredNotice.value)
        assertTrue(manager.verifyPin("2468", LockTarget.VAULT))

        // Corrupt stored ciphertext by replacing store key provider with wrong key
        store.resetInMemoryStateForTest()
        store.legacyPrefsProvider = null
        store.storeKeyProvider = {
            javax.crypto.spec.SecretKeySpec(ByteArray(32) { 0x5A.toByte() }, "AES")
        }
        manager.warmUp()
        assertFalse(manager.hasPinConfigured())
        assertTrue(manager.lockResetRequiredNotice.value)

        manager.acknowledgeLockResetNotice()
        assertFalse(manager.lockResetRequiredNotice.value)
    }

    @Test
    fun `legacy EncryptedSharedPreferences migrates once into encrypted DataStore store`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dataRoot = context.applicationInfo?.dataDir?.let { File(it) }
            ?: context.filesDir.parentFile
            ?: context.filesDir
        val sharedPrefsDir = File(dataRoot, "shared_prefs").apply { mkdirs() }
        File(sharedPrefsDir, "${SecureLockStore.LEGACY_PREFS_NAME}.xml").apply {
            writeText("<map/>")
        }
        val mockLegacy = context.getSharedPreferences("migrating_source_prefs", Context.MODE_PRIVATE)
        mockLegacy.edit().clear().commit()
        val tempManager = AppLockManager(context, mockLegacy)
        tempManager.setPin("1357")

        val manager = AppLockManager(context)
        val store = manager.secureStore!!
        store.resetInMemoryStateForTest()
        store.legacyPrefsProvider = { _, _ -> mockLegacy }

        assertTrue(Looper.myLooper() == Looper.getMainLooper())
        manager.warmUp()

        assertTrue(manager.hasPinConfigured())
        assertFalse(manager.lockResetRequiredNotice.value)
        assertFalse(File(sharedPrefsDir, "${SecureLockStore.LEGACY_PREFS_NAME}.xml").exists())
        assertTrue(manager.verifyPin("1357", LockTarget.APP))

        // Clear in-memory cache and re-read purely from DataStore (legacy provider removed)
        store.resetInMemoryStateForTest()
        store.legacyPrefsProvider = null
        manager.warmUp()
        assertTrue(manager.hasPinConfigured())
        assertTrue(manager.checkCurrentPin("1357"))
    }
}
