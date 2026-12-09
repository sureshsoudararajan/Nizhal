package com.nizhal.gallery.feature.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.datastore.DEFAULT_EXPANDED_SETTINGS_SECTIONS
import com.nizhal.gallery.core.datastore.SettingsSectionKey
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsSectionPersistenceTest {

    @Test
    fun `toggling settings section expanded state persists across repository restarts`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo1 = UserPreferencesRepository(app)

        val initial = repo1.userPreferences.first().expandedSettingsSections
        assertEquals(DEFAULT_EXPANDED_SETTINGS_SECTIONS, initial)
        assertTrue(initial.isEmpty())

        // Expand BROWSE, WIDGET, and LANGUAGE_CACHE
        repo1.toggleSettingsSectionExpanded(SettingsSectionKey.BROWSE)
        repo1.toggleSettingsSectionExpanded(SettingsSectionKey.WIDGET)
        repo1.toggleSettingsSectionExpanded(SettingsSectionKey.LANGUAGE_CACHE)

        // New repository instance reading persisted DataStore simulates app restart
        val repo2 = UserPreferencesRepository(app)
        val persisted = repo2.userPreferences.first().expandedSettingsSections
        assertTrue(SettingsSectionKey.BROWSE in persisted)
        assertFalse(SettingsSectionKey.PRIVACY in persisted)
        assertTrue(SettingsSectionKey.WIDGET in persisted)
        assertTrue(SettingsSectionKey.LANGUAGE_CACHE in persisted)
    }
}
