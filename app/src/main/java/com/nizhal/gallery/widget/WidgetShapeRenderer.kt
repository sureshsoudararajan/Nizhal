package com.nizhal.gallery.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import com.nizhal.gallery.core.datastore.GalleryWidgetSource
import com.nizhal.gallery.core.datastore.UserPreferences
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

enum class WidgetShape {
    ROUNDED_SQUARE,
    SQUARE,
    CIRCLE,
    SQUIRCLE,
    HEXAGON,
    DIAMOND
}

data class WidgetInstanceConfig(val source: GalleryWidgetSource, val shape: WidgetShape, val showCaption: Boolean)

object WidgetConfigStore {
    internal const val PREFS_NAME = "nizhal_widget_state"
    private const val DEFAULT_WIDTH_DP = 180
    private const val DEFAULT_HEIGHT_DP = 180

    fun saveConfig(context: Context, appWidgetId: Int, config: WidgetInstanceConfig) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(keySource(appWidgetId), config.source.name)
            .putString(keyShape(appWidgetId), config.shape.name)
            .putBoolean(keyShowCaption(appWidgetId), config.showCaption)
            .apply()
    }

    fun loadConfig(context: Context, appWidgetId: Int, fallbackPrefs: UserPreferences): WidgetInstanceConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val sourceName = prefs.getString(keySource(appWidgetId), null)
        val shapeName = prefs.getString(keyShape(appWidgetId), null)
        val source = sourceName
            ?.let { runCatching { GalleryWidgetSource.valueOf(it) }.getOrNull() }
            ?: fallbackPrefs.widgetSource
        val shape = shapeName
            ?.let { runCatching { WidgetShape.valueOf(it) }.getOrNull() }
            ?: WidgetShape.ROUNDED_SQUARE
        val showCaption = if (prefs.contains(keyShowCaption(appWidgetId))) {
            prefs.getBoolean(keyShowCaption(appWidgetId), fallbackPrefs.widgetShowCaption)
        } else {
            fallbackPrefs.widgetShowCaption
        }
        return WidgetInstanceConfig(source = source, shape = shape, showCaption = showCaption)
    }

    fun saveSizeDp(context: Context, appWidgetId: Int, widthDp: Int, heightDp: Int) {
        if (widthDp <= 0 || heightDp <= 0) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(keyWidthDp(appWidgetId), widthDp)
            .putInt(keyHeightDp(appWidgetId), heightDp)
            .apply()
    }

    fun resolveWidgetSizeDp(context: Context, appWidgetId: Int, options: Bundle?): Pair<Int, Int> {
        val minW = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        val minH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
        if (minW > 0 && minH > 0) {
            saveSizeDp(context, appWidgetId, minW, minH)
            return minW to minH
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedW = prefs.getInt(keyWidthDp(appWidgetId), DEFAULT_WIDTH_DP)
        val savedH = prefs.getInt(keyHeightDp(appWidgetId), DEFAULT_HEIGHT_DP)
        return savedW.coerceAtLeast(60) to savedH.coerceAtLeast(60)
    }

    fun deleteWidgetState(context: Context, appWidgetId: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(keySource(appWidgetId))
            .remove(keyShape(appWidgetId))
            .remove(keyShowCaption(appWidgetId))
            .remove(keyWidthDp(appWidgetId))
            .remove(keyHeightDp(appWidgetId))
            .remove("idx_$appWidgetId")
            .apply()
    }

    private fun keySource(id: Int) = "source_$id"
    private fun keyShape(id: Int) = "shape_$id"
    private fun keyShowCaption(id: Int) = "show_caption_$id"
    private fun keyWidthDp(id: Int) = "width_dp_$id"
    private fun keyHeightDp(id: Int) = "height_dp_$id"
}

object WidgetBitmapRenderer {
    private const val MIN_EDGE_PX = 96
    private const val MAX_EDGE_PX = 480

    // Keep ARGB_8888 output strictly <= ~880 KB to stay well below Android RemoteViews Binder IPC limit (1 MB).
    private const val MAX_ARGB_PIXELS = 220_000

    fun computeBoundedWidgetSizePx(widthDp: Int, heightDp: Int, density: Float, shape: WidgetShape): Pair<Int, Int> {
        val safeDensity = density.coerceIn(1f, 4f)
        var rawW = (widthDp.coerceAtLeast(60) * safeDensity).toInt().coerceIn(MIN_EDGE_PX, MAX_EDGE_PX)
        var rawH = (heightDp.coerceAtLeast(60) * safeDensity).toInt().coerceIn(MIN_EDGE_PX, MAX_EDGE_PX)

        val isSymmetricSquareShape = shape in setOf(
            WidgetShape.CIRCLE,
            WidgetShape.SQUIRCLE,
            WidgetShape.HEXAGON,
            WidgetShape.DIAMOND
        )
        if (isSymmetricSquareShape) {
            val edge = min(rawW, rawH)
            rawW = edge
            rawH = edge
        }

        val pixelCount = rawW.toLong() * rawH.toLong()
        if (pixelCount > MAX_ARGB_PIXELS) {
            val scale = sqrt(MAX_ARGB_PIXELS.toDouble() / pixelCount.toDouble())
            rawW = max(MIN_EDGE_PX, (rawW * scale).toInt())
            rawH = max(MIN_EDGE_PX, (rawH * scale).toInt())
        }
        return rawW to rawH
    }

    fun renderShapedBitmap(source: Bitmap, targetWidth: Int, targetHeight: Int, shape: WidgetShape, recycleSource: Boolean = true): Bitmap {
        val outW = targetWidth.coerceIn(MIN_EDGE_PX, MAX_EDGE_PX)
        val outH = targetHeight.coerceIn(MIN_EDGE_PX, MAX_EDGE_PX)
        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(output)
            val shapePath = createShapePath(shape, outW.toFloat(), outH.toFloat())

            val matrix = Matrix()
            val scale = max(
                outW.toFloat() / source.width.coerceAtLeast(1).toFloat(),
                outH.toFloat() / source.height.coerceAtLeast(1).toFloat()
            )
            val dx = (outW - source.width * scale) * 0.5f
            val dy = (outH - source.height * scale) * 0.5f
            matrix.setScale(scale, scale)
            matrix.postTranslate(dx, dy)

            val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(matrix)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
                this.shader = shader
            }
            canvas.drawPath(shapePath, paint)
            return output
        } finally {
            if (recycleSource && !source.isRecycled && source !== output) {
                source.recycle()
            }
        }
    }

    fun createShapePath(shape: WidgetShape, width: Float, height: Float): Path {
        val path = Path()
        val minDim = min(width, height)
        val cx = width * 0.5f
        val cy = height * 0.5f

        when (shape) {
            WidgetShape.SQUARE -> {
                val radius = minDim * 0.04f
                path.addRoundRect(RectF(0f, 0f, width, height), radius, radius, Path.Direction.CW)
            }
            WidgetShape.ROUNDED_SQUARE -> {
                val radius = minDim * 0.20f
                path.addRoundRect(RectF(0f, 0f, width, height), radius, radius, Path.Direction.CW)
            }
            WidgetShape.CIRCLE -> {
                path.addCircle(cx, cy, minDim * 0.5f, Path.Direction.CW)
            }
            WidgetShape.SQUIRCLE -> {
                val rx = width * 0.5f
                val ry = height * 0.5f
                val exponent = 2.0 / 3.8
                val steps = 72
                for (i in 0 until steps) {
                    val theta = (2.0 * Math.PI * i) / steps
                    val cosT = cos(theta)
                    val sinT = sin(theta)
                    val x = cx + rx * sign(cosT).toFloat() * abs(cosT).pow(exponent).toFloat()
                    val y = cy + ry * sign(sinT).toFloat() * abs(sinT).pow(exponent).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
            }
            WidgetShape.HEXAGON -> {
                val radius = minDim * 0.48f
                for (i in 0 until 6) {
                    val angle = Math.toRadians((60 * i - 30).toDouble())
                    val x = cx + (radius * cos(angle)).toFloat()
                    val y = cy + (radius * sin(angle)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
            }
            WidgetShape.DIAMOND -> {
                val rx = width * 0.49f
                val ry = height * 0.49f
                path.moveTo(cx, cy - ry)
                path.quadTo(cx + rx * 0.45f, cy - ry * 0.45f, cx + rx, cy)
                path.quadTo(cx + rx * 0.45f, cy + ry * 0.45f, cx, cy + ry)
                path.quadTo(cx - rx * 0.45f, cy + ry * 0.45f, cx - rx, cy)
                path.quadTo(cx - rx * 0.45f, cy - ry * 0.45f, cx, cy - ry)
                path.close()
            }
        }
        return path
    }
}
