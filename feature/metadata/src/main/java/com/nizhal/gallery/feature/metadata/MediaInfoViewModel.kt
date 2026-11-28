package com.nizhal.gallery.feature.metadata

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.media.model.FileHashInfo
import com.nizhal.gallery.core.media.model.MediaMetadataInfo
import com.nizhal.gallery.core.media.repository.MediaRepository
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
    val hashError: String? = null,
    val message: String? = null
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
                hashError = if (computed == null) "Unable to read file stream to compute checksums" else null
            )
        }
    }

    fun saveGpsStrippedCopy() {
        val item = _uiState.value.info?.mediaItem ?: return
        viewModelScope.launch {
            mediaRepository.createGpsStrippedCopy(item)
                .onSuccess {
                    _uiState.value = _uiState.value.copy(message = "Saved GPS-free copy in Pictures/NizhalSafe")
                }
                .onFailure { err ->
                    _uiState.value = _uiState.value.copy(message = err.message ?: "Failed to strip GPS")
                }
        }
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }
}
