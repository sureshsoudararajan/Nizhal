package com.nizhal.gallery.feature.privacy

import android.content.Context
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.ui.theme.NizhalTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp")
class RecoveryCodeDialogTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `recovery export requires warning confirmation and writes PNG to SAF document uri`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val targetFile = File(context.cacheDir, "saf_recovery_export.png").apply { delete() }
        val targetUri = Uri.fromFile(targetFile)
        val launchedInputs = mutableListOf<Any?>()

        val fakeRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?
            ) {
                launchedInputs.add(input)
                @Suppress("UNCHECKED_CAST")
                dispatchResult(requestCode, targetUri as O)
            }
        }
        val fakeOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = fakeRegistry
        }

        composeRule.setContent {
            NizhalTheme {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides fakeOwner) {
                    RecoveryCodeDialog(
                        code = "ABCD-EFGH-1234",
                        onDone = {}
                    )
                }
            }
        }

        composeRule.onNodeWithText("ABCD-EFGH-1234").assertIsDisplayed()
        composeRule.onNodeWithText("Save to File…").performClick()
        composeRule.waitForIdle()

        // Must show explicit warning before launching system document picker
        assertEquals(0, launchedInputs.size)
        composeRule.onNodeWithText("Security Risk Warning").assertIsDisplayed()

        composeRule.onNodeWithText("I Understand, Choose Location").performClick()
        composeRule.waitForIdle()

        assertEquals(1, launchedInputs.size)
        val suggestedName = launchedInputs.single() as String
        assertTrue(suggestedName.startsWith("nizhal_recovery_"))
        assertTrue(suggestedName.endsWith(".png"))

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            targetFile.exists() &&
                targetFile.length() > 100L &&
                composeRule.onAllNodesWithText("Save to File…").fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitForIdle()
        // Once saved, Save to File button must disappear leaving only Done
        composeRule.onNodeWithText("Save to File…").assertDoesNotExist()
        composeRule.onNodeWithText("Done").assertIsDisplayed()
        val header = targetFile.readBytes().take(4).map { it.toInt() and 0xFF }
        assertEquals(listOf(0x89, 0x50, 0x4E, 0x47), header)
        targetFile.delete()
    }

    @Test
    fun `writeRecoveryBitmapToDocument encodes valid PNG bytes to chosen uri`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val outFile = File(context.cacheDir, "direct_saf_recovery.png").apply { delete() }
        val ok = writeRecoveryBitmapToDocument(context, Uri.fromFile(outFile), "ZXCV-BNMK-9876")
        assertTrue(ok)
        assertTrue(outFile.length() > 100L)
        val header = outFile.readBytes().take(4).map { it.toInt() and 0xFF }
        assertEquals(listOf(0x89, 0x50, 0x4E, 0x47), header)
        outFile.delete()
    }
}
