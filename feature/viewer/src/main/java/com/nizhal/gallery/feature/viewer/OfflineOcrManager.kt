package com.nizhal.gallery.feature.viewer

import android.content.Context
import android.graphics.Bitmap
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
 * Bundles both English (`eng`) and Tamil (`tam`) offline models cleanly.
 * Never makes network calls and never writes user photos or OCR text to disk.
 */
@Singleton
class OfflineOcrManager internal constructor(
    private val context: Context,
    private val dataRootDir: File,
    private val assetInstaller: (File) -> Unit,
    private val engineRunner: (dataPath: File, language: String, bitmap: Bitmap) -> String
) {
    @Inject
    constructor(
        @ApplicationContext context: Context
    ) : this(
        context = context,
        dataRootDir = File(context.noBackupFilesDir, TESSERACT_DIR_NAME),
        assetInstaller = { tessDataDir -> copyBundledTessdataAssets(context, tessDataDir) },
        engineRunner = { dataPath, language, bitmap ->
            runTesseract(dataPath, language, bitmap)
        }
    )

    private val ocrMutex = Mutex()

    suspend fun extractText(bitmap: Bitmap, languageMode: OcrLanguageMode = OcrLanguageMode.AUTO): Result<String> = ocrMutex.withLock {
        runCatching {
            val tessDataDir = withContext(Dispatchers.IO) {
                File(dataRootDir, TESSDATA_SUBDIR).apply {
                    mkdirs()
                    assetInstaller(this)
                }
            }
            val languageSpec = resolveLanguageSpec(tessDataDir, languageMode)
            check(languageSpec.isNotBlank()) { "No offline OCR language data available" }
            withContext(Dispatchers.Default) {
                engineRunner(dataRootDir, languageSpec, bitmap).trim()
            }
        }
    }

    internal fun resolveLanguageSpec(tessDataDir: File, languageMode: OcrLanguageMode = OcrLanguageMode.AUTO): String {
        val installedCodes = tessDataDir.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.name.endsWith(TRAINEDDATA_EXT, ignoreCase = true) && it.length() > 0L }
            ?.map { it.name.removeSuffix(TRAINEDDATA_EXT) }
            ?.filter { it.isNotBlank() }
            ?.toSet()
            .orEmpty()

        return when (languageMode) {
            OcrLanguageMode.ENGLISH -> {
                if (DEFAULT_LANGUAGE in installedCodes) DEFAULT_LANGUAGE else ""
            }
            OcrLanguageMode.TAMIL -> {
                if (TAMIL_LANGUAGE in installedCodes) TAMIL_LANGUAGE else ""
            }
            OcrLanguageMode.AUTO -> {
                installedCodes
                    .sortedWith(compareBy<String> { if (it == DEFAULT_LANGUAGE) 0 else 1 }.thenBy { it })
                    .joinToString(separator = "+")
            }
        }
    }

    companion object {
        private const val TESSERACT_DIR_NAME = "tesseract"
        private const val TESSDATA_SUBDIR = "tessdata"
        private const val TRAINEDDATA_EXT = ".traineddata"
        private const val DEFAULT_LANGUAGE = "eng"
        private const val TAMIL_LANGUAGE = "tam"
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
                    if (tmpFile.renameTo(targetFile).not()) {
                        tmpFile.copyTo(targetFile, overwrite = true)
                    }
                } finally {
                    tmpFile.delete()
                }
            }
        }

        private fun runTesseract(dataPath: File, language: String, bitmap: Bitmap): String {
            val tess = TessBaseAPI()
            try {
                // Tesseract expects the parent directory containing `tessdata/`.
                val initialized = tess.init(dataPath.absolutePath, language)
                check(initialized) { "Unable to initialize offline OCR engine ($language)" }
                tess.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
                tess.setImage(bitmap)
                return tess.utF8Text.orEmpty()
            } finally {
                runCatching { tess.recycle() }
            }
        }
    }
}
