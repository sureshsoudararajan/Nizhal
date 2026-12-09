package com.nizhal.gallery.core.security

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.io.File
import javax.crypto.AEADBadTagException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LockStoreRecoveryTest {

    @Test
    fun `corrupted lock store fails closed, preserves legacy file and blocks PIN claim until confirmed reset`(): Unit = runBlocking {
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

        // Warm off main thread -> must NOT crash and MUST FAIL CLOSED, preserving legacy file
        manager.warmUp()
        assertTrue("Corrupted legacy XML must be preserved on fail-closed load", legacyFile.exists())
        assertTrue(manager.isStoreCorrupted())
        assertFalse(manager.hasPinConfigured())
        assertFalse("Corrupted lock store must never start unlocked", manager.isAppUnlocked.value)

        val claimAttempt = runCatching { manager.setPin("246810") }
        assertTrue("Setting a new PIN on a corrupted store must fail closed", claimAttempt.isFailure)

        // Confirmed destructive reset wipes the corrupted store and allows fresh initialization
        var wiped = false
        manager.performConfirmedDestructiveReset { wiped = true }
        assertTrue(wiped)
        assertFalse(legacyFile.exists())
        assertFalse(manager.isStoreCorrupted())

        manager.setPin("246810")
        assertTrue(manager.hasPinConfigured())
        assertTrue(manager.verifyPin("246810", LockTarget.VAULT))

        // Corrupt DataStore read by replacing store key provider with wrong key -> fail closed & preserve blob
        val savedKeyProvider = store.storeKeyProvider
        store.resetInMemoryStateForTest()
        store.legacyPrefsProvider = null
        store.storeKeyProvider = {
            javax.crypto.spec.SecretKeySpec(ByteArray(32) { 0x5A.toByte() }, "AES")
        }
        manager.warmUp()
        assertTrue(manager.isStoreCorrupted())
        assertFalse(manager.hasPinConfigured())
        assertFalse(manager.isAppUnlocked.value)
        assertTrue(runCatching { manager.setPin("999999") }.isFailure)

        // Restoring original key and retrying recovers existing PIN intact
        store.storeKeyProvider = savedKeyProvider
        val recoveredStatus = manager.retryCorruptedStore()
        assertTrue(recoveredStatus == LockStoreStatus.READY)
        assertFalse(manager.isStoreCorrupted())
        assertTrue(manager.hasPinConfigured())
        assertTrue(manager.verifyPin("246810", LockTarget.VAULT))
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
