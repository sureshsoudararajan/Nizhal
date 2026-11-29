package com.nizhal.gallery.feature.metadata

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.media.model.FileHashInfo
import com.nizhal.gallery.core.media.model.MediaMetadataInfo
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MediaInfoUiState(
    val isLoading: Boolean = true,
    val info: MediaMetadataInfo? = null,
    val hashes: FileHashInfo? = null,
    val isHashing: Boolean = false,
    val hashError: UiText? = null,
    val message: UiText? = null
)

@HiltViewModel
class MediaInfoViewModel @Inject constructor(
    private val mediaRepository: MediaRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(MediaInfoUiState())
    val uiState: StateFlow<MediaInfoUiState> = _uiState.asStateFlow()

    fun load(mediaId: Long) {
        viewModelScope.launch {
            _uiState.value = MediaInfoUiState(isLoading = true)
            val item = mediaRepository.getMediaById(mediaId).firstOrNull()
            if (item == null) {
                _uiState.value = MediaInfoUiState(isLoading = false, info = null)
                return@launch
            }
            val details = mediaRepository.extractMetadata(item)
            _uiState.value = MediaInfoUiState(isLoading = false, info = details, isHashing = false)
        }
    }

    fun generateChecksums() {
        val item = _uiState.value.info?.mediaItem ?: return
        if (_uiState.value.isHashing) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isHashing = true, hashError = null)
            val computed = mediaRepository.computeFileHashes(item.uri)
            _uiState.value = _uiState.value.copy(
                hashes = computed,
                isHashing = false,
                hashError = if (computed == null) UiText.StringResource(UiR.string.hash_unavailable) else null
            )
        }
    }

    fun saveGpsStrippedCopy() {
        val item = _uiState.value.info?.mediaItem ?: return
        viewModelScope.launch {
            mediaRepository.createGpsStrippedCopy(item)
                .onSuccess {
                    _uiState.value = _uiState.value.copy(
                        message = UiText.StringResource(UiR.string.gps_stripped_safe_folder)
                    )
                }
                .onFailure { err ->
                    val detail = err.message
                    _uiState.value = _uiState.value.copy(
                        message = if (detail != null) {
                            UiText.DynamicString(detail)
                        } else {
                            UiText.StringResource(UiR.string.gps_strip_failed)
                        }
                    )
                }
        }
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }
}
