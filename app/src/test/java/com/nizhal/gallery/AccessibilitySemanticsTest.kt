package com.nizhal.gallery

import android.net.Uri
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.nizhal.gallery.core.ui.components.MediaThumbnail
import com.nizhal.gallery.core.ui.theme.NizhalTheme
import com.nizhal.gallery.feature.about.AboutScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp")
class AccessibilitySemanticsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `media thumbnail exposes selection state and click semantics`() {
        composeRule.setContent {
            NizhalTheme {
                MediaThumbnail(
                    uri = Uri.parse("content://media/external/images/media/1"),
                    contentDescription = "Sunset photo",
                    isVideo = true,
                    durationMs = 15_000L,
                    isFavorite = true,
                    isPinned = true,
                    isSelected = true,
                    inSelectionMode = true,
                    onClick = {},
                    onLongClick = {}
                )
            }
        }

        val stateSelectedMatcher = SemanticsMatcher.expectValue(
            SemanticsProperties.StateDescription,
            "Selected"
        )
        composeRule.onNodeWithContentDescription("Sunset photo", substring = true)
            .assert(hasClickAction())
            .assert(stateSelectedMatcher)
    }

    @Test
    fun `media thumbnail unselected state announces not selected in selection mode`() {
        composeRule.setContent {
            NizhalTheme {
                MediaThumbnail(
                    uri = Uri.parse("content://media/external/images/media/2"),
                    contentDescription = "Forest trail",
                    isVideo = false,
                    durationMs = 0L,
                    isFavorite = false,
                    isSelected = false,
                    inSelectionMode = true,
                    onClick = {},
                    onLongClick = {}
                )
            }
        }

        val stateNotSelectedMatcher = SemanticsMatcher.expectValue(
            SemanticsProperties.StateDescription,
            "Not selected"
        )
        composeRule.onNodeWithContentDescription("Forest trail")
            .assert(hasClickAction())
            .assert(stateNotSelectedMatcher)
    }

    @Test
    fun `about screen licenses row updates expanded state description`() {
        composeRule.setContent {
            NizhalTheme {
                AboutScreen(
                    onBack = {},
                    onNavigateToDeviceInfo = {}
                )
            }
        }

        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(
            hasText("Open Source Licenses")
        )
        composeRule.onNodeWithText("Open Source Licenses")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Open Source Licenses")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
    }
}
