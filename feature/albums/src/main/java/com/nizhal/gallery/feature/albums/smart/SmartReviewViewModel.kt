package com.nizhal.gallery.feature.albums.smart

import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.common.download.DownloadFailureReason
import com.nizhal.gallery.core.common.download.DownloadItemState
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.ml.MlModelCatalog
import com.nizhal.gallery.core.media.ml.MlModelManager
import com.nizhal.gallery.core.media.ml.MlModelSpec
import com.nizhal.gallery.core.media.ml.SmartFeatureKind
import com.nizhal.gallery.core.media.ml.SmartMediaRepository
import com.nizhal.gallery.core.media.ml.SmartReviewItemUi
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.security.VaultManager
import com.nizhal.gallery.core.security.VaultSourceDescriptor
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SmartReviewUiState(
    val documentItems: List<SmartReviewItemUi> = emptyList(),
    val blurryItems: List<SmartReviewItemUi> = emptyList(),
    val selectedIds: Set<Long> = emptySet(),
    val missingClassifierModels: List<MlModelSpec> = emptyList(),
    val isBusy: Boolean = false,
    val pendingMobileConfirmSpec: MlModelSpec? = null
)

sealed interface SmartReviewEvent {
    data class ShowMessage(val message: UiText) : SmartReviewEvent
    data class LaunchIntentSender(val intentSender: IntentSender) : SmartReviewEvent
}

@HiltViewModel
class SmartReviewViewModel @Inject constructor(
    private val smartMediaRepository: SmartMediaRepository,
    private val mlModelManager: MlModelManager,
    private val mediaRepository: MediaRepository,
    private val vaultManager: VaultManager,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    private val isBusy = MutableStateFlow(false)
    private val pendingMobileConfirmSpec = MutableStateFlow<MlModelSpec?>(null)

    private val _events = MutableSharedFlow<SmartReviewEvent>()
    val events = _events.asSharedFlow()

    val uiState: StateFlow<SmartReviewUiState> = combine(
        smartMediaRepository.observeSmartReviewItems(),
        selectedIds,
        mlModelManager.observeModels(),
        isBusy,
        pendingMobileConfirmSpec
    ) { reviewItems, selected, models, busy, confirmSpec ->
        val installed = models.filter { it.isInstalled }.mapTo(HashSet()) { it.spec.id }
        val missing = MlModelCatalog.requiredModelIdsFor(SmartFeatureKind.QUALITY_AND_DOCUMENTS)
            .filter { it !in installed }
            .mapNotNull { MlModelCatalog.findById(it) }
        SmartReviewUiState(
            documentItems = reviewItems.filter { it.isDocumentOrScreenshot && !it.suggestionDismissed },
            blurryItems = reviewItems.filter { it.isBlurry },
            selectedIds = selected,
            missingClassifierModels = missing,
            isBusy = busy,
            pendingMobileConfirmSpec = confirmSpec
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SmartReviewUiState()
    )

    fun toggleSelect(mediaId: Long) {
        val current = selectedIds.value
        selectedIds.value = if (mediaId in current) current - mediaId else current + mediaId
    }

    fun clearSelection() {
        selectedIds.value = emptySet()
    }

    fun dismissSuggestion(mediaKey: String) = viewModelScope.launch {
        smartMediaRepository.dismissVaultSuggestion(mediaKey)
    }

    fun moveSelectedToVault(itemsToMove: List<MediaItem>) = viewModelScope.launch {
        if (itemsToMove.isEmpty()) return@launch
        isBusy.value = true
        try {
            val descriptors = itemsToMove.map { item ->
                VaultSourceDescriptor(
                    sourceUri = item.uri,
                    originalMediaId = item.id,
                    originalPath = item.path,
                    displayName = item.name,
                    mimeType = item.mimeType,
                    sizeBytes = item.size,
                    isVideo = item.isVideo,
                    originalTimestampMs = item.effectiveTimestampMillis
                )
            }
            val batch = vaultManager.encryptBatchDetailed(descriptors, maxConcurrency = 2)
            val succeededIds = batch.succeededIds.toSet()
            val encryptedItems = itemsToMove.filter { it.id in succeededIds }
            if (encryptedItems.isEmpty()) {
                _events.emit(
                    SmartReviewEvent.ShowMessage(
                        UiText.StringResource(UiR.string.vault_encrypt_failed_selected)
                    )
                )
                return@launch
            }
            when (
                val outcome = mediaRepository.backupToLocalTrashAndCreateDeleteIntent(
                    items = encryptedItems,
                    moveToTrash = false
                )
            ) {
                is DeleteRequestOutcome.RequiresConfirmation -> {
                    _events.emit(SmartReviewEvent.LaunchIntentSender(outcome.intentSender))
                }
                is DeleteRequestOutcome.Completed -> {
                    _events.emit(
                        SmartReviewEvent.ShowMessage(
                            UiText.StringResource(UiR.string.moved_to_vault_count, encryptedItems.size)
                        )
                    )
                    clearSelection()
                }
                is DeleteRequestOutcome.Failed -> {
                    _events.emit(SmartReviewEvent.ShowMessage(outcome.error))
                }
            }
        } finally {
            isBusy.value = false
        }
    }

    fun deleteSelected(itemsToDelete: List<MediaItem>, moveToTrash: Boolean = true) = viewModelScope.launch {
        if (itemsToDelete.isEmpty()) return@launch
        when (val outcome = mediaRepository.backupToLocalTrashAndCreateDeleteIntent(itemsToDelete, moveToTrash)) {
            is DeleteRequestOutcome.RequiresConfirmation -> {
                _events.emit(SmartReviewEvent.LaunchIntentSender(outcome.intentSender))
            }
            is DeleteRequestOutcome.Completed -> {
                val msgRes = if (moveToTrash) UiR.string.moved_to_trash_count else UiR.string.permanently_deleted_count
                _events.emit(
                    SmartReviewEvent.ShowMessage(
                        UiText.StringResource(msgRes, outcome.deletedCount)
                    )
                )
                clearSelection()
            }
            is DeleteRequestOutcome.Failed -> {
                _events.emit(SmartReviewEvent.ShowMessage(outcome.error))
            }
        }
    }

    fun onSystemConfirmResult(approved: Boolean) = viewModelScope.launch {
        if (approved) {
            mediaRepository.completePendingSystemConfirmation()
            clearSelection()
        } else {
            mediaRepository.clearPendingSystemConfirmation()
        }
    }

    fun installClassifierModel(allowMobileDataConfirmed: Boolean = false) = viewModelScope.launch {
        preferencesRepository.updateMlQualityAndDocumentsEnabled(true)
        val firstMissing = mlModelManager.missingModelsFor(SmartFeatureKind.QUALITY_AND_DOCUMENTS).firstOrNull()
        val outcome = mlModelManager.installMissingForFeature(
            SmartFeatureKind.QUALITY_AND_DOCUMENTS,
            allowMobileDataConfirmed
        )
        if (outcome is DownloadItemState.Failed &&
            outcome.reason == DownloadFailureReason.MOBILE_DATA_CONFIRMATION_REQUIRED
        ) {
            pendingMobileConfirmSpec.value = firstMissing
        }
    }

    fun confirmMobileDataDownload() {
        val spec = pendingMobileConfirmSpec.value ?: return
        pendingMobileConfirmSpec.value = null
        viewModelScope.launch {
            mlModelManager.installModel(spec.id, allowMobileDataConfirmed = true)
        }
    }

    fun dismissMobileDataConfirm() {
        pendingMobileConfirmSpec.value = null
    }
}
