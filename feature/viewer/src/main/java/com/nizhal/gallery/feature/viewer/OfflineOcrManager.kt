package com.nizhal.gallery.feature.viewer

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import com.nizhal.gallery.core.media.ocr.OcrLanguageCatalog
import com.nizhal.gallery.core.media.ocr.OcrLanguageManager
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
