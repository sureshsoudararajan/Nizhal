package com.nizhal.gallery.core.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ColdStartAppLockTest {

    @Test
    fun `with PIN set and app lock enabled cold start first emitted state is locked`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("cold_start_lock_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val initialManager = AppLockManager(context, prefs)
        initialManager.setPin("2580")
        initialManager.setAppLockEnabled(true)
        assertTrue(initialManager.isAppUnlocked.value)

        // Fresh instance simulates process restart: first emitted state MUST already be locked (false)
        val coldStarted = AppLockManager(context, prefs)
        val firstEmittedUnlocked = coldStarted.isAppUnlocked.first()
        assertFalse("First emitted app unlock state must be false when PIN and App Lock are enabled", firstEmittedUnlocked)
        assertFalse(coldStarted.isAppUnlocked.value)
        assertFalse(coldStarted.isVaultUnlocked.value)
    }

    @Test
    fun `with PIN set for vault only app lock stays unlocked while vault stays locked`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("cold_start_vault_only_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val initialManager = AppLockManager(context, prefs)
        initialManager.setPin("2580")
        initialManager.setAppLockEnabled(false)

        val coldStarted = AppLockManager(context, prefs)
        assertTrue(coldStarted.isAppUnlocked.first())
        assertFalse(coldStarted.isVaultUnlocked.first())
    }
}
