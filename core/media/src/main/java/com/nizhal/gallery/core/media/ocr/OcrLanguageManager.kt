package com.nizhal.gallery.core.media.ocr

import android.content.Context
import com.nizhal.gallery.core.common.download.DownloadItemState
import com.nizhal.gallery.core.common.download.DownloadableAssetSpec
import com.nizhal.gallery.core.common.download.ResumableDownloader
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class OcrLanguageUiItem(val pack: OcrLanguagePack, val state: DownloadItemState, val isSelected: Boolean) {
    val isInstalled: Boolean
        get() = pack.isBundled || state is DownloadItemState.Installed
}

@Singleton
class OcrLanguageManager internal constructor(
    private val context: Context,
    val dataRootDir: File,
    private val preferencesRepository: UserPreferencesRepository,
    private val downloader: ResumableDownloader,
    private val bundledAssetCopier: (File) -> Unit
) {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        preferencesRepository: UserPreferencesRepository,
        downloader: ResumableDownloader
    ) : this(
        context = context,
        dataRootDir = File(context.noBackupFilesDir, TESSERACT_DIR_NAME),
        preferencesRepository = preferencesRepository,
        downloader = downloader,
        bundledAssetCopier = { tessDir -> copyBundledEnglishAsset(context, tessDir) }
    )

    val tessDataDir: File
        get() = File(dataRootDir, TESSDATA_SUBDIR)

    private val setupMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastDownloadingCodes: Set<String> = emptySet()

    init {
        scope.launch {
            runCatching { ensureBundledAndMigrated() }
        }
        scope.launch {
            downloader.states.collect { stateMap ->
                val activeDownloads = stateMap.entries
                    .filter { (key, value) ->
                        key.startsWith(DOWNLOAD_ID_PREFIX) &&
                            (value is DownloadItemState.Queued || value is DownloadItemState.Downloading)
                    }
                    .map { it.key.removePrefix(DOWNLOAD_ID_PREFIX) }
                    .toSet()

                val newlyInstalled = lastDownloadingCodes.filter { code ->
                    stateMap[downloadIdFor(code)] is DownloadItemState.Installed
                }
                lastDownloadingCodes = activeDownloads

                if (newlyInstalled.isNotEmpty()) {
                    val current = preferencesRepository.userPreferences.first().selectedOcrLanguages
                    val updated = current + newlyInstalled
                    if (updated != current) {
                        preferencesRepository.updateSelectedOcrLanguages(updated)
                    }
                }
            }
        }
    }

    suspend fun ensureBundledAndMigrated() = setupMutex.withLock {
        val tessDir = tessDataDir
        withContext(Dispatchers.IO) {
            tessDir.mkdirs()
            bundledAssetCopier(tessDir)
        }
        val prefs = preferencesRepository.userPreferences.first()
        val tamFile = File(tessDir, "${OcrLanguageCatalog.TAMIL_LANGUAGE_CODE}$TRAINEDDATA_EXT")
        val hasExistingTamilFile = tamFile.isFile && tamFile.length() > 0L
        val migratedSelection = resolveMigratedOcrLanguages(
            alreadyMigrated = prefs.hasMigratedOcrLanguages,
            currentSelected = prefs.selectedOcrLanguages,
            hasExistingTamilFile = hasExistingTamilFile,
            appLanguage = prefs.appLanguage
        )
        if (!prefs.hasMigratedOcrLanguages) {
            if (migratedSelection != prefs.selectedOcrLanguages) {
                preferencesRepository.updateSelectedOcrLanguages(migratedSelection)
            }
            preferencesRepository.updateHasMigratedOcrLanguages(true)
        }
        refreshStates()
    }

    fun refreshStates() {
        downloader.refreshStates(allSpecs())
    }

    fun observeLanguageItems(): Flow<List<OcrLanguageUiItem>> {
        refreshStates()
        return combine(
            downloader.states,
            preferencesRepository.userPreferences
        ) { states, prefs ->
            val selectedSet = prefs.selectedOcrLanguages
            OcrLanguageCatalog.languages.map { pack ->
                val spec = specFor(pack)
                val rawState = states[spec.id] ?: downloader.inspectDiskState(spec)
                val effectiveState = if (pack.isBundled && rawState !is DownloadItemState.Installed) {
                    DownloadItemState.Installed(spec.destinationFile, pack.sizeBytes)
                } else {
                    rawState
                }
                OcrLanguageUiItem(
                    pack = pack,
                    state = effectiveState,
                    isSelected = pack.code in selectedSet
                )
            }
        }
    }

    suspend fun installLanguage(code: String, allowMobileDataConfirmed: Boolean = false): DownloadItemState? {
        val pack = OcrLanguageCatalog.findByCode(code) ?: return null
        if (pack.isBundled) {
            ensureBundledAndMigrated()
            return DownloadItemState.Installed(specFor(pack).destinationFile, pack.sizeBytes)
        }
        val wifiOnly = preferencesRepository.userPreferences.first().ocrWifiOnlyDownload
        return downloader.enqueue(
            spec = specFor(pack),
            requireWifiOnly = wifiOnly,
            allowMobileDataConfirmed = allowMobileDataConfirmed
        )
    }

    fun cancelDownload(code: String) {
        val pack = OcrLanguageCatalog.findByCode(code) ?: return
        downloader.cancel(specFor(pack))
    }

    suspend fun resumeDownload(code: String, allowMobileDataConfirmed: Boolean = false): DownloadItemState? =
        installLanguage(code, allowMobileDataConfirmed)

    suspend fun retryDownload(code: String, allowMobileDataConfirmed: Boolean = false): DownloadItemState? =
        installLanguage(code, allowMobileDataConfirmed)

    suspend fun deleteLanguage(code: String) {
        val pack = OcrLanguageCatalog.findByCode(code) ?: return
        if (pack.isBundled) return
        downloader.delete(specFor(pack))
        val current = preferencesRepository.userPreferences.first().selectedOcrLanguages
        if (code in current) {
            val remaining = (current - code).ifEmpty { setOf(OcrLanguageCatalog.BUNDLED_LANGUAGE_CODE) }
            preferencesRepository.updateSelectedOcrLanguages(remaining)
        }
    }

    suspend fun toggleLanguageSelected(code: String) {
        val pack = OcrLanguageCatalog.findByCode(code) ?: return
        val spec = specFor(pack)
        val installed = pack.isBundled || (spec.destinationFile.isFile && spec.destinationFile.length() > 0L)
        if (!installed) return
        val current = preferencesRepository.userPreferences.first().selectedOcrLanguages
        val next = if (code in current) {
            if (current.size <= 1) return
            current - code
        } else {
            current + code
        }
        preferencesRepository.updateSelectedOcrLanguages(next)
    }

    suspend fun setWifiOnlyDownload(wifiOnly: Boolean) {
        preferencesRepository.updateOcrWifiOnlyDownload(wifiOnly)
    }

    fun listInstalledLanguageCodes(dir: File = tessDataDir): List<String> {
        val onDisk = dir.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.name.endsWith(TRAINEDDATA_EXT, ignoreCase = true) && it.length() > 0L }
            ?.map { it.name.removeSuffix(TRAINEDDATA_EXT) }
            ?.filter { it.isNotBlank() }
            ?.toSet()
            .orEmpty()
        return onDisk.sortedWith(
            compareBy<String> { if (it == OcrLanguageCatalog.BUNDLED_LANGUAGE_CODE) 0 else 1 }
                .thenBy { it }
        )
    }

    fun specFor(pack: OcrLanguagePack): DownloadableAssetSpec {
        return DownloadableAssetSpec(
            id = downloadIdFor(pack.code),
            url = pack.downloadUrl,
            destinationFile = File(tessDataDir, pack.fileName),
            expectedBytes = pack.sizeBytes,
            expectedSha256 = pack.sha256,
            largeDownloadThresholdBytes = LARGE_OCR_DOWNLOAD_THRESHOLD_BYTES
        )
    }

    private fun allSpecs(): List<DownloadableAssetSpec> = OcrLanguageCatalog.languages.map(::specFor)

    companion object {
        private const val TESSERACT_DIR_NAME = "tesseract"
        private const val TESSDATA_SUBDIR = "tessdata"
        private const val TRAINEDDATA_EXT = ".traineddata"
        private const val DOWNLOAD_ID_PREFIX = "ocr_"
        const val LARGE_OCR_DOWNLOAD_THRESHOLD_BYTES = 5L * 1024L * 1024L

        fun downloadIdFor(code: String): String = "$DOWNLOAD_ID_PREFIX$code"

        /**
         * Preserves Tamil OCR for existing v1.2.0 users who previously had Tamil bundled
         * (either already extracted `tam.traineddata` on disk or Tamil app UI locale enabled).
         */
        fun resolveMigratedOcrLanguages(
            alreadyMigrated: Boolean,
            currentSelected: Set<String>,
            hasExistingTamilFile: Boolean,
            appLanguage: String
        ): Set<String> {
            val base = currentSelected.filter { it.isNotBlank() }.toSet().ifEmpty {
                setOf(OcrLanguageCatalog.BUNDLED_LANGUAGE_CODE)
            }
            if (alreadyMigrated) return base
            val usesTamil = hasExistingTamilFile || appLanguage.equals("ta", ignoreCase = true)
            return if (usesTamil) {
                base + OcrLanguageCatalog.BUNDLED_LANGUAGE_CODE + OcrLanguageCatalog.TAMIL_LANGUAGE_CODE
            } else {
                base + OcrLanguageCatalog.BUNDLED_LANGUAGE_CODE
            }
        }

        internal fun copyBundledEnglishAsset(context: Context, tessDataDir: File) {
            val assetFileName = "${OcrLanguageCatalog.BUNDLED_LANGUAGE_CODE}$TRAINEDDATA_EXT"
            val targetFile = File(tessDataDir, assetFileName)
            if (targetFile.isFile && targetFile.length() > 0L) return
            val tmpFile = File(tessDataDir, "$assetFileName.tmp")
            try {
                context.assets.open("$TESSDATA_SUBDIR/$assetFileName").use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buf = ByteArray(16 * 1024)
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
}
