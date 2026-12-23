package com.nizhal.gallery.feature.metadata

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.media.model.FileHashInfo
import com.nizhal.gallery.core.media.model.HashAlgorithm
import com.nizhal.gallery.core.media.model.MediaMetadataInfo
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

data class MediaInfoUiState(
    val isLoading: Boolean = true,
    val info: MediaMetadataInfo? = null,
    val hashes: FileHashInfo? = null,
    val isHashing: Boolean = false,
    val computingAlgorithm: String? = null,
    val hashError: UiText? = null,
    val message: UiText? = null
)

@HiltViewModel
class MediaInfoViewModel @Inject constructor(private val mediaRepository: MediaRepository) : ViewModel() {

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
            _uiState.value = _uiState.value.copy(isHashing = true, computingAlgorithm = null, hashError = null)
            val computed = mediaRepository.computeFileHashes(item.uri)
            _uiState.value = _uiState.value.copy(
                hashes = computed,
                isHashing = false,
                computingAlgorithm = null,
                hashError = if (computed == null) UiText.StringResource(UiR.string.hash_unavailable) else null
            )
        }
    }

    fun generateChecksum(algorithmDisplayName: String) {
        val item = _uiState.value.info?.mediaItem ?: return
        if (_uiState.value.isHashing) return
        val algorithm = HashAlgorithm.entries.firstOrNull {
            it.displayName.equals(algorithmDisplayName, ignoreCase = true)
        } ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isHashing = true,
                computingAlgorithm = algorithm.displayName,
                hashError = null
            )
            val digest = mediaRepository.computeFileHash(item.uri, algorithm)
            val current = _uiState.value.hashes ?: FileHashInfo()
            val updated = if (digest != null) {
                when (algorithm) {
                    HashAlgorithm.MD5 -> current.copy(md5 = digest)
                    HashAlgorithm.SHA1 -> current.copy(sha1 = digest)
                    HashAlgorithm.SHA256 -> current.copy(sha256 = digest)
                    HashAlgorithm.SHA512 -> current.copy(sha512 = digest)
                }
            } else {
                _uiState.value.hashes
            }
            _uiState.value = _uiState.value.copy(
                hashes = updated,
                isHashing = false,
                computingAlgorithm = null,
                hashError = if (digest == null) UiText.StringResource(UiR.string.hash_unavailable) else null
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
