package com.nizhal.gallery.core.media.ml

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min
import org.tensorflow.lite.Interpreter

@Singleton
class MlTfliteInferenceEngine @Inject constructor() {

    private data class CachedInterpreter(val lastModified: Long, val length: Long, val interpreter: Interpreter)

    private val interpreters = ConcurrentHashMap<String, CachedInterpreter>()
    private val locks = ConcurrentHashMap<String, Any>()

    @Volatile
    private var cachedLabels: List<String>? = null

    fun detectFaces(bitmap: Bitmap, modelFile: File): List<DetectedFaceBox> {
        if (!modelFile.isFile || modelFile.length() == 0L) return emptyList()
        return runWithInterpreter(modelFile) { interpreter ->
            val scaled = Bitmap.createScaledBitmap(bitmap, BLAZEFACE_INPUT_SIZE, BLAZEFACE_INPUT_SIZE, true)
            try {
                val inputBuffer = bitmapToFloatBuffer(
                    bitmap = scaled,
                    width = BLAZEFACE_INPUT_SIZE,
                    height = BLAZEFACE_INPUT_SIZE,
                    mean = 127.5f,
                    std = 127.5f
                )
                val regressors = Array(1) { Array(BLAZEFACE_ANCHORS) { FloatArray(BLAZEFACE_REGRESSOR_DIM) } }
                val classificators = Array(1) { Array(BLAZEFACE_ANCHORS) { FloatArray(1) } }
                val outputs = mapOf(0 to regressors, 1 to classificators)
                interpreter.runForMultipleInputsOutputs(arrayOf(inputBuffer), outputs)
                PeopleClusteringEngine.decodeBlazeFaceDetections(
                    regressors = regressors[0],
                    classificators = classificators[0]
                )
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        } ?: emptyList()
    }

    fun extractFaceEmbedding(bitmap: Bitmap, box: DetectedFaceBox, modelFile: File): FloatArray? {
        if (!modelFile.isFile || modelFile.length() == 0L) return null
        val crop = cropFaceBitmap(bitmap, box) ?: return null
        return try {
            val scaled = Bitmap.createScaledBitmap(crop, MOBILEFACENET_INPUT_SIZE, MOBILEFACENET_INPUT_SIZE, true)
            try {
                runWithInterpreter(modelFile) { interpreter ->
                    val inputBuffer = bitmapToFloatBuffer(
                        bitmap = scaled,
                        width = MOBILEFACENET_INPUT_SIZE,
                        height = MOBILEFACENET_INPUT_SIZE,
                        mean = 127.5f,
                        std = 128.0f
                    )
                    val output = Array(1) { FloatArray(MOBILEFACENET_EMBED_DIM) }
                    interpreter.run(inputBuffer, output)
                    MlVectorMath.l2Normalize(output[0])
                }
            } finally {
                if (scaled !== crop) scaled.recycle()
            }
        } finally {
            if (crop !== bitmap) crop.recycle()
        }
    }

    fun extractVisualEmbedding(bitmap: Bitmap, modelFile: File): FloatArray? {
        if (!modelFile.isFile || modelFile.length() == 0L) return null
        val scaled = Bitmap.createScaledBitmap(bitmap, MOBILENET_INPUT_SIZE, MOBILENET_INPUT_SIZE, true)
        return try {
            runWithInterpreter(modelFile) { interpreter ->
                val inputBuffer = bitmapToFloatBuffer(
                    bitmap = scaled,
                    width = MOBILENET_INPUT_SIZE,
                    height = MOBILENET_INPUT_SIZE,
                    mean = 0f,
                    std = 255f
                )
                val outShape = interpreter.getOutputTensor(0).shape()
                val outDim = if (outShape.isNotEmpty()) outShape.last() else DEFAULT_VISUAL_EMBED_DIM
                val output = Array(1) { FloatArray(outDim) }
                interpreter.run(inputBuffer, output)
                MlVectorMath.l2Normalize(output[0])
            }
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    fun classifyImage(bitmap: Bitmap, modelFile: File, topK: Int = 5): List<ScoredImageLabel> {
        if (!modelFile.isFile || modelFile.length() == 0L) return emptyList()
        val labels = loadOrExtractLabels(modelFile)
        if (labels.isEmpty()) return emptyList()
        val scaled = Bitmap.createScaledBitmap(bitmap, EFFICIENTNET_INPUT_SIZE, EFFICIENTNET_INPUT_SIZE, true)
        return try {
            runWithInterpreter(modelFile) { interpreter ->
                val inputBuffer = bitmapToUint8Buffer(scaled, EFFICIENTNET_INPUT_SIZE, EFFICIENTNET_INPUT_SIZE)
                val outShape = interpreter.getOutputTensor(0).shape()
                val numClasses = if (outShape.isNotEmpty()) outShape.last() else labels.size
                val output = Array(1) { ByteArray(numClasses) }
                interpreter.run(inputBuffer, output)
                val scores = output[0]
                val maxIdx = minOf(scores.size, labels.size)
                (0 until maxIdx)
                    .asSequence()
                    .map { index ->
                        val prob = (scores[index].toInt() and 0xFF) / 256.0f
                        ScoredImageLabel(labels[index], prob)
                    }
                    .sortedByDescending { it.confidence }
                    .take(topK)
                    .toList()
            } ?: emptyList()
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    fun cropFaceToJpegBytes(bitmap: Bitmap, box: DetectedFaceBox, targetFile: File): String? {
        val crop = cropFaceBitmap(bitmap, box) ?: return null
        return try {
            val thumb = Bitmap.createScaledBitmap(crop, FACE_THUMB_SIZE, FACE_THUMB_SIZE, true)
            try {
                targetFile.parentFile?.mkdirs()
                val baos = ByteArrayOutputStream()
                thumb.compress(Bitmap.CompressFormat.JPEG, 86, baos)
                targetFile.writeBytes(baos.toByteArray())
                targetFile.absolutePath
            } finally {
                if (thumb !== crop) thumb.recycle()
            }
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
        cachedLabels = null
    }

    private fun <T> runWithInterpreter(modelFile: File, block: (Interpreter) -> T): T? {
        val key = modelFile.absolutePath
        val lock = locks.getOrPut(key) { Any() }
        return synchronized(lock) {
            runCatching {
                val interpreter = getOrCreateInterpreter(modelFile)
                block(interpreter)
            }.getOrNull()
        }
    }

    private fun getOrCreateInterpreter(modelFile: File): Interpreter {
        val key = modelFile.absolutePath
        val lastMod = modelFile.lastModified()
        val len = modelFile.length()
        val existing = interpreters[key]
        if (existing != null && existing.lastModified == lastMod && existing.length == len) {
            return existing.interpreter
        }
        existing?.let { runCatching { it.interpreter.close() } }
        val options = Interpreter.Options().apply {
            numThreads = 2
        }
        val created = Interpreter(modelFile, options)
        interpreters[key] = CachedInterpreter(lastMod, len, created)
        return created
    }

    private fun loadOrExtractLabels(modelFile: File): List<String> {
        cachedLabels?.let { return it }
        val extracted = runCatching {
            ZipInputStream(FileInputStream(modelFile)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name.endsWith(".txt", ignoreCase = true)) {
                        val content = zip.readBytes().toString(Charsets.UTF_8)
                        val lines = content.lineSequence()
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .toList()
                        if (lines.isNotEmpty()) {
                            return@use lines
                        }
                    }
                    entry = zip.nextEntry
                }
                emptyList<String>()
            }
        }.getOrDefault(emptyList())
        if (extracted.isNotEmpty()) {
            cachedLabels = extracted
        }
        return extracted
    }

    companion object {
        private const val BLAZEFACE_INPUT_SIZE = 128
        private const val BLAZEFACE_ANCHORS = 896
        private const val BLAZEFACE_REGRESSOR_DIM = 16
        private const val MOBILEFACENET_INPUT_SIZE = 112
        private const val MOBILEFACENET_EMBED_DIM = 192
        private const val MOBILENET_INPUT_SIZE = 224
        private const val DEFAULT_VISUAL_EMBED_DIM = 1024
        private const val EFFICIENTNET_INPUT_SIZE = 224
        private const val FACE_THUMB_SIZE = 128

        fun cropFaceBitmap(source: Bitmap, box: DetectedFaceBox): Bitmap? {
            if (source.width <= 0 || source.height <= 0) return null
            val width = source.width.toFloat()
            val height = source.height.toFloat()
            val boxW = (box.right - box.left) * width
            val boxH = (box.bottom - box.top) * height
            val marginX = boxW * 0.2f
            val marginY = boxH * 0.2f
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

        fun computeLaplacianVariance(bitmap: Bitmap): Double {
            val maxDim = 256
            val scale = maxOf(bitmap.width, bitmap.height)
            val target = if (scale > maxDim && scale > 0) {
                val factor = maxDim.toFloat() / scale.toFloat()
                val w = (bitmap.width * factor).toInt().coerceAtLeast(3)
                val h = (bitmap.height * factor).toInt().coerceAtLeast(3)
                Bitmap.createScaledBitmap(bitmap, w, h, true)
            } else {
                bitmap
            }
            return try {
                val w = target.width
                val h = target.height
                if (w < 3 || h < 3) return 0.0
                val pixels = IntArray(w * h)
                target.getPixels(pixels, 0, w, 0, 0, w, h)
                val gray = DoubleArray(w * h) { idx ->
                    val c = pixels[idx]
                    0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
                }
                var sum = 0.0
                var sumSq = 0.0
                var count = 0
                for (y in 1 until (h - 1)) {
                    val row = y * w
                    for (x in 1 until (w - 1)) {
                        val idx = row + x
                        val lap = -4.0 * gray[idx] +
                            gray[idx - 1] +
                            gray[idx + 1] +
                            gray[idx - w] +
                            gray[idx + w]
                        sum += lap
                        sumSq += lap * lap
                        count++
                    }
                }
                if (count == 0) return 0.0
                val mean = sum / count
                (sumSq / count) - (mean * mean)
            } finally {
                if (target !== bitmap) target.recycle()
            }
        }

        private fun bitmapToFloatBuffer(bitmap: Bitmap, width: Int, height: Int, mean: Float, std: Float): ByteBuffer {
            val buffer = ByteBuffer.allocateDirect(width * height * 3 * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            for (pixel in pixels) {
                val r = ((pixel shr 16) and 0xFF).toFloat()
                val g = ((pixel shr 8) and 0xFF).toFloat()
                val b = (pixel and 0xFF).toFloat()
                buffer.putFloat((r - mean) / std)
                buffer.putFloat((g - mean) / std)
                buffer.putFloat((b - mean) / std)
            }
            buffer.rewind()
            return buffer
        }

        private fun bitmapToUint8Buffer(bitmap: Bitmap, width: Int, height: Int): ByteBuffer {
            val buffer = ByteBuffer.allocateDirect(width * height * 3)
                .order(ByteOrder.nativeOrder())
            val pixels = IntArray(width * height)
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
