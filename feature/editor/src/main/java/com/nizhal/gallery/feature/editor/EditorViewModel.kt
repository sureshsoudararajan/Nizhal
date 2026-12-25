package com.nizhal.gallery.feature.editor

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.IoDispatcher
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
@Suppress("TooManyFunctions")
class EditorViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val mediaRepository: MediaRepository
) : ViewModel() {

    private var sourceUri: Uri? = null
    private var baseBitmap: Bitmap? = null
    private var previewJob: Job? = null
    private var thumbJob: Job? = null
    private var pendingTransactionStartParams: EditorParams? = null
    private val nextTextId = AtomicLong(1L)
    private val undoStack = ArrayDeque<EditorParams>()
    private val redoStack = ArrayDeque<EditorParams>()

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<EditorEvent>()
    val events = _events.asSharedFlow()

    fun loadImage(uriString: String) {
        if (uriString.isBlank()) {
            _uiState.value = EditorUiState(
                isLoading = false,
                errorMessage = UiText.StringResource(UiR.string.editor_invalid_uri)
            )
            return
        }
        val uri = Uri.parse(uriString)
        if (sourceUri == uri && baseBitmap?.isRecycled == false) return
        previewJob?.cancel()
        thumbJob?.cancel()
        sourceUri = uri
        viewModelScope.launch {
            _uiState.value = EditorUiState(isLoading = true)
            val decoded = withContext(ioDispatcher) { decodeSampled(uri, PREVIEW_MAX_DIM) }
            if (decoded == null || decoded.isRecycled) {
                _uiState.value = EditorUiState(
                    isLoading = false,
                    errorMessage = UiText.StringResource(UiR.string.editor_unable_to_decode)
                )
                return@launch
            }
            baseBitmap = decoded
            undoStack.clear()
            redoStack.clear()
            pendingTransactionStartParams = null
            val initialHist = withContext(ioDispatcher) {
                runCatching { EditorBitmapProcessor.computeHistogram(decoded) }.getOrNull()
            }
            _uiState.value = EditorUiState(
                isLoading = false,
                previewBitmap = decoded,
                originalBitmap = decoded,
                histogram = initialHist,
                sourceWidth = decoded.width,
                sourceHeight = decoded.height,
                params = EditorParams()
            )
            thumbJob = viewModelScope.launch {
                val thumbs = withContext(ioDispatcher) {
                    runCatching { EditorBitmapProcessor.generateFilterThumbnails(decoded) }.getOrDefault(emptyMap())
                }
                _uiState.value = _uiState.value.copy(filterThumbnails = thumbs)
            }
        }
    }

    private fun pushState(newParams: EditorParams, commitUndo: Boolean = true) {
        val current = _uiState.value.params
        if (current == newParams) return
        if (commitUndo) {
            val start = pendingTransactionStartParams ?: current
            pendingTransactionStartParams = null
            if (start != newParams) {
                undoStack.addLast(start)
                if (undoStack.size > MAX_UNDO_STEPS) undoStack.removeFirst()
                redoStack.clear()
            }
        } else if (pendingTransactionStartParams == null) {
            pendingTransactionStartParams = current
        }
        updateRenderedPreview(newParams, computeHist = commitUndo && _uiState.value.showHistogram)
    }

    fun commitPendingTransaction() {
        val start = pendingTransactionStartParams ?: return
        pendingTransactionStartParams = null
        val current = _uiState.value.params
        if (start != current) {
            undoStack.addLast(start)
            if (undoStack.size > MAX_UNDO_STEPS) undoStack.removeFirst()
            redoStack.clear()
        }
        updateRenderedPreview(current, computeHist = _uiState.value.showHistogram)
    }

    fun toggleHistogram() {
        val next = !_uiState.value.showHistogram
        _uiState.value = _uiState.value.copy(showHistogram = next)
        if (next) {
            val bmp = _uiState.value.previewBitmap?.takeUnless { it.isRecycled } ?: return
            viewModelScope.launch {
                val hist = withContext(ioDispatcher) {
                    runCatching { EditorBitmapProcessor.computeHistogram(bmp) }.getOrNull()
                }
                _uiState.value = _uiState.value.copy(histogram = hist)
            }
        }
    }

    fun undo() {
        pendingTransactionStartParams = null
        if (undoStack.isEmpty()) return
        val current = _uiState.value.params
        val prev = undoStack.removeLast()
        redoStack.addLast(current)
        updateRenderedPreview(prev, computeHist = _uiState.value.showHistogram)
    }

    fun redo() {
        pendingTransactionStartParams = null
        if (redoStack.isEmpty()) return
        val current = _uiState.value.params
        val next = redoStack.removeLast()
        undoStack.addLast(current)
        updateRenderedPreview(next, computeHist = _uiState.value.showHistogram)
    }

    fun rotate90() {
        val p = _uiState.value.params
        pushState(p.copy(rotationDegrees = (p.rotationDegrees + 90) % 360))
    }

    fun rotateLeft90() {
        val p = _uiState.value.params
        pushState(p.copy(rotationDegrees = (p.rotationDegrees + 270) % 360))
    }

    fun rotate180() {
        val p = _uiState.value.params
        pushState(p.copy(rotationDegrees = (p.rotationDegrees + 180) % 360))
    }

    fun setStraighten(degrees: Float, commitUndo: Boolean = true) {
        pushState(_uiState.value.params.copy(straightenDegrees = degrees.coerceIn(-45f, 45f)), commitUndo)
    }

    fun toggleFlipHorizontal() {
        val p = _uiState.value.params
        pushState(p.copy(flipHorizontal = !p.flipHorizontal))
    }

    fun toggleFlipVertical() {
        val p = _uiState.value.params
        pushState(p.copy(flipVertical = !p.flipVertical))
    }

    fun setCrop(aspect: CropAspect, cropScale: Float = _uiState.value.params.cropScale, commitUndo: Boolean = true) {
        val p = _uiState.value.params
        pushState(
            p.copy(
                cropAspect = aspect,
                cropScale = cropScale.coerceIn(0.4f, 1f),
                cropRect = CropRectNorm.FULL
            ),
            commitUndo
        )
    }

    fun setCropRect(rect: CropRectNorm, aspect: CropAspect = _uiState.value.params.cropAspect, commitUndo: Boolean = true) {
        pushState(
            _uiState.value.params.copy(
                cropRect = rect.normalized(),
                cropAspect = aspect,
                cropScale = 1f
            ),
            commitUndo
        )
    }

    fun resetCropRect() {
        pushState(_uiState.value.params.copy(cropRect = CropRectNorm.FULL, cropAspect = CropAspect.FREE, cropScale = 1f))
    }

    fun setAdjustments(
        brightness: Float = _uiState.value.params.brightness,
        contrast: Float = _uiState.value.params.contrast,
        saturation: Float = _uiState.value.params.saturation,
        temperature: Float = _uiState.value.params.temperature,
        fadeAmount: Float = _uiState.value.params.fadeAmount,
        hueShiftDegrees: Float = _uiState.value.params.hueShiftDegrees,
        commitUndo: Boolean = true
    ) {
        pushState(
            _uiState.value.params.copy(
                brightness = brightness.coerceIn(-100f, 100f),
                contrast = contrast.coerceIn(0.5f, 2.0f),
                saturation = saturation.coerceIn(0f, 2.0f),
                temperature = temperature.coerceIn(-50f, 50f),
                fadeAmount = fadeAmount.coerceIn(0f, 0.7f),
                hueShiftDegrees = hueShiftDegrees.coerceIn(-180f, 180f)
            ),
            commitUndo
        )
    }

    @Suppress("LongParameterList")
    fun setProAdjustments(
        exposure: Float = _uiState.value.params.exposure,
        highlights: Float = _uiState.value.params.highlights,
        shadows: Float = _uiState.value.params.shadows,
        blackPoint: Float = _uiState.value.params.blackPoint,
        whitePoint: Float = _uiState.value.params.whitePoint,
        vibrance: Float = _uiState.value.params.vibrance,
        tint: Float = _uiState.value.params.tint,
        clarity: Float = _uiState.value.params.clarity,
        grainAmount: Float = _uiState.value.params.grainAmount,
        commitUndo: Boolean = true
    ) {
        val bp = blackPoint.coerceIn(0f, 0.4f)
        val wp = whitePoint.coerceIn((bp + 0.2f).coerceAtMost(0.99f), 1f)
        pushState(
            _uiState.value.params.copy(
                exposure = exposure.coerceIn(-2f, 2f),
                highlights = highlights.coerceIn(-1f, 1f),
                shadows = shadows.coerceIn(-1f, 1f),
                blackPoint = bp,
                whitePoint = wp,
                vibrance = vibrance.coerceIn(-1f, 1f),
                tint = tint.coerceIn(-50f, 50f),
                clarity = clarity.coerceIn(0f, 1f),
                grainAmount = grainAmount.coerceIn(0f, 1f)
            ),
            commitUndo
        )
    }

    fun autoEnhance() {
        val base = baseBitmap?.takeUnless { it.isRecycled } ?: return
        viewModelScope.launch {
            val enhanced = withContext(ioDispatcher) {
                EditorBitmapProcessor.computeAutoEnhanceParams(base, _uiState.value.params)
            }
            pushState(enhanced, commitUndo = true)
        }
    }

    fun setEffects(
        vignetteAmount: Float = _uiState.value.params.vignetteAmount,
        blurRadius: Float = _uiState.value.params.blurRadius,
        sharpenAmount: Float = _uiState.value.params.sharpenAmount,
        pixelateSize: Int = _uiState.value.params.pixelateSize,
        commitUndo: Boolean = true
    ) {
        pushState(
            _uiState.value.params.copy(
                vignetteAmount = vignetteAmount.coerceIn(0f, 1f),
                blurRadius = blurRadius.coerceIn(0f, 16f),
                sharpenAmount = sharpenAmount.coerceIn(0f, 1f),
                pixelateSize = pixelateSize.coerceIn(0, 32)
            ),
            commitUndo
        )
    }

    fun setFrame(
        frameStyle: EditorFrameStyle = _uiState.value.params.frameStyle,
        frameColorArgb: Int = _uiState.value.params.frameColorArgb
    ) {
        pushState(_uiState.value.params.copy(frameStyle = frameStyle, frameColorArgb = frameColorArgb))
    }

    fun resetAllEdits() {
        pushState(EditorParams())
    }

    fun setFilter(filter: EditorFilter) {
        pushState(_uiState.value.params.copy(filter = filter))
    }

    fun setFilterIntensity(intensity: Float, commitUndo: Boolean = true) {
        pushState(_uiState.value.params.copy(filterIntensity = intensity.coerceIn(0f, 1f)), commitUndo)
    }

    fun addStroke(points: List<Offset>, color: Color, strokeWidth: Float, alpha: Float = 1f, mode: DrawToolMode = DrawToolMode.PEN) {
        if (points.size < 2) return
        val p = _uiState.value.params
        val updated = p.strokes + StrokePath(points, color.toArgb(), strokeWidth, alpha.coerceIn(0.1f, 1f), mode)
        pushState(p.copy(strokes = updated))
    }

    fun undoLastStroke() {
        val p = _uiState.value.params
        if (p.strokes.isEmpty()) return
        pushState(p.copy(strokes = p.strokes.dropLast(1)))
    }

    fun clearStrokes() {
        val p = _uiState.value.params
        if (p.strokes.isEmpty()) return
        pushState(p.copy(strokes = emptyList()))
    }

    fun addTextAnnotation(
        text: String,
        color: Color,
        sizeSp: Float = 28f,
        backgroundArgb: Int? = null,
        isBold: Boolean = false,
        isItalic: Boolean = false
    ): Long? {
        if (text.isBlank()) return null
        val p = _uiState.value.params
        val id = nextTextId.getAndIncrement()
        val yOffset = (0.25f + (p.textOverlays.size % 4) * 0.16f).coerceAtMost(0.85f)
        val overlay = TextOverlay(
            text = text.trim(),
            colorArgb = color.toArgb(),
            textSizeSp = sizeSp.coerceIn(12f, 72f),
            yFraction = yOffset,
            xFraction = 0.5f,
            backgroundArgb = backgroundArgb,
            isBold = isBold,
            isItalic = isItalic,
            id = id
        )
        pushState(p.copy(textOverlays = p.textOverlays + overlay))
        return id
    }

    fun updateTextOverlay(id: Long, commitUndo: Boolean = true, transform: (TextOverlay) -> TextOverlay) {
        val p = _uiState.value.params
        val updated = p.textOverlays.map { if (it.id == id) transform(it) else it }
        pushState(p.copy(textOverlays = updated), commitUndo = commitUndo)
    }

    fun removeTextOverlay(id: Long) {
        val p = _uiState.value.params
        val updated = p.textOverlays.filterNot { it.id == id }
        pushState(p.copy(textOverlays = updated))
    }

    fun setWatermark(text: String) {
        pushState(_uiState.value.params.copy(watermarkText = text.trim()))
    }

    fun setWatermarkStyle(
        position: WatermarkPosition = _uiState.value.params.watermarkPosition,
        opacity: Float = _uiState.value.params.watermarkOpacity,
        sizeScale: Float = _uiState.value.params.watermarkSizeScale,
        commitUndo: Boolean = true
    ) {
        pushState(
            _uiState.value.params.copy(
                watermarkPosition = position,
                watermarkOpacity = opacity.coerceIn(0.1f, 1f),
                watermarkSizeScale = sizeScale.coerceIn(0.5f, 2.2f)
            ),
            commitUndo
        )
    }

    fun setResizeDimensions(width: Int?, height: Int?) {
        val current = _uiState.value.previewBitmap
        val refW = (current?.width ?: _uiState.value.sourceWidth).coerceAtLeast(1)
        val refH = (current?.height ?: _uiState.value.sourceHeight).coerceAtLeast(1)
        val resolvedW = when {
            width != null && width > 0 -> width.coerceIn(1, 8192)
            height != null && height > 0 -> ((height.toFloat() * refW) / refH).toInt().coerceIn(1, 8192)
            else -> null
        }
        val resolvedH = when {
            height != null && height > 0 -> height.coerceIn(1, 8192)
            width != null && width > 0 -> ((width.toFloat() * refH) / refW).toInt().coerceIn(1, 8192)
            else -> null
        }
        pushState(_uiState.value.params.copy(targetWidth = resolvedW, targetHeight = resolvedH))
    }

    fun estimateExportSize(options: ExportOptions) {
        val bmp = _uiState.value.previewBitmap?.takeUnless { it.isRecycled } ?: return
        viewModelScope.launch {
            val estimate = withContext(ioDispatcher) {
                runCatching {
                    val buf = ByteArrayOutputStream()
                    val format = resolveCompressFormat(options.format)
                    val q = if (options.format == ExportFormat.PNG) 100 else options.quality.coerceIn(50, 100)
                    bmp.compress(format, q, buf)
                    val sampleBytes = buf.size().toLong()
                    val fullScaleW = (_uiState.value.params.targetWidth ?: _uiState.value.sourceWidth).coerceAtLeast(1)
                    val fullScaleH = (_uiState.value.params.targetHeight ?: _uiState.value.sourceHeight).coerceAtLeast(1)
                    val areaRatio = (fullScaleW.toDouble() * fullScaleH.toDouble()) /
                        (bmp.width.coerceAtLeast(1).toDouble() * bmp.height.coerceAtLeast(1).toDouble())
                    (sampleBytes * areaRatio.coerceIn(0.25, 16.0)).toLong()
                }.getOrNull()
            }
            _uiState.value = _uiState.value.copy(estimatedExportBytes = estimate)
        }
    }

    private var cropEditingMode: Boolean = false

    fun setCropEditingMode(active: Boolean) {
        if (cropEditingMode == active) return
        cropEditingMode = active
        updateRenderedPreview(_uiState.value.params, computeHist = false)
    }

    private fun updateRenderedPreview(params: EditorParams, computeHist: Boolean = false) {
        val base = baseBitmap ?: return
        if (base.isRecycled) {
            _uiState.value = _uiState.value.copy(
                errorMessage = UiText.StringResource(UiR.string.editor_source_unavailable)
            )
            return
        }
        previewJob?.cancel()
        _uiState.value = _uiState.value.copy(
            params = params,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
            hasChanges = params != EditorParams()
        )
        val shouldApplyCrop = !cropEditingMode
        previewJob = viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching {
                    val rendered = EditorBitmapProcessor.renderBitmap(base, params, applyCrop = shouldApplyCrop)
                    val hist = if (computeHist) EditorBitmapProcessor.computeHistogram(rendered) else null
                    rendered to hist
                }
            }
            result.onSuccess { (rendered, hist) ->
                _uiState.value = _uiState.value.copy(
                    previewBitmap = rendered,
                    histogram = hist ?: _uiState.value.histogram,
                    params = params,
                    canUndo = undoStack.isNotEmpty(),
                    canRedo = redoStack.isNotEmpty(),
                    hasChanges = params != EditorParams()
                )
            }.onFailure { err ->
                val detail = err.message
                _uiState.value = _uiState.value.copy(
                    errorMessage = if (detail != null) {
                        UiText.DynamicString(detail)
                    } else {
                        UiText.StringResource(UiR.string.editor_render_failed)
                    }
                )
            }
        }
    }

    fun saveAsCopy() {
        saveWithOptions(ExportOptions(format = ExportFormat.JPEG, quality = 94, preserveExif = true, stripGps = true))
    }

    fun saveWithOptions(options: ExportOptions) {
        val uri = sourceUri ?: return
        val params = _uiState.value.params
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true)
            val result = withContext(ioDispatcher) {
                runCatching {
                    val fullSource = decodeSampled(uri, EXPORT_MAX_DIM) ?: baseBitmap ?: error("Cannot decode original")
                    check(!fullSource.isRecycled) { "Source bitmap was recycled" }
                    val outBmp = EditorBitmapProcessor.renderBitmap(fullSource, params, forExport = true)

                    val fileName = "Nizhal_Edit_${System.currentTimeMillis()}.${options.format.extension}"
                    val tempFile = File.createTempFile("nizhal_edit_", ".${options.format.extension}", context.cacheDir)
                    try {
                        val compressFormat = resolveCompressFormat(options.format)
                        val quality = if (options.format == ExportFormat.PNG) 100 else options.quality.coerceIn(50, 100)
                        FileOutputStream(tempFile).use { fos ->
                            outBmp.compress(compressFormat, quality, fos)
                        }
                        if (options.format == ExportFormat.JPEG && options.preserveExif) {
                            copySafeExif(uri, tempFile, stripGps = options.stripGps)
                        }

                        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        } else {
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                        }
                        val values = ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                            put(MediaStore.MediaColumns.MIME_TYPE, options.format.mimeType)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NizhalEdited")
                                put(MediaStore.MediaColumns.IS_PENDING, 1)
                            }
                        }
                        val outUri = context.contentResolver.insert(collection, values)
                            ?: error("Unable to create MediaStore output")
                        context.contentResolver.openOutputStream(outUri)?.use { out ->
                            tempFile.inputStream().use { it.copyTo(out) }
                        } ?: error("Failed writing edited copy")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            values.clear()
                            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                            context.contentResolver.update(outUri, values, null, null)
                        }
                        if (outBmp !== fullSource && outBmp !== baseBitmap) outBmp.recycle()
                        if (fullSource !== baseBitmap) fullSource.recycle()
                        mediaRepository.refreshMedia()
                        outUri
                    } finally {
                        tempFile.delete()
                    }
                }
            }
            result.onSuccess { savedUri ->
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    hasChanges = false,
                    savedMessage = UiText.StringResource(UiR.string.editor_saved_copy)
                )
                if (options.shareAfterSave) {
                    _events.emit(EditorEvent.ShareSavedUri(savedUri, options.format.mimeType))
                }
            }.onFailure { err ->
                val detail = err.message
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    errorMessage = if (detail != null) {
                        UiText.DynamicString(detail)
                    } else {
                        UiText.StringResource(UiR.string.editor_save_failed)
                    }
                )
            }
        }
    }

    private fun copySafeExif(sourceUri: Uri, targetJpeg: File, stripGps: Boolean) {
        runCatching {
            val srcExif = context.contentResolver.openInputStream(sourceUri)?.use { ExifInterface(it) } ?: return
            val dstExif = ExifInterface(targetJpeg)
            SAFE_EXIF_TAGS.forEach { tag ->
                val value = srcExif.getAttribute(tag)
                if (!value.isNullOrEmpty()) dstExif.setAttribute(tag, value)
            }
            dstExif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            if (!stripGps) {
                GPS_EXIF_TAGS.forEach { tag ->
                    val value = srcExif.getAttribute(tag)
                    if (!value.isNullOrEmpty()) dstExif.setAttribute(tag, value)
                }
            } else {
                GPS_EXIF_TAGS.forEach { tag -> dstExif.setAttribute(tag, null) }
            }
            dstExif.saveAttributes()
        }
    }

    private fun resolveCompressFormat(format: ExportFormat): Bitmap.CompressFormat = when (format) {
        ExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
        ExportFormat.PNG -> Bitmap.CompressFormat.PNG
        ExportFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
    }

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(savedMessage = null, errorMessage = null)
    }

    private fun decodeSampled(uri: Uri, maxDim: Int): Bitmap? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        var sample = 1
        while ((opts.outWidth / sample) > maxDim || (opts.outHeight / sample) > maxDim) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val orientationMatrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    postRotate(90f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    postRotate(270f)
                    postScale(-1f, 1f)
                }
            }
        }
        if (orientationMatrix.isIdentity) {
            decoded
        } else {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, orientationMatrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        }
    }.getOrNull()

    companion object {
        private const val PREVIEW_MAX_DIM = 1600
        private const val EXPORT_MAX_DIM = 4096
        private const val MAX_UNDO_STEPS = 30

        private val SAFE_EXIF_TAGS = listOf(
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_WHITE_BALANCE,
            ExifInterface.TAG_FLASH,
            ExifInterface.TAG_LENS_MODEL
        )

        private val GPS_EXIF_TAGS = listOf(
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_TIMESTAMP,
            ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_PROCESSING_METHOD
        )
    }
}
