package com.nizhal.gallery.core.media.ml

import android.content.Context
import com.nizhal.gallery.core.common.download.DownloadItemState
import com.nizhal.gallery.core.common.download.DownloadableAssetSpec
import com.nizhal.gallery.core.common.download.ResumableDownloader
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

data class MlModelUiItem(val spec: MlModelSpec, val state: DownloadItemState) {
    val isInstalled: Boolean get() = state is DownloadItemState.Installed
}

@Singleton
class MlModelManager internal constructor(
    val modelsDir: File,
    private val preferencesRepository: UserPreferencesRepository,
    private val downloader: ResumableDownloader
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        preferencesRepository: UserPreferencesRepository,
        downloader: ResumableDownloader
    ) : this(
        modelsDir = File(context.noBackupFilesDir, MODELS_DIR_NAME),
        preferencesRepository = preferencesRepository,
        downloader = downloader
    )

    fun refreshStates() {
        downloader.refreshStates(MlModelCatalog.models.map(::assetSpecFor))
    }

    fun observeModels(): Flow<List<MlModelUiItem>> {
        refreshStates()
        return combine(
            downloader.states,
            preferencesRepository.userPreferences
        ) { states, _ ->
            MlModelCatalog.models.map { model ->
                val spec = assetSpecFor(model)
                val state = states[spec.id] ?: downloader.inspectDiskState(spec)
                MlModelUiItem(spec = model, state = state)
            }
        }
    }

    fun getInstalledModelFile(modelId: String): File? {
        val model = MlModelCatalog.findById(modelId) ?: return null
        val file = File(modelsDir, model.fileName)
        return file.takeIf { it.isFile && it.length() > 0L }
    }

    fun missingModelsFor(feature: SmartFeatureKind): List<MlModelSpec> {
        return MlModelCatalog.requiredModelIdsFor(feature)
            .mapNotNull { MlModelCatalog.findById(it) }
            .filter { getInstalledModelFile(it.id) == null }
    }

    suspend fun installModel(modelId: String, allowMobileDataConfirmed: Boolean = false): DownloadItemState? {
        val model = MlModelCatalog.findById(modelId) ?: return null
        val wifiOnly = preferencesRepository.userPreferences.first().mlWifiOnlyDownload
        return downloader.enqueue(
            spec = assetSpecFor(model),
            requireWifiOnly = wifiOnly,
            allowMobileDataConfirmed = allowMobileDataConfirmed
        )
    }

    suspend fun installMissingForFeature(feature: SmartFeatureKind, allowMobileDataConfirmed: Boolean = false): DownloadItemState? {
        val missing = missingModelsFor(feature)
        var firstImmediateFailureOrResult: DownloadItemState? = null
        for (model in missing) {
            val outcome = installModel(model.id, allowMobileDataConfirmed)
            if (firstImmediateFailureOrResult == null && outcome != null) {
                firstImmediateFailureOrResult = outcome
            }
        }
        return firstImmediateFailureOrResult
    }

    fun cancelDownload(modelId: String) {
        val model = MlModelCatalog.findById(modelId) ?: return
        downloader.cancel(assetSpecFor(model))
    }

    suspend fun resumeDownload(modelId: String, allowMobileDataConfirmed: Boolean = false): DownloadItemState? =
        installModel(modelId, allowMobileDataConfirmed)

    suspend fun retryDownload(modelId: String, allowMobileDataConfirmed: Boolean = false): DownloadItemState? =
        installModel(modelId, allowMobileDataConfirmed)

    fun deleteModel(modelId: String) {
        val model = MlModelCatalog.findById(modelId) ?: return
        downloader.delete(assetSpecFor(model))
    }

    suspend fun setWifiOnlyDownload(wifiOnly: Boolean) {
        preferencesRepository.updateMlWifiOnlyDownload(wifiOnly)
    }

    fun totalInstalledBytes(): Long {
        return MlModelCatalog.models.sumOf { model ->
            getInstalledModelFile(model.id)?.length() ?: 0L
        }
    }

    fun assetSpecFor(model: MlModelSpec): DownloadableAssetSpec {
        return DownloadableAssetSpec(
            id = "$DOWNLOAD_ID_PREFIX${model.id}",
            url = model.downloadUrl,
            destinationFile = File(modelsDir, model.fileName),
            expectedBytes = model.sizeBytes,
            expectedSha256 = model.sha256,
            largeDownloadThresholdBytes = LARGE_MODEL_DOWNLOAD_THRESHOLD_BYTES
        )
    }

    companion object {
        private const val MODELS_DIR_NAME = "ml_models"
        private const val DOWNLOAD_ID_PREFIX = "ml_"
        const val LARGE_MODEL_DOWNLOAD_THRESHOLD_BYTES = 3L * 1024L * 1024L
    }
}
