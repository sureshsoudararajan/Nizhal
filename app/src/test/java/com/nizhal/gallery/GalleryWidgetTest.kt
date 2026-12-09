package com.nizhal.gallery

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.datastore.GalleryWidgetSource
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.widget.GalleryWidgetConfigActivity
import com.nizhal.gallery.widget.GalleryWidgetControllerImpl
import com.nizhal.gallery.widget.GalleryWidgetProvider
import com.nizhal.gallery.widget.WidgetBitmapRenderer
import com.nizhal.gallery.widget.WidgetConfigStore
import com.nizhal.gallery.widget.WidgetInstanceConfig
import com.nizhal.gallery.widget.WidgetShape
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
class GalleryWidgetTest {

    @Test
    fun `widget receiver and config activity are exported in manifest and preferences persist`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        val receiverInfo = pm.getReceiverInfo(
            ComponentName(context, GalleryWidgetProvider::class.java),
            PackageManager.GET_META_DATA
        )
        assertTrue(receiverInfo.exported)

        val configInfo = pm.getActivityInfo(
            ComponentName(context, GalleryWidgetConfigActivity::class.java),
            0
        )
        assertTrue(configInfo.exported)

        val repo = UserPreferencesRepository(context)
        repo.updateWidgetSource(GalleryWidgetSource.FAVORITES)
        repo.updateWidgetRefreshHours(1)
        repo.updateWidgetShowCaption(false)
        repo.updateWidgetRespectAppLock(false)

        val updated = repo.userPreferences.first()
        assertEquals(GalleryWidgetSource.FAVORITES, updated.widgetSource)
        assertEquals(1, updated.widgetRefreshHours)
        assertFalse(updated.widgetShowCaption)
        assertFalse(updated.widgetRespectAppLock)

        // Robolectric default AppWidgetManager safely reports false for requestPinWidget without crashing
        val controller = GalleryWidgetControllerImpl(context)
        controller.requestPinWidget()
        controller.refreshWidgets()
    }

    @Test
    fun `multiple widget instances persist independent shapes sources and clean up on delete`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fallback = UserPreferences(
            widgetSource = GalleryWidgetSource.RECENT,
            widgetShowCaption = true
        )

        WidgetConfigStore.saveConfig(
            context,
            101,
            WidgetInstanceConfig(
                source = GalleryWidgetSource.FAVORITES,
                shape = WidgetShape.CIRCLE,
                showCaption = false
            )
        )
        WidgetConfigStore.saveConfig(
            context,
            102,
            WidgetInstanceConfig(
                source = GalleryWidgetSource.RANDOM,
                shape = WidgetShape.HEXAGON,
                showCaption = true
            )
        )

        val loaded101 = WidgetConfigStore.loadConfig(context, 101, fallback)
        val loaded102 = WidgetConfigStore.loadConfig(context, 102, fallback)
        val loadedUnconfigured = WidgetConfigStore.loadConfig(context, 999, fallback)

        assertEquals(GalleryWidgetSource.FAVORITES, loaded101.source)
        assertEquals(WidgetShape.CIRCLE, loaded101.shape)
        assertFalse(loaded101.showCaption)

        assertEquals(GalleryWidgetSource.RANDOM, loaded102.source)
        assertEquals(WidgetShape.HEXAGON, loaded102.shape)
        assertTrue(loaded102.showCaption)

        assertEquals(GalleryWidgetSource.RECENT, loadedUnconfigured.source)
        assertEquals(WidgetShape.ROUNDED_SQUARE, loadedUnconfigured.shape)
        assertTrue(loadedUnconfigured.showCaption)

        // Resize update persists dp dimensions
        val opts = Bundle().apply {
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 280)
            putInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 220)
        }
        assertEquals(280 to 220, WidgetConfigStore.resolveWidgetSizeDp(context, 101, opts))
        assertEquals(280 to 220, WidgetConfigStore.resolveWidgetSizeDp(context, 101, null))

        // Deleting widget 101 removes only widget 101 state
        WidgetConfigStore.deleteWidgetState(context, 101)
        val afterDelete = WidgetConfigStore.loadConfig(context, 101, fallback)
        assertEquals(WidgetShape.ROUNDED_SQUARE, afterDelete.shape)
        assertEquals(WidgetShape.HEXAGON, WidgetConfigStore.loadConfig(context, 102, fallback).shape)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `widget bitmap renderer masks all shapes with transparent corners and stays within RemoteViews byte budget`() {
        for (shape in WidgetShape.entries) {
            val (w, h) = WidgetBitmapRenderer.computeBoundedWidgetSizePx(
                widthDp = 640,
                heightDp = 640,
                density = 3.5f,
                shape = shape
            )
            val argbBytes = w.toLong() * h.toLong() * 4L
            assertTrue("Shape $shape exceeded RemoteViews byte cap: $argbBytes", argbBytes <= 900_000L)

            val src = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.RED)
            }
            val masked = WidgetBitmapRenderer.renderShapedBitmap(src, w, h, shape, recycleSource = true)
            assertTrue(src.isRecycled)
            assertEquals(w, masked.width)
            assertEquals(h, masked.height)
            assertEquals(Bitmap.Config.ARGB_8888, masked.config)

            if (shape == WidgetShape.CIRCLE || shape == WidgetShape.DIAMOND || shape == WidgetShape.HEXAGON) {
                assertEquals(0, Color.alpha(masked.getPixel(0, 0)))
            }
            assertTrue(Color.alpha(masked.getPixel(w / 2, h / 2)) > 0)
            masked.recycle()
        }
    }
}
