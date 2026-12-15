package com.nizhal.gallery

import android.app.Application
import android.app.NotificationManager
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.nizhal.gallery.core.common.update.GitHubReleaseInfo
import com.nizhal.gallery.core.ui.components.AutoUpdateConsentDialog
import com.nizhal.gallery.core.ui.components.UpdateAvailableDialog
import com.nizhal.gallery.core.ui.theme.NizhalTheme
import com.nizhal.gallery.update.AppUpdateNotifier
import com.nizhal.gallery.update.AppUpdateScheduler
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

@RunWith(RobolectricTestRunner::class)
class AppUpdateFlowTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        runCatching {
            WorkManager.initialize(
                app,
                Configuration.Builder()
                    .setExecutor(Executors.newSingleThreadExecutor())
                    .build()
            )
        }
    }

    @Test
    fun `app update scheduler enqueues 24h network-constrained periodic work and cancels cleanly`() {
        AppUpdateScheduler.enqueuePeriodicCheck(app)
        val infos = WorkManager.getInstance(app)
            .getWorkInfosForUniqueWork(AppUpdateScheduler.UPDATE_CHECK_WORK_NAME)
            .get(5, TimeUnit.SECONDS)
        assertEquals(1, infos.size)
        val info = infos.first()
        assertTrue(info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.RUNNING)
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)

        AppUpdateScheduler.cancelPeriodicCheck(app)
        val cancelledInfos = WorkManager.getInstance(app)
            .getWorkInfosForUniqueWork(AppUpdateScheduler.UPDATE_CHECK_WORK_NAME)
            .get(5, TimeUnit.SECONDS)
        assertEquals(WorkInfo.State.CANCELLED, cancelledInfos.first().state)
    }

    @Test
    fun `update notifier creates App updates channel and posts notification when permitted`() {
        val shadowApp = Shadows.shadowOf(app)
        shadowApp.grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)

        val release = GitHubReleaseInfo(
            tagName = "v1.3.0",
            releaseName = "Nizhal v1.3.0",
            releaseNotes = "Bug fixes",
            htmlUrl = "https://github.com/sureshsoudararajan/Nizhal/releases/tag/v1.3.0"
        )
        val posted = AppUpdateNotifier.showUpdateNotification(app, release)
        assertTrue(posted)

        val nm = checkNotNull(app.getSystemService(NotificationManager::class.java))
        val channel = nm.getNotificationChannel(AppUpdateNotifier.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals("App updates", channel.name.toString())

        val shadowNm = Shadows.shadowOf(nm)
        val notification = shadowNm.getNotification(AppUpdateNotifier.NOTIFICATION_ID)
        assertNotNull(notification)
        assertEquals(MainActivity::class.java.name, Shadows.shadowOf(notification.contentIntent).savedIntent.component?.className)
        assertEquals(1, notification.actions?.size)
        val downloadAction = checkNotNull(notification.actions?.first())
        assertEquals("Download", downloadAction.title?.toString())
        val actionIntent = Shadows.shadowOf(downloadAction.actionIntent).savedIntent
        assertEquals(MainActivity::class.java.name, actionIntent.component?.className)
        assertEquals(release.htmlUrl, actionIntent.getStringExtra(AppUpdateNotifier.EXTRA_OPEN_RELEASE_URL))
    }

    @Test
    fun `manifest declares INTERNET ACCESS_NETWORK_STATE and POST_NOTIFICATIONS`() {
        val pkgInfo = app.packageManager.getPackageInfo(
            app.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(android.Manifest.permission.INTERNET in perms)
        assertTrue(android.Manifest.permission.ACCESS_NETWORK_STATE in perms)
        assertTrue(android.Manifest.permission.POST_NOTIFICATIONS in perms)
        assertFalse(android.Manifest.permission.ACCESS_FINE_LOCATION in perms)
    }

    @Test
    fun `consent dialog invokes enable callback`() {
        var enabledClicked = false
        composeRule.setContent {
            NizhalTheme {
                AutoUpdateConsentDialog(
                    onEnable = { enabledClicked = true },
                    onNotNow = {}
                )
            }
        }
        composeRule.onNodeWithText("Enable automatic update checks?").assertIsDisplayed()
        composeRule.onNodeWithText("Enable").performClick()
        assertTrue(enabledClicked)
    }

    @Test
    fun `update available dialog shows release notes and invokes download callback`() {
        var downloadClicked = false
        val release = GitHubReleaseInfo(
            tagName = "v1.3.0",
            releaseName = "Nizhal v1.3.0",
            releaseNotes = "New update checker",
            htmlUrl = "https://github.com/sureshsoudararajan/Nizhal/releases/tag/v1.3.0"
        )
        composeRule.setContent {
            NizhalTheme {
                UpdateAvailableDialog(
                    release = release,
                    onDownload = { downloadClicked = true },
                    onDismiss = {}
                )
            }
        }
        composeRule.onNodeWithText("Update available: v1.3.0").assertIsDisplayed()
        composeRule.onNodeWithText("New update checker").assertIsDisplayed()
        composeRule.onNodeWithText("Download").performClick()
        assertTrue(downloadClicked)
    }
}
