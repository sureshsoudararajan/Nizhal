package com.nizhal.gallery.core.datastore

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.common.ThumbnailSize
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UserPreferencesRepositoryTest {

    @Test
    fun `updates and persists theme layout sort and privacy preferences`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = UserPreferencesRepository(context)

        repo.updateThemeMode(ThemeMode.AMOLED)
        repo.updateColorPreset(ColorPreset.EMERALD_GREEN)
        repo.updateGridColumns(5)
        repo.updateThumbnailSize(ThumbnailSize.LARGE)
        repo.updateMediaSortOrder(MediaSortOrder.SIZE_DESC)
        repo.updateAlbumSortOrder(AlbumSortOrder.COUNT_DESC)
        repo.updateReduceAnimations(true)
        repo.updateRemoveExifGps(true)

        val prefs = repo.userPreferences.first()
        assertEquals(ThemeMode.AMOLED, prefs.themeMode)
        assertEquals(ColorPreset.EMERALD_GREEN, prefs.colorPreset)
        assertFalse(prefs.dynamicColorEnabled)
        assertEquals(5, prefs.gridColumns)
        assertEquals(ThumbnailSize.LARGE, prefs.thumbnailSize)
        assertEquals(MediaSortOrder.SIZE_DESC, prefs.mediaSortOrder)
        assertEquals(AlbumSortOrder.COUNT_DESC, prefs.albumSortOrder)
        assertTrue(prefs.reduceAnimations)
        assertTrue(prefs.removeExifGpsByDefault)
    }
}
