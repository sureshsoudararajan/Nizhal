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
class VideoPlaybackPositionPersistenceTest {

    @Test
    fun parseAndEncodeSkipMalformedAndPreserveOrder() {
        val parsed = UserPreferencesRepository.parseVideoPlaybackPositions(
            "badtoken,101:45000,-1:5000,102:notanumber,103:0,104:92500"
        )
        assertEquals(mapOf(101L to 45_000L, 104L to 92_500L), parsed)
        assertEquals("101:45000,104:92500", UserPreferencesRepository.encodeVideoPlaybackPositions(parsed))
    }

    @Test
    fun updateVideoPlaybackPositionPersistsAcrossRepositoryInstancesAndClearsAtEnd() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val writerRepo = UserPreferencesRepository(context)
        writerRepo.updateVideoPlaybackPosition(701L, 38_400L)
        writerRepo.updateVideoPlaybackPosition(702L, 120_000L)

        // New repository instance simulates re-opening MediaViewer / restarting process
        val readerRepo = UserPreferencesRepository(context)
        val savedMap = readerRepo.userPreferences.first().videoPlaybackPositions
        assertEquals(38_400L, savedMap[701L])
        assertEquals(120_000L, savedMap[702L])

        // Finished video clears saved entry
        writerRepo.updateVideoPlaybackPosition(701L, 0L)
        val afterClear = readerRepo.userPreferences.first().videoPlaybackPositions
        assertFalse(afterClear.containsKey(701L))
        assertEquals(120_000L, afterClear[702L])

        writerRepo.updateVideoPlaybackPosition(702L, 0L)
    }

    @Test
    fun updateVideoPlaybackPositionCapsStoredHistoryAt200Entries() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = UserPreferencesRepository(context)
        for (id in 1_000L..1_210L) {
            repo.updateVideoPlaybackPosition(id, 5_000L + id)
        }
        val map = repo.userPreferences.first().videoPlaybackPositions
        assertTrue(map.size <= 200)
        assertFalse(map.containsKey(1_000L))
        assertEquals(5_000L + 1_210L, map[1_210L])
    }
}
