package com.nizhal.gallery.feature.privacy

import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.security.AppLockManager
import com.nizhal.gallery.core.security.BiometricHelper
import com.nizhal.gallery.core.security.LockTarget
import com.nizhal.gallery.core.security.LockoutState
import com.nizhal.gallery.core.security.VaultManager
import com.nizhal.gallery.core.security.VaultRandomAccessReader
import com.nizhal.gallery.core.security.VaultSourceDescriptor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

data class PrivacyUiState(
    val preferences: UserPreferences = UserPreferences(),
    val hasPinConfigured: Boolean = false,
    val configuredPinLength: Int = 4,
    val hasSecurityQuestions: Boolean = false,
    val securityQuestions: Pair<String, String>? = null,
    val isBiometricAvailable: Boolean = false,
    val isAppUnlocked: Boolean = true,
    val isVaultUnlocked: Boolean = false,
    val vaultItems: List<VaultMediaEntity> = emptyList(),
    val publicMedia: List<MediaItem> = emptyList(),
    val generatedRecoveryCode: String? = null,
    val previewFiles: Map<Long, File> = emptyMap(),
    val fullPreviewFiles: Map<Long, File> = emptyMap(),
    val previewErrors: Map<Long, String> = emptyMap(),
    val selectedVaultIds: Set<Long> = emptySet(),
    val isDecryptingThumbnails: Boolean = false,
    val decryptingItemIds: Set<Long> = emptySet(),
    val processingMessage: String? = null,
    val pinError: String? = null,
    val isLockedOut: Boolean = false,
    val lockoutRemainingSeconds: Long = 0L
) {
    val canRestore: Boolean
        get() = processingMessage == null && !isDecryptingThumbnails && decryptingItemIds.isEmpty()
}

sealed interface PrivacyEvent {
    data class ShowMessage(val message: String) : PrivacyEvent
    data class LaunchIntentSender(val intentSender: IntentSender) : PrivacyEvent
}

@HiltViewModel
class PrivacyViewModel @Inject constructor(
    private val preferencesRepository: UserPreferencesRepository,
    private val appLockManager: AppLockManager,
    private val vaultManager: VaultManager,
    private val biometricHelper: BiometricHelper,
    private val mediaRepository: MediaRepository
) : ViewModel() {

    private val generatedRecoveryCode = MutableStateFlow<String?>(null)
    private val previewFiles = MutableStateFlow<Map<Long, File>>(emptyMap())
    private val fullPreviewFiles = MutableStateFlow<Map<Long, File>>(emptyMap())
    private val previewErrors = MutableStateFlow<Map<Long, String>>(emptyMap())
    private val selectedVaultIds = MutableStateFlow<Set<Long>>(emptySet())
    private val isDecryptingThumbnails = MutableStateFlow(false)
    private val decryptingItemIds = MutableStateFlow<Set<Long>>(emptySet())
    private val processingMessage = MutableStateFlow<String?>(null)
    private val pinError = MutableStateFlow<String?>(null)
    private val securityRevision = MutableStateFlow(0)
    private val inFlightThumbIds = ConcurrentHashMap.newKeySet<Long>()
    private val activeThumbBatches = AtomicInteger(0)

    private val _events = MutableSharedFlow<PrivacyEvent>()
    val events = _events.asSharedFlow()

    private val decryptMetaFlow = combine(
        isDecryptingThumbnails,
        decryptingItemIds,
        previewErrors,
        appLockManager.lockoutState
    ) { thumbsBusy, itemIds, errors, lockout -> Quad(thumbsBusy, itemIds, errors, lockout) }

    private val transientState = combine(
        generatedRecoveryCode,
        previewFiles,
        fullPreviewFiles,
        selectedVaultIds,
        combine(processingMessage, pinError, securityRevision, decryptMetaFlow) { msg, err, rev, dec ->
            TransientMeta(msg, err, rev, dec.first, dec.second, dec.third, dec.fourth)
        }
    ) { rec, thumbs, fulls, selected, meta ->
        TransientPrivacyState(
            recoveryCode = rec,
            thumbs = thumbs,
            fulls = fulls,
            previewErrors = meta.previewErrors,
            selectedIds = selected,
            processingMessage = meta.msg,
            pinError = meta.err,
            revision = meta.rev,
            isDecryptingThumbnails = meta.thumbsBusy,
            decryptingItemIds = meta.decryptIds,
            lockoutState = meta.lockoutState
        )
    }

    val uiState: StateFlow<PrivacyUiState> = combine(
        preferencesRepository.userPreferences,
        appLockManager.isAppUnlocked,
        appLockManager.isVaultUnlocked,
        vaultManager.vaultItems,
        combine(
            mediaRepository.getMedia(filter = MediaFilter.ALL, includeHidden = false),
            transientState
        ) { media, transient -> media to transient }
    ) { prefs, appUnlocked, vaultUnlocked, vaultList, pair ->
        val (media, transient) = pair
        @Suppress("UNUSED_VARIABLE")
        val revTrigger = transient.revision
        PrivacyUiState(
            preferences = prefs,
            hasPinConfigured = appLockManager.hasPinConfigured(),
            configuredPinLength = appLockManager.getConfiguredPinLength(),
            hasSecurityQuestions = appLockManager.hasSecurityQuestionsConfigured(),
            securityQuestions = appLockManager.getSecurityQuestions(),
            isBiometricAvailable = biometricHelper.isBiometricAvailable(),
            isAppUnlocked = appUnlocked,
            isVaultUnlocked = vaultUnlocked,
            vaultItems = vaultList,
            publicMedia = media,
            generatedRecoveryCode = transient.recoveryCode,
            previewFiles = transient.thumbs,
            fullPreviewFiles = transient.fulls,
            previewErrors = transient.previewErrors,
            selectedVaultIds = transient.selectedIds,
            isDecryptingThumbnails = transient.isDecryptingThumbnails,
            decryptingItemIds = transient.decryptingItemIds,
            processingMessage = transient.processingMessage,
            pinError = transient.pinError,
            isLockedOut = transient.lockoutState.isLockedOut,
            lockoutRemainingSeconds = transient.lockoutState.remainingSecondsCeil
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = run {
            val initialLockout = appLockManager.refreshLockoutState()
            PrivacyUiState(
                hasPinConfigured = appLockManager.hasPinConfigured(),
                configuredPinLength = appLockManager.getConfiguredPinLength(),
                hasSecurityQuestions = appLockManager.hasSecurityQuestionsConfigured(),
                securityQuestions = appLockManager.getSecurityQuestions(),
                isBiometricAvailable = biometricHelper.isBiometricAvailable(),
                isLockedOut = initialLockout.isLockedOut,
                lockoutRemainingSeconds = initialLockout.remainingSecondsCeil
            )
        }
    )

    init {
        viewModelScope.launch {
            appLockManager.lockoutState
                .map { it.isLockedOut }
                .distinctUntilChanged()
                .collectLatest { locked ->
                    while (locked && appLockManager.getRemainingLockoutMs() > 0L) {
                        delay(500L)
                    }
                }
        }
        viewModelScope.launch {
            combine(
                appLockManager.isVaultUnlocked,
                vaultManager.vaultItems
            ) { unlocked, items -> unlocked to items }
                .distinctUntilChanged()
                .collectLatest { (unlocked, items) ->
                    if (unlocked && items.isNotEmpty()) {
                        decryptGridThumbnails(items)
                    }
                }
        }
    }

    fun setPin(pin: String, enableAppLock: Boolean = uiState.value.preferences.appLockEnabled) {
        viewModelScope.launch {
            runCatching {
                val recoveryCode = appLockManager.setPin(pin)
                preferencesRepository.updateAppLockEnabled(enableAppLock)
                generatedRecoveryCode.value = recoveryCode
                pinError.value = null
                securityRevision.value += 1
            }.onFailure { err ->
                pinError.value = err.message ?: "PIN must be 4 or 6 digits"
            }
        }
    }

    fun clearRecoveryBanner() {
        generatedRecoveryCode.value = null
    }

    fun clearPinError() {
        pinError.value = null
    }

    fun checkCurrentPin(pin: String): Boolean {
        val ok = appLockManager.checkCurrentPin(pin)
        pinError.value = if (ok || appLockManager.isLockedOut()) null else "Current PIN is incorrect"
        return ok
    }

    fun checkRecoveryCodeOnly(code: String): Boolean {
        val ok = appLockManager.checkRecoveryCode(code)
        pinError.value = if (ok || appLockManager.isLockedOut()) null else "Invalid recovery code"
        return ok
    }

    fun checkSecurityAnswersOnly(a1: String, a2: String): Boolean {
        val ok = appLockManager.checkSecurityAnswers(a1, a2)
        pinError.value = if (ok || appLockManager.isLockedOut()) null else "One or both security answers do not match"
        return ok
    }

    fun toggleAppLock(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.updateAppLockEnabled(enabled)
            if (enabled) {
                _events.emit(PrivacyEvent.ShowMessage("App lock on launch enabled"))
            } else {
                _events.emit(PrivacyEvent.ShowMessage("Only Private Folder lock active"))
            }
        }
    }

    fun disableAllLocks(
        currentPin: String? = null,
        recoveryCode: String? = null,
        securityAnswers: Pair<String, String>? = null
    ): Boolean {
        if (appLockManager.hasPinConfigured()) {
            val verified = when {
                !currentPin.isNullOrBlank() -> appLockManager.checkCurrentPin(currentPin)
                !recoveryCode.isNullOrBlank() -> appLockManager.checkRecoveryCode(recoveryCode)
                securityAnswers != null -> appLockManager.checkSecurityAnswers(securityAnswers.first, securityAnswers.second)
                else -> false
            }
            if (!verified) {
                pinError.value = "Verification failed"
                return false
            }
        }
        viewModelScope.launch {
            appLockManager.clearPin()
            preferencesRepository.updateAppLockEnabled(false)
            preferencesRepository.updateBiometricEnabled(false)
            pinError.value = null
            securityRevision.value += 1
            _events.emit(PrivacyEvent.ShowMessage("Security PIN disabled"))
        }
        return true
    }

    fun toggleBiometric(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.updateBiometricEnabled(enabled)
        }
    }

    fun setVaultAutoLockSeconds(seconds: Int) {
        viewModelScope.launch {
            preferencesRepository.updateVaultAutoLockSeconds(seconds)
        }
    }

    fun toggleStripGpsByDefault(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.updateRemoveExifGps(enabled)
        }
    }

    fun toggleShowVaultInNav(show: Boolean) {
        viewModelScope.launch {
            preferencesRepository.updateShowVaultTab(show)
        }
    }

    fun saveSecurityQuestions(
        question1: String,
        answer1: String,
        question2: String,
        answer2: String
    ): Boolean {
        if (question1.isBlank() || answer1.isBlank() || question2.isBlank() || answer2.isBlank()) {
            pinError.value = "Both security questions and answers are required"
            return false
        }
        appLockManager.setSecurityQuestions(question1, answer1, question2, answer2)
        pinError.value = null
        securityRevision.value += 1
        viewModelScope.launch {
            _events.emit(PrivacyEvent.ShowMessage("Security questions saved"))
        }
        return true
    }

    fun verifySecurityAnswers(
        answer1: String,
        answer2: String,
        target: LockTarget = LockTarget.VAULT
    ): Boolean {
        val ok = appLockManager.verifySecurityAnswers(answer1, answer2, target)
        pinError.value = if (ok || appLockManager.isLockedOut()) null else "One or both security answers do not match"
        return ok
    }

    fun verifyPin(pin: String, target: LockTarget = LockTarget.VAULT): Boolean {
        val ok = appLockManager.verifyPin(pin, target)
        pinError.value = if (ok || appLockManager.isLockedOut()) null else "Incorrect PIN"
        return ok
    }

    fun verifyRecoveryCode(code: String, target: LockTarget = LockTarget.VAULT): Boolean {
        val ok = appLockManager.verifyRecoveryCode(code, target)
        pinError.value = if (ok || appLockManager.isLockedOut()) null else "Invalid recovery code"
        return ok
    }

    fun onBiometricSuccess(target: LockTarget = LockTarget.VAULT) {
        appLockManager.markUnlockedViaBiometric(target)
        pinError.value = null
    }

    fun onVaultScreenEntered() {
        appLockManager.onVaultScreenEntered(uiState.value.preferences.vaultAutoLockSeconds)
    }

    fun onVaultScreenLeft() {
        val timeout = uiState.value.preferences.vaultAutoLockSeconds
        appLockManager.onVaultScreenLeft(timeout)
        vaultManager.clearFullPreviewsOnly()
        fullPreviewFiles.value = emptyMap()
        previewErrors.value = emptyMap()
        if (timeout == 0) {
            vaultManager.clearDecryptedPreviews()
            previewFiles.value = emptyMap()
            selectedVaultIds.value = emptySet()
            inFlightThumbIds.clear()
        }
    }

    fun lockVaultNow() {
        appLockManager.lockVault()
        vaultManager.clearDecryptedPreviews()
        previewFiles.value = emptyMap()
        fullPreviewFiles.value = emptyMap()
        previewErrors.value = emptyMap()
        selectedVaultIds.value = emptySet()
        inFlightThumbIds.clear()
    }

    fun decryptGridThumbnails(items: List<VaultMediaEntity>) {
        val missing = items.filter { !previewFiles.value.containsKey(it.id) && inFlightThumbIds.add(it.id) }
        if (missing.isEmpty()) return
        viewModelScope.launch {
            activeThumbBatches.incrementAndGet()
            isDecryptingThumbnails.value = true
            try {
                val semaphore = Semaphore(4)
                coroutineScope {
                    missing.map { item ->
                        async {
                            try {
                                semaphore.withPermit {
                                    vaultManager.decryptToThumbnailFile(item).getOrNull()?.let { thumbFile ->
                                        previewFiles.value = previewFiles.value + (item.id to thumbFile)
                                    }
                                }
                            } finally {
                                inFlightThumbIds.remove(item.id)
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                if (activeThumbBatches.decrementAndGet() <= 0) {
                    activeThumbBatches.set(0)
                    isDecryptingThumbnails.value = false
                }
            }
        }
    }

    fun isDirectStreamSupported(item: VaultMediaEntity): Boolean =
        item.isVideo && vaultManager.isSeekableEncrypted(item)

    fun openVaultVideoReader(item: VaultMediaEntity): VaultRandomAccessReader? =
        vaultManager.openRandomAccessReader(item).getOrNull()

    fun decryptFullPreview(item: VaultMediaEntity, forceRetry: Boolean = false) {
        if (!forceRetry && (fullPreviewFiles.value.containsKey(item.id) || item.id in decryptingItemIds.value)) return
        viewModelScope.launch {
            previewErrors.value = previewErrors.value - item.id
            decryptingItemIds.value = decryptingItemIds.value + item.id
            processingMessage.value = "Decrypting ${item.displayName}, please wait…"
            try {
                vaultManager.decryptToPreviewFile(item)
                    .onSuccess { file ->
                        fullPreviewFiles.value = fullPreviewFiles.value + (item.id to file)
                    }
                    .onFailure { err ->
                        val msg = err.message ?: "Failed to decrypt preview"
                        previewErrors.value = previewErrors.value + (item.id to msg)
                        _events.emit(PrivacyEvent.ShowMessage(msg))
                    }
            } finally {
                decryptingItemIds.value = decryptingItemIds.value - item.id
                if (decryptingItemIds.value.isEmpty()) {
                    processingMessage.value = null
                }
            }
        }
    }

    fun toggleVaultSelection(id: Long) {
        val current = selectedVaultIds.value
        selectedVaultIds.value = if (id in current) current - id else current + id
    }

    fun selectAllVault() {
        selectedVaultIds.value = uiState.value.vaultItems.map { it.id }.toSet()
    }

    fun clearVaultSelection() {
        selectedVaultIds.value = emptySet()
    }

    fun importMediaToVault(items: List<MediaItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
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
            val succeededIds = vaultManager.encryptBatch(descriptors, maxConcurrency = 2).toSet()
            val successfullyEncrypted = items.filter { it.id in succeededIds }
            processingMessage.value = null

            if (successfullyEncrypted.isNotEmpty()) {
                when (
                    val outcome = mediaRepository.backupToLocalTrashAndCreateDeleteIntent(
                        successfullyEncrypted,
                        moveToTrash = false
                    )
                ) {
                    is DeleteRequestOutcome.RequiresConfirmation -> {
                        _events.emit(
                            PrivacyEvent.ShowMessage(
                                "Encrypted ${successfullyEncrypted.size} item(s). Confirm removing public copy."
                            )
                        )
                        _events.emit(PrivacyEvent.LaunchIntentSender(outcome.intentSender))
                    }
                    is DeleteRequestOutcome.Completed -> {
                        _events.emit(PrivacyEvent.ShowMessage("Encrypted ${successfullyEncrypted.size} file(s) in Private Vault"))
                    }
                    is DeleteRequestOutcome.Failed -> {
                        _events.emit(PrivacyEvent.ShowMessage("Encrypted in Vault (public copies kept)"))
                    }
                }
            } else {
                _events.emit(PrivacyEvent.ShowMessage("Failed to encrypt selected file(s)"))
            }
        }
    }

    fun restoreFromVault(item: VaultMediaEntity) {
        restoreItemsFromVault(listOf(item))
    }

    fun restoreSelectedFromVault() {
        val ids = selectedVaultIds.value
        val items = uiState.value.vaultItems.filter { it.id in ids }
        if (items.isEmpty()) return
        restoreItemsFromVault(items)
    }

    private fun restoreItemsFromVault(items: List<VaultMediaEntity>) {
        viewModelScope.launch {
            if (isDecryptingThumbnails.value || decryptingItemIds.value.isNotEmpty() || processingMessage.value != null) {
                _events.emit(
                    PrivacyEvent.ShowMessage("Decrypting media, please wait… Restore is allowed only after decryption finishes.")
                )
                return@launch
            }
            processingMessage.value = "Decrypting and restoring ${items.size} file(s), please wait…"
            var successCount = 0
            items.forEach { item ->
                vaultManager.exportBackToGallery(item).onSuccess {
                    successCount++
                    previewFiles.value = previewFiles.value - item.id
                    fullPreviewFiles.value = fullPreviewFiles.value - item.id
                }
            }
            if (successCount > 0) {
                mediaRepository.refreshMedia()
            }
            selectedVaultIds.value = emptySet()
            processingMessage.value = null
            if (successCount == items.size) {
                _events.emit(PrivacyEvent.ShowMessage("Restored $successCount file(s) to gallery"))
            } else {
                _events.emit(PrivacyEvent.ShowMessage("Restored $successCount of ${items.size} file(s)"))
            }
        }
    }

    fun deleteFromVault(item: VaultMediaEntity) {
        deleteItemsFromVault(listOf(item))
    }

    fun deleteSelectedFromVault() {
        val ids = selectedVaultIds.value
        val items = uiState.value.vaultItems.filter { it.id in ids }
        if (items.isEmpty()) return
        deleteItemsFromVault(items)
    }

    private fun deleteItemsFromVault(items: List<VaultMediaEntity>) {
        viewModelScope.launch {
            processingMessage.value = "Removing ${items.size} encrypted file(s), please wait…"
            var deletedCount = 0
            items.forEach { item ->
                if (vaultManager.deleteVaultItem(item.id)) {
                    deletedCount++
                    previewFiles.value = previewFiles.value - item.id
                    fullPreviewFiles.value = fullPreviewFiles.value - item.id
                }
            }
            selectedVaultIds.value = emptySet()
            processingMessage.value = null
            _events.emit(PrivacyEvent.ShowMessage("Permanently deleted $deletedCount file(s) from Vault"))
        }
    }
}

private data class Quad<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)

private data class TransientMeta(
    val msg: String?,
    val err: String?,
    val rev: Int,
    val thumbsBusy: Boolean,
    val decryptIds: Set<Long>,
    val previewErrors: Map<Long, String>,
    val lockoutState: LockoutState
)

private data class TransientPrivacyState(
    val recoveryCode: String?,
    val thumbs: Map<Long, File>,
    val fulls: Map<Long, File>,
    val previewErrors: Map<Long, String>,
    val selectedIds: Set<Long>,
    val processingMessage: String?,
    val pinError: String?,
    val revision: Int,
    val isDecryptingThumbnails: Boolean,
    val decryptingItemIds: Set<Long>,
    val lockoutState: LockoutState
)
