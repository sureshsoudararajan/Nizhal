package com.nizhal.gallery.feature.editor

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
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
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class CropAspect(@param:androidx.annotation.StringRes val labelRes: Int, val label: String, val ratio: Float?) {
    FREE(UiR.string.crop_free, "Free", null),
    SQUARE(UiR.string.crop_square, "1:1", 1f),
    FOUR_THREE(UiR.string.crop_4_3, "4:3", 4f / 3f),
    SIXTEEN_NINE(UiR.string.crop_16_9, "16:9", 16f / 9f),
    THREE_TWO(UiR.string.crop_3_2, "3:2", 3f / 2f)
}

enum class EditorFilter(@param:androidx.annotation.StringRes val labelRes: Int, val label: String) {
    ORIGINAL(UiR.string.filter_original, "Original"),
    WARM(UiR.string.filter_warm, "Warm"),
    COOL(UiR.string.filter_cool, "Cool"),
    GOLDEN(UiR.string.editor_filter_golden, "Golden"),
    VINTAGE(UiR.string.filter_vintage, "Vintage"),
    FADED(UiR.string.editor_filter_faded, "Faded"),
    BW(UiR.string.filter_bw, "B&W"),
    NOIR(UiR.string.editor_filter_noir, "Noir"),
    SEPIA(UiR.string.filter_sepia, "Sepia"),
    VIVID(UiR.string.filter_vivid, "Vivid"),
    DRAMATIC(UiR.string.filter_dramatic, "Dramatic"),
    NEGATIVE(UiR.string.editor_filter_negative, "Negative")
}

enum class EditorFrameStyle(@param:androidx.annotation.StringRes val labelRes: Int, val label: String) {
    NONE(UiR.string.editor_frame_none, "None"),
    THIN(UiR.string.editor_frame_thin, "Thin"),
    MEDIUM(UiR.string.editor_frame_medium, "Medium"),
    WIDE(UiR.string.editor_frame_wide, "Wide"),
    POLAROID(UiR.string.editor_frame_polaroid, "Polaroid")
}

data class StrokePath(val pointsNormalized: List<Offset>, val colorArgb: Int, val strokeWidth: Float)

data class TextOverlay(val text: String, val colorArgb: Int, val textSizeSp: Float, val yFraction: Float = 0.5f)

data class EditorParams(
    val rotationDegrees: Int = 0,
    val straightenDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val cropAspect: CropAspect = CropAspect.FREE,
    val cropScale: Float = 1f, // 0.4..1.0 center crop zoom
    val brightness: Float = 0f, // -100..100
    val contrast: Float = 1f, // 0.5..2.0
    val saturation: Float = 1f, // 0.0..2.0
    val temperature: Float = 0f, // -50..50
    val fadeAmount: Float = 0f, // 0.0..0.7
    val hueShiftDegrees: Float = 0f, // -180..180
    val filter: EditorFilter = EditorFilter.ORIGINAL,
    val vignetteAmount: Float = 0f, // 0..1
    val blurRadius: Float = 0f, // 0..16
    val sharpenAmount: Float = 0f, // 0..1
    val pixelateSize: Int = 0, // 0..32
    val frameStyle: EditorFrameStyle = EditorFrameStyle.NONE,
    val frameColorArgb: Int = android.graphics.Color.WHITE,
    val strokes: List<StrokePath> = emptyList(),
    val textOverlays: List<TextOverlay> = emptyList(),
    val watermarkText: String = "",
    val targetWidth: Int? = null,
    val targetHeight: Int? = null
)

data class EditorUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val previewBitmap: Bitmap? = null,
    val originalBitmap: Bitmap? = null,
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val params: EditorParams = EditorParams(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val hasChanges: Boolean = false,
    val savedMessage: UiText? = null,
    val errorMessage: UiText? = null
)

@HiltViewModel
class EditorViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    private val mediaRepository: MediaRepository
) : ViewModel() {

    private var sourceUri: Uri? = null
    private var baseBitmap: Bitmap? = null
    private var previewJob: Job? = null
    private val undoStack = ArrayDeque<EditorParams>()
    private val redoStack = ArrayDeque<EditorParams>()

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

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
        sourceUri = uri
        viewModelScope.launch {
            _uiState.value = EditorUiState(isLoading = true)
            val decoded = withContext(ioDispatcher) { decodeSampled(uri, 1600) }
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
            _uiState.value = EditorUiState(
                isLoading = false,
                previewBitmap = decoded,
                originalBitmap = decoded,
                sourceWidth = decoded.width,
                sourceHeight = decoded.height,
                params = EditorParams()
            )
        }
    }

    private fun pushState(newParams: EditorParams) {
        val current = _uiState.value.params
        if (current == newParams) return
        undoStack.addLast(current)
        if (undoStack.size > 30) undoStack.removeFirst()
        redoStack.clear()
        updateRenderedPreview(newParams)
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val current = _uiState.value.params
        val prev = undoStack.removeLast()
        redoStack.addLast(current)
        updateRenderedPreview(prev)
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val current = _uiState.value.params
        val next = redoStack.removeLast()
        undoStack.addLast(current)
        updateRenderedPreview(next)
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

    fun setStraighten(degrees: Float) {
        val clamped = degrees.coerceIn(-45f, 45f)
        pushState(_uiState.value.params.copy(straightenDegrees = clamped))
    }

    fun toggleFlipHorizontal() {
        val p = _uiState.value.params
        pushState(p.copy(flipHorizontal = !p.flipHorizontal))
    }

    fun toggleFlipVertical() {
        val p = _uiState.value.params
        pushState(p.copy(flipVertical = !p.flipVertical))
    }

    fun setCrop(aspect: CropAspect, cropScale: Float = _uiState.value.params.cropScale) {
        pushState(_uiState.value.params.copy(cropAspect = aspect, cropScale = cropScale.coerceIn(0.4f, 1f)))
    }

    fun setAdjustments(
        brightness: Float = _uiState.value.params.brightness,
        contrast: Float = _uiState.value.params.contrast,
        saturation: Float = _uiState.value.params.saturation,
        temperature: Float = _uiState.value.params.temperature,
        fadeAmount: Float = _uiState.value.params.fadeAmount,
        hueShiftDegrees: Float = _uiState.value.params.hueShiftDegrees
    ) {
        pushState(
            _uiState.value.params.copy(
                brightness = brightness,
                contrast = contrast,
                saturation = saturation,
                temperature = temperature,
                fadeAmount = fadeAmount.coerceIn(0f, 0.7f),
                hueShiftDegrees = hueShiftDegrees.coerceIn(-180f, 180f)
            )
        )
    }

    fun setEffects(
        vignetteAmount: Float = _uiState.value.params.vignetteAmount,
        blurRadius: Float = _uiState.value.params.blurRadius,
        sharpenAmount: Float = _uiState.value.params.sharpenAmount,
        pixelateSize: Int = _uiState.value.params.pixelateSize
    ) {
        pushState(
            _uiState.value.params.copy(
                vignetteAmount = vignetteAmount.coerceIn(0f, 1f),
                blurRadius = blurRadius.coerceIn(0f, 16f),
                sharpenAmount = sharpenAmount.coerceIn(0f, 1f),
                pixelateSize = pixelateSize.coerceIn(0, 32)
            )
        )
    }

    fun setFrame(
        frameStyle: EditorFrameStyle = _uiState.value.params.frameStyle,
        frameColorArgb: Int = _uiState.value.params.frameColorArgb
    ) {
        pushState(
            _uiState.value.params.copy(
                frameStyle = frameStyle,
                frameColorArgb = frameColorArgb
            )
        )
    }

    fun resetAllEdits() {
        pushState(EditorParams())
    }

    fun setFilter(filter: EditorFilter) {
        pushState(_uiState.value.params.copy(filter = filter))
    }

    fun addStroke(points: List<Offset>, color: Color, strokeWidth: Float) {
        if (points.size < 2) return
        val p = _uiState.value.params
        val updated = p.strokes + StrokePath(points, color.toArgb(), strokeWidth)
        pushState(p.copy(strokes = updated))
    }

    fun addTextAnnotation(text: String, color: Color, sizeSp: Float = 28f) {
        if (text.isBlank()) return
        val p = _uiState.value.params
        val yOffset = (0.25f + (p.textOverlays.size % 4) * 0.16f).coerceAtMost(0.85f)
        pushState(p.copy(textOverlays = p.textOverlays + TextOverlay(text.trim(), color.toArgb(), sizeSp, yOffset)))
    }

    fun setWatermark(text: String) {
        pushState(_uiState.value.params.copy(watermarkText = text.trim()))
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

    private fun updateRenderedPreview(params: EditorParams) {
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
        previewJob = viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { renderBitmap(base, params) }
            }
            result.onSuccess { rendered ->
                _uiState.value = _uiState.value.copy(
                    previewBitmap = rendered,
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
        val uri = sourceUri ?: return
        val params = _uiState.value.params
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSaving = true)
            val result = withContext(ioDispatcher) {
                runCatching {
                    val fullSource = decodeSampled(uri, 4096) ?: baseBitmap ?: error("Cannot decode original")
                    check(!fullSource.isRecycled) { "Source bitmap was recycled" }
                    val outBmp = renderBitmap(fullSource, params, forExport = true)

                    val fileName = "Nizhal_Edit_${System.currentTimeMillis()}.jpg"
                    val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    } else {
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    }
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NizhalEdited")
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                    }
                    val outUri = context.contentResolver.insert(collection, values)
                        ?: error("Unable to create MediaStore output")
                    context.contentResolver.openOutputStream(outUri)?.use { out ->
                        outBmp.compress(Bitmap.CompressFormat.JPEG, 94, out)
                    } ?: error("Failed writing edited copy")

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        context.contentResolver.update(outUri, values, null, null)
                    }
                    if (outBmp !== fullSource && outBmp !== baseBitmap) outBmp.recycle()
                    if (fullSource !== baseBitmap) fullSource.recycle()
                    mediaRepository.refreshMedia()
                }
            }
            result.onSuccess {
                _uiState.value = _uiState.value.copy(
                    isSaving = false,
                    hasChanges = false,
                    savedMessage = UiText.StringResource(UiR.string.editor_saved_copy)
                )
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

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(savedMessage = null, errorMessage = null)
    }

    private fun renderBitmap(source: Bitmap, params: EditorParams, forExport: Boolean = false): Bitmap {
        check(!source.isRecycled && source.width > 0 && source.height > 0) {
            "Source image is no longer valid"
        }

        // 1. Rotation, Straighten & Flip
        val matrix = Matrix().apply {
            if (params.rotationDegrees != 0) postRotate(params.rotationDegrees.toFloat())
            val sx = if (params.flipHorizontal) -1f else 1f
            val sy = if (params.flipVertical) -1f else 1f
            if (sx != 1f || sy != 1f) postScale(sx, sy)
        }
        val orthoTransformed = if (!matrix.isIdentity) {
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        } else {
            source
        }
        val transformed = if (abs(params.straightenDegrees) >= 0.2f) {
            val rad = abs(params.straightenDegrees) * PI / 180.0
            val zoomScale = (cos(rad) + sin(rad)).toFloat().coerceAtLeast(1f)
            val sBmp = Bitmap.createBitmap(
                orthoTransformed.width.coerceAtLeast(1),
                orthoTransformed.height.coerceAtLeast(1),
                Bitmap.Config.ARGB_8888
            )
            val sCanvas = Canvas(sBmp)
            val sMatrix = Matrix().apply {
                val cx = orthoTransformed.width / 2f
                val cy = orthoTransformed.height / 2f
                postTranslate(-cx, -cy)
                postScale(zoomScale, zoomScale)
                postRotate(params.straightenDegrees)
                postTranslate(cx, cy)
            }
            sCanvas.drawBitmap(orthoTransformed, sMatrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            if (orthoTransformed !== source) orthoTransformed.recycle()
            sBmp
        } else {
            orthoTransformed
        }

        // 2. Center Crop (Aspect + Scale)
        val targetAspect = params.cropAspect.ratio
        val baseW = transformed.width.coerceAtLeast(1)
        val baseH = transformed.height.coerceAtLeast(1)
        val (rawCropW, rawCropH) = if (targetAspect != null) {
            val currentAspect = baseW.toFloat() / baseH.toFloat()
            val w = if (currentAspect > targetAspect) (baseH * targetAspect).toInt() else baseW
            val h = if (currentAspect > targetAspect) baseH else (baseW / targetAspect).toInt()
            (w * params.cropScale).toInt() to (h * params.cropScale).toInt()
        } else {
            (baseW * params.cropScale).toInt() to (baseH * params.cropScale).toInt()
        }
        val cropW = rawCropW.coerceIn(1, baseW)
        val cropH = rawCropH.coerceIn(1, baseH)
        val cropX = ((baseW - cropW) / 2).coerceIn(0, (baseW - cropW).coerceAtLeast(0))
        val cropY = ((baseH - cropH) / 2).coerceIn(0, (baseH - cropH).coerceAtLeast(0))
        val cropped = Bitmap.createBitmap(transformed, cropX, cropY, cropW, cropH)
        // Bitmap.createBitmap(bmp, 0, 0, w, h) may return bmp itself; never recycle source!
        if (transformed !== source && transformed !== cropped) {
            transformed.recycle()
        }

        // 3. Color Matrix (Brightness, Contrast, Saturation, Temperature, Filter)
        var out = Bitmap.createBitmap(cropped.width.coerceAtLeast(1), cropped.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(buildColorMatrix(params))
        }
        canvas.drawBitmap(cropped, 0f, 0f, paint)
        if (cropped !== source) {
            cropped.recycle()
        }

        // 3b. Sharpen, Blur, Pixelate & Vignette effects
        if (params.sharpenAmount > 0.02f) {
            applySharpen(out, params.sharpenAmount)
        }
        if (params.blurRadius >= 1f) {
            applyBoxBlur(out, params.blurRadius.toInt().coerceIn(1, 16))
        }
        if (params.pixelateSize >= 4) {
            val block = params.pixelateSize.coerceIn(4, 32)
            val tinyW = (out.width / block).coerceAtLeast(4)
            val tinyH = (out.height / block).coerceAtLeast(4)
            val tiny = Bitmap.createScaledBitmap(out, tinyW, tinyH, true)
            val mosaic = Bitmap.createScaledBitmap(tiny, out.width, out.height, false)
            tiny.recycle()
            canvas.drawBitmap(mosaic, 0f, 0f, null)
            mosaic.recycle()
        }
        if (params.vignetteAmount > 0.02f) {
            val cx = out.width / 2f
            val cy = out.height / 2f
            val radius = maxOf(cx, cy) * 1.15f
            val edgeAlpha = (params.vignetteAmount.coerceIn(0f, 1f) * 215f).toInt()
            val vigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    cx,
                    cy,
                    radius.coerceAtLeast(1f),
                    intArrayOf(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.argb(edgeAlpha / 3, 0, 0, 0),
                        android.graphics.Color.argb(edgeAlpha, 0, 0, 0)
                    ),
                    floatArrayOf(0.45f, 0.78f, 1.0f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), vigPaint)
        }

        // 4. Drawing Strokes
        params.strokes.forEach { stroke ->
            if (stroke.pointsNormalized.size >= 2) {
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = stroke.colorArgb
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    strokeWidth = stroke.strokeWidth * (out.width / 400f)
                }
                val path = Path()
                stroke.pointsNormalized.forEachIndexed { idx, pt ->
                    val px = pt.x * out.width
                    val py = pt.y * out.height
                    if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                canvas.drawPath(path, strokePaint)
            }
        }

        // 5. Text Overlays
        params.textOverlays.forEach { overlay ->
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = overlay.colorArgb
                textSize = overlay.textSizeSp * (out.width / 320f)
                textAlign = Paint.Align.CENTER
                setShadowLayer(4f, 1f, 2f, android.graphics.Color.BLACK)
            }
            canvas.drawText(overlay.text, out.width / 2f, out.height * overlay.yFraction, textPaint)
        }

        // 6. Watermark
        if (params.watermarkText.isNotBlank()) {
            val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(180, 255, 255, 255)
                textSize = (out.width * 0.045f).coerceAtLeast(18f)
                textAlign = Paint.Align.RIGHT
                setShadowLayer(3f, 1f, 1f, android.graphics.Color.BLACK)
            }
            canvas.drawText(
                params.watermarkText,
                out.width - out.width * 0.04f,
                out.height - out.height * 0.04f,
                wmPaint
            )
        }

        // 6b. Decorative Border / Frame
        if (params.frameStyle != EditorFrameStyle.NONE) {
            val minSide = minOf(out.width, out.height).coerceAtLeast(1)
            val padSide = when (params.frameStyle) {
                EditorFrameStyle.THIN -> (minSide * 0.025f).toInt().coerceAtLeast(4)
                EditorFrameStyle.MEDIUM -> (minSide * 0.055f).toInt().coerceAtLeast(8)
                EditorFrameStyle.WIDE -> (minSide * 0.10f).toInt().coerceAtLeast(14)
                EditorFrameStyle.POLAROID -> (minSide * 0.055f).toInt().coerceAtLeast(8)
                EditorFrameStyle.NONE -> 0
            }
            val padBottom = if (params.frameStyle == EditorFrameStyle.POLAROID) {
                (minSide * 0.19f).toInt().coerceAtLeast(padSide * 3)
            } else {
                padSide
            }
            val framed = Bitmap.createBitmap(
                out.width + padSide * 2,
                out.height + padSide + padBottom,
                Bitmap.Config.ARGB_8888
            )
            val fCanvas = Canvas(framed)
            fCanvas.drawColor(params.frameColorArgb)
            fCanvas.drawBitmap(out, padSide.toFloat(), padSide.toFloat(), null)
            if (out !== source) out.recycle()
            out = framed
        }

        // 7. Resize
        val reqW = params.targetWidth?.takeIf { it > 0 }?.coerceIn(1, 8192)
        val reqH = params.targetHeight?.takeIf { it > 0 }?.coerceIn(1, 8192)
        if (reqW != null || reqH != null) {
            val baseOutW = out.width.coerceAtLeast(1)
            val baseOutH = out.height.coerceAtLeast(1)
            val (fullW, fullH) = when {
                reqW != null && reqH != null -> reqW to reqH
                reqW != null -> reqW to ((reqW.toFloat() * baseOutH) / baseOutW).toInt().coerceIn(1, 8192)
                reqH != null -> ((reqH.toFloat() * baseOutW) / baseOutH).toInt().coerceIn(1, 8192) to reqH
                else -> baseOutW to baseOutH
            }
            val (finalW, finalH) = if (!forExport && (fullW > 1600 || fullH > 1600)) {
                val scale = 1600f / maxOf(fullW, fullH).toFloat()
                (fullW * scale).toInt().coerceAtLeast(1) to (fullH * scale).toInt().coerceAtLeast(1)
            } else {
                fullW to fullH
            }
            if (finalW != out.width || finalH != out.height) {
                val resized = Bitmap.createScaledBitmap(out, finalW, finalH, true)
                if (resized !== out && out !== source) {
                    out.recycle()
                }
                return resized
            }
        }

        return out
    }

    private fun buildColorMatrix(params: EditorParams): ColorMatrix {
        val cm = ColorMatrix()

        // Saturation
        val sat = when (params.filter) {
            EditorFilter.BW, EditorFilter.NOIR -> 0f
            EditorFilter.VIVID -> (params.saturation * 1.45f).coerceAtMost(2.5f)
            EditorFilter.VINTAGE -> params.saturation * 0.7f
            EditorFilter.FADED -> params.saturation * 0.8f
            EditorFilter.GOLDEN -> (params.saturation * 1.2f).coerceAtMost(2.5f)
            else -> params.saturation
        }
        val satMatrix = ColorMatrix().apply { setSaturation(sat) }
        cm.postConcat(satMatrix)

        // Hue Rotation (-180..180 deg)
        if (abs(params.hueShiftDegrees) > 0.5f) {
            val rad = Math.toRadians(params.hueShiftDegrees.toDouble())
            val cosV = cos(rad).toFloat()
            val sinV = sin(rad).toFloat()
            val lumR = 0.213f
            val lumG = 0.715f
            val lumB = 0.072f
            val hueMatrix = ColorMatrix(
                floatArrayOf(
                    lumR + cosV * (1f - lumR) + sinV * (-lumR),
                    lumG + cosV * (-lumG) + sinV * (-lumG),
                    lumB + cosV * (-lumB) + sinV * (1f - lumB),
                    0f, 0f,
                    lumR + cosV * (-lumR) + sinV * 0.143f,
                    lumG + cosV * (1f - lumG) + sinV * 0.140f,
                    lumB + cosV * (-lumB) + sinV * (-0.283f),
                    0f, 0f,
                    lumR + cosV * (-lumR) + sinV * (-(1f - lumR)),
                    lumG + cosV * (-lumG) + sinV * lumG,
                    lumB + cosV * (1f - lumB) + sinV * lumB,
                    0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            cm.postConcat(hueMatrix)
        }

        // Contrast & Brightness
        val contrast = when (params.filter) {
            EditorFilter.DRAMATIC -> (params.contrast * 1.35f).coerceAtMost(2.5f)
            EditorFilter.NOIR -> (params.contrast * 1.50f).coerceAtMost(2.5f)
            else -> params.contrast
        }
        val scale = contrast
        val translate = (-0.5f * scale + 0.5f) * 255f + params.brightness
        val warmOffset = params.temperature + when (params.filter) {
            EditorFilter.WARM -> 20f
            EditorFilter.COOL -> -20f
            EditorFilter.GOLDEN -> 34f
            EditorFilter.SEPIA -> 28f
            EditorFilter.VINTAGE -> 15f
            else -> 0f
        }
        val redBoost = warmOffset * 0.7f
        val blueBoost = -warmOffset * 0.7f

        val adjustMatrix = ColorMatrix(
            floatArrayOf(
                scale, 0f, 0f, 0f, translate + redBoost,
                0f, scale, 0f, 0f, translate,
                0f, 0f, scale, 0f, translate + blueBoost,
                0f, 0f, 0f, 1f, 0f
            )
        )
        cm.postConcat(adjustMatrix)

        // Matte Fade (lifted blacks)
        val fadeAmt = maxOf(
            params.fadeAmount,
            if (params.filter == EditorFilter.FADED) 0.35f else 0f
        ).coerceIn(0f, 0.75f)
        if (fadeAmt > 0.01f) {
            val fScale = 1f - 0.28f * fadeAmt
            val fLift = 72f * fadeAmt
            val fadeMatrix = ColorMatrix(
                floatArrayOf(
                    fScale, 0f, 0f, 0f, fLift,
                    0f, fScale, 0f, 0f, fLift,
                    0f, 0f, fScale, 0f, fLift,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            cm.postConcat(fadeMatrix)
        }

        if (params.filter == EditorFilter.SEPIA) {
            val sepia = ColorMatrix(
                floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            cm.postConcat(sepia)
        } else if (params.filter == EditorFilter.NEGATIVE) {
            val neg = ColorMatrix(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            cm.postConcat(neg)
        }
        return cm
    }

    private fun applySharpen(bitmap: Bitmap, amount: Float) {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 3 || h < 3) return
        val k = amount.coerceIn(0f, 1f) * 1.4f
        val src = IntArray(w * h)
        bitmap.getPixels(src, 0, w, 0, 0, w, h)
        val dst = src.clone()
        val centerWeight = 1f + 4f * k
        for (y in 1 until h - 1) {
            val rowOffset = y * w
            for (x in 1 until w - 1) {
                val i = rowOffset + x
                val c = src[i]
                val u = src[i - w]
                val d = src[i + w]
                val l = src[i - 1]
                val r = src[i + 1]
                val rr = (
                    (c shr 16 and 0xFF) * centerWeight - k * (
                        (u shr 16 and 0xFF) + (d shr 16 and 0xFF) + (l shr 16 and 0xFF) + (r shr 16 and 0xFF)
                        )
                    ).toInt().coerceIn(0, 255)
                val gg = (
                    (c shr 8 and 0xFF) * centerWeight - k * (
                        (u shr 8 and 0xFF) + (d shr 8 and 0xFF) + (l shr 8 and 0xFF) + (r shr 8 and 0xFF)
                        )
                    ).toInt().coerceIn(0, 255)
                val bb = (
                    (c and 0xFF) * centerWeight - k * (
                        (u and 0xFF) + (d and 0xFF) + (l and 0xFF) + (r and 0xFF)
                        )
                    ).toInt().coerceIn(0, 255)
                val aa = c ushr 24 and 0xFF
                dst[i] = (aa shl 24) or (rr shl 16) or (gg shl 8) or bb
            }
        }
        bitmap.setPixels(dst, 0, w, 0, 0, w, h)
    }

    private fun applyBoxBlur(bitmap: Bitmap, radius: Int) {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 2 || h < 2 || radius <= 0) return
        val r = radius.coerceIn(1, 16)
        val src = IntArray(w * h)
        val tmp = IntArray(w * h)
        bitmap.getPixels(src, 0, w, 0, 0, w, h)
        val span = r * 2 + 1

        // Horizontal pass
        for (y in 0 until h) {
            val off = y * w
            for (x in 0 until w) {
                var aSum = 0
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (dx in -r..r) {
                    val sx = (x + dx).coerceIn(0, w - 1)
                    val px = src[off + sx]
                    aSum += px ushr 24 and 0xFF
                    rSum += px shr 16 and 0xFF
                    gSum += px shr 8 and 0xFF
                    bSum += px and 0xFF
                }
                tmp[off + x] = ((aSum / span) shl 24) or ((rSum / span) shl 16) or ((gSum / span) shl 8) or (bSum / span)
            }
        }
        // Vertical pass
        for (x in 0 until w) {
            for (y in 0 until h) {
                var aSum = 0
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (dy in -r..r) {
                    val sy = (y + dy).coerceIn(0, h - 1)
                    val px = tmp[sy * w + x]
                    aSum += px ushr 24 and 0xFF
                    rSum += px shr 16 and 0xFF
                    gSum += px shr 8 and 0xFF
                    bSum += px and 0xFF
                }
                src[y * w + x] = ((aSum / span) shl 24) or ((rSum / span) shl 16) or ((gSum / span) shl 8) or (bSum / span)
            }
        }
        bitmap.setPixels(src, 0, w, 0, 0, w, h)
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
}
