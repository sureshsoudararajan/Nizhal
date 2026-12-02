package com.nizhal.gallery.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import com.nizhal.gallery.core.common.GalleryWidgetController
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GalleryWidgetControllerImpl @Inject constructor(@ApplicationContext private val context: Context) : GalleryWidgetController {

    override fun refreshWidgets() {
        GalleryWidgetProvider.refreshAllWidgets(context)
    }

    override fun requestPinWidget(): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        if (!manager.isRequestPinAppWidgetSupported) {
            return false
        }
        val provider = ComponentName(context, GalleryWidgetProvider::class.java)
        return manager.requestPinAppWidget(provider, null, null)
    }
}
