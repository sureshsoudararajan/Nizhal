package com.nizhal.gallery

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.ProjectMetadata
import com.nizhal.gallery.core.ui.components.SupportDeveloperCard
import com.nizhal.gallery.core.ui.theme.NizhalTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp")
class SupportDeveloperCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `support developer card shows configured upi id copy button qr code and copies to clipboard`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val expectedUpi = ProjectMetadata.DEVELOPER_UPI_ID
        assertTrue("Expected configured developer UPI ID in build", expectedUpi.isNotBlank())

        var statusMsg = ""
        composeRule.setContent {
            NizhalTheme {
                SupportDeveloperCard(onStatusMessage = { statusMsg = it })
            }
        }

        composeRule.onNodeWithText(expectedUpi).assertIsDisplayed()
        composeRule.onNodeWithText("Copy UPI ID").assertIsDisplayed()
        composeRule.onNodeWithText("Sponsor").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("UPI payment QR code for $expectedUpi").assertIsDisplayed()

        composeRule.onNodeWithText("Copy UPI ID").performClick()
        composeRule.waitForIdle()

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals(expectedUpi, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        assertTrue(statusMsg.isNotBlank())
    }
}
