package com.nizhal.gallery

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.datastore.GalleryWidgetSource
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.widget.GalleryWidgetConfigActivity
import com.nizhal.gallery.widget.GalleryWidgetControllerImpl
import com.nizhal.gallery.widget.GalleryWidgetProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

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
}
