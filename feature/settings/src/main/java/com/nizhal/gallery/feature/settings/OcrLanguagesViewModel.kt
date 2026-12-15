package com.nizhal.gallery.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.download.DownloadFailureReason
import com.nizhal.gallery.core.common.download.DownloadItemState
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.ocr.OcrLanguageManager
import com.nizhal.gallery.core.media.ocr.OcrLanguagePack
import com.nizhal.gallery.core.media.ocr.OcrLanguageUiItem
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class OcrLanguagesUiState(
    val items: List<OcrLanguageUiItem> = emptyList(),
    val searchQuery: String = "",
    val wifiOnlyDownload: Boolean = false,
    val pendingMobileDataConfirmPack: OcrLanguagePack? = null
)

@HiltViewModel
class OcrLanguagesViewModel @Inject constructor(
    private val ocrLanguageManager: OcrLanguageManager,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val pendingMobileDataConfirmPack = MutableStateFlow<OcrLanguagePack?>(null)

    init {
        viewModelScope.launch {
            ocrLanguageManager.ensureBundledAndMigrated()
        }
    }

    val uiState: StateFlow<OcrLanguagesUiState> = combine(
        ocrLanguageManager.observeLanguageItems(),
        preferencesRepository.userPreferences,
        searchQuery,
        pendingMobileDataConfirmPack
    ) { items, prefs, query, confirmPack ->
        val trimmed = query.trim()
        val filtered = if (trimmed.isEmpty()) {
            items
        } else {
            items.filter { item ->
                item.pack.englishName.contains(trimmed, ignoreCase = true) ||
                    item.pack.nativeName.contains(trimmed, ignoreCase = true) ||
                    item.pack.code.contains(trimmed, ignoreCase = true)
            }
        }
        OcrLanguagesUiState(
            items = filtered,
            searchQuery = query,
            wifiOnlyDownload = prefs.ocrWifiOnlyDownload,
            pendingMobileDataConfirmPack = confirmPack
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = OcrLanguagesUiState()
    )

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setWifiOnly(wifiOnly: Boolean) = viewModelScope.launch {
        ocrLanguageManager.setWifiOnlyDownload(wifiOnly)
    }

    fun installLanguage(pack: OcrLanguagePack, allowMobileDataConfirmed: Boolean = false) = viewModelScope.launch {
        val result = ocrLanguageManager.installLanguage(pack.code, allowMobileDataConfirmed)
        if (result is DownloadItemState.Failed &&
            result.reason == DownloadFailureReason.MOBILE_DATA_CONFIRMATION_REQUIRED
        ) {
            pendingMobileDataConfirmPack.value = pack
        }
    }

    fun confirmMobileDataDownload() {
        val pack = pendingMobileDataConfirmPack.value ?: return
        pendingMobileDataConfirmPack.value = null
        installLanguage(pack, allowMobileDataConfirmed = true)
    }

    fun dismissMobileDataConfirm() {
        pendingMobileDataConfirmPack.value = null
    }

    fun cancelDownload(code: String) {
        ocrLanguageManager.cancelDownload(code)
    }

    fun resumeDownload(pack: OcrLanguagePack) = installLanguage(pack)

    fun retryDownload(pack: OcrLanguagePack) = installLanguage(pack)

    fun deleteLanguage(code: String) = viewModelScope.launch {
        ocrLanguageManager.deleteLanguage(code)
    }

    fun toggleSelected(code: String) = viewModelScope.launch {
        ocrLanguageManager.toggleLanguageSelected(code)
    }
}
