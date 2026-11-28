package com.nizhal.gallery

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.nizhal.gallery.core.ui.theme.NizhalTheme
import com.nizhal.gallery.feature.about.AboutScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp")
class AboutScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `about screen displays maintainer repo url apache license and oss credits`() {
        composeRule.setContent {
            NizhalTheme {
                AboutScreen(
                    onBack = {},
                    onNavigateToDeviceInfo = {}
                )
            }
        }

        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(
            hasText("Suresh Soundararajan")
        )
        composeRule.onNodeWithText("Suresh Soundararajan").assertIsDisplayed()
        composeRule.onNodeWithText("Apache License 2.0").assertIsDisplayed()

        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(
            hasText("git@github.com:sureshsoudararajan/Nizhal.git")
        )
        composeRule.onNodeWithText("git@github.com:sureshsoudararajan/Nizhal.git").assertIsDisplayed()

        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(
            hasText("Open Source Licenses")
        )
        composeRule.onNodeWithText("Open Source Licenses").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(
            hasText("• AndroidX Media3 ExoPlayer & Media3 UI/Session — Apache License 2.0")
        )
        composeRule.onNodeWithText("• AndroidX Media3 ExoPlayer & Media3 UI/Session — Apache License 2.0")
            .assertIsDisplayed()
    }
}
