package com.nizhal.gallery.core.datastore

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.common.ThumbnailSize
import com.nizhal.gallery.core.common.update.GitHubReleaseInfo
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

    @Test
    fun `selecting color preset after custom wheel restores last non-custom mode`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = UserPreferencesRepository(context)

        // User chooses Light mode while system may be Dark, picks a preset, then uses Custom Wheel
        repo.updateThemeMode(ThemeMode.LIGHT)
        repo.updateColorPreset(ColorPreset.OCEAN_BLUE)
        repo.updateCustomAccentColor(0xFFE91E63L, darkSurface = false, amoledSurface = false)
        repo.updateThemeMode(ThemeMode.CUSTOM)

        assertEquals(ThemeMode.CUSTOM, repo.userPreferences.first().themeMode)

        // Clicking a preset again exits ThemeMode.CUSTOM back to LIGHT and applies preset
        repo.updateColorPreset(ColorPreset.EMERALD_GREEN)
        val afterPreset = repo.userPreferences.first()
        assertEquals(ThemeMode.LIGHT, afterPreset.themeMode)
        assertEquals(ColorPreset.EMERALD_GREEN, afterPreset.colorPreset)
        assertFalse(afterPreset.dynamicColorEnabled)

        // Enabling dynamic color after Custom Wheel also exits ThemeMode.CUSTOM cleanly
        repo.updateThemeMode(ThemeMode.CUSTOM)
        repo.updateDynamicColor(true)
        val afterDynamic = repo.userPreferences.first()
        assertEquals(ThemeMode.LIGHT, afterDynamic.themeMode)
        assertEquals(ColorPreset.DYNAMIC, afterDynamic.colorPreset)
        assertTrue(afterDynamic.dynamicColorEnabled)
    }

    @Test
    fun `subtitle background defaults to transparent and persists changes`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = UserPreferencesRepository(context)

        assertEquals(
            com.nizhal.gallery.core.common.SubtitleBackground.TRANSPARENT,
            repo.userPreferences.first().subtitleBackground
        )

        repo.updateSubtitleBackground(com.nizhal.gallery.core.common.SubtitleBackground.WHITE)
        assertEquals(
            com.nizhal.gallery.core.common.SubtitleBackground.WHITE,
            repo.userPreferences.first().subtitleBackground
        )

        repo.updateSubtitleBackground(com.nizhal.gallery.core.common.SubtitleBackground.BLACK)
        assertEquals(
            com.nizhal.gallery.core.common.SubtitleBackground.BLACK,
            repo.userPreferences.first().subtitleBackground
        )
    }

    @Test
    fun `persists automatic update check choice and pending update release`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = UserPreferencesRepository(context)

        val initial = repo.userPreferences.first()
        assertFalse(initial.autoUpdateCheckEnabled)
        assertFalse(initial.hasPromptedAutoUpdateCheck)
        assertEquals(null, initial.pendingUpdateRelease)

        repo.updateAutoUpdateCheckEnabled(true)
        repo.updateLastUpdateCheckTimestampMs(1_765_800_000_000L)
        val release = GitHubReleaseInfo(
            tagName = "v1.3.0",
            releaseName = "Nizhal v1.3.0",
            releaseNotes = "Update checker",
            htmlUrl = "https://github.com/sureshsoudararajan/Nizhal/releases/tag/v1.3.0"
        )
        repo.updatePendingUpdateRelease(release)

        val updated = repo.userPreferences.first()
        assertTrue(updated.autoUpdateCheckEnabled)
        assertTrue(updated.hasPromptedAutoUpdateCheck)
        assertEquals(1_765_800_000_000L, updated.lastUpdateCheckTimestampMs)
        assertEquals(release, updated.pendingUpdateRelease)

        repo.updatePendingUpdateRelease(null)
        assertEquals(null, repo.userPreferences.first().pendingUpdateRelease)
    }

    @Test
    fun `showRemainingVideoTime defaults to false and persists toggle`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = UserPreferencesRepository(context)

        assertFalse(repo.userPreferences.first().showRemainingVideoTime)
        repo.updateShowRemainingVideoTime(true)
        assertTrue(repo.userPreferences.first().showRemainingVideoTime)
        repo.updateShowRemainingVideoTime(false)
        assertFalse(repo.userPreferences.first().showRemainingVideoTime)
    }
}
