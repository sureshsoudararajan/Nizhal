package com.nizhal.gallery.feature.viewer

import android.app.WallpaperManager
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.IoDispatcher
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.ocr.OcrLanguageCatalog
import com.nizhal.gallery.core.media.ocr.OcrLanguageManager
import com.nizhal.gallery.core.media.ocr.OcrLanguageMode
import com.nizhal.gallery.core.media.ocr.OcrLanguagePack
import com.nizhal.gallery.core.media.ocr.OfflineOcrManager
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.media.repository.RenameOutcome
import com.nizhal.gallery.core.security.VaultManager
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class WallpaperTarget { HOME, LOCK, BOTH }

sealed interface OcrDialogState {
    data object Hidden : OcrDialogState
    data object Processing : OcrDialogState
    data class Success(val text: String) : OcrDialogState
    data class Failure(val message: UiText) : OcrDialogState
}

data class MediaViewerUiState(
    val isLoading: Boolean = true,
    val items: List<MediaItem> = emptyList(),
    val initialIndex: Int = 0,
    val currentRotationDegrees: Int = 0,
    val isSlideshowPlaying: Boolean = false,
    val preferences: UserPreferences = UserPreferences(),
    val ocrLanguageMode: OcrLanguageMode = OcrLanguageMode.AUTO,
    val ocrState: OcrDialogState = OcrDialogState.Hidden,
    val installedOcrLanguages: List<OcrLanguagePack> = emptyList(),
    val activeOcrLanguageCode: String? = null,
    val pendingTamilOcrDownload: Boolean = false
)

sealed interface ViewerEvent {
    data class LaunchIntentSender(val intentSender: IntentSender) : ViewerEvent
    data class ShareUri(val uri: Uri, val mimeType: String) : ViewerEvent
    data class ShowMessage(val message: UiText) : ViewerEvent
    data object AdvanceSlideshow : ViewerEvent
    data object CloseViewer : ViewerEvent
}

@HiltViewModel
class MediaViewerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val vaultManager: VaultManager,
    private val ocrManager: OfflineOcrManager,
    private val ocrLanguageManager: OcrLanguageManager
) : ViewModel() {

    private val targetMediaId = MutableStateFlow(-1L)
    private val currentRotation = MutableStateFlow(0)
    private val isSlideshowPlaying = MutableStateFlow(false)
    private val ocrLanguageMode = MutableStateFlow(OcrLanguageMode.AUTO)
    private val activeOcrLanguageCode = MutableStateFlow<String?>(null)
    private val ocrState = MutableStateFlow<OcrDialogState>(OcrDialogState.Hidden)
    private var ocrJob: Job? = null
    private val playbackPositions = ConcurrentHashMap<Long, Long>()
    private val persistScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private var slideshowJob: Job? = null

    private val _events = MutableSharedFlow<ViewerEvent>()
    val events = _events.asSharedFlow()

    private val viewerPrimaryState = combine(
        targetMediaId,
        currentRotation,
        isSlideshowPlaying,
        ocrLanguageMode
    ) { initialId, rotation, slideshow, langMode ->
        ViewerPrimaryTuple(initialId, rotation, slideshow, langMode)
    }

    private val viewerControlsState = combine(
        viewerPrimaryState,
        ocrState,
        activeOcrLanguageCode,
        ocrLanguageManager.observeLanguageItems()
    ) { primary, ocr, activeOcrCode, langItems ->
        ViewerControlsTuple(
            initialId = primary.initialId,
            rotation = primary.rotation,
            slideshow = primary.slideshow,
            langMode = primary.langMode,
            ocr = ocr,
            activeOcrCode = activeOcrCode,
            installedPacks = langItems.filter { it.isInstalled }.map { it.pack }
        )
    }

    val uiState: StateFlow<MediaViewerUiState> = combine(
        mediaRepository.getMedia(filter = MediaFilter.ALL, includeHidden = true),
        preferencesRepository.userPreferences,
        viewerControlsState
    ) { items, prefs, controls ->
        val idx = items.indexOfFirst { it.id == controls.initialId }.coerceAtLeast(0)
        val installedCodes = controls.installedPacks.map { it.code }.toSet()
        val needsTamilDownload = OcrLanguageCatalog.TAMIL_LANGUAGE_CODE in prefs.selectedOcrLanguages &&
            OcrLanguageCatalog.TAMIL_LANGUAGE_CODE !in installedCodes
        MediaViewerUiState(
            isLoading = false,
            items = items,
            initialIndex = idx,
            currentRotationDegrees = controls.rotation,
            isSlideshowPlaying = controls.slideshow,
            preferences = prefs,
            ocrLanguageMode = controls.langMode,
            ocrState = controls.ocr,
            installedOcrLanguages = controls.installedPacks,
            activeOcrLanguageCode = controls.activeOcrCode,
            pendingTamilOcrDownload = needsTamilDownload
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MediaViewerUiState()
    )

    private data class ViewerPrimaryTuple(val initialId: Long, val rotation: Int, val slideshow: Boolean, val langMode: OcrLanguageMode)

    private data class ViewerControlsTuple(
        val initialId: Long,
        val rotation: Int,
        val slideshow: Boolean,
        val langMode: OcrLanguageMode,
        val ocr: OcrDialogState,
        val activeOcrCode: String?,
        val installedPacks: List<OcrLanguagePack>
    )

    fun setInitialMediaId(mediaId: Long) {
        if (targetMediaId.value != mediaId) {
            targetMediaId.value = mediaId
        }
    }

    fun onPageSettled(item: MediaItem) {
        currentRotation.value = 0
        viewModelScope.launch {
            mediaRepository.recordViewed(item)
        }
    }

    fun rotatePreview90() {
        currentRotation.value = (currentRotation.value + 90) % 360
    }

    fun toggleFavorite(item: MediaItem) {
        viewModelScope.launch {
            mediaRepository.toggleFavorite(item)
        }
    }

    fun shareItem(item: MediaItem) {
        viewModelScope.launch {
            val stripGps = uiState.value.preferences.removeExifGpsByDefault
            val uriToShare = mediaRepository.createShareableUri(item, stripGps = stripGps)
                .getOrElse { item.uri.takeIf { u -> "content".equals(u.scheme, ignoreCase = true) } }
            if (uriToShare != null) {
                _events.emit(ViewerEvent.ShareUri(uriToShare, item.mimeType))
            } else {
                _events.emit(ViewerEvent.ShowMessage(UiText.StringResource(UiR.string.unable_to_share_item)))
            }
        }
    }

    fun extractTextFromImage(item: MediaItem, languageMode: OcrLanguageMode = ocrLanguageMode.value) {
        ocrLanguageMode.value = languageMode
        val codeFilter = when (languageMode) {
            OcrLanguageMode.AUTO -> null
            OcrLanguageMode.ENGLISH -> OcrLanguageCatalog.BUNDLED_LANGUAGE_CODE
            OcrLanguageMode.TAMIL -> OcrLanguageCatalog.TAMIL_LANGUAGE_CODE
        }
        extractTextWithLanguageCode(item, codeFilter)
    }

    fun extractTextWithLanguageCode(item: MediaItem, languageCodeFilter: String? = activeOcrLanguageCode.value) {
        if (!item.isImage) return
        activeOcrLanguageCode.value = languageCodeFilter
        ocrJob?.cancel()
        ocrState.value = OcrDialogState.Processing
        ocrJob = viewModelScope.launch {
            var decoded: Bitmap? = null
            val ocrResult = try {
                decoded = withContext(ioDispatcher) {
                    decodeBitmapForOcr(item.uri, currentRotation.value)
                } ?: error("Unable to decode image for OCR")
                val targetCodes = if (languageCodeFilter != null) {
                    listOf(languageCodeFilter)
                } else {
                    uiState.value.preferences.selectedOcrLanguages
                }
                ocrManager.extractText(decoded, targetCodes).getOrThrow()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                val detail = t.message?.takeIf { it.isNotBlank() }
                ocrState.value = OcrDialogState.Failure(
                    if (detail != null) {
                        UiText.DynamicString(detail)
                    } else {
                        UiText.StringResource(UiR.string.ocr_failed)
                    }
                )
                return@launch
            } finally {
                decoded?.let { bmp ->
                    if (!bmp.isRecycled) bmp.recycle()
                }
            }
            ocrState.value = OcrDialogState.Success(ocrResult)
        }
    }

    fun dismissOcrDialog() {
        ocrJob?.cancel()
        ocrState.value = OcrDialogState.Hidden
    }

    fun setWallpaper(item: MediaItem, target: WallpaperTarget) {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching {
                    val bmp = decodeBitmapWithRotation(item.uri, currentRotation.value)
                        ?: error("Unable to decode image for wallpaper")
                    val wm = WallpaperManager.getInstance(context)
                    when (target) {
                        WallpaperTarget.HOME -> wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM)
                        WallpaperTarget.LOCK -> wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_LOCK)
                        WallpaperTarget.BOTH -> {
                            wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM)
                            wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_LOCK)
                        }
                    }
                    bmp.recycle()
                }
            }
            result.onSuccess {
                _events.emit(ViewerEvent.ShowMessage(UiText.StringResource(UiR.string.wallpaper_success)))
            }.onFailure { err ->
                val detail = err.message
                _events.emit(
                    ViewerEvent.ShowMessage(
                        if (detail != null) {
                            UiText.DynamicString(detail)
                        } else {
                            UiText.StringResource(UiR.string.wallpaper_failed)
                        }
                    )
                )
            }
        }
    }

    fun moveToVault(item: MediaItem) {
        viewModelScope.launch {
            val result = vaultManager.encryptAndStore(
                sourceUri = item.uri,
                originalMediaId = item.id,
                originalPath = item.path,
                displayName = item.name,
                mimeType = item.mimeType,
                sizeBytes = item.size,
                isVideo = item.isVideo,
                originalTimestampMs = item.effectiveTimestampMillis
            )
            result.onSuccess {
                when (val outcome = mediaRepository.backupToLocalTrashAndCreateDeleteIntent(listOf(item), moveToTrash = false)) {
                    is DeleteRequestOutcome.RequiresConfirmation -> {
                        pendingConfirmationType = PendingViewerAction.VAULT
                        _events.emit(
                            ViewerEvent.ShowMessage(
                                UiText.StringResource(UiR.string.vault_encrypted_single_confirm_public_delete)
                            )
                        )
                        _events.emit(ViewerEvent.LaunchIntentSender(outcome.intentSender))
                    }
                    is DeleteRequestOutcome.Completed -> {
                        _events.emit(
                            ViewerEvent.ShowMessage(UiText.StringResource(UiR.string.vault_moved_single))
                        )
                    }
                    is DeleteRequestOutcome.Failed -> {
                        _events.emit(
                            ViewerEvent.ShowMessage(UiText.StringResource(UiR.string.vault_encrypted_single_public_kept))
                        )
                    }
                }
            }.onFailure { err ->
                val detail = err.message
                _events.emit(
                    ViewerEvent.ShowMessage(
                        if (detail != null) {
                            UiText.DynamicString(detail)
                        } else {
                            UiText.StringResource(UiR.string.vault_encrypt_failed)
                        }
                    )
                )
            }
        }
    }

    private enum class PendingViewerAction { DELETE, RENAME, VAULT }

    private var pendingDeleteToTrash: Boolean = true
    private var pendingConfirmationType: PendingViewerAction = PendingViewerAction.DELETE

    fun renameItem(item: MediaItem, newName: String) {
        viewModelScope.launch {
            when (val outcome = mediaRepository.renameMediaItem(item, newName)) {
                is RenameOutcome.Success -> {
                    _events.emit(ViewerEvent.ShowMessage(UiText.StringResource(UiR.string.renamed_success_msg)))
                }
                is RenameOutcome.RequiresWritePermission -> {
                    pendingConfirmationType = PendingViewerAction.RENAME
                    _events.emit(ViewerEvent.LaunchIntentSender(outcome.intentSender))
                }
                is RenameOutcome.Failed -> {
                    _events.emit(ViewerEvent.ShowMessage(outcome.error))
                }
            }
        }
    }

    fun deleteItem(item: MediaItem, moveToTrash: Boolean = true) {
        pendingDeleteToTrash = moveToTrash
        pendingConfirmationType = PendingViewerAction.DELETE
        viewModelScope.launch {
            when (val outcome = mediaRepository.backupToLocalTrashAndCreateDeleteIntent(listOf(item), moveToTrash = moveToTrash)) {
                is DeleteRequestOutcome.RequiresConfirmation -> {
                    _events.emit(ViewerEvent.LaunchIntentSender(outcome.intentSender))
                }
                is DeleteRequestOutcome.Completed -> {
                    val msg = if (moveToTrash) {
                        UiText.StringResource(UiR.string.moved_to_trash_single)
                    } else {
                        UiText.StringResource(UiR.string.permanently_deleted_single)
                    }
                    _events.emit(ViewerEvent.ShowMessage(msg))
                    if (uiState.value.items.size <= 1) {
                        _events.emit(ViewerEvent.CloseViewer)
                    }
                }
                is DeleteRequestOutcome.Failed -> {
                    _events.emit(ViewerEvent.ShowMessage(outcome.error))
                }
            }
        }
    }

    fun onDeleteConfirmedBySystem() = onSystemConfirmResult(true)

    fun onSystemConfirmResult(confirmed: Boolean) {
        if (!confirmed) {
            mediaRepository.clearPendingSystemConfirmation()
            return
        }
        val actionType = pendingConfirmationType
        viewModelScope.launch {
            when (val outcome = mediaRepository.completePendingSystemConfirmation()) {
                is DeleteRequestOutcome.RequiresConfirmation -> {
                    _events.emit(ViewerEvent.LaunchIntentSender(outcome.intentSender))
                }
                is DeleteRequestOutcome.Completed -> {
                    mediaRepository.refreshMedia()
                    val msg = when (actionType) {
                        PendingViewerAction.RENAME -> UiText.StringResource(UiR.string.renamed_success_msg)
                        PendingViewerAction.VAULT -> UiText.StringResource(UiR.string.vault_moved_single)
                        PendingViewerAction.DELETE -> if (pendingDeleteToTrash) {
                            UiText.StringResource(UiR.string.moved_to_trash_single)
                        } else {
                            UiText.StringResource(UiR.string.permanently_deleted_single)
                        }
                    }
                    _events.emit(ViewerEvent.ShowMessage(msg))
                    if (actionType != PendingViewerAction.RENAME && uiState.value.items.size <= 1) {
                        _events.emit(ViewerEvent.CloseViewer)
                    }
                }
                is DeleteRequestOutcome.Failed -> {
                    _events.emit(ViewerEvent.ShowMessage(outcome.error))
                }
            }
        }
    }

    fun toggleSlideshow() {
        val next = !isSlideshowPlaying.value
        isSlideshowPlaying.value = next
        slideshowJob?.cancel()
        if (next) {
            slideshowJob = viewModelScope.launch {
                while (isSlideshowPlaying.value) {
                    val intervalMs = uiState.value.preferences.slideshowIntervalSeconds * 1000L
                    delay(intervalMs)
                    _events.emit(ViewerEvent.AdvanceSlideshow)
                }
            }
        }
    }

    fun savePlaybackPosition(mediaId: Long, positionMs: Long) {
        if (mediaId <= 0L) return
        // Keep explicit 0L in memory until DataStore reflects the removal so a stale snapshot cannot resurrect it.
        playbackPositions[mediaId] = positionMs.coerceAtLeast(0L)
        persistScope.launch {
            preferencesRepository.updateVideoPlaybackPosition(mediaId, positionMs)
        }
    }

    fun getPlaybackPosition(mediaId: Long): Long {
        if (mediaId <= 0L) return 0L
        return playbackPositions[mediaId]
            ?: uiState.value.preferences.videoPlaybackPositions[mediaId]
            ?: 0L
    }

    private fun decodeBitmapForOcr(uri: Uri, userRotationDegrees: Int): Bitmap? {
        val exifRotation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        }.getOrDefault(0)
        return decodeBitmapWithRotation(
            uri = uri,
            rotationDegrees = (exifRotation + userRotationDegrees) % 360,
            preferredConfig = Bitmap.Config.ARGB_8888
        )
    }

    private fun decodeBitmapWithRotation(uri: Uri, rotationDegrees: Int, preferredConfig: Bitmap.Config? = null): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        var sample = 1
        while ((opts.outWidth / sample) > 2560 || (opts.outHeight / sample) > 2560) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            if (preferredConfig != null) {
                inPreferredConfig = preferredConfig
            }
        }
        val raw = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null
        val prepared = if (preferredConfig != null && raw.config != preferredConfig) {
            val copy = raw.copy(preferredConfig, false)
            raw.recycle()
            copy ?: return null
        } else {
            raw
        }
        if (rotationDegrees % 360 == 0) return prepared
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        val rotated = Bitmap.createBitmap(prepared, 0, 0, prepared.width, prepared.height, matrix, true)
        if (rotated !== prepared) prepared.recycle()
        return rotated
    }

    override fun onCleared() {
        slideshowJob?.cancel()
        ocrJob?.cancel()
        super.onCleared()
    }
}
