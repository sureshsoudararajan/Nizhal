package com.nizhal.gallery.core.media.ocr

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineOcrMultiLanguageTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun extractTextUsesMultipleInstalledSelectedLanguagesInTesseractOrder() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dataRoot = tempFolder.newFolder("tessroot")
        val tessDir = File(dataRoot, "tessdata").apply { mkdirs() }
        File(tessDir, "eng.traineddata").writeText("eng")
        File(tessDir, "fra.traineddata").writeText("fra")

        var capturedLanguage = ""
        val manager = OfflineOcrManager(
            context = context,
            dataRootDir = dataRoot,
            assetInstaller = {},
            engineRunner = { _, language, _ ->
                capturedLanguage = language
                "Bonjour world"
            }
        )

        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val result = manager.extractText(bitmap, listOf("fra", "eng", "jpn"))
        assertTrue(result.isSuccess)
        assertEquals("eng+fra", capturedLanguage)
        assertEquals("Bonjour world", result.getOrNull())
    }

    @Test
    fun resolveLanguageSpecFallsBackToEnglishWhenSelectedPacksNotInstalled() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val dataRoot = tempFolder.newFolder("tessroot_fallback")
        val tessDir = File(dataRoot, "tessdata").apply { mkdirs() }
        File(tessDir, "eng.traineddata").writeText("eng")

        val manager = OfflineOcrManager(
            context = context,
            dataRootDir = dataRoot,
            assetInstaller = {},
            engineRunner = { _, _, _ -> "" }
        )

        assertEquals("eng", manager.resolveLanguageSpec(tessDir, listOf("kor", "deu")))
    }
}
