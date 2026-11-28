package com.nizhal.gallery.feature.privacy

import android.app.Activity
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.nizhal.gallery.core.ui.components.SecureScreenEffect
import com.nizhal.gallery.core.ui.components.SecureWindowRegistry
import com.nizhal.gallery.core.ui.theme.NizhalTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp")
class SecureWindowFlagTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `nested SecureScreenEffect keeps FLAG_SECURE active when inner composable disposes`() {
        var showOuter by mutableStateOf(true)
        var showInner by mutableStateOf(true)

        composeRule.setContent {
            NizhalTheme {
                if (showOuter) {
                    SecureScreenEffect()
                    if (showInner) {
                        SecureScreenEffect()
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val activity: Activity = composeRule.activity
        val window = activity.window
        assertTrue(
            "Expected FLAG_SECURE set when outer + inner active",
            (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )
        assertTrue(SecureWindowRegistry.activeCount(window) == 2)

        // Dispose inner composable (mirrors unlocking AppLockScreen inside VaultScreen)
        showInner = false
        composeRule.waitForIdle()
        assertTrue(
            "FLAG_SECURE must remain set while outer VaultScreen is still active",
            (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )
        assertTrue(SecureWindowRegistry.activeCount(window) == 1)

        // Dispose outer composable -> FLAG_SECURE clears cleanly
        showOuter = false
        composeRule.waitForIdle()
        assertFalse(
            "FLAG_SECURE should clear once all secure surfaces are disposed",
            (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )
        assertTrue(SecureWindowRegistry.activeCount(window) == 0)
    }

    @Test
    fun `RecoveryCodeDialog applies FLAG_SECURE on host window while shown`() {
        var showDialog by mutableStateOf(true)
        composeRule.setContent {
            NizhalTheme {
                if (showDialog) {
                    RecoveryCodeDialog(
                        code = "WXYZ-1234-5678",
                        onDone = { showDialog = false }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val window = composeRule.activity.window
        assertTrue(
            "RecoveryCodeDialog must enforce FLAG_SECURE",
            (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )

        showDialog = false
        composeRule.waitForIdle()
        assertFalse(
            "FLAG_SECURE should clear after RecoveryCodeDialog dismisses",
            (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        )
    }
}
