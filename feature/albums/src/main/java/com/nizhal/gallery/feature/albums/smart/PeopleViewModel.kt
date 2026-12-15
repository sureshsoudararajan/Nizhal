package com.nizhal.gallery.feature.albums.smart

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.download.DownloadFailureReason
import com.nizhal.gallery.core.common.download.DownloadItemState
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.ml.MlModelCatalog
import com.nizhal.gallery.core.media.ml.MlModelManager
import com.nizhal.gallery.core.media.ml.MlModelSpec
import com.nizhal.gallery.core.media.ml.PersonFaceUi
import com.nizhal.gallery.core.media.ml.PersonGroupUi
import com.nizhal.gallery.core.media.ml.SmartFeatureKind
import com.nizhal.gallery.core.media.ml.SmartMediaRepository
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.repository.MediaRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PeopleUiState(
    val groups: List<PersonGroupUi> = emptyList(),
    val showHidden: Boolean = false,
    val isPeopleEnabled: Boolean = false,
    val missingModels: List<MlModelSpec> = emptyList(),
    val isIndexing: Boolean = false,
    val mergeMode: Boolean = false,
    val selectedMergeClusterIds: Set<Long> = emptySet(),
    val activeClusterForPhotos: PersonGroupUi? = null,
    val activeClusterPhotos: List<MediaItem> = emptyList(),
    val splitTargetCluster: PersonGroupUi? = null,
    val splitFaces: List<PersonFaceUi> = emptyList(),
    val selectedSplitFaceIds: Set<Long> = emptySet(),
    val pendingMobileConfirmSpec: MlModelSpec? = null
)

private data class PeopleAuxState(
    val mergeMode: Boolean,
    val selectedMergeIds: Set<Long>,
    val activeCluster: PersonGroupUi?,
    val activePhotos: List<MediaItem>,
    val splitCluster: PersonGroupUi?,
    val splitFaces: List<PersonFaceUi>,
    val selectedSplitIds: Set<Long>,
    val pendingConfirmSpec: MlModelSpec?
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PeopleViewModel @Inject constructor(
    private val smartMediaRepository: SmartMediaRepository,
    private val mlModelManager: MlModelManager,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val showHidden = MutableStateFlow(false)
    private val mergeMode = MutableStateFlow(false)
    private val selectedMergeClusterIds = MutableStateFlow<Set<Long>>(emptySet())
    private val activeClusterForPhotos = MutableStateFlow<PersonGroupUi?>(null)
    private val activeClusterPhotos = MutableStateFlow<List<MediaItem>>(emptyList())
    private val splitTargetCluster = MutableStateFlow<PersonGroupUi?>(null)
    private val splitFaces = MutableStateFlow<List<PersonFaceUi>>(emptyList())
    private val selectedSplitFaceIds = MutableStateFlow<Set<Long>>(emptySet())
    private val pendingMobileConfirmSpec = MutableStateFlow<MlModelSpec?>(null)

    private val groupsFlow = showHidden.flatMapLatest { includeHidden ->
        smartMediaRepository.observePeopleGroups(includeHidden)
    }

    private val mergeAndPhotosFlow = combine(
        mergeMode,
        selectedMergeClusterIds,
        activeClusterForPhotos,
        activeClusterPhotos
    ) { isMerge, mergeIds, activeCluster, activePhotos ->
        PeopleAuxState(
            mergeMode = isMerge,
            selectedMergeIds = mergeIds,
            activeCluster = activeCluster,
            activePhotos = activePhotos,
            splitCluster = null,
            splitFaces = emptyList(),
            selectedSplitIds = emptySet(),
            pendingConfirmSpec = null
        )
    }

    private val auxFlow = combine(
        mergeAndPhotosFlow,
        splitTargetCluster,
        splitFaces,
        selectedSplitFaceIds,
        pendingMobileConfirmSpec
    ) { base, splitCluster, faces, splitIds, confirmSpec ->
        base.copy(
            splitCluster = splitCluster,
            splitFaces = faces,
            selectedSplitIds = splitIds,
            pendingConfirmSpec = confirmSpec
        )
    }

    private val modelStatusFlow = combine(
        mlModelManager.observeModels(),
        preferencesRepository.userPreferences,
        smartMediaRepository.indexingProgress,
        showHidden
    ) { models, prefs, progress, hidden ->
        val installed = models.filter { it.isInstalled }.mapTo(HashSet()) { it.spec.id }
        val missing = MlModelCatalog.requiredModelIdsFor(SmartFeatureKind.PEOPLE_AND_FACES)
            .filter { it !in installed }
            .mapNotNull { MlModelCatalog.findById(it) }
        PeopleStatusTuple(
            showHidden = hidden,
            isPeopleEnabled = prefs.mlPeopleEnabled,
            missingModels = missing,
            isIndexing = progress.isRunning
        )
    }

    val uiState: StateFlow<PeopleUiState> = combine(
        groupsFlow,
        modelStatusFlow,
        auxFlow
    ) { groups, status, aux ->
        PeopleUiState(
            groups = groups,
            showHidden = status.showHidden,
            isPeopleEnabled = status.isPeopleEnabled,
            missingModels = status.missingModels,
            isIndexing = status.isIndexing,
            mergeMode = aux.mergeMode,
            selectedMergeClusterIds = aux.selectedMergeIds,
            activeClusterForPhotos = aux.activeCluster,
            activeClusterPhotos = aux.activePhotos,
            splitTargetCluster = aux.splitCluster,
            splitFaces = aux.splitFaces,
            selectedSplitFaceIds = aux.selectedSplitIds,
            pendingMobileConfirmSpec = aux.pendingConfirmSpec
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PeopleUiState()
    )

    private data class PeopleStatusTuple(
        val showHidden: Boolean,
        val isPeopleEnabled: Boolean,
        val missingModels: List<MlModelSpec>,
        val isIndexing: Boolean
    )

    fun toggleShowHidden() {
        showHidden.value = !showHidden.value
    }

    fun toggleMergeMode() {
        val next = !mergeMode.value
        mergeMode.value = next
        if (!next) {
            selectedMergeClusterIds.value = emptySet()
        }
    }

    fun toggleMergeClusterSelection(clusterId: Long) {
        val cur = selectedMergeClusterIds.value
        selectedMergeClusterIds.value = if (clusterId in cur) cur - clusterId else cur + clusterId
    }

    fun confirmMergeSelected(targetName: String) = viewModelScope.launch {
        val ids = selectedMergeClusterIds.value.toList()
        if (ids.size >= 2) {
            smartMediaRepository.mergePeople(ids, targetName.ifBlank { null })
        }
        mergeMode.value = false
        selectedMergeClusterIds.value = emptySet()
    }

    fun renamePerson(clusterId: Long, newName: String) = viewModelScope.launch {
        smartMediaRepository.renamePerson(clusterId, newName)
    }

    fun setPersonHidden(clusterId: Long, hidden: Boolean) = viewModelScope.launch {
        smartMediaRepository.setPersonHidden(clusterId, hidden)
    }

    fun openPersonPhotos(group: PersonGroupUi) = viewModelScope.launch {
        activeClusterForPhotos.value = group
        activeClusterPhotos.value = mediaRepository.getMediaItemsByIds(group.mediaIds.toSet())
    }

    fun closePersonPhotos() {
        activeClusterForPhotos.value = null
        activeClusterPhotos.value = emptyList()
    }

    fun startSplit(group: PersonGroupUi) = viewModelScope.launch {
        val faces = smartMediaRepository.getFacesForPerson(group.clusterId)
        splitTargetCluster.value = group
        splitFaces.value = faces
        selectedSplitFaceIds.value = emptySet()
    }

    fun toggleSplitFaceSelection(faceId: Long) {
        val cur = selectedSplitFaceIds.value
        selectedSplitFaceIds.value = if (faceId in cur) cur - faceId else cur + faceId
    }

    fun confirmSplit(newName: String) = viewModelScope.launch {
        val cluster = splitTargetCluster.value ?: return@launch
        val ids = selectedSplitFaceIds.value.toList()
        smartMediaRepository.splitFacesFromPerson(
            sourceClusterId = cluster.clusterId,
            faceIdsToSplit = ids,
            newName = newName.ifBlank { cluster.name }
        )
        cancelSplit()
    }

    fun cancelSplit() {
        splitTargetCluster.value = null
        splitFaces.value = emptyList()
        selectedSplitFaceIds.value = emptySet()
    }

    fun installMissingModels(allowMobileDataConfirmed: Boolean = false) = viewModelScope.launch {
        preferencesRepository.updateMlPeopleEnabled(true)
        val firstMissing = mlModelManager.missingModelsFor(SmartFeatureKind.PEOPLE_AND_FACES).firstOrNull()
        val outcome = mlModelManager.installMissingForFeature(
            SmartFeatureKind.PEOPLE_AND_FACES,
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

    fun runIndexingNow() = viewModelScope.launch {
        preferencesRepository.updateMlPeopleEnabled(true)
        preferencesRepository.updateMlIndexingPaused(false)
        smartMediaRepository.scheduleBackgroundIndexing()
    }
}
