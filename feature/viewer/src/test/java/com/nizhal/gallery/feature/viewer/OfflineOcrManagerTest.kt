package com.nizhal.gallery.feature.viewer

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OfflineOcrManagerTest {

    @Test
    fun `extractText discovers available offline traineddata and invokes engine off main thread`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val rootDir = File(context.cacheDir, "ocr_test_root").apply {
            deleteRecursively()
            mkdirs()
        }
        var capturedLang = ""
        val manager = OfflineOcrManager(
            context = context,
            dataRootDir = rootDir,
            assetInstaller = { tessDataDir ->
                File(tessDataDir, "eng.traineddata").writeBytes(ByteArray(128) { 1 })
                File(tessDataDir, "tam.traineddata").writeBytes(ByteArray(128) { 2 })
            },
            engineRunner = { _, language, _ ->
                capturedLang = language
                "  Invoice #2026-88 \n Total: INR 420  "
            }
        )

        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        try {
            val resultAuto = manager.extractText(bmp, OcrLanguageMode.AUTO)
            assertTrue(resultAuto.isSuccess)
            assertEquals("eng+tam", capturedLang)
            assertEquals("Invoice #2026-88 \n Total: INR 420", resultAuto.getOrThrow())

            val resultTamil = manager.extractText(bmp, OcrLanguageMode.TAMIL)
            assertTrue(resultTamil.isSuccess)
            assertEquals("tam", capturedLang)

            val resultEnglish = manager.extractText(bmp, OcrLanguageMode.ENGLISH)
            assertTrue(resultEnglish.isSuccess)
            assertEquals("eng", capturedLang)
        } finally {
            bmp.recycle()
            rootDir.deleteRecursively()
        }
    }

    @Test
    fun `extractText returns empty string on blank image and fails cleanly when traineddata missing`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val rootDir = File(context.cacheDir, "ocr_empty_test_root").apply {
            deleteRecursively()
            mkdirs()
        }

        val emptyEngineManager = OfflineOcrManager(
            context = context,
            dataRootDir = rootDir,
            assetInstaller = { tessDataDir ->
                File(tessDataDir, "eng.traineddata").writeBytes(ByteArray(64) { 1 })
            },
            engineRunner = { _, _, _ -> "   \n  " }
        )
        val bmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        try {
            val emptyResult = emptyEngineManager.extractText(bmp)
            assertTrue(emptyResult.isSuccess)
            assertEquals("", emptyResult.getOrThrow())

            val missingDataRoot = File(context.cacheDir, "ocr_missing_data").apply {
                deleteRecursively()
                mkdirs()
            }
            val missingDataManager = OfflineOcrManager(
                context = context,
                dataRootDir = missingDataRoot,
                assetInstaller = { /* leave tessdata empty */ },
                engineRunner = { _, _, _ -> "unreachable" }
            )
            val missingResult = missingDataManager.extractText(bmp)
            assertTrue(missingResult.isFailure)
            missingDataRoot.deleteRecursively()
        } finally {
            bmp.recycle()
            rootDir.deleteRecursively()
        }
    }
}
