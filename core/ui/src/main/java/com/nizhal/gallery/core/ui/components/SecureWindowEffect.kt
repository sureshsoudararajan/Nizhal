package com.nizhal.gallery.core.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import java.util.WeakHashMap

/**
 * Reference-counted tracker ensuring nested/overlapping protected composables (e.g., VaultScreen
 * hosting AppLockScreen, VaultPagerViewerDialog, or RecoveryCodeDialog) do not prematurely clear
 * FLAG_SECURE or re-enable Android 13+ Recents thumbnails when an inner child disposes.
 */
object SecureWindowRegistry {
    private val windowCounts = WeakHashMap<Window, Int>()
    private val alwaysBlockRecentsActivities = WeakHashMap<Activity, Int>()

    @Synchronized
    fun acquireWindow(window: Window?, activity: Activity?) {
        if (window != null) {
            val next = (windowCounts[window] ?: 0) + 1
            windowCounts[window] = next
            if (next == 1) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        syncRecentsPolicyLocked(activity)
    }

    @Synchronized
    fun releaseWindow(window: Window?, activity: Activity?) {
        if (window != null) {
            val current = windowCounts[window] ?: 0
            val next = (current - 1).coerceAtLeast(0)
            if (next == 0) {
                windowCounts.remove(window)
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                windowCounts[window] = next
            }
        }
        syncRecentsPolicyLocked(activity)
    }

    @Synchronized
    fun acquireAppLockRecentsGuard(activity: Activity?) {
        if (activity == null) return
        val next = (alwaysBlockRecentsActivities[activity] ?: 0) + 1
        alwaysBlockRecentsActivities[activity] = next
        syncRecentsPolicyLocked(activity)
    }

    @Synchronized
    fun releaseAppLockRecentsGuard(activity: Activity?) {
        if (activity == null) return
        val next = ((alwaysBlockRecentsActivities[activity] ?: 0) - 1).coerceAtLeast(0)
        if (next == 0) {
            alwaysBlockRecentsActivities.remove(activity)
        } else {
            alwaysBlockRecentsActivities[activity] = next
        }
        syncRecentsPolicyLocked(activity)
    }

    @Synchronized
    fun activeCount(window: Window): Int = windowCounts[window] ?: 0

    private fun syncRecentsPolicyLocked(activity: Activity?) {
        if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val activityWindow = activity.window
        val hasWindowLock = activityWindow != null && (windowCounts[activityWindow] ?: 0) > 0
        val hasRecentsGuard = (alwaysBlockRecentsActivities[activity] ?: 0) > 0
        runCatching {
            activity.setRecentsScreenshotEnabled(!(hasWindowLock || hasRecentsGuard))
        }
    }
}

tailrec fun Context.findActivityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}

private fun findDialogWindow(view: View): Window? =
    (view.parent as? DialogWindowProvider)?.window

@Composable
fun SecureScreenEffect(allowScreenshot: Boolean = false) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findActivityOrNull() }
    val targetWindows = remember(view, activity) {
        buildList {
            findDialogWindow(view)?.let { add(it) }
            activity?.window?.let { actWin ->
                if (actWin !in this) add(actWin)
            }
        }
    }

    DisposableEffect(allowScreenshot, targetWindows, activity) {
        if (!allowScreenshot) {
            targetWindows.forEach { win ->
                SecureWindowRegistry.acquireWindow(win, activity)
            }
        }
        onDispose {
            if (!allowScreenshot) {
                targetWindows.forEach { win ->
                    SecureWindowRegistry.releaseWindow(win, activity)
                }
            }
        }
    }
}

@Composable
fun AppLockRecentsGuardEffect(enabled: Boolean) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivityOrNull() }

    DisposableEffect(enabled, activity) {
        if (enabled && activity != null) {
            SecureWindowRegistry.acquireAppLockRecentsGuard(activity)
        }
        onDispose {
            if (enabled && activity != null) {
                SecureWindowRegistry.releaseAppLockRecentsGuard(activity)
            }
        }
    }
}
