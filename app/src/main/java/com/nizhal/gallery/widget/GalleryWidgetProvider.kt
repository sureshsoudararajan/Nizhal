package com.nizhal.gallery.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nizhal.gallery.MainActivity
import com.nizhal.gallery.R
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.datastore.GalleryWidgetSource
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.security.AppLockManager
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Offline home-screen gallery widget provider supporting Recent, Favorites, and Random modes,
 * Exif-oriented downsampled preview rendering, and App Lock privacy shielding.
 */
class GalleryWidgetProvider : AppWidgetProvider() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WidgetEntryPoint {
        fun preferencesRepository(): UserPreferencesRepository
        fun mediaRepository(): MediaRepository
        fun appLockManager(): AppLockManager
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateWidgetsAsync(context, appWidgetManager, appWidgetIds, advanceIndex = false)
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        WidgetConfigStore.resolveWidgetSizeDp(context.applicationContext, appWidgetId, newOptions)
        updateWidgetsAsync(context, appWidgetManager, intArrayOf(appWidgetId), advanceIndex = false)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val appContext = context.applicationContext
        appWidgetIds.forEach { WidgetConfigStore.deleteWidgetState(appContext, it) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_NEXT_PHOTO -> {
                val widgetId = intent.getIntExtra(
                    AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID
                )
                val manager = AppWidgetManager.getInstance(context)
                val ids = if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    intArrayOf(widgetId)
                } else {
                    manager.getAppWidgetIds(ComponentName(context, GalleryWidgetProvider::class.java))
                }
                updateWidgetsAsync(context, manager, ids, advanceIndex = true)
            }
            ACTION_REFRESH_ALL -> refreshAllWidgets(context)
        }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        runCatching { WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME) }
    }

    private fun updateWidgetsAsync(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray, advanceIndex: Boolean) {
        if (appWidgetIds.isEmpty()) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                renderWidgets(appContext, appWidgetManager, appWidgetIds, advanceIndex)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                appWidgetIds.forEach { id ->
                    appWidgetManager.updateAppWidget(id, buildFallbackViews(appContext, id, isLocked = false))
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    internal class WidgetRefreshWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            val manager = AppWidgetManager.getInstance(applicationContext)
            val ids = manager.getAppWidgetIds(ComponentName(applicationContext, GalleryWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                renderWidgets(applicationContext, manager, ids, advanceIndex = true)
            }
            Result.success()
        }
    }

    companion object {
        const val ACTION_NEXT_PHOTO = "com.nizhal.gallery.action.WIDGET_NEXT_PHOTO"
        const val ACTION_REFRESH_ALL = "com.nizhal.gallery.action.WIDGET_REFRESH_ALL"
        const val EXTRA_WIDGET_MEDIA_ID = "com.nizhal.gallery.extra.WIDGET_MEDIA_ID"
        private const val WORK_NAME = "nizhal_gallery_widget_refresh"
        private const val PREFS_NAME = "nizhal_widget_state"
        private const val MAX_BITMAP_EDGE = 720
        private const val RECENT_POOL_LIMIT = 24

        fun refreshAllWidgets(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(ComponentName(appContext, GalleryWidgetProvider::class.java))
            if (ids.isEmpty()) return
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching { renderWidgets(appContext, manager, ids, advanceIndex = false) }
            }
        }

        fun schedulePeriodicRefresh(context: Context, refreshHours: Int) {
            val wm = runCatching { WorkManager.getInstance(context.applicationContext) }.getOrNull() ?: return
            if (refreshHours <= 0) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(
                refreshHours.toLong().coerceAtLeast(1L),
                TimeUnit.HOURS
            ).build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        private suspend fun renderWidgets(appContext: Context, manager: AppWidgetManager, widgetIds: IntArray, advanceIndex: Boolean) {
            val entryPoint = EntryPointAccessors.fromApplication(appContext, WidgetEntryPoint::class.java)
            val prefsRepo = entryPoint.preferencesRepository()
            val mediaRepo = entryPoint.mediaRepository()
            val appLock = entryPoint.appLockManager()

            appLock.warmUp()
            val prefs = prefsRepo.userPreferences.first()
            schedulePeriodicRefresh(appContext, prefs.widgetRefreshHours)

            val shouldMaskForLock = prefs.appLockEnabled &&
                prefs.widgetRespectAppLock &&
                appLock.hasPinConfigured() &&
                !appLock.isAppUnlocked.value

            if (shouldMaskForLock) {
                widgetIds.forEach { id ->
                    manager.updateAppWidget(id, buildFallbackViews(appContext, id, isLocked = true))
                }
                return
            }

            val allImages = mediaRepo.getMedia(
                filter = MediaFilter.PHOTOS,
                sortOrder = MediaSortOrder.DATE_DESC,
                includeHidden = false
            ).first()
            val favoritesPool = allImages.filter { it.isFavorite }.ifEmpty { allImages.take(RECENT_POOL_LIMIT) }
            val recentPool = allImages.take(RECENT_POOL_LIMIT)

            val statePrefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val density = appContext.resources.displayMetrics.density
            widgetIds.forEach { widgetId ->
                val config = WidgetConfigStore.loadConfig(appContext, widgetId, prefs)
                val candidates = when (config.source) {
                    GalleryWidgetSource.RECENT -> recentPool
                    GalleryWidgetSource.FAVORITES -> favoritesPool
                    GalleryWidgetSource.RANDOM -> allImages
                }
                if (candidates.isEmpty()) {
                    manager.updateAppWidget(widgetId, buildFallbackViews(appContext, widgetId, isLocked = false))
                    return@forEach
                }

                val idxKey = "idx_$widgetId"
                val prevIdx = statePrefs.getInt(idxKey, 0)
                val nextIdx = pickNextIndex(config.source, candidates.size, prevIdx, advanceIndex)
                statePrefs.edit().putInt(idxKey, nextIdx).apply()

                val selected = candidates[nextIdx]
                val options = runCatching { manager.getAppWidgetOptions(widgetId) }.getOrNull()
                val (widthDp, heightDp) = WidgetConfigStore.resolveWidgetSizeDp(appContext, widgetId, options)
                val (targetW, targetH) = WidgetBitmapRenderer.computeBoundedWidgetSizePx(
                    widthDp = widthDp,
                    heightDp = heightDp,
                    density = density,
                    shape = config.shape
                )
                val decoded = decodeDownsampledOrientedBitmap(appContext, selected.uri, selected.orientation)
                val shaped = decoded?.let { bmp ->
                    WidgetBitmapRenderer.renderShapedBitmap(
                        source = bmp,
                        targetWidth = targetW,
                        targetHeight = targetH,
                        shape = config.shape,
                        recycleSource = true
                    )
                }
                val views = if (shaped != null) {
                    buildPhotoViews(appContext, widgetId, selected, shaped, config.showCaption)
                } else {
                    buildFallbackViews(appContext, widgetId, isLocked = false)
                }
                manager.updateAppWidget(widgetId, views)
            }
        }

        private fun pickNextIndex(source: GalleryWidgetSource, poolSize: Int, currentIdx: Int, advance: Boolean): Int {
            if (poolSize <= 1) return 0
            if (!advance) return currentIdx.coerceIn(0, poolSize - 1)
            return if (source == GalleryWidgetSource.RANDOM) {
                var candidate = Random.nextInt(poolSize)
                if (candidate == currentIdx) {
                    candidate = (currentIdx + 1) % poolSize
                }
                candidate
            } else {
                (currentIdx + 1) % poolSize
            }
        }

        private fun buildPhotoViews(context: Context, widgetId: Int, item: MediaItem, bitmap: Bitmap, showCaption: Boolean): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_gallery)
            views.setViewVisibility(R.id.widget_image, View.VISIBLE)
            views.setViewVisibility(R.id.widget_empty_container, View.GONE)
            views.setImageViewBitmap(R.id.widget_image, bitmap)

            if (showCaption) {
                views.setViewVisibility(R.id.widget_caption_container, View.VISIBLE)
                views.setTextViewText(R.id.widget_caption, item.name)
            } else {
                views.setViewVisibility(R.id.widget_caption_container, View.GONE)
            }

            views.setOnClickPendingIntent(R.id.widget_root, buildOpenAppPendingIntent(context, widgetId, item.id))
            return views
        }

        private fun buildFallbackViews(context: Context, widgetId: Int, isLocked: Boolean): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_gallery)
            views.setViewVisibility(R.id.widget_image, View.GONE)
            views.setViewVisibility(R.id.widget_caption_container, View.GONE)
            views.setViewVisibility(R.id.widget_empty_container, View.VISIBLE)
            val msgRes = if (isLocked) UiR.string.widget_locked_label else UiR.string.widget_empty_label
            views.setTextViewText(R.id.widget_status_text, context.getString(msgRes))
            views.setOnClickPendingIntent(R.id.widget_root, buildOpenAppPendingIntent(context, widgetId, -1L))
            return views
        }

        private fun buildOpenAppPendingIntent(context: Context, widgetId: Int, mediaId: Long): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (mediaId > 0L) {
                    putExtra(EXTRA_WIDGET_MEDIA_ID, mediaId)
                }
            }
            return PendingIntent.getActivity(
                context,
                10_000 + widgetId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun decodeDownsampledOrientedBitmap(context: Context, uri: Uri, orientationDegrees: Int): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while ((bounds.outWidth / sample) > MAX_BITMAP_EDGE ||
                (bounds.outHeight / sample) > MAX_BITMAP_EDGE
            ) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val raw = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return null

            val rotation = orientationDegrees % 360
            if (rotation == 0) return raw
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            val rotated = runCatching {
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            }.getOrNull() ?: return raw
            if (rotated !== raw) raw.recycle()
            return rotated
        }
    }
}
