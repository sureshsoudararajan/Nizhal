package com.nizhal.gallery.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.common.download.DownloadFailureReason
import com.nizhal.gallery.core.common.download.DownloadItemState
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.ml.MlIndexingProgress
import com.nizhal.gallery.core.media.ml.MlModelCatalog
import com.nizhal.gallery.core.media.ml.MlModelManager
import com.nizhal.gallery.core.media.ml.MlModelSpec
import com.nizhal.gallery.core.media.ml.SmartFeatureKind
import com.nizhal.gallery.core.media.ml.SmartMediaRepository
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SmartFeaturesUiState(
    val preferences: UserPreferences = UserPreferences(),
    val indexedCount: Int = 0,
    val indexingProgress: MlIndexingProgress = MlIndexingProgress(),
    val installedModelIds: Set<String> = emptySet(),
    val missingPeopleModels: List<MlModelSpec> = emptyList(),
    val missingDuplicateModels: List<MlModelSpec> = emptyList(),
    val missingLabelModels: List<MlModelSpec> = emptyList(),
    val missingQualityModels: List<MlModelSpec> = emptyList(),
    val pendingInstallFeature: SmartFeatureKind? = null,
    val pendingMobileConfirmSpec: MlModelSpec? = null,
    val statusMessage: UiText? = null
)

@HiltViewModel
class SmartFeaturesViewModel @Inject constructor(
    private val preferencesRepository: UserPreferencesRepository,
    private val mlModelManager: MlModelManager,
    private val smartMediaRepository: SmartMediaRepository
) : ViewModel() {

    private val pendingInstallFeature = MutableStateFlow<SmartFeatureKind?>(null)
    private val pendingMobileConfirmSpec = MutableStateFlow<MlModelSpec?>(null)
    private val statusMessage = MutableStateFlow<UiText?>(null)

    private val dialogStateFlow = combine(
        pendingInstallFeature,
        pendingMobileConfirmSpec,
        statusMessage
    ) { feature, confirmSpec, message ->
        Triple(feature, confirmSpec, message)
    }

    val uiState: StateFlow<SmartFeaturesUiState> = combine(
        preferencesRepository.userPreferences,
        smartMediaRepository.observeIndexedCount(),
        smartMediaRepository.indexingProgress,
        mlModelManager.observeModels(),
        dialogStateFlow
    ) { prefs, indexedCount, progress, models, dialogTriple ->
        val installedIds = models.filter { it.isInstalled }.mapTo(HashSet()) { it.spec.id }
        fun missingFor(kind: SmartFeatureKind): List<MlModelSpec> {
            return MlModelCatalog.requiredModelIdsFor(kind)
                .filter { it !in installedIds }
                .mapNotNull { MlModelCatalog.findById(it) }
        }
        SmartFeaturesUiState(
            preferences = prefs,
            indexedCount = indexedCount,
            indexingProgress = progress,
            installedModelIds = installedIds,
            missingPeopleModels = missingFor(SmartFeatureKind.PEOPLE_AND_FACES),
            missingDuplicateModels = missingFor(SmartFeatureKind.VISUAL_DUPLICATES),
            missingLabelModels = missingFor(SmartFeatureKind.IMAGE_LABELS),
            missingQualityModels = missingFor(SmartFeatureKind.QUALITY_AND_DOCUMENTS),
            pendingInstallFeature = dialogTriple.first,
            pendingMobileConfirmSpec = dialogTriple.second,
            statusMessage = dialogTriple.third
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SmartFeaturesUiState()
    )

    fun setPeopleEnabled(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.updateMlPeopleEnabled(enabled)
        if (enabled && mlModelManager.missingModelsFor(SmartFeatureKind.PEOPLE_AND_FACES).isNotEmpty()) {
            pendingInstallFeature.value = SmartFeatureKind.PEOPLE_AND_FACES
        }
    }

    fun setDuplicatesEnabled(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.updateMlDuplicatesEnabled(enabled)
        if (enabled && mlModelManager.missingModelsFor(SmartFeatureKind.VISUAL_DUPLICATES).isNotEmpty()) {
            pendingInstallFeature.value = SmartFeatureKind.VISUAL_DUPLICATES
        }
    }

    fun setLabelsEnabled(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.updateMlLabelsEnabled(enabled)
        if (enabled && mlModelManager.missingModelsFor(SmartFeatureKind.IMAGE_LABELS).isNotEmpty()) {
            pendingInstallFeature.value = SmartFeatureKind.IMAGE_LABELS
        }
    }

    fun setQualityAndDocumentsEnabled(enabled: Boolean) = viewModelScope.launch {
        preferencesRepository.updateMlQualityAndDocumentsEnabled(enabled)
        if (enabled && mlModelManager.missingModelsFor(SmartFeatureKind.QUALITY_AND_DOCUMENTS).isNotEmpty()) {
            pendingInstallFeature.value = SmartFeatureKind.QUALITY_AND_DOCUMENTS
        }
    }

    fun setIncludeVaultMedia(includeVault: Boolean) = viewModelScope.launch {
        preferencesRepository.updateMlIncludeVaultMedia(includeVault)
        if (!includeVault) {
            smartMediaRepository.scheduleBackgroundIndexing()
        }
    }

    fun installMissingForFeature(feature: SmartFeatureKind, allowMobileDataConfirmed: Boolean = false) = viewModelScope.launch {
        pendingInstallFeature.value = null
        val firstMissing = mlModelManager.missingModelsFor(feature).firstOrNull()
        val outcome = mlModelManager.installMissingForFeature(feature, allowMobileDataConfirmed)
        if (outcome is DownloadItemState.Failed &&
            outcome.reason == DownloadFailureReason.MOBILE_DATA_CONFIRMATION_REQUIRED
        ) {
            pendingMobileConfirmSpec.value = firstMissing
        }
    }

    fun confirmMobileDataInstall() {
        val spec = pendingMobileConfirmSpec.value ?: return
        pendingMobileConfirmSpec.value = null
        viewModelScope.launch {
            mlModelManager.installModel(spec.id, allowMobileDataConfirmed = true)
        }
    }

    fun dismissInstallPrompts() {
        pendingInstallFeature.value = null
        pendingMobileConfirmSpec.value = null
    }

    fun startIndexingNow() {
        viewModelScope.launch {
            preferencesRepository.updateMlIndexingPaused(false)
            smartMediaRepository.scheduleBackgroundIndexing()
        }
    }

    fun pauseIndexing() = viewModelScope.launch {
        smartMediaRepository.pauseIndexing()
    }

    fun resumeIndexing() = viewModelScope.launch {
        smartMediaRepository.resumeIndexing()
    }

    fun clearMlData() = viewModelScope.launch {
        smartMediaRepository.clearAllMlData()
        statusMessage.value = UiText.StringResource(UiR.string.ml_data_cleared)
    }

    fun clearStatusMessage() {
        statusMessage.value = null
    }
}
