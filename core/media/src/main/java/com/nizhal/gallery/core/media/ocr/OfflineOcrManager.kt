package com.nizhal.gallery.core.media.ocr

import android.content.Context
import android.graphics.Bitmap
import androidx.annotation.VisibleForTesting
import com.googlecode.tesseract.android.TessBaseAPI
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class OcrLanguageMode {
    AUTO,
    ENGLISH,
    TAMIL
}

/**
 * Offline FOSS image OCR powered by Tesseract4Android (`Apache-2.0`).
 * Bundles English (`eng`) by default and loads optional downloaded `.traineddata` packs
 * from app-private storage (`noBackupFilesDir/tesseract/tessdata`).
 * Never uploads photos or OCR text.
 */
@Singleton
class OfflineOcrManager internal constructor(
    private val context: Context,
    private val dataRootDir: File,
    private val assetInstaller: (File) -> Unit,
    private val engineRunner: (dataPath: File, language: String, bitmap: Bitmap) -> String,
    private val preRunHook: (suspend () -> Unit)? = null
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        languageManager: OcrLanguageManager
    ) : this(
        context = context,
        dataRootDir = languageManager.dataRootDir,
        assetInstaller = { tessDataDir -> copyBundledTessdataAssets(context, tessDataDir) },
        engineRunner = { dataPath, language, bitmap ->
            runTesseract(dataPath, language, bitmap)
        },
        preRunHook = { languageManager.ensureBundledAndMigrated() }
    )

    internal constructor(
        context: Context,
        dataRootDir: File,
        assetInstaller: (File) -> Unit,
        engineRunner: (dataPath: File, language: String, bitmap: Bitmap) -> String
    ) : this(
        context = context,
        dataRootDir = dataRootDir,
        assetInstaller = assetInstaller,
        engineRunner = engineRunner,
        preRunHook = null
    )

    private val ocrMutex = Mutex()

    suspend fun extractText(bitmap: Bitmap, languageMode: OcrLanguageMode = OcrLanguageMode.AUTO): Result<String> = ocrMutex.withLock {
        runCatching {
            val tessDataDir = prepareTessDataDir()
            val languageSpec = resolveLanguageSpec(tessDataDir, languageMode)
            check(languageSpec.isNotBlank()) { "No offline OCR language data available" }
            withContext(Dispatchers.Default) {
                engineRunner(dataRootDir, languageSpec, bitmap).trim()
            }
        }
    }

    suspend fun extractText(bitmap: Bitmap, selectedCodes: Collection<String>): Result<String> = ocrMutex.withLock {
        runCatching {
            val tessDataDir = prepareTessDataDir()
            val languageSpec = resolveLanguageSpec(tessDataDir, selectedCodes)
            check(languageSpec.isNotBlank()) { "No offline OCR language data available" }
            withContext(Dispatchers.Default) {
                engineRunner(dataRootDir, languageSpec, bitmap).trim()
            }
        }
    }

    private suspend fun prepareTessDataDir(): File {
        preRunHook?.invoke()
        return withContext(Dispatchers.IO) {
            File(dataRootDir, TESSDATA_SUBDIR).apply {
                mkdirs()
                assetInstaller(this)
            }
        }
    }

    internal fun resolveLanguageSpec(tessDataDir: File, languageMode: OcrLanguageMode = OcrLanguageMode.AUTO): String {
        val installedCodes = readInstalledCodes(tessDataDir)
        return when (languageMode) {
            OcrLanguageMode.ENGLISH -> if (DEFAULT_LANGUAGE in installedCodes) DEFAULT_LANGUAGE else ""
            OcrLanguageMode.TAMIL -> if (TAMIL_LANGUAGE in installedCodes) TAMIL_LANGUAGE else ""
            OcrLanguageMode.AUTO -> sortCodesForTesseract(installedCodes).joinToString(separator = "+")
        }
    }

    internal fun resolveLanguageSpec(tessDataDir: File, selectedCodes: Collection<String>): String {
        val installedCodes = readInstalledCodes(tessDataDir)
        if (installedCodes.isEmpty()) return ""
        val filtered = selectedCodes.asSequence()
            .map { it.trim() }
            .filter { it in installedCodes }
            .toSet()
        val effective = when {
            filtered.isNotEmpty() -> filtered
            DEFAULT_LANGUAGE in installedCodes -> setOf(DEFAULT_LANGUAGE)
            else -> installedCodes
        }
        return sortCodesForTesseract(effective).joinToString(separator = "+")
    }

    private fun readInstalledCodes(tessDataDir: File): Set<String> {
        return tessDataDir.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.name.endsWith(TRAINEDDATA_EXT, ignoreCase = true) && it.length() > 0L }
            ?.map { it.name.removeSuffix(TRAINEDDATA_EXT) }
            ?.filter { it.isNotBlank() }
            ?.toSet()
            .orEmpty()
    }

    private fun sortCodesForTesseract(codes: Set<String>): List<String> {
        return codes.sortedWith(
            compareBy<String> { if (it == DEFAULT_LANGUAGE) 0 else 1 }.thenBy { it }
        )
    }

    companion object {
        @VisibleForTesting
        fun createForTesting(
            context: Context,
            dataRootDir: File,
            assetInstaller: (File) -> Unit,
            engineRunner: (dataPath: File, language: String, bitmap: Bitmap) -> String
        ): OfflineOcrManager = OfflineOcrManager(context, dataRootDir, assetInstaller, engineRunner)

        private const val TESSERACT_DIR_NAME = "tesseract"
        private const val TESSDATA_SUBDIR = "tessdata"
        private const val TRAINEDDATA_EXT = ".traineddata"
        private const val DEFAULT_LANGUAGE = OcrLanguageCatalog.BUNDLED_LANGUAGE_CODE
        private const val TAMIL_LANGUAGE = OcrLanguageCatalog.TAMIL_LANGUAGE_CODE
        private const val COPY_BUFFER_BYTES = 16 * 1024

        private fun copyBundledTessdataAssets(context: Context, tessDataDir: File) {
            val bundled = runCatching { context.assets.list(TESSDATA_SUBDIR) }.getOrNull().orEmpty()
            for (assetName in bundled) {
                if (!assetName.endsWith(TRAINEDDATA_EXT, ignoreCase = true)) continue
                val targetFile = File(tessDataDir, assetName)
                if (targetFile.exists() && targetFile.length() > 0L) continue
                val tmpFile = File(tessDataDir, "$assetName.tmp")
                try {
                    context.assets.open("$TESSDATA_SUBDIR/$assetName").use { input ->
                        FileOutputStream(tmpFile).use { output ->
                            val buf = ByteArray(COPY_BUFFER_BYTES)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                            }
                            output.fd.sync()
                        }
                    }
                    if (!tmpFile.renameTo(targetFile)) {
                        tmpFile.copyTo(targetFile, overwrite = true)
                    }
                } finally {
                    tmpFile.delete()
                }
            }
        }

        private fun runTesseract(dataPath: File, language: String, bitmap: Bitmap): String {
            val prepared = preprocessBitmapForOcr(bitmap)
            val tess = TessBaseAPI()
            try {
                // Tesseract expects the parent directory containing `tessdata/`.
                val lstmReady = runCatching {
                    tess.init(dataPath.absolutePath, language, TessBaseAPI.OEM_LSTM_ONLY)
                }.getOrDefault(false)
                val initialized = lstmReady || tess.init(dataPath.absolutePath, language)
                check(initialized) { "Unable to initialize offline OCR engine ($language)" }

                tess.setVariable("user_defined_dpi", "300")
                tess.setVariable("preserve_interword_spaces", "1")
                tess.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
                tess.setImage(prepared)
                val primary = normalizeOcrText(tess.utF8Text.orEmpty())
                if (primary.isNotBlank()) return primary

                // Retry sparse text mode for signs, cards, posters, and stylized screenshots
                tess.pageSegMode = TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT
                tess.setImage(prepared)
                return normalizeOcrText(tess.utF8Text.orEmpty())
            } finally {
                runCatching { tess.recycle() }
                if (prepared !== bitmap && !prepared.isRecycled) {
                    prepared.recycle()
                }
            }
        }

        internal fun normalizeOcrText(raw: String): String {
            if (raw.isBlank()) return ""
            return raw
                .replace("\r\n", "\n")
                .lines()
                .map { it.trimEnd() }
                .joinToString("\n")
                .replace(Regex("\n{3,}"), "\n\n")
                .trim()
        }

        private fun preprocessBitmapForOcr(source: Bitmap): Bitmap {
            val w0 = source.width
            val h0 = source.height
            if (w0 < 16 || h0 < 16) return source
            val maxSide = maxOf(w0, h0)
            val targetScale = when {
                maxSide < 1400 -> (1600f / maxSide.toFloat()).coerceAtMost(2.5f)
                maxSide > 2600 -> 2600f / maxSide.toFloat()
                else -> 1f
            }
            val scaled = if (targetScale != 1f) {
                val tw = (w0 * targetScale).toInt().coerceAtLeast(16)
                val th = (h0 * targetScale).toInt().coerceAtLeast(16)
                Bitmap.createScaledBitmap(source, tw, th, true)
            } else {
                source
            }
            return try {
                val w = scaled.width
                val h = scaled.height
                val total = w * h
                val pixels = IntArray(total)
                scaled.getPixels(pixels, 0, w, 0, 0, w, h)

                val gray = IntArray(total)
                val hist = IntArray(256)
                for (i in 0 until total) {
                    val c = pixels[i]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    val lum = ((299 * r + 587 * g + 114 * b) / 1000).coerceIn(0, 255)
                    gray[i] = lum
                    hist[lum]++
                }

                // Robust 2nd / 50th / 98th percentile luminance
                val lowTarget = (total * 0.02).toInt()
                val midTarget = total / 2
                val highTarget = (total * 0.98).toInt()
                var cum = 0
                var p2 = 0
                var p50 = 128
                var p98 = 255
                for (v in 0..255) {
                    cum += hist[v]
                    if (cum >= lowTarget && p2 == 0) p2 = v
                    if (cum >= midTarget && p50 == 128 && v != 128) p50 = v
                    if (cum >= highTarget) {
                        p98 = v
                        break
                    }
                }
                val span = (p98 - p2).coerceAtLeast(1)
                val invert = p50 < 105

                val stretched = IntArray(total) { i ->
                    val norm = (((gray[i] - p2) * 255) / span).coerceIn(0, 255)
                    if (invert) 255 - norm else norm
                }

                // Subtle 3x3 unsharp mask sharpening for crisp glyph edges
                val out = IntArray(total)
                for (y in 0 until h) {
                    val row = y * w
                    for (x in 0 until w) {
                        val center = stretched[row + x]
                        val isInterior = x in 1 until (w - 1) && y in 1 until (h - 1)
                        val sharpened = if (isInterior) {
                            val blur = (
                                stretched[row + x - 1] +
                                    stretched[row + x + 1] +
                                    stretched[row - w + x] +
                                    stretched[row + w + x] +
                                    center * 2
                                ) / 6
                            (center + ((center - blur) * 0.45f).toInt()).coerceIn(0, 255)
                        } else {
                            center
                        }
                        out[row + x] = (0xFF shl 24) or (sharpened shl 16) or (sharpened shl 8) or sharpened
                    }
                }

                val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                result.setPixels(out, 0, w, 0, 0, w, h)
                if (scaled !== source) scaled.recycle()
                result
            } catch (_: OutOfMemoryError) {
                scaled
            }
        }
    }
}
