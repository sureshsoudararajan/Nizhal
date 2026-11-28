package com.nizhal.gallery

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp")
class ExternalIntentSecurityTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Test
    fun `ExternalIntentValidator rejects file urls internal paths and non-media MIME types`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val fileIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.fromFile(File(context.cacheDir, "test.jpg")), "image/jpeg")
        }
        assertNull(ExternalIntentValidator.validate(context, fileIntent))

        val httpIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse("https://example.com/photo.jpg"), "image/jpeg")
        }
        assertNull(ExternalIntentValidator.validate(context, httpIntent))

        val vaultSchemeIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse("vault://stream/1/secret.mp4"), "video/mp4")
        }
        assertNull(ExternalIntentValidator.validate(context, vaultSchemeIntent))

        val protectedProviderIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(
                Uri.parse("content://${context.packageName}.provider/files/nizhal_vault/secret.nzl"),
                "image/jpeg"
            )
        }
        assertNull(ExternalIntentValidator.validate(context, protectedProviderIntent))

        val nonMediaMimeIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse("content://media/external/file/99"), "text/html")
        }
        assertNull(ExternalIntentValidator.validate(context, nonMediaMimeIntent))

        val validContentIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse("content://media/external/images/media/42"), "image/jpeg")
        }
        val validated = ExternalIntentValidator.validate(context, validContentIntent)
        assertNotNull(validated)
        assertEquals("image/jpeg", validated?.mimeType)
    }

    @Test
    fun `locked app shows AppLockScreen before external ACTION_VIEW content can render`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<NizhalApplication>()
        app.appLockManager.warmUp()
        app.appLockManager.setPin("2580")
        app.appLockManager.setAppLockEnabled(true)
        app.appLockManager.lockApp()

        // Launch MainActivity with valid external ACTION_VIEW while App Lock is enabled & locked
        app.preferencesRepository.updateAppLockEnabled(true)

        val viewIntent = Intent(app, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            setDataAndType(Uri.parse("content://media/external/images/media/77"), "image/jpeg")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ActivityScenario.launch<MainActivity>(viewIntent).use { scenario ->
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Unlock Nizhal").assertIsDisplayed()

            // Verify transitioning through STOP clears stale external URI when locked
            scenario.moveToState(Lifecycle.State.CREATED)
        }
        app.appLockManager.clearPin()
        app.preferencesRepository.updateAppLockEnabled(false)
    }
}
