package com.nizhal.gallery.feature.editor

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.database.entity.ExcludedFolderEntity
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.media.model.Album
import com.nizhal.gallery.core.media.model.FileHashInfo
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.model.MediaMetadataInfo
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.media.repository.MoveOutcome
import com.nizhal.gallery.core.media.repository.RenameOutcome
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class EditorViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private val stubRepo = object : MediaRepository {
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
        override suspend fun refreshMedia() {}
        override suspend fun recordViewed(item: MediaItem) {}
        override suspend fun toggleFavorite(item: MediaItem) {}
        override suspend fun togglePinned(item: MediaItem) {}
        override suspend fun setMediaHidden(items: List<MediaItem>, hidden: Boolean) {}
        override suspend fun createCustomAlbum(name: String, parentAlbumId: Long?): Long = 0L
        override suspend fun renameCustomAlbum(albumId: Long, newName: String) {}
        override suspend fun deleteCustomAlbum(albumId: Long) {}
        override suspend fun addMediaToCustomAlbum(albumId: Long, items: List<MediaItem>) {}
        override suspend fun removeMediaFromCustomAlbum(albumId: Long, mediaId: Long) {}
        override suspend fun setAlbumPinned(album: Album, pinned: Boolean) {}
        override suspend fun setAlbumHidden(album: Album, hidden: Boolean) {}
        override suspend fun setAlbumCover(album: Album, coverUri: String?) {}
        override suspend fun excludeFolder(path: String, bucketId: Long?) {}
        override suspend fun includeFolder(path: String) {}
        override suspend fun copyMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String, stripGps: Boolean): Result<Int> =
            Result.success(0)
        override suspend fun moveMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String): MoveOutcome = MoveOutcome.Completed(0)
        override suspend fun renameMediaItem(item: MediaItem, newName: String): RenameOutcome = RenameOutcome.Success
        override suspend fun backupToLocalTrashAndCreateDeleteIntent(items: List<MediaItem>, moveToTrash: Boolean): DeleteRequestOutcome =
            DeleteRequestOutcome.Completed(0)
        override suspend fun restoreFromLocalTrash(entity: RecentlyDeletedEntity): Result<Uri> = Result.failure(IllegalStateException())
        override suspend fun permanentlyRemoveTrashItem(entity: RecentlyDeletedEntity) {}
        override suspend fun purgeExpiredTrash(nowMs: Long, maxAgeDays: Int): Int = 0
        override suspend fun extractMetadata(item: MediaItem): MediaMetadataInfo = throw UnsupportedOperationException()
        override suspend fun createGpsStrippedCopy(item: MediaItem): Result<Uri> = Result.failure(IllegalStateException())
        override suspend fun createShareableUri(item: MediaItem, stripGps: Boolean): Result<Uri> = Result.failure(IllegalStateException())
        override suspend fun computeFileHashes(uri: Uri): FileHashInfo? = null
    }

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `sequential edits keep source bitmap unrecycled and render cleanly`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val imgFile = File(context.cacheDir, "editor_test_sample.png")
        val srcBitmap = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        imgFile.outputStream().use { out ->
            srcBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        srcBitmap.recycle()

        val vm = EditorViewModel(context, testDispatcher, stubRepo)
        vm.loadImage(Uri.fromFile(imgFile).toString())

        val initial = vm.uiState.value
        assertFalse(initial.isLoading)
        assertNotNull(initial.previewBitmap)
        assertNull(initial.errorMessage)

        // Repeated color adjustments without crop/rotate previously recycled baseBitmap!
        vm.setAdjustments(brightness = 20f)
        vm.setAdjustments(contrast = 1.3f)
        vm.setAdjustments(saturation = 1.5f)
        vm.setAdjustments(temperature = -15f)
        EditorFilter.entries.forEach { filter ->
            vm.setFilter(filter)
            val bmp = vm.uiState.value.previewBitmap
            assertNotNull(bmp)
            assertFalse(bmp!!.isRecycled)
        }

        CropAspect.entries.forEach { aspect ->
            vm.setCrop(aspect, 0.75f)
            val bmp = vm.uiState.value.previewBitmap
            assertNotNull(bmp)
            assertFalse(bmp!!.isRecycled)
        }

        vm.rotate90()
        vm.rotateLeft90()
        vm.setStraighten(7.5f)
        vm.toggleFlipHorizontal()
        vm.toggleFlipVertical()
        vm.setAdjustments(fadeAmount = 0.25f, hueShiftDegrees = 30f)
        vm.setEffects(vignetteAmount = 0.4f, blurRadius = 2f, sharpenAmount = 0.3f, pixelateSize = 8)
        vm.setFrame(frameStyle = EditorFrameStyle.POLAROID)
        vm.addStroke(listOf(Offset(0.1f, 0.1f), Offset(0.8f, 0.8f)), Color.Red, 8f)
        vm.addTextAnnotation("Hello", Color.White)
        vm.setWatermark("Nizhal")
        vm.setResizeDimensions(100, 100)

        val edited = vm.uiState.value
        assertTrue(edited.hasChanges)
        assertTrue(edited.canUndo)
        assertNotNull(edited.previewBitmap)
        assertFalse(edited.previewBitmap!!.isRecycled)
        assertEquals(100, edited.previewBitmap!!.width)
        assertEquals(100, edited.previewBitmap!!.height)
        assertNull(edited.errorMessage)

        vm.undo()
        assertTrue(vm.uiState.value.canRedo)
        vm.redo()
        assertEquals(100, vm.uiState.value.params.targetWidth)
        assertNull(vm.uiState.value.errorMessage)
    }

    @Test
    fun `resize preserves aspect ratio when only width, only height, or neither is provided`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val imgFile = File(context.cacheDir, "editor_resize_branch_test.png")
        val srcBitmap = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        imgFile.outputStream().use { out ->
            srcBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        srcBitmap.recycle()

        val vm = EditorViewModel(context, testDispatcher, stubRepo)
        vm.loadImage(Uri.fromFile(imgFile).toString())

        // Width-only resize: 60x? on 3:2 -> 60x40
        vm.setResizeDimensions(width = 60, height = null)
        val widthOnlyBmp = vm.uiState.value.previewBitmap
        assertNotNull(widthOnlyBmp)
        assertEquals(60, widthOnlyBmp?.width)
        assertEquals(40, widthOnlyBmp?.height)

        // Height-only resize: ?x20 on 3:2 -> 30x20
        vm.setResizeDimensions(width = null, height = 20)
        val heightOnlyBmp = vm.uiState.value.previewBitmap
        assertNotNull(heightOnlyBmp)
        assertEquals(30, heightOnlyBmp?.width)
        assertEquals(20, heightOnlyBmp?.height)

        // Neither provided: returns original 120x80
        vm.setResizeDimensions(width = null, height = null)
        val originalBmp = vm.uiState.value.previewBitmap
        assertNotNull(originalBmp)
        assertEquals(120, originalBmp?.width)
        assertEquals(80, originalBmp?.height)
    }

    @Test
    fun `pro editor tools support two-phase undo, auto-enhance, privacy redact, crop rect, and styled text`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val imgFile = File(context.cacheDir, "editor_pro_tools_test.png")
        val srcBitmap = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888)
        imgFile.outputStream().use { out ->
            srcBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        srcBitmap.recycle()

        val vm = EditorViewModel(context, testDispatcher, stubRepo)
        vm.loadImage(Uri.fromFile(imgFile).toString())

        // Histogram calculated on load
        assertNotNull(vm.uiState.value.histogram)

        // Two-phase slider drag collapses multiple updates into a single undo entry
        vm.setProAdjustments(exposure = 0.2f, commitUndo = false)
        vm.setProAdjustments(exposure = 0.5f, commitUndo = false)
        vm.setProAdjustments(exposure = 0.9f, commitUndo = false)
        vm.commitPendingTransaction()
        assertEquals(0.9f, vm.uiState.value.params.exposure, 1e-4f)
        vm.undo()
        assertEquals(0f, vm.uiState.value.params.exposure, 1e-4f)

        // Auto enhance & pro adjustments render cleanly
        vm.autoEnhance()
        vm.setProAdjustments(highlights = -0.3f, shadows = 0.4f, vibrance = 0.35f, tint = 12f, clarity = 0.4f, grainAmount = 0.25f)
        vm.setFilter(EditorFilter.TEAL_ORANGE)
        vm.setFilterIntensity(0.65f)
        assertFalse(vm.uiState.value.previewBitmap!!.isRecycled)

        // Privacy redact & shapes + undoLastStroke
        vm.addStroke(listOf(Offset(0.1f, 0.1f), Offset(0.4f, 0.4f)), Color.Black, 8f, mode = DrawToolMode.PIXELATE_RECT)
        vm.addStroke(listOf(Offset(0.5f, 0.2f), Offset(0.8f, 0.5f)), Color.Black, 8f, mode = DrawToolMode.BLUR_RECT)
        vm.addStroke(listOf(Offset(0.2f, 0.6f), Offset(0.6f, 0.8f)), Color.Red, 6f, mode = DrawToolMode.ARROW)
        assertEquals(3, vm.uiState.value.params.strokes.size)
        vm.undoLastStroke()
        assertEquals(2, vm.uiState.value.params.strokes.size)

        // Styled text overlay drag/update & delete
        val textId = vm.addTextAnnotation("Stamp", Color.Yellow, sizeSp = 24f, backgroundArgb = 0xAA000000.toInt(), isBold = true)
        assertNotNull(textId)
        vm.updateTextOverlay(textId!!) { it.copy(xFraction = 0.3f, yFraction = 0.7f, isItalic = true) }
        assertTrue(vm.uiState.value.params.textOverlays.first().isItalic)
        vm.removeTextOverlay(textId)
        assertTrue(vm.uiState.value.params.textOverlays.isEmpty())

        // Interactive crop rect crops output dimensions accurately
        vm.setCropRect(CropRectNorm(0.25f, 0.25f, 0.75f, 0.75f))
        assertEquals(60, vm.uiState.value.previewBitmap!!.width)
        assertEquals(45, vm.uiState.value.previewBitmap!!.height)

        // Watermark positioning & tiled mode render without error
        vm.setWatermark("Nizhal")
        vm.setWatermarkStyle(position = WatermarkPosition.TILED, opacity = 0.4f, sizeScale = 1.2f)
        assertFalse(vm.uiState.value.previewBitmap!!.isRecycled)
    }
}
