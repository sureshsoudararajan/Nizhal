package com.nizhal.gallery.feature.albums.smart

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.download.DownloadFailureReason
import com.nizhal.gallery.core.common.download.DownloadItemState
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.ml.MlIndexingProgress
import com.nizhal.gallery.core.media.ml.MlModelCatalog
import com.nizhal.gallery.core.media.ml.MlModelManager
import com.nizhal.gallery.core.media.ml.MlModelSpec
import com.nizhal.gallery.core.media.ml.PersonGroupUi
import com.nizhal.gallery.core.media.ml.SmartCategorySummary
import com.nizhal.gallery.core.media.ml.SmartMediaRepository
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.repository.MediaRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SmartHubUiState(
    val preferences: UserPreferences = UserPreferences(),
    val indexedCount: Int = 0,
    val indexingProgress: MlIndexingProgress = MlIndexingProgress(),
    val missingModels: List<MlModelSpec> = emptyList(),
    val peopleGroups: List<PersonGroupUi> = emptyList(),
    val categories: List<SmartCategorySummary> = emptyList(),
    val coverUrisByMediaId: Map<Long, String> = emptyMap(),
    val documentCount: Int = 0,
    val blurryCount: Int = 0,
    val activeCategory: String? = null,
    val activeCategoryPhotos: List<MediaItem> = emptyList(),
    val pendingMobileConfirmSpec: MlModelSpec? = null
)

private data class SmartHubReviewStats(val documentCount: Int, val blurryCount: Int, val mediaUriMap: Map<Long, String>)

private data class SmartHubActiveCategoryState(val category: String?, val photos: List<MediaItem>, val pendingConfirmSpec: MlModelSpec?)

@HiltViewModel
class SmartHubViewModel @Inject constructor(
    private val smartMediaRepository: SmartMediaRepository,
    private val mlModelManager: MlModelManager,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val activeCategory = MutableStateFlow<String?>(null)
    private val activeCategoryPhotos = MutableStateFlow<List<MediaItem>>(emptyList())
    private val pendingMobileConfirmSpec = MutableStateFlow<MlModelSpec?>(null)

    private val reviewStatsFlow = smartMediaRepository.observeSmartReviewItems().combine(
        smartMediaRepository.observeSmartCategoryCounts()
    ) { reviewItems, categories ->
        val uriMap = HashMap<Long, String>(reviewItems.size)
        var docCount = 0
        var blurCount = 0
        for (entry in reviewItems) {
            uriMap[entry.item.id] = entry.item.uri.toString()
            if (entry.isDocumentOrScreenshot && !entry.suggestionDismissed) docCount++
            if (entry.isBlurry) blurCount++
        }
        categories to SmartHubReviewStats(docCount, blurCount, uriMap)
    }

    private val activeStateFlow = combine(
        activeCategory,
        activeCategoryPhotos,
        pendingMobileConfirmSpec
    ) { category, photos, confirmSpec ->
        SmartHubActiveCategoryState(category, photos, confirmSpec)
    }

    private val progressAndPeopleFlow = combine(
        smartMediaRepository.observeIndexedCount(),
        smartMediaRepository.indexingProgress,
        smartMediaRepository.observePeopleGroups(includeHidden = false)
    ) { indexedCount, progress, people ->
        Triple(indexedCount, progress, people)
    }

    val uiState: StateFlow<SmartHubUiState> = combine(
        preferencesRepository.userPreferences,
        progressAndPeopleFlow,
        mlModelManager.observeModels(),
        reviewStatsFlow,
        activeStateFlow
    ) { prefs, progPeople, models, catAndStats, active ->
        val missing = models.filter { !it.isInstalled }.map { it.spec }
        val (categories, stats) = catAndStats
        SmartHubUiState(
            preferences = prefs,
            indexedCount = progPeople.first,
            indexingProgress = progPeople.second,
            missingModels = missing,
            peopleGroups = progPeople.third,
            categories = categories,
            coverUrisByMediaId = stats.mediaUriMap,
            documentCount = stats.documentCount,
            blurryCount = stats.blurryCount,
            activeCategory = active.category,
            activeCategoryPhotos = active.photos,
            pendingMobileConfirmSpec = active.pendingConfirmSpec
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SmartHubUiState()
    )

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

    fun openCategory(category: String) = viewModelScope.launch {
        activeCategory.value = category
        val ids = smartMediaRepository.getPublicMediaIdsForCategory(category)
        activeCategoryPhotos.value = if (ids.isEmpty()) emptyList() else mediaRepository.getMediaItemsByIds(ids)
    }

    fun closeCategory() {
        activeCategory.value = null
        activeCategoryPhotos.value = emptyList()
    }

    fun installModel(spec: MlModelSpec, allowMobileDataConfirmed: Boolean = false) = viewModelScope.launch {
        val outcome = mlModelManager.installModel(spec.id, allowMobileDataConfirmed)
        if (outcome is DownloadItemState.Failed &&
            outcome.reason == DownloadFailureReason.MOBILE_DATA_CONFIRMATION_REQUIRED
        ) {
            pendingMobileConfirmSpec.value = spec
        }
    }

    fun installNextMissingModel() = viewModelScope.launch {
        val next = MlModelCatalog.models.firstOrNull { mlModelManager.getInstalledModelFile(it.id) == null } ?: return@launch
        installModel(next, allowMobileDataConfirmed = false)
    }

    fun confirmMobileDataDownload() {
        val spec = pendingMobileConfirmSpec.value ?: return
        pendingMobileConfirmSpec.value = null
        installModel(spec, allowMobileDataConfirmed = true)
    }

    fun dismissMobileDataConfirm() {
        pendingMobileConfirmSpec.value = null
    }
}
