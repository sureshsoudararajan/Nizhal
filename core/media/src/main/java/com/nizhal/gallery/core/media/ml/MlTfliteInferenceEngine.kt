package com.nizhal.gallery.core.media.ml

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.annotation.VisibleForTesting
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter

@Singleton
class MlTfliteInferenceEngine @Inject constructor() {

    private data class CachedInterpreter(
        val lastModified: Long,
        val length: Long,
        val interpreter: Interpreter,
        var floatInputBuffer: ByteBuffer? = null,
        var uint8InputBuffer: ByteBuffer? = null,
        var pixelScratch: IntArray? = null
    ) {
        fun obtainFloatBuffer(width: Int, height: Int): ByteBuffer {
            val needed = width * height * 3 * Float.SIZE_BYTES
            val current = floatInputBuffer
            if (current != null && current.capacity() == needed) {
                current.clear()
                return current
            }
            return ByteBuffer.allocateDirect(needed).order(ByteOrder.nativeOrder()).also {
                floatInputBuffer = it
            }
        }

        fun obtainUint8Buffer(width: Int, height: Int): ByteBuffer {
            val needed = width * height * 3
            val current = uint8InputBuffer
            if (current != null && current.capacity() == needed) {
                current.clear()
                return current
            }
            return ByteBuffer.allocateDirect(needed).order(ByteOrder.nativeOrder()).also {
                uint8InputBuffer = it
            }
        }

        fun obtainPixels(count: Int): IntArray {
            val current = pixelScratch
            if (current != null && current.size == count) return current
            return IntArray(count).also { pixelScratch = it }
        }
    }

    private data class CachedLabels(val lastModified: Long, val length: Long, val labels: List<String>)

    private data class LetterboxResult(val bitmap: Bitmap, val padX: Float, val padY: Float, val recycledNeeded: Boolean)

    private val interpreters = ConcurrentHashMap<String, CachedInterpreter>()
    private val labelCaches = ConcurrentHashMap<String, CachedLabels>()
    private val locks = ConcurrentHashMap<String, Any>()

    fun detectFaces(bitmap: Bitmap, modelFile: File): List<DetectedFaceBox> {
        if (!modelFile.isFile || modelFile.length() == 0L) return emptyList()
        return runWithCachedInterpreter(modelFile) { cached ->
            val interpreter = cached.interpreter
            val inShape = interpreter.getInputTensor(0).shape()
            val inputSize = if (inShape.size >= 3 && inShape[1] > 0) inShape[1] else BLAZEFACE_FULL_INPUT_SIZE
            val letterbox = createLetterboxedBitmap(bitmap, inputSize)
            try {
                val inputBuffer = fillFloatBuffer(
                    buffer = cached.obtainFloatBuffer(inputSize, inputSize),
                    pixels = cached.obtainPixels(inputSize * inputSize),
                    bitmap = letterbox.bitmap,
                    width = inputSize,
                    height = inputSize,
                    mean = 127.5f,
                    std = 127.5f
                )
                val out0Shape = interpreter.getOutputTensor(0).shape()
                val out1Shape = interpreter.getOutputTensor(1).shape()
                val regressorIdx = if (out0Shape.isNotEmpty() && out0Shape.last() >= 16) 0 else 1
                val classifierIdx = 1 - regressorIdx
                val regShape = if (regressorIdx == 0) out0Shape else out1Shape
                val clsShape = if (classifierIdx == 0) out0Shape else out1Shape
                val anchorCount = if (regShape.size >= 2 && regShape[1] > 0) regShape[1] else BLAZEFACE_FULL_ANCHORS
                val regDim = if (regShape.isNotEmpty() && regShape.last() > 0) regShape.last() else BLAZEFACE_REGRESSOR_DIM
                val clsDim = if (clsShape.isNotEmpty() && clsShape.last() > 0) clsShape.last() else 1

                val regressors = Array(1) { Array(anchorCount) { FloatArray(regDim) } }
                val classificators = Array(1) { Array(anchorCount) { FloatArray(clsDim) } }
                val outputs = mapOf(regressorIdx to regressors, classifierIdx to classificators)
                interpreter.runForMultipleInputsOutputs(arrayOf(inputBuffer), outputs)
                PeopleClusteringEngine.decodeBlazeFaceDetections(
                    regressors = regressors[0],
                    classificators = classificators[0],
                    scoreThreshold = PeopleClusteringEngine.DEFAULT_SCORE_THRESHOLD,
                    maxFaces = PeopleClusteringEngine.DEFAULT_MAX_FACES,
                    letterboxPadX = letterbox.padX,
                    letterboxPadY = letterbox.padY
                )
            } finally {
                if (letterbox.recycledNeeded && letterbox.bitmap !== bitmap) letterbox.bitmap.recycle()
            }
        } ?: emptyList()
    }

    fun extractFaceEmbedding(bitmap: Bitmap, box: DetectedFaceBox, modelFile: File): FloatArray? {
        if (!modelFile.isFile || modelFile.length() == 0L) return null
        val aligned = cropAlignedFaceBitmap(bitmap, box, MOBILEFACENET_INPUT_SIZE) ?: return null
        return try {
            runWithCachedInterpreter(modelFile) { cached ->
                val interpreter = cached.interpreter
                val inShape = interpreter.getInputTensor(0).shape()
                val inputSize = if (inShape.size >= 3 && inShape[1] > 0) inShape[1] else MOBILEFACENET_INPUT_SIZE
                val inputBitmap = if (aligned.width == inputSize && aligned.height == inputSize) {
                    aligned
                } else {
                    Bitmap.createScaledBitmap(aligned, inputSize, inputSize, true)
                }
                val flippedBitmap = runCatching {
                    val flipMatrix = Matrix().apply { postScale(-1f, 1f) }
                    Bitmap.createBitmap(inputBitmap, 0, 0, inputBitmap.width, inputBitmap.height, flipMatrix, true)
                }.getOrNull()
                try {
                    val outShape = interpreter.getOutputTensor(0).shape()
                    val outDim = if (outShape.isNotEmpty() && outShape.last() > 0) outShape.last() else MOBILEFACENET_EMBED_DIM
                    val origBuffer = fillFloatBuffer(
                        buffer = cached.obtainFloatBuffer(inputSize, inputSize),
                        pixels = cached.obtainPixels(inputSize * inputSize),
                        bitmap = inputBitmap,
                        width = inputSize,
                        height = inputSize,
                        mean = 127.5f,
                        std = 128.0f
                    )
                    val origOutput = Array(1) { FloatArray(outDim) }
                    interpreter.run(origBuffer, origOutput)
                    val origNorm = MlVectorMath.l2Normalize(origOutput[0])
                    if (flippedBitmap == null) {
                        origNorm
                    } else {
                        // Horizontal-flip TTA improves invariance to slight head yaw & uneven lighting
                        val flipBuffer = fillFloatBuffer(
                            buffer = cached.obtainFloatBuffer(inputSize, inputSize),
                            pixels = cached.obtainPixels(inputSize * inputSize),
                            bitmap = flippedBitmap,
                            width = inputSize,
                            height = inputSize,
                            mean = 127.5f,
                            std = 128.0f
                        )
                        val flipOutput = Array(1) { FloatArray(outDim) }
                        interpreter.run(flipBuffer, flipOutput)
                        val flipNorm = MlVectorMath.l2Normalize(flipOutput[0])
                        combineFlippedEmbeddings(origNorm, flipNorm)
                    }
                } finally {
                    if (flippedBitmap != null && flippedBitmap !== inputBitmap && !flippedBitmap.isRecycled) {
                        flippedBitmap.recycle()
                    }
                    if (inputBitmap !== aligned) inputBitmap.recycle()
                }
            }
        } finally {
            if (aligned !== bitmap) aligned.recycle()
        }
    }

    fun extractVisualEmbedding(bitmap: Bitmap, modelFile: File): FloatArray? {
        if (!modelFile.isFile || modelFile.length() == 0L) return null
        return runWithCachedInterpreter(modelFile) { cached ->
            val interpreter = cached.interpreter
            val inShape = interpreter.getInputTensor(0).shape()
            val inputSize = if (inShape.size >= 3 && inShape[1] > 0) inShape[1] else MOBILENET_INPUT_SIZE
            val scaled = Bitmap.createScaledBitmap(bitmap, inputSize, inputSize, true)
            try {
                val inputBuffer = fillFloatBuffer(
                    buffer = cached.obtainFloatBuffer(inputSize, inputSize),
                    pixels = cached.obtainPixels(inputSize * inputSize),
                    bitmap = scaled,
                    width = inputSize,
                    height = inputSize,
                    mean = 0f,
                    std = 255f
                )
                val outShape = interpreter.getOutputTensor(0).shape()
                val outDim = if (outShape.isNotEmpty() && outShape.last() > 0) outShape.last() else DEFAULT_VISUAL_EMBED_DIM
                val output = Array(1) { FloatArray(outDim) }
                interpreter.run(inputBuffer, output)
                MlVectorMath.l2Normalize(output[0])
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        }
    }

    fun classifyImage(bitmap: Bitmap, modelFile: File, topK: Int = 5): List<ScoredImageLabel> {
        if (!modelFile.isFile || modelFile.length() == 0L) return emptyList()
        val labels = loadOrExtractLabels(modelFile)
        if (labels.isEmpty()) return emptyList()
        return runWithCachedInterpreter(modelFile) { cached ->
            val interpreter = cached.interpreter
            val inputTensor = interpreter.getInputTensor(0)
            val inShape = inputTensor.shape()
            val inputSize = if (inShape.size >= 3 && inShape[1] > 0) inShape[1] else EFFICIENTNET_DEFAULT_INPUT_SIZE
            val scaled = Bitmap.createScaledBitmap(bitmap, inputSize, inputSize, true)
            try {
                val inputBuffer = when (inputTensor.dataType()) {
                    DataType.FLOAT32 -> fillFloatBuffer(
                        buffer = cached.obtainFloatBuffer(inputSize, inputSize),
                        pixels = cached.obtainPixels(inputSize * inputSize),
                        bitmap = scaled,
                        width = inputSize,
                        height = inputSize,
                        mean = 127.0f,
                        std = 128.0f
                    )
                    DataType.INT8 -> {
                        val qParams = inputTensor.quantizationParams()
                        fillInt8Buffer(
                            buffer = cached.obtainUint8Buffer(inputSize, inputSize),
                            pixels = cached.obtainPixels(inputSize * inputSize),
                            bitmap = scaled,
                            width = inputSize,
                            height = inputSize,
                            mean = 127.0f,
                            std = 128.0f,
                            scale = if (qParams.scale > 0f) qParams.scale else (1.0f / 128.0f),
                            zeroPoint = qParams.zeroPoint
                        )
                    }
                    else -> fillUint8Buffer(
                        buffer = cached.obtainUint8Buffer(inputSize, inputSize),
                        pixels = cached.obtainPixels(inputSize * inputSize),
                        bitmap = scaled,
                        width = inputSize,
                        height = inputSize
                    )
                }
                val outTensor = interpreter.getOutputTensor(0)
                val outShape = outTensor.shape()
                val numClasses = if (outShape.isNotEmpty() && outShape.last() > 0) outShape.last() else labels.size
                val probs = if (outTensor.dataType() == DataType.FLOAT32) {
                    val output = Array(1) { FloatArray(numClasses) }
                    interpreter.run(inputBuffer, output)
                    output[0]
                } else {
                    val output = Array(1) { ByteArray(numClasses) }
                    interpreter.run(inputBuffer, output)
                    val qParams = outTensor.quantizationParams()
                    val scale = if (qParams.scale > 0f) qParams.scale else (1.0f / 256.0f)
                    val zeroPoint = qParams.zeroPoint
                    val scores = output[0]
                    FloatArray(scores.size) { idx ->
                        val raw = if (outTensor.dataType() == DataType.INT8) {
                            scores[idx].toInt()
                        } else {
                            scores[idx].toInt() and 0xFF
                        }
                        ((raw - zeroPoint) * scale).coerceIn(0f, 1f)
                    }
                }
                val effectiveLabels = if (labels.size == numClasses + 1 && labels.first().equals("background", ignoreCase = true)) {
                    labels.drop(1)
                } else {
                    labels
                }
                val maxIdx = minOf(probs.size, effectiveLabels.size)
                (0 until maxIdx)
                    .asSequence()
                    .map { index -> ScoredImageLabel(effectiveLabels[index], probs[index]) }
                    .sortedByDescending { it.confidence }
                    .take(topK)
                    .toList()
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        } ?: emptyList()
    }

    fun cropFaceToJpegBytes(bitmap: Bitmap, box: DetectedFaceBox, targetFile: File): String? {
        val crop = cropAlignedFaceBitmap(bitmap, box, FACE_THUMB_SIZE) ?: return null
        return try {
            targetFile.parentFile?.mkdirs()
            val baos = ByteArrayOutputStream()
            crop.compress(Bitmap.CompressFormat.JPEG, 86, baos)
            targetFile.writeBytes(baos.toByteArray())
            targetFile.absolutePath
        } catch (_: Throwable) {
            null
        } finally {
            if (crop !== bitmap) crop.recycle()
        }
    }

    fun releaseAll() {
        interpreters.values.forEach { entry ->
            runCatching { entry.interpreter.close() }
        }
        interpreters.clear()
        labelCaches.clear()
    }

    private fun <T> runWithCachedInterpreter(modelFile: File, block: (CachedInterpreter) -> T): T? {
        val key = modelFile.absolutePath
        val lock = locks.getOrPut(key) { Any() }
        return synchronized(lock) {
            runCatching {
                val cached = getOrCreateInterpreter(modelFile)
                block(cached)
            }.getOrNull()
        }
    }

    private fun getOrCreateInterpreter(modelFile: File): CachedInterpreter {
        val key = modelFile.absolutePath
        val lastMod = modelFile.lastModified()
        val len = modelFile.length()
        val existing = interpreters[key]
        if (existing != null && existing.lastModified == lastMod && existing.length == len) {
            return existing
        }
        existing?.let { runCatching { it.interpreter.close() } }
        val options = Interpreter.Options().apply {
            numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        }
        val created = Interpreter(modelFile, options)
        return CachedInterpreter(lastMod, len, created).also {
            interpreters[key] = it
        }
    }

    private fun loadOrExtractLabels(modelFile: File): List<String> {
        val key = modelFile.absolutePath
        val lastMod = modelFile.lastModified()
        val len = modelFile.length()
        labelCaches[key]?.takeIf { it.lastModified == lastMod && it.length == len }?.let {
            return it.labels
        }
        val extracted = extractLabelsFromModelFile(modelFile)
        if (extracted.isNotEmpty()) {
            labelCaches[key] = CachedLabels(lastMod, len, extracted)
        }
        return extracted
    }

    private fun createLetterboxedBitmap(source: Bitmap, targetSize: Int): LetterboxResult {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) {
            return LetterboxResult(source, 0f, 0f, false)
        }
        if (w == h) {
            val scaled = if (w == targetSize) source else Bitmap.createScaledBitmap(source, targetSize, targetSize, true)
            return LetterboxResult(scaled, 0f, 0f, scaled !== source)
        }
        val out = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        val scale = min(targetSize.toFloat() / w.toFloat(), targetSize.toFloat() / h.toFloat())
        val drawW = w * scale
        val drawH = h * scale
        val left = (targetSize - drawW) / 2f
        val top = (targetSize - drawH) / 2f
        val dst = RectF(left, top, left + drawW, top + drawH)
        canvas.drawBitmap(source, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        return LetterboxResult(
            bitmap = out,
            padX = left / targetSize.toFloat(),
            padY = top / targetSize.toFloat(),
            recycledNeeded = true
        )
    }

    companion object {
        private const val BLAZEFACE_FULL_INPUT_SIZE = 192
        private const val BLAZEFACE_FULL_ANCHORS = 2304
        private const val BLAZEFACE_REGRESSOR_DIM = 16
        private const val MOBILEFACENET_INPUT_SIZE = 112
        private const val MOBILEFACENET_EMBED_DIM = 192
        private const val MOBILENET_INPUT_SIZE = 224
        private const val DEFAULT_VISUAL_EMBED_DIM = 1024
        private const val EFFICIENTNET_DEFAULT_INPUT_SIZE = 260
        private const val FACE_THUMB_SIZE = 128

        internal data class FaceAlignmentParams(val eyesCenterX: Float, val eyesCenterY: Float, val angleDeg: Float, val scale: Float)

        internal fun combineFlippedEmbeddings(original: FloatArray, flipped: FloatArray): FloatArray {
            if (original.size != flipped.size) return MlVectorMath.l2Normalize(original)
            val summed = FloatArray(original.size) { idx -> original[idx] + flipped[idx] }
            return MlVectorMath.l2Normalize(summed)
        }

        internal fun computeFaceAlignmentParams(width: Int, height: Int, box: DetectedFaceBox, outputSize: Int): FaceAlignmentParams? {
            val rawFirst = box.rightEye ?: return null
            val rawSecond = box.leftEye ?: return null
            // Guard against swapped eye keypoints so tilted faces are never rotated upside down
            val (leftOnImage, rightOnImage) = if (rawFirst.x <= rawSecond.x) {
                rawFirst to rawSecond
            } else {
                rawSecond to rawFirst
            }
            val rX = leftOnImage.x * width
            val rY = leftOnImage.y * height
            val lX = rightOnImage.x * width
            val lY = rightOnImage.y * height
            val dx = lX - rX
            val dy = lY - rY
            val eyeDist = hypot(dx, dy)
            if (eyeDist < 4f) return null
            val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
            if (angleDeg !in -65f..65f) return null

            val eyesCenterX = (rX + lX) * 0.5f
            val eyesCenterY = (rY + lY) * 0.5f
            val eyeScale = (outputSize * 0.36f) / eyeDist
            val blendedScale = box.mouthCenter?.let { mouth ->
                val mouthX = mouth.x * width
                val mouthY = mouth.y * height
                val eyeToMouthDist = hypot(mouthX - eyesCenterX, mouthY - eyesCenterY)
                if (eyeToMouthDist >= eyeDist * 0.45f) {
                    val mouthScale = ((outputSize * 0.34f) / eyeToMouthDist)
                        .coerceIn(eyeScale * 0.72f, eyeScale * 1.28f)
                    eyeScale * 0.65f + mouthScale * 0.35f
                } else {
                    eyeScale
                }
            } ?: eyeScale
            return FaceAlignmentParams(eyesCenterX, eyesCenterY, angleDeg, blendedScale)
        }

        /**
         * Produces an eye-aligned face crop using BlazeFace eye keypoints (and optional mouth
         * anchor for better vertical framing), matching MobileFaceNet's canonical 112x112 layout.
         * Falls back to a padded bounding-box crop if keypoints are absent or degenerate.
         */
        fun cropAlignedFaceBitmap(source: Bitmap, box: DetectedFaceBox, outputSize: Int): Bitmap? {
            if (source.width <= 0 || source.height <= 0 || outputSize <= 0) return null
            val params = computeFaceAlignmentParams(source.width, source.height, box, outputSize)
            if (params != null) {
                val aligned = runCatching {
                    val out = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(out)
                    val matrix = Matrix().apply {
                        postTranslate(-params.eyesCenterX, -params.eyesCenterY)
                        postRotate(-params.angleDeg)
                        postScale(params.scale, params.scale)
                        postTranslate(outputSize * 0.5f, outputSize * 0.38f)
                    }
                    canvas.drawBitmap(source, matrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                    out
                }.getOrNull()
                if (aligned != null) return aligned
            }
            val crop = cropFaceBitmap(source, box) ?: return null
            return if (crop.width == outputSize && crop.height == outputSize) {
                crop
            } else {
                Bitmap.createScaledBitmap(crop, outputSize, outputSize, true).also {
                    if (crop !== source && crop !== it) crop.recycle()
                }
            }
        }

        fun cropFaceBitmap(source: Bitmap, box: DetectedFaceBox): Bitmap? {
            if (source.width <= 0 || source.height <= 0) return null
            val width = source.width.toFloat()
            val height = source.height.toFloat()
            val boxW = (box.right - box.left) * width
            val boxH = (box.bottom - box.top) * height
            val marginX = boxW * 0.22f
            val marginY = boxH * 0.22f
            val rect = RectF(
                max(0f, box.left * width - marginX),
                max(0f, box.top * height - marginY),
                min(width, box.right * width + marginX),
                min(height, box.bottom * height + marginY)
            )
            val left = rect.left.toInt().coerceIn(0, source.width - 1)
            val top = rect.top.toInt().coerceIn(0, source.height - 1)
            val cropW = (rect.right.toInt() - left).coerceAtLeast(1).coerceAtMost(source.width - left)
            val cropH = (rect.bottom.toInt() - top).coerceAtLeast(1).coerceAtMost(source.height - top)
            return runCatching { Bitmap.createBitmap(source, left, top, cropW, cropH) }.getOrNull()
        }

        fun computeDHash64(bitmap: Bitmap): Long {
            val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
            return try {
                var hash = 0L
                var bitIndex = 0
                for (y in 0 until 8) {
                    for (x in 0 until 8) {
                        val left = luminance(scaled.getPixel(x, y))
                        val right = luminance(scaled.getPixel(x + 1, y))
                        if (left > right) {
                            hash = hash or (1L shl bitIndex)
                        }
                        bitIndex++
                    }
                }
                hash
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        }

        fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

        /**
         * Computes a bokeh-resistant sharpness score using a 3x3 tiled Laplacian variance
         * at normalized resolution (max 256 px), returning the 75th-percentile tile variance
         * so sharp subjects against soft backgrounds or skies are not misclassified as blurry.
         */
        fun computeLaplacianVariance(bitmap: Bitmap): Double {
            val maxDim = 256
            val scale = maxOf(bitmap.width, bitmap.height)
            val target = if (scale > maxDim && scale > 0) {
                val factor = maxDim.toFloat() / scale.toFloat()
                val w = (bitmap.width * factor).toInt().coerceAtLeast(6)
                val h = (bitmap.height * factor).toInt().coerceAtLeast(6)
                Bitmap.createScaledBitmap(bitmap, w, h, true)
            } else {
                bitmap
            }
            return try {
                val w = target.width
                val h = target.height
                if (w < 6 || h < 6) return 0.0
                val pixels = IntArray(w * h)
                target.getPixels(pixels, 0, w, 0, 0, w, h)
                val gray = DoubleArray(w * h) { idx ->
                    val c = pixels[idx]
                    0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
                }
                val tileW = (w - 2) / 3
                val tileH = (h - 2) / 3
                if (tileW < 2 || tileH < 2) {
                    return tileLaplacianVariance(gray, w, 1, w - 1, 1, h - 1)
                }
                val tileVariances = ArrayList<Double>(9)
                for (ty in 0 until 3) {
                    val yStart = 1 + ty * tileH
                    val yEnd = if (ty == 2) h - 1 else yStart + tileH
                    for (tx in 0 until 3) {
                        val xStart = 1 + tx * tileW
                        val xEnd = if (tx == 2) w - 1 else xStart + tileW
                        tileVariances.add(tileLaplacianVariance(gray, w, xStart, xEnd, yStart, yEnd))
                    }
                }
                tileVariances.sort()
                // 75th percentile (index 6 of 0..8) focuses on the sharpest third of regions
                tileVariances[6]
            } finally {
                if (target !== bitmap) target.recycle()
            }
        }

        private fun tileLaplacianVariance(gray: DoubleArray, stride: Int, xStart: Int, xEnd: Int, yStart: Int, yEnd: Int): Double {
            var sum = 0.0
            var sumSq = 0.0
            var count = 0
            for (y in yStart until yEnd) {
                val row = y * stride
                for (x in xStart until xEnd) {
                    val idx = row + x
                    val lap = -4.0 * gray[idx] +
                        gray[idx - 1] +
                        gray[idx + 1] +
                        gray[idx - stride] +
                        gray[idx + stride]
                    sum += lap
                    sumSq += lap * lap
                    count++
                }
            }
            if (count == 0) return 0.0
            val mean = sum / count
            return ((sumSq / count) - (mean * mean)).coerceAtLeast(0.0)
        }

        /**
         * Conservative visual heuristic for scanned pages/receipts/white-background documents:
         * requires predominantly bright neutral paper pixels (including margins), very low
         * skin-tone and high-saturation content (avoiding human portraits against light walls),
         * and crisp text-like horizontal edge transitions.
         */
        fun isVisualDocumentCandidate(bitmap: Bitmap): Boolean {
            val w = bitmap.width
            val h = bitmap.height
            if (w < 64 || h < 64) return false
            val targetW = 96
            val targetH = ((96f * h.toFloat()) / w.toFloat()).toInt().coerceIn(64, 144)
            val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
            return try {
                val pixels = IntArray(targetW * targetH)
                scaled.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
                var brightNeutralCount = 0
                var borderTotal = 0
                var borderBrightNeutral = 0
                var skinCount = 0
                var saturatedCount = 0
                var edgeCount = 0
                val total = pixels.size
                val borderX = (targetW * 0.08f).toInt().coerceAtLeast(3)
                val borderY = (targetH * 0.08f).toInt().coerceAtLeast(3)
                for (y in 0 until targetH) {
                    val row = y * targetW
                    val inBorderY = y < borderY || y >= targetH - borderY
                    for (x in 0 until targetW) {
                        val c = pixels[row + x]
                        val r = (c shr 16) and 0xFF
                        val g = (c shr 8) and 0xFF
                        val b = c and 0xFF
                        val maxC = maxOf(r, g, b)
                        val minC = minOf(r, g, b)
                        val lum = (299 * r + 587 * g + 114 * b) / 1000
                        val isBrightNeutral = lum >= 190 && (maxC - minC) <= 24
                        if (isBrightNeutral) {
                            brightNeutralCount++
                        }
                        if (inBorderY || x < borderX || x >= targetW - borderX) {
                            borderTotal++
                            if (isBrightNeutral) borderBrightNeutral++
                        }
                        if (maxC - minC >= 65) {
                            saturatedCount++
                        }
                        // YCbCr skin-tone cluster guard to avoid flagging portraits on white walls
                        if (lum >= 60) {
                            val cb = 128 + ((-169 * r - 331 * g + 500 * b) / 1000)
                            val cr = 128 + ((500 * r - 419 * g - 81 * b) / 1000)
                            if (cb in 77..127 && cr in 133..173) {
                                skinCount++
                            }
                        }
                        if (x + 1 < targetW) {
                            val rightLum = luminance(pixels[row + x + 1])
                            if (kotlin.math.abs(lum - rightLum) >= 45) edgeCount++
                        }
                    }
                }
                val paperRatio = brightNeutralCount.toFloat() / total.toFloat()
                val borderPaperRatio = if (borderTotal > 0) borderBrightNeutral.toFloat() / borderTotal.toFloat() else 0f
                val skinRatio = skinCount.toFloat() / total.toFloat()
                val saturatedRatio = saturatedCount.toFloat() / total.toFloat()
                val edgeRatio = edgeCount.toFloat() / total.toFloat()
                paperRatio >= 0.62f &&
                    borderPaperRatio >= 0.45f &&
                    skinRatio <= 0.06f &&
                    saturatedRatio <= 0.12f &&
                    edgeRatio in 0.05f..0.35f
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        }

        private fun fillFloatBuffer(
            buffer: ByteBuffer,
            pixels: IntArray,
            bitmap: Bitmap,
            width: Int,
            height: Int,
            mean: Float,
            std: Float
        ): ByteBuffer {
            buffer.clear()
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val invStd = 1.0f / std
            for (pixel in pixels) {
                val r = ((pixel shr 16) and 0xFF).toFloat()
                val g = ((pixel shr 8) and 0xFF).toFloat()
                val b = (pixel and 0xFF).toFloat()
                buffer.putFloat((r - mean) * invStd)
                buffer.putFloat((g - mean) * invStd)
                buffer.putFloat((b - mean) * invStd)
            }
            buffer.rewind()
            return buffer
        }

        @VisibleForTesting
        internal fun extractLabelsFromModelFile(modelFile: File): List<String> = runCatching {
            ZipFile(modelFile).use { zip ->
                val txtEntries = zip.entries().asSequence()
                    .filter { !it.isDirectory && it.name.endsWith(".txt", ignoreCase = true) }
                    .sortedBy { entry ->
                        when {
                            entry.name.endsWith("labels_without_background.txt", ignoreCase = true) -> 0
                            entry.name.contains("label", ignoreCase = true) -> 1
                            else -> 2
                        }
                    }
                    .toList()
                for (entry in txtEntries) {
                    val lines = zip.getInputStream(entry).use { stream ->
                        stream.bufferedReader(Charsets.UTF_8).lineSequence()
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .toList()
                    }
                    if (lines.isNotEmpty()) {
                        return@use lines
                    }
                }
                emptyList()
            }
        }.getOrDefault(emptyList())

        private fun fillInt8Buffer(
            buffer: ByteBuffer,
            pixels: IntArray,
            bitmap: Bitmap,
            width: Int,
            height: Int,
            mean: Float,
            std: Float,
            scale: Float,
            zeroPoint: Int
        ): ByteBuffer {
            buffer.clear()
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val invStdScale = 1.0f / (std * scale)
            for (pixel in pixels) {
                val r = ((pixel shr 16) and 0xFF).toFloat()
                val g = ((pixel shr 8) and 0xFF).toFloat()
                val b = (pixel and 0xFF).toFloat()
                buffer.put(((r - mean) * invStdScale + zeroPoint).roundToInt().coerceIn(-128, 127).toByte())
                buffer.put(((g - mean) * invStdScale + zeroPoint).roundToInt().coerceIn(-128, 127).toByte())
                buffer.put(((b - mean) * invStdScale + zeroPoint).roundToInt().coerceIn(-128, 127).toByte())
            }
            buffer.rewind()
            return buffer
        }

        private fun fillUint8Buffer(buffer: ByteBuffer, pixels: IntArray, bitmap: Bitmap, width: Int, height: Int): ByteBuffer {
            buffer.clear()
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            for (pixel in pixels) {
                buffer.put(((pixel shr 16) and 0xFF).toByte())
                buffer.put(((pixel shr 8) and 0xFF).toByte())
                buffer.put((pixel and 0xFF).toByte())
            }
            buffer.rewind()
            return buffer
        }

        private fun luminance(color: Int): Int {
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = color and 0xFF
            return (299 * r + 587 * g + 114 * b) / 1000
        }
    }
}
