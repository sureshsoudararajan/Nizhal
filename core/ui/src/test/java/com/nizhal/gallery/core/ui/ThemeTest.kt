package com.nizhal.gallery.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.nizhal.gallery.core.datastore.ColorPreset
import com.nizhal.gallery.core.datastore.ThemeMode
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.PermissionRequestView
import com.nizhal.gallery.core.ui.theme.AmoledBlack_Background
import com.nizhal.gallery.core.ui.theme.AmoledBlack_Card
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import com.nizhal.gallery.core.ui.theme.MaterialPurple_Background
import com.nizhal.gallery.core.ui.theme.MaterialPurple_Dark_Background
import com.nizhal.gallery.core.ui.theme.MaterialPurple_Dark_Primary
import com.nizhal.gallery.core.ui.theme.MaterialPurple_Primary
import com.nizhal.gallery.core.ui.theme.NizhalTheme
import com.nizhal.gallery.core.ui.theme.buildCustomDarkColorScheme
import com.nizhal.gallery.core.ui.theme.buildCustomLightColorScheme
import com.nizhal.gallery.core.ui.theme.getDarkColorScheme
import com.nizhal.gallery.core.ui.theme.getLightColorScheme
import com.nizhal.gallery.core.ui.theme.toAmoledBlackScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ThemeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `default light and dark schemes match specification hex colors`() {
        val light = getLightColorScheme(ColorPreset.MATERIAL_PURPLE)
        assertEquals(Color(0xFF6750A4), light.primary)
        assertEquals(Color(0xFFFFFFFF), light.onPrimary)
        assertEquals(Color(0xFFEADDFF), light.primaryContainer)
        assertEquals(Color(0xFF625B71), light.secondary)
        assertEquals(Color(0xFFE8DEF8), light.secondaryContainer)
        assertEquals(Color(0xFF7D5260), light.tertiary)
        assertEquals(Color(0xFFFFFBFE), light.background)
        assertEquals(Color(0xFFFFFBFE), light.surface)
        assertEquals(Color(0xFFE7E0EC), light.surfaceVariant)
        assertEquals(Color(0xFF79747E), light.outline)
        assertEquals(Color(0xFFB3261E), light.error)

        val dark = getDarkColorScheme(ColorPreset.MATERIAL_PURPLE)
        assertEquals(Color(0xFFD0BCFF), dark.primary)
        assertEquals(Color(0xFF381E72), dark.onPrimary)
        assertEquals(Color(0xFF4F378B), dark.primaryContainer)
        assertEquals(Color(0xFFCCC2DC), dark.secondary)
        assertEquals(Color(0xFF4A4458), dark.secondaryContainer)
        assertEquals(Color(0xFFEFB8C8), dark.tertiary)
        assertEquals(Color(0xFF141218), dark.background)
        assertEquals(Color(0xFF141218), dark.surface)
        assertEquals(Color(0xFF49454F), dark.surfaceVariant)
        assertEquals(Color(0xFF938F99), dark.outline)
        assertEquals(Color(0xFFF2B8B5), dark.error)
    }

    @Test
    fun `amoled scheme applies true black background and card surfaces`() {
        val amoled = getDarkColorScheme(ColorPreset.MATERIAL_PURPLE).toAmoledBlackScheme()
        assertEquals(Color(0xFF000000), amoled.background)
        assertEquals(Color(0xFF000000), amoled.surface)
        assertEquals(Color(0xFF080808), amoled.surfaceContainerLow)
        assertEquals(Color(0xFF101010), amoled.surfaceContainer)
        assertEquals(Color(0xFF121212), amoled.surfaceVariant)
        assertEquals(Color(0xFFD0BCFF), amoled.primary)
    }

    @Test
    fun `all presets and custom colors resolve distinct primary colors`() {
        val presets = ColorPreset.entries.filter { it != ColorPreset.DYNAMIC }
        val primaries = presets.map { getLightColorScheme(it).primary }.toSet()
        assertEquals(presets.size, primaries.size)

        val customLight = buildCustomLightColorScheme(Color(0xFF00897B))
        assertEquals(Color(0xFF00897B), customLight.primary)
        val customAmoled = buildCustomDarkColorScheme(Color(0xFF00897B), amoled = true)
        assertEquals(AmoledBlack_Background, customAmoled.background)
    }

    @Test
    fun `NizhalTheme applies light dark and amoled themes in Compose`() {
        var capturedBg = Color.Unspecified
        var capturedCard = Color.Unspecified
        var capturedAmoled = false

        composeRule.setContent {
            NizhalTheme(themeMode = ThemeMode.AMOLED, colorPreset = ColorPreset.OCEAN_BLUE) {
                capturedBg = MaterialTheme.colorScheme.background
                capturedCard = LocalNizhalColors.current.cardSurface
                capturedAmoled = LocalNizhalColors.current.isAmoled
                EmptyState(title = "No Items", subtitle = "Try adding media", actionLabel = "Retry", onAction = {})
            }
        }

        assertEquals(AmoledBlack_Background, capturedBg)
        assertEquals(AmoledBlack_Card, capturedCard)
        assertTrue(capturedAmoled)
        composeRule.onNodeWithText("No Items").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").assertIsDisplayed()
    }

    @Test
    fun `PermissionRequestView displays rationale and grant action`() {
        composeRule.setContent {
            NizhalTheme(themeMode = ThemeMode.LIGHT) {
                assertEquals(MaterialPurple_Primary, MaterialTheme.colorScheme.primary)
                assertEquals(MaterialPurple_Background, MaterialTheme.colorScheme.background)
                PermissionRequestView(onGrantPermission = {})
            }
        }
        composeRule.onNodeWithText("Media Access Required").assertIsDisplayed()
        composeRule.onNodeWithText("Grant Permission").assertIsDisplayed()
    }

    @Test
    fun `Dark theme renders expected background token`() {
        var darkBg = Color.Unspecified
        var darkPrimary = Color.Unspecified
        composeRule.setContent {
            NizhalTheme(themeMode = ThemeMode.DARK) {
                darkBg = MaterialTheme.colorScheme.background
                darkPrimary = MaterialTheme.colorScheme.primary
            }
        }
        assertEquals(MaterialPurple_Dark_Background, darkBg)
        assertEquals(MaterialPurple_Dark_Primary, darkPrimary)
    }
}
