package com.nizhal.gallery.feature.viewer

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.common.download.NetworkTransport
import com.nizhal.gallery.core.common.download.ResumableDownloader
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.ExcludedFolderEntity
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.model.Album
import com.nizhal.gallery.core.media.model.FileHashInfo
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.model.MediaMetadataInfo
import com.nizhal.gallery.core.media.ocr.OcrLanguageManager
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.media.repository.MoveOutcome
import com.nizhal.gallery.core.media.repository.RenameOutcome
import com.nizhal.gallery.core.security.VaultManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoPlayerPlaybackFixTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun computeSaveablePlaybackPositionHandlesStartMidAndEndStates() {
        assertEquals(0L, computeSaveablePlaybackPosition(positionMs = 500L, durationMs = 30_000L, isEnded = false))
        assertEquals(14_200L, computeSaveablePlaybackPosition(positionMs = 14_200L, durationMs = 30_000L, isEnded = false))
        assertEquals(0L, computeSaveablePlaybackPosition(positionMs = 29_000L, durationMs = 30_000L, isEnded = false))
        assertEquals(0L, computeSaveablePlaybackPosition(positionMs = 14_200L, durationMs = 30_000L, isEnded = true))
    }

    @Test
    fun cumulativeSeekDeltaAccumulatesSameDirectionAndResetsOnFlip() {
        assertFalse(isSeekBurstActive(isFeedbackVisible = false, currentDeltaMs = 10_000L, stepDeltaMs = 10_000L))
        assertEquals(
            10_000L,
            computeNextSeekFeedbackDelta(isFeedbackVisible = false, currentDeltaMs = 10_000L, stepDeltaMs = 10_000L)
        )
        assertTrue(isSeekBurstActive(isFeedbackVisible = true, currentDeltaMs = 10_000L, stepDeltaMs = 10_000L))
        assertEquals(
            20_000L,
            computeNextSeekFeedbackDelta(isFeedbackVisible = true, currentDeltaMs = 10_000L, stepDeltaMs = 10_000L)
        )
        assertEquals(
            30_000L,
            computeNextSeekFeedbackDelta(isFeedbackVisible = true, currentDeltaMs = 20_000L, stepDeltaMs = 10_000L)
        )
        assertEquals(
            -10_000L,
            computeNextSeekFeedbackDelta(isFeedbackVisible = true, currentDeltaMs = 20_000L, stepDeltaMs = -10_000L)
        )
        assertEquals(20, formatSeekSecondsArg(20_000L))
        assertEquals(10, formatSeekSecondsArg(-10_000L))
    }

    @Test
    fun scrubbingHelpersPreventMidDragSaveAndFlicker() {
        assertEquals(0L, computeScrubPositionMs(fraction = 0.5f, durationMs = 0L))
        assertEquals(0L, computeScrubPositionMs(fraction = -0.2f, durationMs = 60_000L))
        assertEquals(30_000L, computeScrubPositionMs(fraction = 0.5f, durationMs = 60_000L))
        assertEquals(60_000L, computeScrubPositionMs(fraction = 1.4f, durationMs = 60_000L))

        assertTrue(resolveDisplayPlayingState(isPlaying = false, isScrubbing = true, wasPlayingBeforeScrub = true))
        assertFalse(resolveDisplayPlayingState(isPlaying = true, isScrubbing = true, wasPlayingBeforeScrub = false))
        assertTrue(resolveDisplayPlayingState(isPlaying = true, isScrubbing = false, wasPlayingBeforeScrub = false))
        assertFalse(resolveDisplayPlayingState(isPlaying = false, isScrubbing = false, wasPlayingBeforeScrub = true))

        assertTrue(shouldPersistPlaybackPosition(isScrubbing = false, isScrubbingModeEnabled = false))
        assertFalse(shouldPersistPlaybackPosition(isScrubbing = true, isScrubbingModeEnabled = false))
        assertFalse(shouldPersistPlaybackPosition(isScrubbing = false, isScrubbingModeEnabled = true))
        assertFalse(shouldPersistPlaybackPosition(isScrubbing = true, isScrubbingModeEnabled = true))
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test
    fun exoPlayerScrubbingModePreservesPlayWhenReadyAndTogglesCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val player = androidx.media3.exoplayer.ExoPlayer.Builder(context).build()
        try {
            player.playWhenReady = true
            player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT)
            player.setScrubbingModeEnabled(true)
            assertTrue(player.isScrubbingModeEnabled)
            assertTrue(player.playWhenReady)
            assertEquals(androidx.media3.exoplayer.SeekParameters.EXACT, player.seekParameters)
            player.setScrubbingModeEnabled(false)
            assertFalse(player.isScrubbingModeEnabled)
            assertTrue(player.playWhenReady)

            player.playWhenReady = false
            player.setScrubbingModeEnabled(true)
            assertTrue(player.isScrubbingModeEnabled)
            assertFalse(player.playWhenReady)
            player.setScrubbingModeEnabled(false)
            assertFalse(player.isScrubbingModeEnabled)
            assertFalse(player.playWhenReady)
        } finally {
            player.release()
        }
    }

    @Test
    fun playbackPositionPersistsAcrossRecreatedViewerViewModels() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefsRepo = UserPreferencesRepository(context)
        val firstVm = createViewerViewModel(context, prefsRepo)

        firstVm.savePlaybackPosition(mediaId = 55L, positionMs = 42_750L)
        assertEquals(42_750L, firstVm.getPlaybackPosition(55L))

        // Wait briefly for persistScope DataStore write, then simulate ViewModel destruction & reopen
        val deadline = System.currentTimeMillis() + 3_000L
        while (prefsRepo.userPreferences.first().videoPlaybackPositions[55L] != 42_750L &&
            System.currentTimeMillis() < deadline
        ) {
            delay(20L)
        }

        val secondVm = createViewerViewModel(context, prefsRepo)
        val secondPrefs = secondVm.uiState.first { !it.isLoading }
        assertEquals(42_750L, secondPrefs.preferences.videoPlaybackPositions[55L])
        assertEquals(42_750L, secondVm.getPlaybackPosition(55L))

        secondVm.savePlaybackPosition(mediaId = 55L, positionMs = 0L)
        assertEquals(0L, secondVm.getPlaybackPosition(55L))

        val clearDeadline = System.currentTimeMillis() + 3_000L
        while (prefsRepo.userPreferences.first().videoPlaybackPositions[55L] != null &&
            System.currentTimeMillis() < clearDeadline
        ) {
            delay(20L)
        }
        assertFalse(prefsRepo.userPreferences.first().videoPlaybackPositions.containsKey(55L))
    }

    private fun createViewerViewModel(context: Context, prefsRepo: UserPreferencesRepository): MediaViewerViewModel {
        val emptyRepo = object : MediaRepository {
            override fun getMedia(filter: MediaFilter, sortOrder: MediaSortOrder, includeHidden: Boolean): Flow<List<MediaItem>> =
                flowOf(emptyList())

            override fun getMediaById(id: Long): Flow<MediaItem?> = flowOf(null)

            override fun getMediaByAlbum(albumId: String, sortOrder: MediaSortOrder, includeHidden: Boolean): Flow<List<MediaItem>> =
                flowOf(emptyList())

            override fun searchMedia(query: String, includeHidden: Boolean): Flow<List<MediaItem>> = flowOf(emptyList())

            override fun getAlbums(sortOrder: AlbumSortOrder, includeHidden: Boolean): Flow<List<Album>> = flowOf(emptyList())

            override fun getAlbumById(albumId: String): Flow<Album?> = flowOf(null)

            override fun getExcludedFolders(): Flow<List<ExcludedFolderEntity>> = flowOf(emptyList())

            override fun getRecentlyDeleted(): Flow<List<RecentlyDeletedEntity>> = flowOf(emptyList())

            override suspend fun refreshMedia() = Unit
            override suspend fun recordViewed(item: MediaItem) = Unit
            override suspend fun toggleFavorite(item: MediaItem) = Unit
            override suspend fun togglePinned(item: MediaItem) = Unit
            override suspend fun setMediaHidden(items: List<MediaItem>, hidden: Boolean) = Unit
            override suspend fun createCustomAlbum(name: String, parentAlbumId: Long?): Long = 0L
            override suspend fun renameCustomAlbum(albumId: Long, newName: String) = Unit
            override suspend fun deleteCustomAlbum(albumId: Long) = Unit
            override suspend fun addMediaToCustomAlbum(albumId: Long, items: List<MediaItem>) = Unit
            override suspend fun removeMediaFromCustomAlbum(albumId: Long, mediaId: Long) = Unit
            override suspend fun setAlbumPinned(album: Album, pinned: Boolean) = Unit
            override suspend fun setAlbumHidden(album: Album, hidden: Boolean) = Unit
            override suspend fun setAlbumCover(album: Album, coverUri: String?) = Unit
            override suspend fun excludeFolder(path: String, bucketId: Long?) = Unit
            override suspend fun includeFolder(path: String) = Unit

            override suspend fun copyMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String, stripGps: Boolean): Result<Int> =
                Result.success(0)

            override suspend fun moveMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String): MoveOutcome =
                MoveOutcome.Completed(0)

            override suspend fun renameMediaItem(item: MediaItem, newName: String): RenameOutcome = RenameOutcome.Success

            override suspend fun backupToLocalTrashAndCreateDeleteIntent(
                items: List<MediaItem>,
                moveToTrash: Boolean
            ): DeleteRequestOutcome = DeleteRequestOutcome.Completed(0)

            override suspend fun restoreFromLocalTrash(entity: RecentlyDeletedEntity): Result<Uri> = Result.failure(IllegalStateException())

            override suspend fun permanentlyRemoveTrashItem(entity: RecentlyDeletedEntity) = Unit
            override suspend fun purgeExpiredTrash(nowMs: Long, maxAgeDays: Int): Int = 0
            override suspend fun extractMetadata(item: MediaItem): MediaMetadataInfo = MediaMetadataInfo(item, "MP4", "16:9")
            override suspend fun createGpsStrippedCopy(item: MediaItem): Result<Uri> = Result.failure(IllegalStateException())
            override suspend fun createShareableUri(item: MediaItem, stripGps: Boolean): Result<Uri> =
                Result.failure(IllegalStateException())
            override suspend fun computeFileHashes(uri: Uri): FileHashInfo? = null
        }
        val fakeVaultDao = object : VaultMediaDao {
            override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = flowOf(emptyList())
            override suspend fun getById(id: Long): VaultMediaEntity? = null
            override suspend fun insert(item: VaultMediaEntity): Long = 0L
            override suspend fun deleteById(id: Long) = Unit
        }
        val dataDir = tempFolder.newFolder()
        val langManager = OcrLanguageManager(
            context = context,
            preferencesRepository = prefsRepo,
            downloader = ResumableDownloader(networkProvider = { NetworkTransport.UNMETERED })
        )
        val ocrManager = com.nizhal.gallery.core.media.ocr.OfflineOcrManager.createForTesting(
            context = context,
            dataRootDir = dataDir,
            assetInstaller = {},
            engineRunner = { _, _, _ -> "" }
        )
        return MediaViewerViewModel(
            context = context,
            ioDispatcher = Dispatchers.IO,
            mediaRepository = emptyRepo,
            preferencesRepository = prefsRepo,
            vaultManager = VaultManager(context, fakeVaultDao),
            ocrManager = ocrManager,
            ocrLanguageManager = langManager
        )
    }
}
