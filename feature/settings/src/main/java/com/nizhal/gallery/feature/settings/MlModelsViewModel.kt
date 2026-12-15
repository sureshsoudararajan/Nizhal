package com.nizhal.gallery.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.download.DownloadFailureReason
import com.nizhal.gallery.core.common.download.DownloadItemState
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.ml.MlModelManager
import com.nizhal.gallery.core.media.ml.MlModelSpec
import com.nizhal.gallery.core.media.ml.MlModelUiItem
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MlModelsUiState(
    val models: List<MlModelUiItem> = emptyList(),
    val wifiOnly: Boolean = false,
    val totalInstalledBytes: Long = 0L,
    val pendingMobileConfirmModel: MlModelSpec? = null
)

@HiltViewModel
class MlModelsViewModel @Inject constructor(private val mlModelManager: MlModelManager, preferencesRepository: UserPreferencesRepository) :
    ViewModel() {

    private val pendingMobileConfirmModel = MutableStateFlow<MlModelSpec?>(null)

    val uiState: StateFlow<MlModelsUiState> = combine(
        mlModelManager.observeModels(),
        preferencesRepository.userPreferences,
        pendingMobileConfirmModel
    ) { items, prefs, pendingConfirm ->
        MlModelsUiState(
            models = items,
            wifiOnly = prefs.mlWifiOnlyDownload,
            totalInstalledBytes = items.filter { it.isInstalled }.sumOf { it.spec.sizeBytes },
            pendingMobileConfirmModel = pendingConfirm
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MlModelsUiState()
    )

    fun setWifiOnly(wifiOnly: Boolean) = viewModelScope.launch {
        mlModelManager.setWifiOnlyDownload(wifiOnly)
    }

    fun installModel(spec: MlModelSpec, allowMobileDataConfirmed: Boolean = false) = viewModelScope.launch {
        val immediate = mlModelManager.installModel(spec.id, allowMobileDataConfirmed)
        if (immediate is DownloadItemState.Failed &&
            immediate.reason == DownloadFailureReason.MOBILE_DATA_CONFIRMATION_REQUIRED
        ) {
            pendingMobileConfirmModel.value = spec
        }
    }

    fun confirmMobileDataDownload() {
        val spec = pendingMobileConfirmModel.value ?: return
        pendingMobileConfirmModel.value = null
        installModel(spec, allowMobileDataConfirmed = true)
    }

    fun dismissMobileDataConfirm() {
        pendingMobileConfirmModel.value = null
    }

    fun cancelDownload(modelId: String) {
        mlModelManager.cancelDownload(modelId)
    }

    fun deleteModel(modelId: String) {
        mlModelManager.deleteModel(modelId)
    }
}
