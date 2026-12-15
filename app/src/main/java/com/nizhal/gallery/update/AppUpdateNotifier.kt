package com.nizhal.gallery.update

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nizhal.gallery.MainActivity
import com.nizhal.gallery.R
import com.nizhal.gallery.core.common.update.GitHubReleaseInfo
import com.nizhal.gallery.core.common.update.GitHubReleaseParser
import com.nizhal.gallery.core.ui.R as UiR

object AppUpdateNotifier {
    const val CHANNEL_ID = "nizhal_app_updates"
    const val NOTIFICATION_ID = 4101
    const val EXTRA_SHOW_UPDATE_DIALOG = "com.nizhal.gallery.extra.SHOW_UPDATE_DIALOG"
    const val EXTRA_OPEN_RELEASE_URL = "com.nizhal.gallery.extra.OPEN_RELEASE_URL"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(UiR.string.update_notification_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(UiR.string.update_notification_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun showUpdateNotification(context: Context, release: GitHubReleaseInfo): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannel(context)

        val openAppIntent = createUpdateMainIntent(context)
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notes = release.releaseNotes.ifBlank {
            context.getString(UiR.string.update_notification_body_fallback)
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_update_notification)
            .setContentTitle(context.getString(UiR.string.update_notification_title, release.tagName))
            .setContentText(notes)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notes))
            .setContentIntent(contentPendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        if (GitHubReleaseParser.isValidHttpsReleaseUrl(release.htmlUrl)) {
            // Explicit MainActivity target avoids implicit PendingIntent interception vulnerabilities.
            val downloadIntent = createUpdateMainIntent(context, release.htmlUrl)
            val downloadPendingIntent = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID + 1,
                downloadIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                R.drawable.ic_update_notification,
                context.getString(UiR.string.download),
                downloadPendingIntent
            )
        }

        return runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
            true
        }.getOrDefault(false)
    }

    private fun createUpdateMainIntent(context: Context, releaseUrl: String? = null): Intent {
        return Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_SHOW_UPDATE_DIALOG, true)
            if (releaseUrl != null) {
                putExtra(EXTRA_OPEN_RELEASE_URL, releaseUrl)
            }
        }
    }

    fun isNetworkConnected(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
