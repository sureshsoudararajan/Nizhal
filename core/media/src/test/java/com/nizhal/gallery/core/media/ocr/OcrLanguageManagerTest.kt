package com.nizhal.gallery.core.media.ocr

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.download.DownloadItemState
import com.nizhal.gallery.core.common.download.DownloadTransport
import com.nizhal.gallery.core.common.download.NetworkTransport
import com.nizhal.gallery.core.common.download.OpenedDownloadStream
import com.nizhal.gallery.core.common.download.ResumableDownloader
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OcrLanguageManagerTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var preferencesRepository: UserPreferencesRepository

    @Before
    fun setup() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        preferencesRepository = UserPreferencesRepository(context)
        preferencesRepository.updateSelectedOcrLanguages(setOf(OcrLanguageCatalog.BUNDLED_LANGUAGE_CODE))
        preferencesRepository.updateHasMigratedOcrLanguages(false)
        preferencesRepository.updateOcrWifiOnlyDownload(false)
        preferencesRepository.updateAppLanguage("en")
    }

    @Test
    fun catalogHasOver100LanguagesWithEnglishBundledAndTamilOptional() {
        val packs = OcrLanguageCatalog.languages
        assertEquals(125, packs.size)
        assertEquals(packs.size, packs.map { it.code }.toSet().size)

        val eng = OcrLanguageCatalog.findByCode("eng")!!
        assertTrue(eng.isBundled)
        assertEquals("English", eng.englishName)

        val tam = OcrLanguageCatalog.findByCode("tam")!!
        assertFalse(tam.isBundled)
        assertEquals("Tamil", tam.englishName)
        assertEquals("தமிழ்", tam.nativeName)

        packs.forEach { pack ->
            assertTrue(pack.downloadUrl.startsWith("https://"))
            assertTrue(pack.sizeBytes > 0L)
            assertEquals(64, pack.sha256.length)
        }
    }

    @Test
    fun migrationPreservesTamilForExistingDiskUsersAndTamilLocaleOnlyOnce() {
        assertEquals(
            setOf("eng"),
            OcrLanguageManager.resolveMigratedOcrLanguages(
                alreadyMigrated = false,
                currentSelected = setOf("eng"),
                hasExistingTamilFile = false,
                appLanguage = "en"
            )
        )
        assertEquals(
            setOf("eng", "tam"),
            OcrLanguageManager.resolveMigratedOcrLanguages(
                alreadyMigrated = false,
                currentSelected = setOf("eng"),
                hasExistingTamilFile = true,
                appLanguage = "en"
            )
        )
        assertEquals(
            setOf("eng", "tam"),
            OcrLanguageManager.resolveMigratedOcrLanguages(
                alreadyMigrated = false,
                currentSelected = setOf("eng"),
                hasExistingTamilFile = false,
                appLanguage = "ta"
            )
        )
        assertEquals(
            setOf("eng"),
            OcrLanguageManager.resolveMigratedOcrLanguages(
                alreadyMigrated = true,
                currentSelected = setOf("eng"),
                hasExistingTamilFile = false,
                appLanguage = "ta"
            )
        )
    }

    @Test
    fun ensureBundledAndMigratedCopiesEnglishAndMigratesExistingTamil() = runBlocking {
        val rootDir = tempFolder.newFolder("tess_migrate")
        val tessDir = File(rootDir, "tessdata").apply { mkdirs() }
        File(tessDir, "tam.traineddata").writeBytes("existing-v120-tamil".toByteArray())

        val manager = createManager(rootDir)
        manager.ensureBundledAndMigrated()

        val prefs = preferencesRepository.userPreferences.first()
        assertTrue(File(tessDir, "eng.traineddata").isFile)
        assertTrue(prefs.hasMigratedOcrLanguages)
        assertEquals(setOf("eng", "tam"), prefs.selectedOcrLanguages)
    }

    @Test
    fun multiLanguageSelectionAndDeleteProtectsBundledEnglish() = runBlocking {
        val rootDir = tempFolder.newFolder("tess_select")
        val fakeTamBytes = "tam-downloaded-data".toByteArray()
        val manager = createManager(rootDir) { url ->
            assertTrue(url.endsWith("tam.traineddata"))
            fakeTamBytes
        }
        manager.ensureBundledAndMigrated()

        val spec = manager.specFor(OcrLanguageCatalog.findByCode("tam")!!)
        val downloader = ResumableDownloader(
            networkProvider = { NetworkTransport.UNMETERED },
            transport = object : DownloadTransport {
                override fun open(url: String, rangeStartBytes: Long): OpenedDownloadStream {
                    val stream = ByteArrayInputStream(fakeTamBytes)
                    return object : OpenedDownloadStream {
                        override val statusCode: Int = 200
                        override val contentLength: Long = fakeTamBytes.size.toLong()
                        override val isPartialContent: Boolean = false
                        override val inputStream: InputStream = stream
                        override fun close() = stream.close()
                    }
                }
            },
            availableStorageProvider = { 500L * 1024L * 1024L }
        )
        val tamSpec = spec.copy(
            expectedBytes = fakeTamBytes.size.toLong(),
            expectedSha256 = MessageDigest.getInstance("SHA-256")
                .digest(fakeTamBytes)
                .joinToString("") { "%02x".format(it) }
        )
        downloader.enqueue(tamSpec, requireWifiOnly = false, allowMobileDataConfirmed = false)
        val deadline = System.currentTimeMillis() + 5_000L
        while (downloader.states.value[tamSpec.id] !is DownloadItemState.Installed &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(15)
        }
        assertTrue(tamSpec.destinationFile.isFile)

        // Toggle Tamil into selection
        manager.toggleLanguageSelected("tam")
        assertEquals(setOf("eng", "tam"), preferencesRepository.userPreferences.first().selectedOcrLanguages)

        // Attempt to delete bundled English is ignored
        manager.deleteLanguage("eng")
        assertTrue(File(manager.tessDataDir, "eng.traineddata").isFile)

        // Deselecting English keeps Tamil, then attempting to deselect last remaining language is ignored
        manager.toggleLanguageSelected("eng")
        assertEquals(setOf("tam"), preferencesRepository.userPreferences.first().selectedOcrLanguages)
        manager.toggleLanguageSelected("tam")
        assertEquals(setOf("tam"), preferencesRepository.userPreferences.first().selectedOcrLanguages)

        // Deleting Tamil removes the file and restores English fallback selection
        manager.deleteLanguage("tam")
        assertFalse(tamSpec.destinationFile.exists())
        assertEquals(setOf("eng"), preferencesRepository.userPreferences.first().selectedOcrLanguages)
    }

    private fun createManager(rootDir: File, payloadProvider: (String) -> ByteArray = { ByteArray(0) }): OcrLanguageManager {
        val downloader = ResumableDownloader(
            networkProvider = { NetworkTransport.UNMETERED },
            transport = object : DownloadTransport {
                override fun open(url: String, rangeStartBytes: Long): OpenedDownloadStream {
                    val bytes = payloadProvider(url)
                    val stream = ByteArrayInputStream(bytes)
                    return object : OpenedDownloadStream {
                        override val statusCode: Int = 200
                        override val contentLength: Long = bytes.size.toLong()
                        override val isPartialContent: Boolean = false
                        override val inputStream: InputStream = stream
                        override fun close() = stream.close()
                    }
                }
            },
            availableStorageProvider = { 500L * 1024L * 1024L }
        )
        return OcrLanguageManager(
            context = context,
            dataRootDir = rootDir,
            preferencesRepository = preferencesRepository,
            downloader = downloader,
            bundledAssetCopier = { tessDir ->
                File(tessDir, "eng.traineddata").writeBytes("bundled-eng".toByteArray())
            }
        )
    }
}
