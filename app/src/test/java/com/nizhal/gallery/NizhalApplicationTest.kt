package com.nizhal.gallery

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class NizhalApplicationTest {

    @Test
    fun `simulated cold start wipes vault_preview and vault_thumb off main thread`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<NizhalApplication>()
        val previewDir = File(app.cacheDir, "vault_preview").apply { mkdirs() }
        val thumbDir = File(app.cacheDir, "vault_thumb").apply { mkdirs() }

        File(previewDir, "crashed_session_photo.jpg").writeText("plaintext")
        File(thumbDir, "crashed_session_thumb.jpg").writeText("plaintext")
        assertTrue(!previewDir.listFiles().isNullOrEmpty())
        assertTrue(!thumbDir.listFiles().isNullOrEmpty())

        assertTrue(Looper.myLooper() == Looper.getMainLooper())
        app.onCreate()
        val job = app.startupCleanupJob
        assertNotNull("Startup cleanup job must be scheduled", job)
        job?.join()

        assertTrue("vault_preview must be empty after cold start", previewDir.listFiles().isNullOrEmpty())
        assertTrue("vault_thumb must be empty after cold start", thumbDir.listFiles().isNullOrEmpty())
    }
}
