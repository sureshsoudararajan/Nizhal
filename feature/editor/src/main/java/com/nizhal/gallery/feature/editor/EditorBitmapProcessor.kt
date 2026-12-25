package com.nizhal.gallery.feature.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure Android SDK / Kotlin image rendering engine for the Nizhal Photo Editor.
 * Zero proprietary libraries, zero cloud calls.
 */
@Suppress("TooManyFunctions", "LargeClass")
internal object EditorBitmapProcessor {

    private const val HISTOGRAM_BINS = 64
    private const val FILTER_THUMB_SIZE = 96

    fun renderBitmap(source: Bitmap, params: EditorParams, forExport: Boolean = false, applyCrop: Boolean = true): Bitmap {
        check(!source.isRecycled && source.width > 0 && source.height > 0) {
            "Source image is no longer valid"
        }

        val transformed = applyGeometryTransform(source, params)
        val cropped = if (applyCrop) applyCropTransform(transformed, params) else transformed
        if (transformed !== source && transformed !== cropped) {
            transformed.recycle()
        }

        var out = Bitmap.createBitmap(
            cropped.width.coerceAtLeast(1),
            cropped.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(out)
        val colorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(buildColorMatrix(params))
        }
        canvas.drawBitmap(cropped, 0f, 0f, colorPaint)
        if (cropped !== source) cropped.recycle()

        if (needsPixelTonePass(params)) {
            applyToneAndDetailPass(out, params)
        }
        if (params.sharpenAmount > 0.02f) {
            applySharpen(out, params.sharpenAmount)
        }
        if (params.blurRadius >= 1f) {
            applyFastBoxBlur(out, params.blurRadius.toInt().coerceIn(1, 16), passes = 2)
        }
        if (params.pixelateSize >= 4) {
            applyPixelateRegion(out, RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()), params.pixelateSize)
        }
        if (params.vignetteAmount > 0.02f) {
            drawVignette(canvas, out.width, out.height, params.vignetteAmount)
        }

        drawPrivacyAndMarkupLayers(out, canvas, params.strokes)
        drawTextOverlays(canvas, out.width, out.height, params.textOverlays)
        drawWatermark(canvas, out.width, out.height, params)

        if (params.frameStyle != EditorFrameStyle.NONE) {
            val framed = applyFrame(out, params.frameStyle, params.frameColorArgb)
            if (out !== source) out.recycle()
            out = framed
        }

        return applyResize(out, source, params, forExport)
    }

    fun generateFilterThumbnails(source: Bitmap): Map<EditorFilter, Bitmap> {
        val ratio = source.width.toFloat() / source.height.coerceAtLeast(1).toFloat()
        val (tw, th) = if (ratio >= 1f) {
            FILTER_THUMB_SIZE to (FILTER_THUMB_SIZE / ratio).toInt().coerceAtLeast(32)
        } else {
            (FILTER_THUMB_SIZE * ratio).toInt().coerceAtLeast(32) to FILTER_THUMB_SIZE
        }
        val tiny = Bitmap.createScaledBitmap(source, tw, th, true)
        val result = LinkedHashMap<EditorFilter, Bitmap>(EditorFilter.entries.size)
        for (filter in EditorFilter.entries) {
            val thumb = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(thumb)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(buildColorMatrix(EditorParams(filter = filter)))
            }
            canvas.drawBitmap(tiny, 0f, 0f, paint)
            result[filter] = thumb
        }
        if (tiny !== source) tiny.recycle()
        return result
    }

    fun computeHistogram(bitmap: Bitmap): EditorHistogram {
        val w = bitmap.width
        val h = bitmap.height
        val rHist = IntArray(HISTOGRAM_BINS)
        val gHist = IntArray(HISTOGRAM_BINS)
        val bHist = IntArray(HISTOGRAM_BINS)
        val lHist = IntArray(HISTOGRAM_BINS)
        val step = max(1, min(w, h) / 140)
        for (y in 0 until h step step) {
            for (x in 0 until w step step) {
                val c = bitmap.getPixel(x, y)
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val lum = (299 * r + 587 * g + 114 * b) / 1000
                rHist[r * HISTOGRAM_BINS / 256]++
                gHist[g * HISTOGRAM_BINS / 256]++
                bHist[b * HISTOGRAM_BINS / 256]++
                lHist[lum.coerceIn(0, 255) * HISTOGRAM_BINS / 256]++
            }
        }
        val maxVal = max(1, max(max(rHist.max(), gHist.max()), max(bHist.max(), lHist.max()))).toFloat()
        return EditorHistogram(
            red = FloatArray(HISTOGRAM_BINS) { rHist[it] / maxVal },
            green = FloatArray(HISTOGRAM_BINS) { gHist[it] / maxVal },
            blue = FloatArray(HISTOGRAM_BINS) { bHist[it] / maxVal },
            luma = FloatArray(HISTOGRAM_BINS) { lHist[it] / maxVal }
        )
    }

    fun computeAutoEnhanceParams(source: Bitmap, current: EditorParams): EditorParams {
        val w = source.width
        val h = source.height
        val hist = IntArray(256)
        val step = max(1, min(w, h) / 120)
        var total = 0
        for (y in 0 until h step step) {
            for (x in 0 until w step step) {
                val c = source.getPixel(x, y)
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val lum = ((299 * r + 587 * g + 114 * b) / 1000).coerceIn(0, 255)
                hist[lum]++
                total++
            }
        }
        if (total == 0) return current
        val lowTarget = (total * 0.015f).toInt()
        val highTarget = (total * 0.985f).toInt()
        var cum = 0
        var pLow = 0
        var pHigh = 255
        var pMid = 128
        for (i in 0..255) {
            cum += hist[i]
            if (cum >= lowTarget && pLow == 0) pLow = i
            if (cum >= total / 2 && pMid == 128 && i != 128) pMid = i
            if (cum >= highTarget) {
                pHigh = i
                break
            }
        }
        val blackPt = (pLow / 255f).coerceIn(0f, 0.25f)
        val whitePt = (pHigh / 255f).coerceIn(0.75f, 1f)
        val shadowLift = if (pMid < 108) ((115 - pMid) / 140f).coerceIn(0.08f, 0.42f) else 0.1f
        val highlightRecover = if (pHigh > 245) -0.18f else -0.05f
        return current.copy(
            exposure = if (pMid < 90) 0.25f else 0.05f,
            contrast = 1.08f,
            blackPoint = blackPt,
            whitePoint = whitePt,
            shadows = shadowLift,
            highlights = highlightRecover,
            vibrance = 0.28f,
            clarity = 0.18f
        )
    }

    private fun applyGeometryTransform(source: Bitmap, params: EditorParams): Bitmap {
        val matrix = Matrix().apply {
            if (params.rotationDegrees != 0) postRotate(params.rotationDegrees.toFloat())
            val sx = if (params.flipHorizontal) -1f else 1f
            val sy = if (params.flipVertical) -1f else 1f
            if (sx != 1f || sy != 1f) postScale(sx, sy)
        }
        val ortho = if (!matrix.isIdentity) {
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        } else {
            source
        }
        if (abs(params.straightenDegrees) < 0.2f) return ortho

        val rad = abs(params.straightenDegrees) * PI / 180.0
        val zoomScale = (cos(rad) + sin(rad)).toFloat().coerceAtLeast(1f)
        val sBmp = Bitmap.createBitmap(ortho.width.coerceAtLeast(1), ortho.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val sCanvas = Canvas(sBmp)
        val sMatrix = Matrix().apply {
            val cx = ortho.width / 2f
            val cy = ortho.height / 2f
            postTranslate(-cx, -cy)
            postScale(zoomScale, zoomScale)
            postRotate(params.straightenDegrees)
            postTranslate(cx, cy)
        }
        sCanvas.drawBitmap(ortho, sMatrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        if (ortho !== source) ortho.recycle()
        return sBmp
    }

    private fun applyCropTransform(transformed: Bitmap, params: EditorParams): Bitmap {
        val baseW = transformed.width.coerceAtLeast(1)
        val baseH = transformed.height.coerceAtLeast(1)
        if (!params.cropRect.isFull) {
            val norm = params.cropRect.normalized()
            val cropX = (norm.left * baseW).toInt().coerceIn(0, baseW - 1)
            val cropY = (norm.top * baseH).toInt().coerceIn(0, baseH - 1)
            val cropW = (norm.width * baseW).toInt().coerceIn(1, baseW - cropX)
            val cropH = (norm.height * baseH).toInt().coerceIn(1, baseH - cropY)
            return Bitmap.createBitmap(transformed, cropX, cropY, cropW, cropH)
        }

        val targetAspect = params.cropAspect.ratio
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
        return Bitmap.createBitmap(transformed, cropX, cropY, cropW, cropH)
    }

    fun buildColorMatrix(params: EditorParams): ColorMatrix {
        val base = buildIdentityAdjustedMatrix(params)
        if (params.filter == EditorFilter.ORIGINAL) return base
        val filtered = ColorMatrix(base.array.clone())
        applyFilterPreset(filtered, params)
        val intensity = params.filterIntensity.coerceIn(0f, 1f)
        if (intensity >= 0.99f) return filtered
        if (intensity <= 0.01f) return base
        val ba = base.array
        val fa = filtered.array
        val blended = FloatArray(20) { i -> ba[i] + (fa[i] - ba[i]) * intensity }
        return ColorMatrix(blended)
    }

    private fun buildIdentityAdjustedMatrix(params: EditorParams): ColorMatrix {
        val cm = ColorMatrix()
        cm.postConcat(ColorMatrix().apply { setSaturation(params.saturation) })
        if (abs(params.hueShiftDegrees) > 0.5f) {
            cm.postConcat(buildHueMatrix(params.hueShiftDegrees))
        }
        val exposureGain = 2f.pow(params.exposure.coerceIn(-2f, 2f))
        val scale = (params.contrast * exposureGain).coerceIn(0.1f, 4f)
        val translate = (-0.5f * params.contrast + 0.5f) * 255f * exposureGain + params.brightness
        val redOff = params.temperature * 0.7f + params.tint * 0.4f
        val greenOff = -params.tint * 0.55f
        val blueOff = -params.temperature * 0.7f + params.tint * 0.4f
        cm.postConcat(
            ColorMatrix(
                floatArrayOf(
                    scale, 0f, 0f, 0f, translate + redOff,
                    0f, scale, 0f, 0f, translate + greenOff,
                    0f, 0f, scale, 0f, translate + blueOff,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        if (params.fadeAmount > 0.01f) {
            val f = params.fadeAmount.coerceIn(0f, 0.75f)
            val fScale = 1f - 0.28f * f
            val fLift = 72f * f
            cm.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        fScale, 0f, 0f, 0f, fLift,
                        0f, fScale, 0f, 0f, fLift,
                        0f, 0f, fScale, 0f, fLift,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
        return cm
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    private fun applyFilterPreset(cm: ColorMatrix, params: EditorParams) {
        when (params.filter) {
            EditorFilter.ORIGINAL -> Unit
            EditorFilter.WARM -> cm.postConcat(tintMatrix(14f, 4f, -14f, 1.04f))
            EditorFilter.COOL -> cm.postConcat(tintMatrix(-14f, 0f, 16f, 1.03f))
            EditorFilter.GOLDEN -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(1.22f) })
                cm.postConcat(tintMatrix(24f, 10f, -18f, 1.06f))
            }
            EditorFilter.WARM_FILM -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0.92f) })
                cm.postConcat(fadeMatrix(0.18f))
                cm.postConcat(tintMatrix(18f, 6f, -12f, 1.05f))
            }
            EditorFilter.TEAL_ORANGE -> {
                cm.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.18f, -0.06f, -0.04f, 0f, 14f,
                            -0.02f, 1.02f, 0.04f, 0f, 4f,
                            -0.08f, 0.08f, 1.16f, 0f, 12f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            EditorFilter.EMERALD -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(1.08f) })
                cm.postConcat(tintMatrix(-10f, 18f, 2f, 1.08f))
            }
            EditorFilter.CYBER -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(1.38f) })
                cm.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.18f, 0f, 0.12f, 0f, 8f,
                            0f, 0.92f, 0.10f, 0f, -6f,
                            0.14f, 0.08f, 1.28f, 0f, 18f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            EditorFilter.VINTAGE -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0.7f) })
                cm.postConcat(tintMatrix(12f, 4f, -10f, 1.0f))
                cm.postConcat(fadeMatrix(0.16f))
            }
            EditorFilter.FADED -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0.8f) })
                cm.postConcat(fadeMatrix(0.35f))
            }
            EditorFilter.MATTE -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0.88f) })
                cm.postConcat(fadeMatrix(0.45f))
            }
            EditorFilter.COOL_FADE -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0.75f) })
                cm.postConcat(fadeMatrix(0.30f))
                cm.postConcat(tintMatrix(-10f, 2f, 18f, 1.0f))
            }
            EditorFilter.BW -> cm.postConcat(ColorMatrix().apply { setSaturation(0f) })
            EditorFilter.NOIR -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0f) })
                cm.postConcat(contrastOffsetMatrix(1.50f, -18f))
            }
            EditorFilter.HIGH_KEY -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0.65f) })
                cm.postConcat(contrastOffsetMatrix(1.12f, 28f))
            }
            EditorFilter.SEPIA -> cm.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        0.393f, 0.769f, 0.189f, 0f, 0f,
                        0.349f, 0.686f, 0.168f, 0f, 0f,
                        0.272f, 0.534f, 0.131f, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            EditorFilter.VIVID -> cm.postConcat(ColorMatrix().apply { setSaturation(1.45f) })
            EditorFilter.DRAMATIC -> cm.postConcat(contrastOffsetMatrix(1.35f, -10f))
            EditorFilter.DUOTONE_SUNSET -> cm.postConcat(duotoneMatrix(0xFF331442.toInt(), 0xFFFF9A44.toInt()))
            EditorFilter.DUOTONE_OCEAN -> cm.postConcat(duotoneMatrix(0xFF0A2342.toInt(), 0xFF63D2FF.toInt()))
            EditorFilter.NEGATIVE -> cm.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        -1f, 0f, 0f, 0f, 255f,
                        0f, -1f, 0f, 0f, 255f,
                        0f, 0f, -1f, 0f, 255f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
    }

    private fun buildHueMatrix(degrees: Float): ColorMatrix {
        val rad = Math.toRadians(degrees.toDouble())
        val cosV = cos(rad).toFloat()
        val sinV = sin(rad).toFloat()
        val lumR = 0.213f
        val lumG = 0.715f
        val lumB = 0.072f
        return ColorMatrix(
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
    }

    private fun tintMatrix(rOff: Float, gOff: Float, bOff: Float, scale: Float): ColorMatrix = ColorMatrix(
        floatArrayOf(
            scale, 0f, 0f, 0f, rOff,
            0f, scale, 0f, 0f, gOff,
            0f, 0f, scale, 0f, bOff,
            0f, 0f, 0f, 1f, 0f
        )
    )

    private fun fadeMatrix(amount: Float): ColorMatrix {
        val fScale = 1f - 0.28f * amount
        val fLift = 72f * amount
        return ColorMatrix(
            floatArrayOf(
                fScale, 0f, 0f, 0f, fLift,
                0f, fScale, 0f, 0f, fLift,
                0f, 0f, fScale, 0f, fLift,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    private fun contrastOffsetMatrix(scale: Float, offset: Float): ColorMatrix {
        val tr = (-0.5f * scale + 0.5f) * 255f + offset
        return ColorMatrix(
            floatArrayOf(
                scale, 0f, 0f, 0f, tr,
                0f, scale, 0f, 0f, tr,
                0f, 0f, scale, 0f, tr,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    private fun duotoneMatrix(darkArgb: Int, lightArgb: Int): ColorMatrix {
        val r0 = (darkArgb shr 16 and 0xFF)
        val g0 = (darkArgb shr 8 and 0xFF)
        val b0 = (darkArgb and 0xFF)
        val r1 = (lightArgb shr 16 and 0xFF)
        val g1 = (lightArgb shr 8 and 0xFF)
        val b1 = (lightArgb and 0xFF)
        val dr = (r1 - r0) / 255f
        val dg = (g1 - g0) / 255f
        val db = (b1 - b0) / 255f
        return ColorMatrix(
            floatArrayOf(
                0.299f * dr, 0.587f * dr, 0.114f * dr, 0f, r0.toFloat(),
                0.299f * dg, 0.587f * dg, 0.114f * dg, 0f, g0.toFloat(),
                0.299f * db, 0.587f * db, 0.114f * db, 0f, b0.toFloat(),
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    private fun needsPixelTonePass(params: EditorParams): Boolean = abs(params.highlights) > 0.01f ||
        abs(params.shadows) > 0.01f ||
        abs(params.vibrance) > 0.01f ||
        params.blackPoint > 0.005f ||
        params.whitePoint < 0.995f ||
        params.clarity > 0.01f ||
        params.grainAmount > 0.01f

    @Suppress("CyclomaticComplexMethod")
    private fun applyToneAndDetailPass(bitmap: Bitmap, params: EditorParams) {
        val w = bitmap.width
        val h = bitmap.height
        val total = w * h
        val pixels = IntArray(total)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val clarityBlur = if (params.clarity > 0.01f) {
            val copy = IntArray(total)
            System.arraycopy(pixels, 0, copy, 0, total)
            val tmpBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            tmpBmp.setPixels(copy, 0, w, 0, 0, w, h)
            applyFastBoxBlur(tmpBmp, radius = max(3, min(w, h) / 64).coerceAtMost(12), passes = 1)
            val blurred = IntArray(total)
            tmpBmp.getPixels(blurred, 0, w, 0, 0, w, h)
            tmpBmp.recycle()
            blurred
        } else {
            null
        }

        val bp = params.blackPoint.coerceIn(0f, 0.4f) * 255f
        val wp = params.whitePoint.coerceIn(0.6f, 1f) * 255f
        val levelSpan = (wp - bp).coerceAtLeast(1f)
        val hasLevels = params.blackPoint > 0.005f || params.whitePoint < 0.995f
        val sh = params.shadows.coerceIn(-1f, 1f)
        val hi = params.highlights.coerceIn(-1f, 1f)
        val vib = params.vibrance.coerceIn(-1f, 1f)
        val clar = params.clarity.coerceIn(0f, 1f) * 0.85f
        val grainAmp = (params.grainAmount.coerceIn(0f, 1f) * 42f).toInt()
        val rng = if (grainAmp > 0) Random(1337) else null

        for (i in 0 until total) {
            val px = pixels[i]
            val a = px ushr 24 and 0xFF
            var r = (px shr 16 and 0xFF).toFloat()
            var g = (px shr 8 and 0xFF).toFloat()
            var b = (px and 0xFF).toFloat()

            if (hasLevels) {
                r = (((r - bp) * 255f) / levelSpan).coerceIn(0f, 255f)
                g = (((g - bp) * 255f) / levelSpan).coerceIn(0f, 255f)
                b = (((b - bp) * 255f) / levelSpan).coerceIn(0f, 255f)
            }

            if (abs(sh) > 0.01f || abs(hi) > 0.01f) {
                val lumN = ((0.299f * r + 0.587f * g + 0.114f * b) / 255f).coerceIn(0f, 1f)
                val shadowW = (1f - lumN) * (1f - lumN)
                val highW = lumN * lumN
                val delta = (sh * shadowW + hi * highW) * 85f
                r += delta
                g += delta
                b += delta
            }

            if (abs(vib) > 0.01f) {
                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                val satN = if (mx > 0f) (mx - mn) / mx else 0f
                val boost = vib * (1f - satN) * 0.8f
                val avg = (r + g + b) / 3f
                r += (r - avg) * boost
                g += (g - avg) * boost
                b += (b - avg) * boost
            }

            if (clarityBlur != null) {
                val bpPx = clarityBlur[i]
                val br = (bpPx shr 16 and 0xFF).toFloat()
                val bg = (bpPx shr 8 and 0xFF).toFloat()
                val bb = (bpPx and 0xFF).toFloat()
                r += (r - br) * clar
                g += (g - bg) * clar
                b += (b - bb) * clar
            }

            if (rng != null) {
                val n = rng.nextInt(-grainAmp, grainAmp + 1)
                r += n
                g += n
                b += n
            }

            val ri = r.toInt().coerceIn(0, 255)
            val gi = g.toInt().coerceIn(0, 255)
            val bi = b.toInt().coerceIn(0, 255)
            pixels[i] = (a shl 24) or (ri shl 16) or (gi shl 8) or bi
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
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

    /**
     * O(W * H) running-sum separable box blur (independent of radius), dramatically faster than
     * nested O(W * H * r) loops on large photos.
     */
    fun applyFastBoxBlur(bitmap: Bitmap, radius: Int, passes: Int = 2) {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 2 || h < 2 || radius <= 0) return
        val r = radius.coerceIn(1, 24)
        val span = r * 2 + 1
        val src = IntArray(w * h)
        val tmp = IntArray(w * h)
        bitmap.getPixels(src, 0, w, 0, 0, w, h)

        repeat(passes.coerceIn(1, 3)) {
            // Horizontal sliding window
            for (y in 0 until h) {
                val off = y * w
                var aSum = 0
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (dx in -r..r) {
                    val px = src[off + dx.coerceIn(0, w - 1)]
                    aSum += px ushr 24 and 0xFF
                    rSum += px shr 16 and 0xFF
                    gSum += px shr 8 and 0xFF
                    bSum += px and 0xFF
                }
                for (x in 0 until w) {
                    tmp[off + x] = ((aSum / span) shl 24) or ((rSum / span) shl 16) or ((gSum / span) shl 8) or (bSum / span)
                    val outPx = src[off + (x - r).coerceIn(0, w - 1)]
                    val inPx = src[off + (x + r + 1).coerceIn(0, w - 1)]
                    aSum += (inPx ushr 24 and 0xFF) - (outPx ushr 24 and 0xFF)
                    rSum += (inPx shr 16 and 0xFF) - (outPx shr 16 and 0xFF)
                    gSum += (inPx shr 8 and 0xFF) - (outPx shr 8 and 0xFF)
                    bSum += (inPx and 0xFF) - (outPx and 0xFF)
                }
            }
            // Vertical sliding window
            for (x in 0 until w) {
                var aSum = 0
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (dy in -r..r) {
                    val px = tmp[dy.coerceIn(0, h - 1) * w + x]
                    aSum += px ushr 24 and 0xFF
                    rSum += px shr 16 and 0xFF
                    gSum += px shr 8 and 0xFF
                    bSum += px and 0xFF
                }
                for (y in 0 until h) {
                    src[y * w + x] = ((aSum / span) shl 24) or ((rSum / span) shl 16) or ((gSum / span) shl 8) or (bSum / span)
                    val outPx = tmp[(y - r).coerceIn(0, h - 1) * w + x]
                    val inPx = tmp[(y + r + 1).coerceIn(0, h - 1) * w + x]
                    aSum += (inPx ushr 24 and 0xFF) - (outPx ushr 24 and 0xFF)
                    rSum += (inPx shr 16 and 0xFF) - (outPx shr 16 and 0xFF)
                    gSum += (inPx shr 8 and 0xFF) - (outPx shr 8 and 0xFF)
                    bSum += (inPx and 0xFF) - (outPx and 0xFF)
                }
            }
        }
        bitmap.setPixels(src, 0, w, 0, 0, w, h)
    }

    private fun applyPixelateRegion(bitmap: Bitmap, rect: RectF, block: Int) {
        val left = rect.left.toInt().coerceIn(0, bitmap.width - 1)
        val top = rect.top.toInt().coerceIn(0, bitmap.height - 1)
        val right = rect.right.toInt().coerceIn(left + 1, bitmap.width)
        val bottom = rect.bottom.toInt().coerceIn(top + 1, bitmap.height)
        val rw = right - left
        val rh = bottom - top
        if (rw < 2 || rh < 2) return
        val region = Bitmap.createBitmap(bitmap, left, top, rw, rh)
        val b = block.coerceIn(4, 48)
        val tinyW = (rw / b).coerceAtLeast(2)
        val tinyH = (rh / b).coerceAtLeast(2)
        val tiny = Bitmap.createScaledBitmap(region, tinyW, tinyH, true)
        val mosaic = Bitmap.createScaledBitmap(tiny, rw, rh, false)
        Canvas(bitmap).drawBitmap(mosaic, left.toFloat(), top.toFloat(), null)
        if (region !== bitmap) region.recycle()
        tiny.recycle()
        mosaic.recycle()
    }

    private fun applyBlurRegion(bitmap: Bitmap, rect: RectF, radius: Int) {
        val left = rect.left.toInt().coerceIn(0, bitmap.width - 1)
        val top = rect.top.toInt().coerceIn(0, bitmap.height - 1)
        val right = rect.right.toInt().coerceIn(left + 1, bitmap.width)
        val bottom = rect.bottom.toInt().coerceIn(top + 1, bitmap.height)
        val rw = right - left
        val rh = bottom - top
        if (rw < 3 || rh < 3) return
        val region = Bitmap.createBitmap(bitmap, left, top, rw, rh)
        val mutable = region.copy(Bitmap.Config.ARGB_8888, true)
        if (region !== bitmap) region.recycle()
        applyFastBoxBlur(mutable, radius.coerceIn(6, 20), passes = 2)
        Canvas(bitmap).drawBitmap(mutable, left.toFloat(), top.toFloat(), null)
        mutable.recycle()
    }

    private fun drawVignette(canvas: Canvas, w: Int, h: Int, amount: Float) {
        val cx = w / 2f
        val cy = h / 2f
        val radius = max(cx, cy) * 1.15f
        val edgeAlpha = (amount.coerceIn(0f, 1f) * 215f).toInt()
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
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), vigPaint)
    }

    private fun drawPrivacyAndMarkupLayers(baseBitmap: Bitmap, baseCanvas: Canvas, strokes: List<StrokePath>) {
        if (strokes.isEmpty()) return
        val w = baseBitmap.width
        val h = baseBitmap.height
        // Apply selective privacy redaction boxes directly onto image pixels first
        for (stroke in strokes) {
            if (stroke.pointsNormalized.size < 2) continue
            val p0 = stroke.pointsNormalized.first()
            val p1 = stroke.pointsNormalized.last()
            val rect = RectF(
                min(p0.x, p1.x) * w,
                min(p0.y, p1.y) * h,
                max(p0.x, p1.x) * w,
                max(p0.y, p1.y) * h
            )
            when (stroke.mode) {
                DrawToolMode.PIXELATE_RECT -> applyPixelateRegion(baseBitmap, rect, block = (max(w, h) / 48).coerceIn(10, 36))
                DrawToolMode.BLUR_RECT -> applyBlurRegion(baseBitmap, rect, radius = (max(w, h) / 60).coerceIn(8, 20))
                else -> Unit
            }
        }

        // Draw pen/highlighter/shapes/blackout onto an isolated transparent layer so Eraser works cleanly
        val markupLayer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val mCanvas = Canvas(markupLayer)
        for (stroke in strokes) {
            if (stroke.pointsNormalized.size < 2) continue
            if (stroke.mode == DrawToolMode.PIXELATE_RECT || stroke.mode == DrawToolMode.BLUR_RECT) continue
            drawSingleStroke(mCanvas, w, h, stroke)
        }
        baseCanvas.drawBitmap(markupLayer, 0f, 0f, null)
        markupLayer.recycle()
    }

    private fun drawSingleStroke(canvas: Canvas, w: Int, h: Int, stroke: StrokePath) {
        val alphaInt = (stroke.alpha.coerceIn(0.1f, 1f) * 255f).toInt()
        val widthPx = stroke.strokeWidth * (w / 400f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stroke.colorArgb
            alpha = if (stroke.mode == DrawToolMode.HIGHLIGHTER) (alphaInt * 0.42f).toInt().coerceAtLeast(35) else alphaInt
            strokeCap = if (stroke.mode == DrawToolMode.HIGHLIGHTER) Paint.Cap.SQUARE else Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = if (stroke.mode == DrawToolMode.HIGHLIGHTER) widthPx * 1.9f else widthPx
            style = if (stroke.mode == DrawToolMode.BLACKOUT) Paint.Style.FILL else Paint.Style.STROKE
            if (stroke.mode == DrawToolMode.ERASER) {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                alpha = 255
                strokeWidth = widthPx * 2.2f
            }
        }

        val p0 = stroke.pointsNormalized.first()
        val p1 = stroke.pointsNormalized.last()
        val x0 = p0.x * w
        val y0 = p0.y * h
        val x1 = p1.x * w
        val y1 = p1.y * h
        when (stroke.mode) {
            DrawToolMode.PEN, DrawToolMode.HIGHLIGHTER, DrawToolMode.ERASER -> {
                val path = Path()
                stroke.pointsNormalized.forEachIndexed { idx, pt ->
                    val px = pt.x * w
                    val py = pt.y * h
                    if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                canvas.drawPath(path, paint)
            }
            DrawToolMode.LINE -> canvas.drawLine(x0, y0, x1, y1, paint)
            DrawToolMode.ARROW -> {
                canvas.drawLine(x0, y0, x1, y1, paint)
                val angle = atan2((y1 - y0).toDouble(), (x1 - x0).toDouble())
                val headLen = max(18f, widthPx * 3.8f)
                val ax1 = x1 - (headLen * cos(angle - PI / 6)).toFloat()
                val ay1 = y1 - (headLen * sin(angle - PI / 6)).toFloat()
                val ax2 = x1 - (headLen * cos(angle + PI / 6)).toFloat()
                val ay2 = y1 - (headLen * sin(angle + PI / 6)).toFloat()
                canvas.drawLine(x1, y1, ax1, ay1, paint)
                canvas.drawLine(x1, y1, ax2, ay2, paint)
            }
            DrawToolMode.RECT -> canvas.drawRect(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1), paint)
            DrawToolMode.BLACKOUT -> {
                paint.color = stroke.colorArgb
                paint.alpha = 255
                canvas.drawRect(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1), paint)
            }
            DrawToolMode.CIRCLE -> canvas.drawOval(RectF(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1)), paint)
            DrawToolMode.PIXELATE_RECT, DrawToolMode.BLUR_RECT -> Unit
        }
    }

    private fun drawTextOverlays(canvas: Canvas, w: Int, h: Int, overlays: List<TextOverlay>) {
        overlays.forEach { overlay ->
            val style = when {
                overlay.isBold && overlay.isItalic -> Typeface.BOLD_ITALIC
                overlay.isBold -> Typeface.BOLD
                overlay.isItalic -> Typeface.ITALIC
                else -> Typeface.NORMAL
            }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = overlay.colorArgb
                textSize = overlay.textSizeSp * (w / 320f)
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, style)
                if (overlay.backgroundArgb == null) {
                    setShadowLayer(4f, 1f, 2f, android.graphics.Color.BLACK)
                }
            }
            val cx = w * overlay.xFraction.coerceIn(0.05f, 0.95f)
            val cy = h * overlay.yFraction.coerceIn(0.05f, 0.95f)
            canvas.save()
            if (abs(overlay.rotationDegrees) > 0.2f) {
                canvas.rotate(overlay.rotationDegrees, cx, cy)
            }
            overlay.backgroundArgb?.let { bg ->
                val textW = textPaint.measureText(overlay.text)
                val fm = textPaint.fontMetrics
                val padX = textPaint.textSize * 0.42f
                val padY = textPaint.textSize * 0.22f
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg }
                val rect = RectF(
                    cx - textW / 2f - padX,
                    cy + fm.ascent - padY,
                    cx + textW / 2f + padX,
                    cy + fm.descent + padY
                )
                val radius = textPaint.textSize * 0.28f
                canvas.drawRoundRect(rect, radius, radius, bgPaint)
            }
            canvas.drawText(overlay.text, cx, cy, textPaint)
            canvas.restore()
        }
    }

    private fun drawWatermark(canvas: Canvas, w: Int, h: Int, params: EditorParams) {
        if (params.watermarkText.isBlank()) return
        val alpha = (params.watermarkOpacity.coerceIn(0.1f, 1f) * 255f).toInt()
        val textSizePx = (w * 0.045f * params.watermarkSizeScale.coerceIn(0.5f, 2.2f)).coerceAtLeast(16f)
        val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(alpha, 255, 255, 255)
            textSize = textSizePx
            setShadowLayer(3f, 1f, 1f, android.graphics.Color.argb(alpha, 0, 0, 0))
        }
        val padX = w * 0.04f
        val padY = h * 0.04f
        when (params.watermarkPosition) {
            WatermarkPosition.BOTTOM_RIGHT -> {
                wmPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(params.watermarkText, w - padX, h - padY, wmPaint)
            }
            WatermarkPosition.BOTTOM_LEFT -> {
                wmPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(params.watermarkText, padX, h - padY, wmPaint)
            }
            WatermarkPosition.TOP_RIGHT -> {
                wmPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(params.watermarkText, w - padX, padY + textSizePx, wmPaint)
            }
            WatermarkPosition.TOP_LEFT -> {
                wmPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(params.watermarkText, padX, padY + textSizePx, wmPaint)
            }
            WatermarkPosition.CENTER -> {
                wmPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(params.watermarkText, w / 2f, h / 2f, wmPaint)
            }
            WatermarkPosition.TILED -> {
                wmPaint.textAlign = Paint.Align.CENTER
                val stepX = max(textSizePx * 4.5f, wmPaint.measureText(params.watermarkText) * 1.4f)
                val stepY = textSizePx * 4f
                canvas.save()
                canvas.rotate(-28f, w / 2f, h / 2f)
                var y = -h.toFloat()
                while (y < h * 2f) {
                    var x = -w.toFloat()
                    while (x < w * 2f) {
                        canvas.drawText(params.watermarkText, x, y, wmPaint)
                        x += stepX
                    }
                    y += stepY
                }
                canvas.restore()
            }
        }
    }

    private fun applyFrame(out: Bitmap, style: EditorFrameStyle, frameColorArgb: Int): Bitmap {
        val minSide = min(out.width, out.height).coerceAtLeast(1)
        val padSide = when (style) {
            EditorFrameStyle.THIN -> (minSide * 0.025f).toInt().coerceAtLeast(4)
            EditorFrameStyle.MEDIUM -> (minSide * 0.055f).toInt().coerceAtLeast(8)
            EditorFrameStyle.WIDE -> (minSide * 0.10f).toInt().coerceAtLeast(14)
            EditorFrameStyle.POLAROID -> (minSide * 0.055f).toInt().coerceAtLeast(8)
            EditorFrameStyle.ROUNDED -> (minSide * 0.05f).toInt().coerceAtLeast(8)
            EditorFrameStyle.NONE -> 0
        }
        val padBottom = if (style == EditorFrameStyle.POLAROID) {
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
        fCanvas.drawColor(frameColorArgb)
        if (style == EditorFrameStyle.ROUNDED) {
            val rect = RectF(padSide.toFloat(), padSide.toFloat(), (padSide + out.width).toFloat(), (padSide + out.height).toFloat())
            val path = Path().apply {
                addRoundRect(rect, minSide * 0.06f, minSide * 0.06f, Path.Direction.CW)
            }
            fCanvas.save()
            fCanvas.clipPath(path)
            fCanvas.drawBitmap(out, padSide.toFloat(), padSide.toFloat(), null)
            fCanvas.restore()
        } else {
            fCanvas.drawBitmap(out, padSide.toFloat(), padSide.toFloat(), null)
        }
        return framed
    }

    private fun applyResize(out: Bitmap, source: Bitmap, params: EditorParams, forExport: Boolean): Bitmap {
        val reqW = params.targetWidth?.takeIf { it > 0 }?.coerceIn(1, 8192)
        val reqH = params.targetHeight?.takeIf { it > 0 }?.coerceIn(1, 8192)
        if (reqW == null && reqH == null) return out

        val baseOutW = out.width.coerceAtLeast(1)
        val baseOutH = out.height.coerceAtLeast(1)
        val (fullW, fullH) = when {
            reqW != null && reqH != null -> reqW to reqH
            reqW != null -> reqW to ((reqW.toFloat() * baseOutH) / baseOutW).toInt().coerceIn(1, 8192)
            reqH != null -> ((reqH.toFloat() * baseOutW) / baseOutH).toInt().coerceIn(1, 8192) to reqH
            else -> baseOutW to baseOutH
        }
        val (finalW, finalH) = if (!forExport && (fullW > 1600 || fullH > 1600)) {
            val scale = 1600f / max(fullW, fullH).toFloat()
            (fullW * scale).toInt().coerceAtLeast(1) to (fullH * scale).toInt().coerceAtLeast(1)
        } else {
            fullW to fullH
        }
        if (finalW == out.width && finalH == out.height) return out
        val resized = Bitmap.createScaledBitmap(out, finalW, finalH, true)
        if (resized !== out && out !== source) out.recycle()
        return resized
    }
}
