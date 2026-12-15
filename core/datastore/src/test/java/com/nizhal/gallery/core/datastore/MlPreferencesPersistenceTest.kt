package com.nizhal.gallery.core.datastore

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MlPreferencesPersistenceTest {

    @Test
    fun smartFeatureTogglesAndVaultExclusionDefaultAndPersist() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = UserPreferencesRepository(context)

        val defaults = repo.userPreferences.first()
        assertFalse(defaults.mlIncludeVaultMedia)
        assertFalse(defaults.mlIndexingPaused)

        repo.updateMlPeopleEnabled(true)
        repo.updateMlDuplicatesEnabled(true)
        repo.updateMlLabelsEnabled(true)
        repo.updateMlQualityAndDocumentsEnabled(true)
        repo.updateMlWifiOnlyDownload(true)
        repo.updateMlIndexingPaused(true)
        repo.updateMlIncludeVaultMedia(true)

        val updated = repo.userPreferences.first()
        assertTrue(updated.mlPeopleEnabled)
        assertTrue(updated.mlDuplicatesEnabled)
        assertTrue(updated.mlLabelsEnabled)
        assertTrue(updated.mlQualityAndDocumentsEnabled)
        assertTrue(updated.mlWifiOnlyDownload)
        assertTrue(updated.mlIndexingPaused)
        assertTrue(updated.mlIncludeVaultMedia)

        // Reset back cleanly
        repo.updateMlPeopleEnabled(false)
        repo.updateMlDuplicatesEnabled(false)
        repo.updateMlLabelsEnabled(false)
        repo.updateMlQualityAndDocumentsEnabled(false)
        repo.updateMlWifiOnlyDownload(false)
        repo.updateMlIndexingPaused(false)
        repo.updateMlIncludeVaultMedia(false)
        assertEquals(false, repo.userPreferences.first().mlIncludeVaultMedia)
    }
}
