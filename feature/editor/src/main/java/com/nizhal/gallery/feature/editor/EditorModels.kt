package com.nizhal.gallery.feature.editor

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.ui.R as UiR

enum class CropAspect(@param:androidx.annotation.StringRes val labelRes: Int, val label: String, val ratio: Float?) {
    FREE(UiR.string.crop_free, "Free", null),
    SQUARE(UiR.string.crop_square, "1:1", 1f),
    FOUR_FIVE(UiR.string.crop_4_5, "4:5", 4f / 5f),
    FIVE_FOUR(UiR.string.crop_5_4, "5:4", 5f / 4f),
    FOUR_THREE(UiR.string.crop_4_3, "4:3", 4f / 3f),
    THREE_FOUR(UiR.string.crop_3_4, "3:4", 3f / 4f),
    THREE_TWO(UiR.string.crop_3_2, "3:2", 3f / 2f),
    TWO_THREE(UiR.string.crop_2_3, "2:3", 2f / 3f),
    SIXTEEN_NINE(UiR.string.crop_16_9, "16:9", 16f / 9f),
    NINE_SIXTEEN(UiR.string.crop_9_16, "9:16", 9f / 16f),
    TWENTYONE_NINE(UiR.string.crop_21_9, "21:9", 21f / 9f)
}

data class CropRectNorm(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    val width: Float get() = (right - left).coerceAtLeast(MIN_SIZE)
    val height: Float get() = (bottom - top).coerceAtLeast(MIN_SIZE)
    val isFull: Boolean get() = left <= 0.002f && top <= 0.002f && right >= 0.998f && bottom >= 0.998f

    fun normalized(): CropRectNorm {
        val l = left.coerceIn(0f, 1f - MIN_SIZE)
        val t = top.coerceIn(0f, 1f - MIN_SIZE)
        val r = right.coerceIn(l + MIN_SIZE, 1f)
        val b = bottom.coerceIn(t + MIN_SIZE, 1f)
        return CropRectNorm(l, t, r, b)
    }

    companion object {
        const val MIN_SIZE = 0.08f
        val FULL = CropRectNorm(0f, 0f, 1f, 1f)
    }
}

enum class EditorFilter(@param:androidx.annotation.StringRes val labelRes: Int, val label: String) {
    ORIGINAL(UiR.string.filter_original, "Original"),
    WARM(UiR.string.filter_warm, "Warm"),
    COOL(UiR.string.filter_cool, "Cool"),
    GOLDEN(UiR.string.editor_filter_golden, "Golden"),
    WARM_FILM(UiR.string.editor_filter_warm_film, "Warm Film"),
    TEAL_ORANGE(UiR.string.editor_filter_teal_orange, "Teal & Orange"),
    EMERALD(UiR.string.editor_filter_emerald, "Emerald"),
    CYBER(UiR.string.editor_filter_cyber, "Cyber"),
    VINTAGE(UiR.string.filter_vintage, "Vintage"),
    FADED(UiR.string.editor_filter_faded, "Faded"),
    MATTE(UiR.string.editor_filter_matte, "Matte"),
    COOL_FADE(UiR.string.editor_filter_cool_fade, "Cool Fade"),
    BW(UiR.string.filter_bw, "B&W"),
    NOIR(UiR.string.editor_filter_noir, "Noir"),
    HIGH_KEY(UiR.string.editor_filter_high_key, "High-Key"),
    SEPIA(UiR.string.filter_sepia, "Sepia"),
    VIVID(UiR.string.filter_vivid, "Vivid"),
    DRAMATIC(UiR.string.filter_dramatic, "Dramatic"),
    DUOTONE_SUNSET(UiR.string.editor_filter_duotone_sunset, "Sunset"),
    DUOTONE_OCEAN(UiR.string.editor_filter_duotone_ocean, "Ocean"),
    NEGATIVE(UiR.string.editor_filter_negative, "Negative")
}

enum class EditorFrameStyle(@param:androidx.annotation.StringRes val labelRes: Int, val label: String) {
    NONE(UiR.string.editor_frame_none, "None"),
    THIN(UiR.string.editor_frame_thin, "Thin"),
    MEDIUM(UiR.string.editor_frame_medium, "Medium"),
    WIDE(UiR.string.editor_frame_wide, "Wide"),
    POLAROID(UiR.string.editor_frame_polaroid, "Polaroid"),
    ROUNDED(UiR.string.editor_frame_rounded, "Rounded")
}

enum class DrawToolMode(@param:androidx.annotation.StringRes val labelRes: Int) {
    PEN(UiR.string.editor_draw_pen),
    HIGHLIGHTER(UiR.string.editor_draw_highlighter),
    ERASER(UiR.string.editor_draw_eraser),
    LINE(UiR.string.editor_draw_line),
    ARROW(UiR.string.editor_draw_arrow),
    RECT(UiR.string.editor_draw_rect),
    CIRCLE(UiR.string.editor_draw_circle),
    BLACKOUT(UiR.string.editor_draw_blackout),
    PIXELATE_RECT(UiR.string.editor_draw_pixelate),
    BLUR_RECT(UiR.string.editor_draw_blur)
}

enum class WatermarkPosition(@param:androidx.annotation.StringRes val labelRes: Int) {
    BOTTOM_RIGHT(UiR.string.editor_wm_bottom_right),
    BOTTOM_LEFT(UiR.string.editor_wm_bottom_left),
    TOP_RIGHT(UiR.string.editor_wm_top_right),
    TOP_LEFT(UiR.string.editor_wm_top_left),
    CENTER(UiR.string.editor_wm_center),
    TILED(UiR.string.editor_wm_tiled)
}

enum class ExportFormat(val label: String, val extension: String, val mimeType: String) {
    JPEG("JPEG", "jpg", "image/jpeg"),
    PNG("PNG", "png", "image/png"),
    WEBP("WebP", "webp", "image/webp")
}

data class ExportOptions(
    val format: ExportFormat = ExportFormat.JPEG,
    val quality: Int = 92,
    val preserveExif: Boolean = true,
    val stripGps: Boolean = true,
    val shareAfterSave: Boolean = false
)

data class StrokePath(
    val pointsNormalized: List<Offset>,
    val colorArgb: Int,
    val strokeWidth: Float,
    val alpha: Float = 1f,
    val mode: DrawToolMode = DrawToolMode.PEN
)

data class TextOverlay(
    val text: String,
    val colorArgb: Int,
    val textSizeSp: Float,
    val yFraction: Float = 0.5f,
    val xFraction: Float = 0.5f,
    val backgroundArgb: Int? = null,
    val rotationDegrees: Float = 0f,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val id: Long = 0L
)

data class EditorHistogram(val red: FloatArray, val green: FloatArray, val blue: FloatArray, val luma: FloatArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EditorHistogram) return false
        return red.contentEquals(other.red) &&
            green.contentEquals(other.green) &&
            blue.contentEquals(other.blue) &&
            luma.contentEquals(other.luma)
    }

    override fun hashCode(): Int {
        var result = red.contentHashCode()
        result = 31 * result + green.contentHashCode()
        result = 31 * result + blue.contentHashCode()
        result = 31 * result + luma.contentHashCode()
        return result
    }
}

data class EditorParams(
    val rotationDegrees: Int = 0,
    val straightenDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val cropAspect: CropAspect = CropAspect.FREE,
    val cropScale: Float = 1f, // 0.4..1.0 center crop zoom
    val cropRect: CropRectNorm = CropRectNorm.FULL,
    val brightness: Float = 0f, // -100..100
    val exposure: Float = 0f, // -2.0..2.0 EV
    val contrast: Float = 1f, // 0.5..2.0
    val highlights: Float = 0f, // -1..1
    val shadows: Float = 0f, // -1..1
    val blackPoint: Float = 0f, // 0..0.4
    val whitePoint: Float = 1f, // 0.6..1.0
    val saturation: Float = 1f, // 0.0..2.0
    val vibrance: Float = 0f, // -1..1
    val temperature: Float = 0f, // -50..50
    val tint: Float = 0f, // -50..50 (green <-> magenta)
    val fadeAmount: Float = 0f, // 0.0..0.7
    val hueShiftDegrees: Float = 0f, // -180..180
    val clarity: Float = 0f, // 0..1 local micro-contrast
    val grainAmount: Float = 0f, // 0..1 deterministic film grain
    val filter: EditorFilter = EditorFilter.ORIGINAL,
    val filterIntensity: Float = 1f, // 0..1
    val vignetteAmount: Float = 0f, // 0..1
    val blurRadius: Float = 0f, // 0..16
    val sharpenAmount: Float = 0f, // 0..1
    val pixelateSize: Int = 0, // 0..32
    val frameStyle: EditorFrameStyle = EditorFrameStyle.NONE,
    val frameColorArgb: Int = android.graphics.Color.WHITE,
    val strokes: List<StrokePath> = emptyList(),
    val textOverlays: List<TextOverlay> = emptyList(),
    val watermarkText: String = "",
    val watermarkPosition: WatermarkPosition = WatermarkPosition.BOTTOM_RIGHT,
    val watermarkOpacity: Float = 0.72f,
    val watermarkSizeScale: Float = 1f,
    val targetWidth: Int? = null,
    val targetHeight: Int? = null
)

data class EditorUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val previewBitmap: Bitmap? = null,
    val originalBitmap: Bitmap? = null,
    val filterThumbnails: Map<EditorFilter, Bitmap> = emptyMap(),
    val histogram: EditorHistogram? = null,
    val showHistogram: Boolean = false,
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val params: EditorParams = EditorParams(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val hasChanges: Boolean = false,
    val estimatedExportBytes: Long? = null,
    val savedMessage: UiText? = null,
    val errorMessage: UiText? = null
)

sealed interface EditorEvent {
    data class ShareSavedUri(val uri: android.net.Uri, val mimeType: String) : EditorEvent
}
