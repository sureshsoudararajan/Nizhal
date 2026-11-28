package com.nizhal.gallery.feature.home

import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.LayoutType
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.common.TimelineGrouping
import com.nizhal.gallery.core.common.formatGroupHeader
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaGroup
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.security.VaultManager
import com.nizhal.gallery.core.security.VaultSourceDescriptor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val isLoading: Boolean = true,
    val activeFilter: MediaFilter = MediaFilter.ALL,
    val searchQuery: String = "",
    val isSearchActive: Boolean = false,
    val groups: List<MediaGroup> = emptyList(),
    val allItems: List<MediaItem> = emptyList(),
    val selectedIds: Set<Long> = emptySet(),
    val preferences: UserPreferences = UserPreferences(),
    val processingMessage: String? = null,
    val errorMessage: String? = null
) {
    val inSelectionMode: Boolean get() = selectedIds.isNotEmpty()
    val selectedItems: List<MediaItem> get() = allItems.filter { it.id in selectedIds }
}

sealed interface HomeEvent {
    data class LaunchIntentSender(val intentSender: IntentSender) : HomeEvent
    data class ShareUris(val uris: List<Uri>) : HomeEvent
    data class ShowMessage(val message: String) : HomeEvent
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val vaultManager: VaultManager
) : ViewModel() {

    private val activeFilter = MutableStateFlow(MediaFilter.ALL)
    private val searchQuery = MutableStateFlow("")
    private val isSearchActive = MutableStateFlow(false)
    private val selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    private val isLoading = MutableStateFlow(true)
    private val processingMessage = MutableStateFlow<String?>(null)
    private val errorMessage = MutableStateFlow<String?>(null)

    private val _events = MutableSharedFlow<HomeEvent>()
    val events = _events.asSharedFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val mediaItemsFlow = combine(
        activeFilter,
        preferencesRepository.userPreferences
    ) { filter, prefs ->
        filter to prefs.mediaSortOrder
    }.flatMapLatest { (filter, sortOrder) ->
        mediaRepository.getMedia(filter = filter, sortOrder = sortOrder)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        mediaItemsFlow,
        preferencesRepository.userPreferences,
        activeFilter,
        searchQuery,
        isSearchActive,
        combine(selectedIds, processingMessage) { sel, msg -> sel to msg }
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val items = values[0] as List<MediaItem>
        val prefs = values[1] as UserPreferences
        val filter = values[2] as MediaFilter
        val query = values[3] as String
        val searchOn = values[4] as Boolean
        @Suppress("UNCHECKED_CAST")
        val selPair = values[5] as Pair<Set<Long>, String?>
        val selected = selPair.first
        val statusMsg = selPair.second

        isLoading.value = false
        val q = query.trim().lowercase()
        val filteredItems = if (searchOn && q.isNotEmpty()) {
            items.filter {
                it.name.lowercase().contains(q) ||
                    it.bucketName.lowercase().contains(q) ||
                    it.mimeType.lowercase().contains(q)
            }
        } else {
            items
        }

        val groups = groupMediaByDate(
            items = filteredItems,
            grouping = prefs.timelineGrouping,
            prefs = prefs
        )

        HomeUiState(
            isLoading = false,
            activeFilter = filter,
            searchQuery = query,
            isSearchActive = searchOn,
            groups = groups,
            allItems = filteredItems,
            selectedIds = selected,
            preferences = prefs,
            processingMessage = statusMsg,
            errorMessage = errorMessage.value
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState()
    )

    private fun groupMediaByDate(
        items: List<MediaItem>,
        grouping: TimelineGrouping,
        prefs: UserPreferences
    ): List<MediaGroup> {
        if (items.isEmpty()) return emptyList()
        val grouped = linkedMapOf<String, MutableList<MediaItem>>()
        for (item in items) {
            val label = item.effectiveTimestampMillis.formatGroupHeader(
                grouping = grouping,
                dateFormatOption = prefs.dateFormat
            )
            grouped.getOrPut(label) { mutableListOf() }.add(item)
        }
        return grouped.entries.mapIndexed { idx, (label, groupItems) ->
            MediaGroup(
                key = "${grouping.name}_${idx}_$label",
                dateLabel = label,
                items = groupItems
            )
        }
    }

    fun refresh() {
        viewModelScope.launch {
            mediaRepository.refreshMedia()
        }
    }

    fun setFilter(filter: MediaFilter) {
        activeFilter.value = filter
        selectedIds.value = emptySet()
    }

    fun toggleSearch(active: Boolean) {
        isSearchActive.value = active
        if (!active) searchQuery.value = ""
    }

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun toggleSelect(mediaId: Long) {
        val current = selectedIds.value
        selectedIds.value = if (mediaId in current) current - mediaId else current + mediaId
    }

    fun selectAll() {
        selectedIds.value = uiState.value.allItems.map { it.id }.toSet()
    }

    fun clearSelection() {
        selectedIds.value = emptySet()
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
            val items = uiState.value.selectedItems
            items.forEach { mediaRepository.toggleFavorite(it) }
            clearSelection()
        }
    }

    fun togglePinSelected() {
        viewModelScope.launch {
            val items = uiState.value.selectedItems
            items.forEach { mediaRepository.togglePinned(it) }
            clearSelection()
        }
    }

    fun hideSelected() {
        viewModelScope.launch {
            val items = uiState.value.selectedItems
            mediaRepository.setMediaHidden(items, true)
            clearSelection()
        }
    }

    fun moveSelectedToVault() {
        viewModelScope.launch {
            val items = uiState.value.selectedItems
            if (items.isEmpty()) return@launch
            processingMessage.value = "Encrypting ${items.size} file(s), please wait…"
            val descriptors = items.map { item ->
                VaultSourceDescriptor(
                    sourceUri = item.uri,
                    originalMediaId = item.id,
                    originalPath = item.path,
                    displayName = item.name,
                    mimeType = item.mimeType,
                    sizeBytes = item.size,
                    isVideo = item.isVideo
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
                            "Vault verification failed; originals kept: $reason"
                        } else {
                            "Failed to encrypt selected file(s)"
                        }
                    )
                )
                return@launch
            }

            if (batch.failures.isNotEmpty()) {
                _events.emit(
                    HomeEvent.ShowMessage(
                        "${batch.failures.size} item(s) failed archive verification and were kept in gallery"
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
                    clearSelection()
                    _events.emit(
                        HomeEvent.ShowMessage(
                            "Encrypted ${encryptedItems.size} item(s). Confirm removing public copy."
                        )
                    )
                    _events.emit(HomeEvent.LaunchIntentSender(outcome.intentSender))
                }
                is DeleteRequestOutcome.Completed -> {
                    clearSelection()
                    mediaRepository.refreshMedia()
                    _events.emit(HomeEvent.ShowMessage("Moved ${encryptedItems.size} item(s) to Private Vault"))
                }
                is DeleteRequestOutcome.Failed -> {
                    clearSelection()
                    _events.emit(HomeEvent.ShowMessage("Encrypted in Vault (public copies kept)"))
                }
            }
        }
    }

    fun shareSelected() {
        viewModelScope.launch {
            val items = uiState.value.selectedItems
            if (items.isEmpty()) return@launch
            val stripGps = uiState.value.preferences.removeExifGpsByDefault
            val uris = items.mapNotNull { item ->
                mediaRepository.createShareableUri(item, stripGps = stripGps)
                    .getOrElse { item.uri.takeIf { u -> "content".equals(u.scheme, ignoreCase = true) } }
            }
            if (uris.isNotEmpty()) {
                _events.emit(HomeEvent.ShareUris(uris))
            } else {
                _events.emit(HomeEvent.ShowMessage("Unable to prepare selected items for sharing"))
            }
            clearSelection()
        }
    }

    private var pendingDeleteToTrash: Boolean = true

    fun deleteSelected(moveToTrash: Boolean = true) {
        pendingDeleteToTrash = moveToTrash
        viewModelScope.launch {
            val items = uiState.value.selectedItems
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
                        "Moved ${outcome.deletedCount} item(s) to Recycle Bin"
                    } else {
                        "Permanently deleted ${outcome.deletedCount} item(s)"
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
        clearSelection()
        refresh()
    }
}
