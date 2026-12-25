package com.nizhal.gallery.feature.home

import android.content.IntentSender
import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.TerminalSeparatorType
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import com.nizhal.gallery.core.common.LayoutType
import com.nizhal.gallery.core.common.TimelineGrouping
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.common.formatGroupHeader
import com.nizhal.gallery.core.common.download.DownloadFailureReason
import com.nizhal.gallery.core.common.download.DownloadItemState
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.ml.MlModelCatalog
import com.nizhal.gallery.core.media.ml.MlModelManager
import com.nizhal.gallery.core.media.ml.MlModelSpec
import com.nizhal.gallery.core.media.ml.SmartFeatureKind
import com.nizhal.gallery.core.media.ml.SmartMediaRepository
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.ocr.OcrSearchIndexer
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.media.repository.RenameOutcome
import com.nizhal.gallery.core.security.VaultManager
import com.nizhal.gallery.core.security.VaultSourceDescriptor
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Stable
sealed interface HomeTimelineItem {
    val stableKey: Any

    data class Header(override val stableKey: String, val dateLabel: String) : HomeTimelineItem

    data class Media(val item: MediaItem, val dateLabel: String) : HomeTimelineItem {
        override val stableKey: Long get() = item.id
    }
}

data class HomeUiState(
    val activeFilter: MediaFilter = MediaFilter.ALL,
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val selectedIds: Set<Long> = emptySet(),
    val allSelectedFavorites: Boolean = false,
    val allSelectedPinned: Boolean = false,
    val preferences: UserPreferences = UserPreferences(),
    val processingMessage: UiText? = null,
    val errorMessage: UiText? = null,
    val smartSearchMatches: List<MediaItem> = emptyList(),
    val isClassifierModelMissing: Boolean = false,
    val pendingMobileConfirmSpec: MlModelSpec? = null
) {
    val inSelectionMode: Boolean get() = selectedIds.isNotEmpty()
}

sealed interface HomeEvent {
    data class LaunchIntentSender(val intentSender: IntentSender) : HomeEvent
    data class ShareUris(val uris: List<Uri>) : HomeEvent
    data class ShowMessage(val message: UiText) : HomeEvent
    data class ShowRenameDialog(val initialName: String) : HomeEvent
}

private enum class PendingHomeConfirmation { DELETE, RENAME, VAULT }

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val vaultManager: VaultManager,
    private val smartMediaRepository: SmartMediaRepository?,
    private val mlModelManager: MlModelManager?,
    private val ocrSearchIndexer: OcrSearchIndexer?
) : ViewModel() {

    constructor(
        mediaRepository: MediaRepository,
        preferencesRepository: UserPreferencesRepository,
        vaultManager: VaultManager
    ) : this(mediaRepository, preferencesRepository, vaultManager, null, null, null)

    constructor(
        mediaRepository: MediaRepository,
        preferencesRepository: UserPreferencesRepository,
        vaultManager: VaultManager,
        smartMediaRepository: SmartMediaRepository?,
        mlModelManager: MlModelManager?
    ) : this(mediaRepository, preferencesRepository, vaultManager, smartMediaRepository, mlModelManager, null)

    private val activeFilter = MutableStateFlow(MediaFilter.ALL)
    private val searchQuery = MutableStateFlow("")
    private val isSearchActive = MutableStateFlow(false)
    private val selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    private val selectedItemsCache = ConcurrentHashMap<Long, MediaItem>()
    private val selectionFlags = MutableStateFlow(false to false)
    private val processingMessage = MutableStateFlow<UiText?>(null)
    private val errorMessage = MutableStateFlow<UiText?>(null)
    private val pendingMobileConfirmSpec = MutableStateFlow<MlModelSpec?>(null)

    private val _events = MutableSharedFlow<HomeEvent>()
    val events = _events.asSharedFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val contentMatchIdsFlow: Flow<Set<Long>> = combine(
        searchQuery,
        isSearchActive,
        ocrSearchIndexer?.observeCountWithText() ?: flowOf(0)
    ) { query, searchOn, countWithText ->
        val clean = if (searchOn) query.trim() else ""
        if (clean.isEmpty()) "" to 0 else clean to countWithText
    }
        .distinctUntilChanged()
        .flatMapLatest { (cleanQuery, _) ->
            if (cleanQuery.isEmpty()) {
                flowOf(emptySet())
            } else {
                kotlinx.coroutines.flow.flow {
                    val ids = HashSet<Long>()
                    ocrSearchIndexer?.searchMatchingPublicMediaIds(cleanQuery)?.let { ids.addAll(it) }
                    smartMediaRepository?.searchMatchingPublicMediaIds(cleanQuery)?.let { ids.addAll(it) }
                    emit(ids)
                }
            }
        }
        .distinctUntilChanged()

    private val queryConfigFlow = combine(
        activeFilter,
        searchQuery,
        isSearchActive,
        contentMatchIdsFlow,
        preferencesRepository.userPreferences.distinctUntilChangedBy {
            Triple(it.mediaSortOrder, it.timelineGrouping, it.dateFormat)
        }
    ) { filter, query, searchOn, contentIds, prefs ->
        QueryConfig(
            filter = filter,
            searchQuery = if (searchOn) query.trim() else "",
            prefs = prefs,
            contentMatchIds = if (searchOn) contentIds else emptySet()
        )
    }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    val pagedTimeline: Flow<PagingData<HomeTimelineItem>> = queryConfigFlow
        .flatMapLatest { config ->
            mediaRepository.getPagedMedia(
                filter = config.filter,
                sortOrder = config.prefs.mediaSortOrder,
                searchQuery = config.searchQuery,
                contentMatchIds = config.contentMatchIds
            ).map { pagingData ->
                pagingData
                    .map { item ->
                        val dateLabel = item.effectiveTimestampMillis.formatGroupHeader(
                            grouping = config.prefs.timelineGrouping,
                            dateFormatOption = config.prefs.dateFormat
                        )
                        HomeTimelineItem.Media(item = item, dateLabel = dateLabel)
                    }
                    .insertSeparators(TerminalSeparatorType.SOURCE_COMPLETE) { before, after ->
                        if (after == null) {
                            null
                        } else if (before == null || before.dateLabel != after.dateLabel) {
                            HomeTimelineItem.Header(
                                stableKey = "hdr_${config.prefs.timelineGrouping.name}_${after.dateLabel}_${after.item.id}",
                                dateLabel = after.dateLabel
                            )
                        } else {
                            null
                        }
                    }
            }
        }
        .cachedIn(viewModelScope)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val smartSearchFlow = combine(
        searchQuery,
        isSearchActive,
        mlModelManager?.observeModels() ?: flowOf(emptyList()),
        pendingMobileConfirmSpec
    ) { query, searchOn, models, confirmSpec ->
        val installedIds = models.filter { it.isInstalled }.mapTo(HashSet()) { it.spec.id }
        val classifierMissing = MlModelCatalog.MODEL_IMAGE_CLASSIFIER !in installedIds
        Triple(if (searchOn) query.trim() else "", classifierMissing, confirmSpec)
    }.map { (_, classifierMissing, confirmSpec) ->
        SmartSearchTuple(emptyList(), classifierMissing, confirmSpec)
    }

    private val baseStateFlow = combine(
        preferencesRepository.userPreferences,
        activeFilter,
        searchQuery,
        isSearchActive,
        selectedIds
    ) { prefs, filter, query, searchOn, selected ->
        HomeBaseTuple(prefs, filter, query, searchOn, selected)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        baseStateFlow,
        processingMessage,
        errorMessage,
        smartSearchFlow,
        selectionFlags
    ) { base, statusMsg, errMsg, smart, flags ->
        HomeUiState(
            activeFilter = base.filter,
            searchQuery = base.query,
            isSearchActive = base.searchOn,
            selectedIds = base.selected,
            allSelectedFavorites = flags.first,
            allSelectedPinned = flags.second,
            preferences = base.prefs,
            processingMessage = statusMsg,
            errorMessage = errMsg,
            smartSearchMatches = smart.matches,
            isClassifierModelMissing = smart.classifierMissing,
            pendingMobileConfirmSpec = smart.confirmSpec
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState()
    )

    private data class HomeBaseTuple(
        val prefs: UserPreferences,
        val filter: MediaFilter,
        val query: String,
        val searchOn: Boolean,
        val selected: Set<Long>
    )

    private data class SmartSearchTuple(val matches: List<MediaItem>, val classifierMissing: Boolean, val confirmSpec: MlModelSpec?)

    fun installClassifierModel(allowMobileDataConfirmed: Boolean = false) = viewModelScope.launch {
        val manager = mlModelManager ?: return@launch
        preferencesRepository.updateMlLabelsEnabled(true)
        val spec = MlModelCatalog.findById(MlModelCatalog.MODEL_IMAGE_CLASSIFIER)
        val outcome = manager.installMissingForFeature(SmartFeatureKind.IMAGE_LABELS, allowMobileDataConfirmed)
        if (outcome is DownloadItemState.Failed &&
            outcome.reason == DownloadFailureReason.MOBILE_DATA_CONFIRMATION_REQUIRED
        ) {
            pendingMobileConfirmSpec.value = spec
        }
    }

    fun confirmMobileDataClassifierDownload() {
        val spec = pendingMobileConfirmSpec.value ?: return
        pendingMobileConfirmSpec.value = null
        viewModelScope.launch {
            mlModelManager?.installModel(spec.id, allowMobileDataConfirmed = true)
        }
    }

    fun dismissMobileDataConfirm() {
        pendingMobileConfirmSpec.value = null
    }

    private data class QueryConfig(
        val filter: MediaFilter,
        val searchQuery: String,
        val prefs: UserPreferences,
        val contentMatchIds: Set<Long> = emptySet()
    )

    fun refresh() {
        viewModelScope.launch {
            mediaRepository.refreshMedia()
        }
    }

    fun setFilter(filter: MediaFilter) {
        activeFilter.value = filter
        clearSelection()
    }

    fun toggleSearch(active: Boolean) {
        isSearchActive.value = active
        if (!active) searchQuery.value = ""
    }

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun toggleSelect(item: MediaItem) {
        val current = selectedIds.value
        val updated = if (item.id in current) {
            selectedItemsCache.remove(item.id)
            current - item.id
        } else {
            selectedItemsCache[item.id] = item
            current + item.id
        }
        selectedIds.value = updated
        recomputeSelectionFlags(updated)
    }

    fun toggleSelect(mediaId: Long) {
        val current = selectedIds.value
        val updated = if (mediaId in current) {
            selectedItemsCache.remove(mediaId)
            current - mediaId
        } else {
            current + mediaId
        }
        selectedIds.value = updated
        recomputeSelectionFlags(updated)
    }

    fun selectAll() {
        viewModelScope.launch {
            val activeQuery = if (isSearchActive.value) searchQuery.value.trim() else ""
            val contentIds = if (activeQuery.isEmpty()) {
                emptySet()
            } else {
                buildSet {
                    ocrSearchIndexer?.searchMatchingPublicMediaIds(activeQuery)?.let { addAll(it) }
                    smartMediaRepository?.searchMatchingPublicMediaIds(activeQuery)?.let { addAll(it) }
                }
            }
            val ids = mediaRepository.getFilteredMediaIds(
                filter = activeFilter.value,
                sortOrder = uiState.value.preferences.mediaSortOrder,
                searchQuery = activeQuery,
                contentMatchIds = contentIds
            )
            val idSet = ids.toSet()
            selectedIds.value = idSet
            recomputeSelectionFlags(idSet)
        }
    }

    fun clearSelection() {
        selectedItemsCache.clear()
        selectedIds.value = emptySet()
        selectionFlags.value = false to false
    }

    private fun recomputeSelectionFlags(ids: Set<Long>) {
        if (ids.isEmpty()) {
            selectionFlags.value = false to false
            return
        }
        val cached = ids.mapNotNull { selectedItemsCache[it] }
        if (cached.size == ids.size) {
            selectionFlags.value = cached.all { it.isFavorite } to cached.all { it.isPinned }
            return
        }
        // Populate immediate partial guess while loading missing items
        if (cached.isNotEmpty()) {
            selectionFlags.value = cached.all { it.isFavorite } to cached.all { it.isPinned }
        }
        viewModelScope.launch {
            val items = resolveSelectedItemsForIds(ids)
            if (selectedIds.value == ids) {
                selectionFlags.value = if (items.isEmpty()) {
                    false to false
                } else {
                    items.all { it.isFavorite } to items.all { it.isPinned }
                }
            }
        }
    }

    private suspend fun resolveSelectedItemsForIds(ids: Set<Long>): List<MediaItem> {
        if (ids.isEmpty()) return emptyList()
        val cached = ids.mapNotNull { selectedItemsCache[it] }
        val missingIds = ids.filterTo(mutableSetOf()) { !selectedItemsCache.containsKey(it) }
        if (missingIds.isEmpty()) return cached
        val loadedMissing = mediaRepository.getMediaItemsByIds(missingIds)
        loadedMissing.forEach { selectedItemsCache[it.id] = it }
        return (cached + loadedMissing).distinctBy { it.id }
    }

    private suspend fun resolveSelectedItems(): List<MediaItem> = resolveSelectedItemsForIds(selectedIds.value)

    fun setTimelineGrouping(grouping: TimelineGrouping) {
        viewModelScope.launch {
            preferencesRepository.updateTimelineGrouping(grouping)
        }
    }

    fun cycleTimelineGrouping() {
        viewModelScope.launch {
            val current = uiState.value.preferences.timelineGrouping
            val next = when (current) {
                TimelineGrouping.DAY -> TimelineGrouping.MONTH
                TimelineGrouping.MONTH -> TimelineGrouping.YEAR
                TimelineGrouping.YEAR -> TimelineGrouping.DAY
            }
            preferencesRepository.updateTimelineGrouping(next)
        }
    }

    fun toggleLayoutType() {
        viewModelScope.launch {
            val current = uiState.value.preferences.layoutType
            val next = if (current == LayoutType.GRID) LayoutType.LIST else LayoutType.GRID
            preferencesRepository.updateLayoutType(next)
        }
    }

    fun toggleFavoriteSelected() {
        viewModelScope.launch {
            val items = resolveSelectedItems()
            if (items.isEmpty()) return@launch
            val shouldUnfavorite = items.all { it.isFavorite }
            val targets = if (shouldUnfavorite) items else items.filter { !it.isFavorite }
            targets.forEach { mediaRepository.toggleFavorite(it) }
            clearSelection()
        }
    }

    fun togglePinSelected() {
        viewModelScope.launch {
            val items = resolveSelectedItems()
            if (items.isEmpty()) return@launch
            val shouldUnpin = items.all { it.isPinned }
            val targets = if (shouldUnpin) items else items.filter { !it.isPinned }
            targets.forEach { mediaRepository.togglePinned(it) }
            clearSelection()
        }
    }

    fun hideSelected() {
        viewModelScope.launch {
            val items = resolveSelectedItems()
            mediaRepository.setMediaHidden(items, true)
            clearSelection()
        }
    }

    fun moveSelectedToVault() {
        viewModelScope.launch {
            val items = resolveSelectedItems()
            if (items.isEmpty()) return@launch
            processingMessage.value = UiText.StringResource(UiR.string.encrypting_please_wait, items.size)
            val descriptors = items.map { item ->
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
            val encryptedItems = items.filter { it.id in succeededIds }
            processingMessage.value = null

            if (encryptedItems.isEmpty()) {
                val reason = batch.failures.values.firstOrNull()
                _events.emit(
                    HomeEvent.ShowMessage(
                        if (reason != null) {
                            UiText.StringResource(UiR.string.vault_verification_failed_reason, reason)
                        } else {
                            UiText.StringResource(UiR.string.vault_encrypt_failed_selected)
                        }
                    )
                )
                return@launch
            }

            if (batch.failures.isNotEmpty()) {
                _events.emit(
                    HomeEvent.ShowMessage(
                        UiText.StringResource(UiR.string.vault_partial_verification_failed, batch.failures.size)
                    )
                )
            }

            when (
                val outcome = mediaRepository.backupToLocalTrashAndCreateDeleteIntent(
                    items = encryptedItems,
                    moveToTrash = false
                )
            ) {
                is DeleteRequestOutcome.RequiresConfirmation -> {
                    pendingConfirmation = PendingHomeConfirmation.VAULT
                    clearSelection()
                    _events.emit(
                        HomeEvent.ShowMessage(
                            UiText.StringResource(
                                UiR.string.vault_encrypted_confirm_public_delete,
                                encryptedItems.size
                            )
                        )
                    )
                    _events.emit(HomeEvent.LaunchIntentSender(outcome.intentSender))
                }
                is DeleteRequestOutcome.Completed -> {
                    clearSelection()
                    mediaRepository.refreshMedia()
                    _events.emit(
                        HomeEvent.ShowMessage(
                            UiText.StringResource(UiR.string.moved_to_vault_count, encryptedItems.size)
                        )
                    )
                }
                is DeleteRequestOutcome.Failed -> {
                    clearSelection()
                    _events.emit(
                        HomeEvent.ShowMessage(
                            UiText.StringResource(UiR.string.vault_encrypted_public_kept)
                        )
                    )
                }
            }
        }
    }

    fun shareSelected() {
        viewModelScope.launch {
            val items = resolveSelectedItems()
            if (items.isEmpty()) return@launch
            val stripGps = uiState.value.preferences.removeExifGpsByDefault
            val uris = items.mapNotNull { item ->
                mediaRepository.createShareableUri(item, stripGps = stripGps)
                    .getOrElse { item.uri.takeIf { u -> "content".equals(u.scheme, ignoreCase = true) } }
            }
            if (uris.isNotEmpty()) {
                _events.emit(HomeEvent.ShareUris(uris))
            } else {
                _events.emit(
                    HomeEvent.ShowMessage(
                        UiText.StringResource(UiR.string.unable_to_share_selected)
                    )
                )
            }
            clearSelection()
        }
    }

    private var pendingDeleteToTrash: Boolean = true
    private var pendingConfirmation: PendingHomeConfirmation = PendingHomeConfirmation.DELETE

    fun requestRenameSelected() {
        viewModelScope.launch {
            val target = resolveSelectedItems().singleOrNull() ?: return@launch
            _events.emit(HomeEvent.ShowRenameDialog(target.name))
        }
    }

    fun renameSelected(newName: String) {
        viewModelScope.launch {
            val target = resolveSelectedItems().singleOrNull() ?: return@launch
            when (val outcome = mediaRepository.renameMediaItem(target, newName)) {
                is RenameOutcome.Success -> {
                    clearSelection()
                    _events.emit(HomeEvent.ShowMessage(UiText.StringResource(UiR.string.renamed_success_msg)))
                }
                is RenameOutcome.RequiresWritePermission -> {
                    pendingConfirmation = PendingHomeConfirmation.RENAME
                    _events.emit(HomeEvent.LaunchIntentSender(outcome.intentSender))
                }
                is RenameOutcome.Failed -> {
                    _events.emit(HomeEvent.ShowMessage(outcome.error))
                }
            }
        }
    }

    fun deleteSelected(moveToTrash: Boolean = true) {
        pendingDeleteToTrash = moveToTrash
        pendingConfirmation = PendingHomeConfirmation.DELETE
        viewModelScope.launch {
            val items = resolveSelectedItems()
            if (items.isEmpty()) return@launch
            when (
                val outcome = mediaRepository.backupToLocalTrashAndCreateDeleteIntent(
                    items = items,
                    moveToTrash = moveToTrash
                )
            ) {
                is DeleteRequestOutcome.RequiresConfirmation -> {
                    _events.emit(HomeEvent.LaunchIntentSender(outcome.intentSender))
                }
                is DeleteRequestOutcome.Completed -> {
                    clearSelection()
                    val msg = if (moveToTrash) {
                        UiText.StringResource(UiR.string.moved_to_trash_count, outcome.deletedCount)
                    } else {
                        UiText.StringResource(UiR.string.permanently_deleted_count, outcome.deletedCount)
                    }
                    _events.emit(HomeEvent.ShowMessage(msg))
                }
                is DeleteRequestOutcome.Failed -> {
                    _events.emit(HomeEvent.ShowMessage(outcome.error))
                }
            }
        }
    }

    fun onDeleteConfirmedBySystem() {
        val actionType = pendingConfirmation
        clearSelection()
        viewModelScope.launch {
            when (val outcome = mediaRepository.completePendingSystemConfirmation()) {
                is DeleteRequestOutcome.RequiresConfirmation -> {
                    _events.emit(HomeEvent.LaunchIntentSender(outcome.intentSender))
                }
                is DeleteRequestOutcome.Completed -> {
                    refresh()
                    if (actionType == PendingHomeConfirmation.RENAME) {
                        _events.emit(HomeEvent.ShowMessage(UiText.StringResource(UiR.string.renamed_success_msg)))
                    }
                }
                is DeleteRequestOutcome.Failed -> {
                    _events.emit(HomeEvent.ShowMessage(outcome.error))
                }
            }
        }
    }

    fun onSystemConfirmCancelled() {
        mediaRepository.clearPendingSystemConfirmation()
    }
}
