package com.nizhal.gallery.feature.albums.smart

import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.common.download.DownloadFailureReason
import com.nizhal.gallery.core.common.download.DownloadItemState
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.ml.MlModelCatalog
import com.nizhal.gallery.core.media.ml.MlModelManager
import com.nizhal.gallery.core.media.ml.MlModelSpec
import com.nizhal.gallery.core.media.ml.SmartDuplicateGroup
import com.nizhal.gallery.core.media.ml.SmartFeatureKind
import com.nizhal.gallery.core.media.ml.SmartMediaRepository
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DuplicatesUiState(
    val isScanning: Boolean = false,
    val groups: List<SmartDuplicateGroup> = emptyList(),
    val selectedDeleteIds: Set<Long> = emptySet(),
    val missingEmbedderModels: List<MlModelSpec> = emptyList(),
    val pendingMobileConfirmSpec: MlModelSpec? = null
)

sealed interface DuplicatesEvent {
    data class ShowMessage(val message: UiText) : DuplicatesEvent
    data class LaunchIntentSender(val intentSender: IntentSender) : DuplicatesEvent
}

@HiltViewModel
class DuplicatesViewModel @Inject constructor(
    private val mediaRepository: MediaRepository,
    private val smartMediaRepository: SmartMediaRepository,
    private val mlModelManager: MlModelManager,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val isScanning = MutableStateFlow(false)
    private val groups = MutableStateFlow<List<SmartDuplicateGroup>>(emptyList())
    private val selectedDeleteIds = MutableStateFlow<Set<Long>>(emptySet())
    private val pendingMobileConfirmSpec = MutableStateFlow<MlModelSpec?>(null)

    private val _events = MutableSharedFlow<DuplicatesEvent>()
    val events = _events.asSharedFlow()

    val uiState: StateFlow<DuplicatesUiState> = combine(
        isScanning,
        groups,
        selectedDeleteIds,
        mlModelManager.observeModels(),
        pendingMobileConfirmSpec
    ) { scanning, duplicateGroups, selectedIds, models, confirmSpec ->
        val installed = models.filter { it.isInstalled }.mapTo(HashSet()) { it.spec.id }
        val missing = MlModelCatalog.requiredModelIdsFor(SmartFeatureKind.VISUAL_DUPLICATES)
            .filter { it !in installed }
            .mapNotNull { MlModelCatalog.findById(it) }
        DuplicatesUiState(
            isScanning = scanning,
            groups = duplicateGroups,
            selectedDeleteIds = selectedIds,
            missingEmbedderModels = missing,
            pendingMobileConfirmSpec = confirmSpec
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DuplicatesUiState(isScanning = true)
    )

    init {
        scanDuplicates()
    }

    fun scanDuplicates() = viewModelScope.launch {
        isScanning.value = true
        try {
            val allPhotos = mediaRepository.getMedia(
                filter = MediaFilter.ALL,
                sortOrder = MediaSortOrder.DATE_DESC,
                includeHidden = false
            ).first().filter { !it.isVideo }
            groups.value = smartMediaRepository.findSmartDuplicates(allPhotos)
            selectedDeleteIds.value = emptySet()
        } finally {
            isScanning.value = false
        }
    }

    fun toggleSelect(mediaId: Long) {
        val current = selectedDeleteIds.value
        selectedDeleteIds.value = if (mediaId in current) current - mediaId else current + mediaId
    }

    fun selectNonBestInGroup(group: SmartDuplicateGroup) {
        val nonBest = group.items.filter { it.id != group.bestMediaId }.mapTo(HashSet()) { it.id }
        val current = selectedDeleteIds.value
        val allNonBestSelected = nonBest.isNotEmpty() && nonBest.all { it in current }
        selectedDeleteIds.value = if (allNonBestSelected) {
            current - nonBest
        } else {
            (current + nonBest) - group.bestMediaId
        }
    }

    fun selectAllNonBest() {
        val next = mutableSetOf<Long>()
        for (group in groups.value) {
            group.items.filter { it.id != group.bestMediaId }.forEach { next.add(it.id) }
        }
        selectedDeleteIds.value = next
    }

    fun deleteSelected(moveToTrash: Boolean = true) = viewModelScope.launch {
        val selected = selectedDeleteIds.value
        if (selected.isEmpty()) return@launch
        val itemsById = HashMap<Long, MediaItem>()
        for (g in groups.value) {
            for (item in g.items) {
                itemsById[item.id] = item
            }
        }
        val toDelete = selected.mapNotNull { itemsById[it] }
        if (toDelete.isEmpty()) return@launch

        when (val outcome = mediaRepository.backupToLocalTrashAndCreateDeleteIntent(toDelete, moveToTrash)) {
            is DeleteRequestOutcome.RequiresConfirmation -> {
                _events.emit(DuplicatesEvent.LaunchIntentSender(outcome.intentSender))
            }
            is DeleteRequestOutcome.Completed -> {
                val msgRes = if (moveToTrash) UiR.string.moved_to_trash_count else UiR.string.permanently_deleted_count
                _events.emit(
                    DuplicatesEvent.ShowMessage(
                        UiText.StringResource(msgRes, outcome.deletedCount)
                    )
                )
                scanDuplicates()
            }
            is DeleteRequestOutcome.Failed -> {
                _events.emit(DuplicatesEvent.ShowMessage(outcome.error))
            }
        }
    }

    fun onSystemConfirmResult(approved: Boolean) = viewModelScope.launch {
        if (approved) {
            when (val outcome = mediaRepository.completePendingSystemConfirmation()) {
                is DeleteRequestOutcome.Completed -> {
                    _events.emit(
                        DuplicatesEvent.ShowMessage(
                            UiText.StringResource(UiR.string.moved_to_trash_count, outcome.deletedCount)
                        )
                    )
                    scanDuplicates()
                }
                is DeleteRequestOutcome.Failed -> _events.emit(DuplicatesEvent.ShowMessage(outcome.error))
                is DeleteRequestOutcome.RequiresConfirmation ->
                    _events.emit(DuplicatesEvent.LaunchIntentSender(outcome.intentSender))
            }
        } else {
            mediaRepository.clearPendingSystemConfirmation()
        }
    }

    fun installVisualEmbedder(allowMobileDataConfirmed: Boolean = false) = viewModelScope.launch {
        preferencesRepository.updateMlDuplicatesEnabled(true)
        val firstMissing = mlModelManager.missingModelsFor(SmartFeatureKind.VISUAL_DUPLICATES).firstOrNull()
        val outcome = mlModelManager.installMissingForFeature(
            SmartFeatureKind.VISUAL_DUPLICATES,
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
