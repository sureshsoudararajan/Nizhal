package com.nizhal.gallery.feature.privacy

import android.content.IntentSender
import android.net.Uri
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.security.AppLockManager
import com.nizhal.gallery.core.security.BiometricHelper
import com.nizhal.gallery.core.security.CredentialMode
import com.nizhal.gallery.core.security.LockStoreStatus
import com.nizhal.gallery.core.security.LockTarget
import com.nizhal.gallery.core.security.LockoutState
import com.nizhal.gallery.core.security.SecurityQuestionValidationError
import com.nizhal.gallery.core.security.VaultBackupInspection
import com.nizhal.gallery.core.security.VaultBackupManager
import com.nizhal.gallery.core.security.VaultManager
import com.nizhal.gallery.core.security.VaultRandomAccessReader
import com.nizhal.gallery.core.security.VaultSessionMode
import com.nizhal.gallery.core.security.VaultSourceDescriptor
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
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

data class PrivacyUiState(
    val preferences: UserPreferences = UserPreferences(),
    val hasPinConfigured: Boolean = false,
    val configuredPinLength: Int = 6,
    val hasDecoyPinConfigured: Boolean = false,
    val credentialMode: CredentialMode = CredentialMode.PIN,
    val hasSecurityQuestions: Boolean = false,
    val securityQuestions: Pair<String, String>? = null,
    val isBiometricAvailable: Boolean = false,
    val isBiometricKeyInvalidated: Boolean = false,
    val isLockStoreCorrupted: Boolean = false,
    val isAppUnlocked: Boolean = true,
    val isVaultUnlocked: Boolean = false,
    val vaultItems: List<VaultMediaEntity> = emptyList(),
    val publicMedia: List<MediaItem> = emptyList(),
    val generatedRecoveryCode: String? = null,
    val isRecoveryExported: Boolean = false,
    val fullPreviewFiles: Map<Long, File> = emptyMap(),
    val previewErrors: Map<Long, UiText> = emptyMap(),
    val selectedVaultIds: Set<Long> = emptySet(),
    val decryptingItemIds: Set<Long> = emptySet(),
    val processingMessage: UiText? = null,
    val pinError: UiText? = null,
    val isLockedOut: Boolean = false,
    val lockoutRemainingSeconds: Long = 0L,
    val lockResetRequiredNotice: Boolean = false
) {
    val canRestore: Boolean
        get() = processingMessage == null && decryptingItemIds.isEmpty()
}

sealed interface PrivacyEvent {
    data class ShowMessage(val message: UiText) : PrivacyEvent
    data class LaunchIntentSender(val intentSender: IntentSender) : PrivacyEvent
}

@HiltViewModel
class PrivacyViewModel @Inject constructor(
    private val preferencesRepository: UserPreferencesRepository,
    private val appLockManager: AppLockManager,
    private val vaultManager: VaultManager,
    private val biometricHelper: BiometricHelper,
    private val mediaRepository: MediaRepository,
    private val backupManager: VaultBackupManager?
) : ViewModel() {

    @VisibleForTesting
    internal constructor(
        preferencesRepository: UserPreferencesRepository,
        appLockManager: AppLockManager,
        vaultManager: VaultManager,
        biometricHelper: BiometricHelper,
        mediaRepository: MediaRepository
    ) : this(
        preferencesRepository = preferencesRepository,
        appLockManager = appLockManager,
        vaultManager = vaultManager,
        biometricHelper = biometricHelper,
        mediaRepository = mediaRepository,
        backupManager = null
    )

    private val generatedRecoveryCode = MutableStateFlow<String?>(null)
    private val isRecoveryExported = MutableStateFlow(false)
    private val fullPreviewFiles = MutableStateFlow<Map<Long, File>>(emptyMap())
    private val previewErrors = MutableStateFlow<Map<Long, UiText>>(emptyMap())
    private val selectedVaultIds = MutableStateFlow<Set<Long>>(emptySet())
    private val decryptingItemIds = MutableStateFlow<Set<Long>>(emptySet())
    private val processingMessage = MutableStateFlow<UiText?>(null)
    private val pinError = MutableStateFlow<UiText?>(null)
    private val securityRevision = MutableStateFlow(0)
    private val _backupInspection = MutableStateFlow<VaultBackupInspection?>(null)
    val backupInspection: StateFlow<VaultBackupInspection?> = _backupInspection

    private val _events = MutableSharedFlow<PrivacyEvent>()
    val events = _events.asSharedFlow()

    private val decryptMetaFlow = combine(
        decryptingItemIds,
        previewErrors,
        appLockManager.lockoutState,
        appLockManager.lockResetRequiredNotice,
        appLockManager.lockStoreStatus,
        appLockManager.biometricInvalidated
    ) { vals ->
        @Suppress("UNCHECKED_CAST")
        QuadMeta(
            first = vals[0] as Set<Long>,
            second = vals[1] as Map<Long, UiText>,
            third = vals[2] as LockoutState,
            fourth = vals[3] as Boolean,
            fifth = (vals[4] as LockStoreStatus) == LockStoreStatus.CORRUPTED_LOCKED,
            sixth = vals[5] as Boolean
        )
    }

    private val transientState = combine(
        combine(generatedRecoveryCode, isRecoveryExported) { rec, exp -> rec to exp },
        fullPreviewFiles,
        selectedVaultIds,
        combine(processingMessage, pinError, securityRevision, decryptMetaFlow) { msg, err, rev, dec ->
            TransientMeta(
                msg = msg,
                err = err,
                rev = rev,
                decryptIds = dec.first,
                previewErrors = dec.second,
                lockoutState = dec.third,
                lockResetRequiredNotice = dec.fourth,
                isLockStoreCorrupted = dec.fifth,
                isBiometricKeyInvalidated = dec.sixth
            )
        }
    ) { recPair, fulls, selected, meta ->
        TransientPrivacyState(
            recoveryCode = recPair.first,
            isRecoveryExported = recPair.second,
            fulls = fulls,
            previewErrors = meta.previewErrors,
            selectedIds = selected,
            processingMessage = meta.msg,
            pinError = meta.err,
            revision = meta.rev,
            decryptingItemIds = meta.decryptIds,
            lockoutState = meta.lockoutState,
            lockResetRequiredNotice = meta.lockResetRequiredNotice,
            isLockStoreCorrupted = meta.isLockStoreCorrupted,
            isBiometricKeyInvalidated = meta.isBiometricKeyInvalidated
        )
    }

    val uiState: StateFlow<PrivacyUiState> = combine(
        preferencesRepository.userPreferences,
        combine(appLockManager.isAppUnlocked, appLockManager.isVaultUnlocked, appLockManager.vaultSessionMode) { appU, vaultU, mode ->
            Triple(appU, vaultU, mode)
        },
        vaultManager.vaultItems,
        mediaRepository.getMedia(filter = MediaFilter.ALL, includeHidden = false),
        transientState
    ) { prefs, authTriple, vaultList, media, transient ->
        val (appUnlocked, vaultUnlocked, sessionMode) = authTriple

        @Suppress("UNUSED_VARIABLE")
        val revTrigger = transient.revision
        val exposedVaultItems = if (sessionMode == VaultSessionMode.REAL) vaultList else emptyList()
        PrivacyUiState(
            preferences = prefs,
            hasPinConfigured = appLockManager.hasPinConfigured(),
            configuredPinLength = appLockManager.getConfiguredPinLength(),
            hasDecoyPinConfigured = appLockManager.hasDecoyPinConfigured(),
            credentialMode = appLockManager.getCredentialMode(),
            hasSecurityQuestions = appLockManager.hasSecurityQuestionsConfigured(),
            securityQuestions = appLockManager.getSecurityQuestions(),
            isBiometricAvailable = biometricHelper.isBiometricAvailable(),
            isBiometricKeyInvalidated = transient.isBiometricKeyInvalidated,
            isLockStoreCorrupted = transient.isLockStoreCorrupted,
            isAppUnlocked = appUnlocked,
            isVaultUnlocked = vaultUnlocked,
            vaultItems = exposedVaultItems,
            publicMedia = media,
            generatedRecoveryCode = transient.recoveryCode,
            isRecoveryExported = transient.isRecoveryExported,
            fullPreviewFiles = transient.fulls,
            previewErrors = transient.previewErrors,
            selectedVaultIds = transient.selectedIds,
            decryptingItemIds = transient.decryptingItemIds,
            processingMessage = transient.processingMessage,
            pinError = transient.pinError,
            isLockedOut = transient.lockoutState.isLockedOut,
            lockoutRemainingSeconds = transient.lockoutState.remainingSecondsCeil,
            lockResetRequiredNotice = transient.lockResetRequiredNotice
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = run {
            val initialLockout = appLockManager.refreshLockoutState()
            PrivacyUiState(
                hasPinConfigured = appLockManager.hasPinConfigured(),
                configuredPinLength = appLockManager.getConfiguredPinLength(),
                hasDecoyPinConfigured = appLockManager.hasDecoyPinConfigured(),
                credentialMode = appLockManager.getCredentialMode(),
                hasSecurityQuestions = appLockManager.hasSecurityQuestionsConfigured(),
                securityQuestions = appLockManager.getSecurityQuestions(),
                isBiometricAvailable = biometricHelper.isBiometricAvailable(),
                isBiometricKeyInvalidated = appLockManager.biometricInvalidated.value,
                isLockStoreCorrupted = appLockManager.isStoreCorrupted(),
                isAppUnlocked = appLockManager.isAppUnlocked.value,
                isVaultUnlocked = appLockManager.isVaultUnlocked.value,
                isLockedOut = initialLockout.isLockedOut,
                lockoutRemainingSeconds = initialLockout.remainingSecondsCeil,
                lockResetRequiredNotice = appLockManager.lockResetRequiredNotice.value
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
            appLockManager.isVaultUnlocked.collect { unlocked ->
                if (!unlocked) {
                    fullPreviewFiles.value = emptyMap()
                    previewErrors.value = emptyMap()
                    selectedVaultIds.value = emptySet()
                }
            }
        }
    }

    fun setPin(pin: String, enableAppLock: Boolean = uiState.value.preferences.appLockEnabled) {
        viewModelScope.launch {
            runCatching {
                val recoveryCode = appLockManager.setPinOffMain(pin)
                appLockManager.setAppLockEnabled(enableAppLock)
                preferencesRepository.updateAppLockEnabled(enableAppLock)
                isRecoveryExported.value = false
                generatedRecoveryCode.value = recoveryCode
                pinError.value = null
                securityRevision.value += 1
            }.onFailure { err ->
                val detail = err.message
                pinError.value = if (detail != null) {
                    UiText.DynamicString(detail)
                } else {
                    UiText.StringResource(com.nizhal.gallery.core.ui.R.string.pin_rule_4_or_6)
                }
            }
        }
    }

    fun setPassphrase(passphrase: String, enableAppLock: Boolean = uiState.value.preferences.appLockEnabled) {
        viewModelScope.launch {
            runCatching {
                val recoveryCode = appLockManager.setPassphraseOffMain(passphrase)
                appLockManager.setAppLockEnabled(enableAppLock)
                preferencesRepository.updateAppLockEnabled(enableAppLock)
                isRecoveryExported.value = false
                generatedRecoveryCode.value = recoveryCode
                pinError.value = null
                securityRevision.value += 1
            }.onFailure { err ->
                val detail = err.message
                pinError.value = if (detail != null) {
                    UiText.DynamicString(detail)
                } else {
                    UiText.StringResource(com.nizhal.gallery.core.ui.R.string.passphrase_rule)
                }
            }
        }
    }

    fun retryLockStoreLoad() {
        viewModelScope.launch {
            appLockManager.retryCorruptedStore()
            securityRevision.value += 1
        }
    }

    fun confirmDestructiveVaultReset() {
        viewModelScope.launch {
            vaultManager.wipeAllVaultDataForConfirmedReset()
            appLockManager.performConfirmedDestructiveReset {}
            biometricHelper.resetBiometricKeyMaterial()
            preferencesRepository.updateAppLockEnabled(false)
            preferencesRepository.updateBiometricEnabled(false)
            pinError.value = null
            securityRevision.value += 1
        }
    }

    fun markRecoveryExported() {
        isRecoveryExported.value = true
    }

    fun clearRecoveryBanner() {
        generatedRecoveryCode.value = null
        isRecoveryExported.value = false
    }

    fun clearPinError() {
        pinError.value = null
    }

    fun acknowledgeLockResetNotice() {
        appLockManager.acknowledgeLockResetNotice()
    }

    suspend fun checkCurrentPin(pin: String): Boolean {
        val ok = appLockManager.checkCurrentPinOffMain(pin)
        pinError.value = if (ok || appLockManager.isLockedOut()) {
            null
        } else {
            UiText.StringResource(com.nizhal.gallery.core.ui.R.string.credential_incorrect)
        }
        return ok
    }

    suspend fun checkRecoveryCodeOnly(code: String): Boolean {
        val ok = appLockManager.checkRecoveryCodeOffMain(code)
        pinError.value = if (ok || appLockManager.isLockedOut()) {
            null
        } else {
            UiText.StringResource(com.nizhal.gallery.core.ui.R.string.recovery_code_invalid)
        }
        return ok
    }

    suspend fun checkSecurityAnswersOnly(a1: String, a2: String): Boolean {
        val ok = appLockManager.checkSecurityAnswersOffMain(a1, a2)
        pinError.value = if (ok || appLockManager.isLockedOut()) {
            null
        } else {
            UiText.StringResource(com.nizhal.gallery.core.ui.R.string.security_answers_mismatch)
        }
        return ok
    }

    fun toggleAppLock(enabled: Boolean, verified: Boolean = false) {
        viewModelScope.launch {
            if (appLockManager.hasPinConfigured() && !verified) {
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(com.nizhal.gallery.core.ui.R.string.verify_pin_to_toggle_app_lock)
                    )
                )
                return@launch
            }
            appLockManager.setAppLockEnabled(enabled)
            preferencesRepository.updateAppLockEnabled(enabled)
            if (enabled) {
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(com.nizhal.gallery.core.ui.R.string.app_lock_enabled_msg)
                    )
                )
            } else {
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(com.nizhal.gallery.core.ui.R.string.vault_lock_only_msg)
                    )
                )
            }
        }
    }

    fun disableAllLocks(currentPin: String? = null, recoveryCode: String? = null, securityAnswers: Pair<String, String>? = null) {
        viewModelScope.launch {
            if (appLockManager.hasPinConfigured()) {
                val verified = when {
                    !currentPin.isNullOrBlank() -> appLockManager.checkCurrentPinOffMain(currentPin)
                    !recoveryCode.isNullOrBlank() -> appLockManager.checkRecoveryCodeOffMain(recoveryCode)
                    securityAnswers != null -> appLockManager.checkSecurityAnswersOffMain(
                        securityAnswers.first,
                        securityAnswers.second
                    )
                    else -> false
                }
                if (!verified) {
                    pinError.value = UiText.StringResource(com.nizhal.gallery.core.ui.R.string.verification_failed_msg)
                    return@launch
                }
            }
            appLockManager.clearPin()
            preferencesRepository.updateAppLockEnabled(false)
            preferencesRepository.updateBiometricEnabled(false)
            pinError.value = null
            securityRevision.value += 1
            _events.emit(
                PrivacyEvent.ShowMessage(
                    UiText.StringResource(com.nizhal.gallery.core.ui.R.string.security_pin_disabled_msg)
                )
            )
        }
    }

    fun disableBiometric(verified: Boolean = false) {
        viewModelScope.launch {
            if (appLockManager.hasPinConfigured() && !verified) {
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(com.nizhal.gallery.core.ui.R.string.verify_pin_to_disable_biometric)
                    )
                )
                return@launch
            }
            biometricHelper.resetBiometricKeyMaterial()
            appLockManager.markBiometricInvalidated(false)
            preferencesRepository.updateBiometricEnabled(false)
            securityRevision.value += 1
            _events.emit(
                PrivacyEvent.ShowMessage(
                    UiText.StringResource(com.nizhal.gallery.core.ui.R.string.biometric_disabled_msg)
                )
            )
        }
    }

    fun enrollBiometricWithPrompt(activity: FragmentActivity, title: String, subtitle: String, negativeButtonText: String) {
        biometricHelper.showEnrollmentPromptForVault(
            activity = activity,
            appLockManager = appLockManager,
            title = title,
            subtitle = subtitle,
            negativeButtonText = negativeButtonText,
            onMissingPinAuth = {
                viewModelScope.launch {
                    _events.emit(
                        PrivacyEvent.ShowMessage(
                            UiText.StringResource(com.nizhal.gallery.core.ui.R.string.verify_pin_to_enable_biometric)
                        )
                    )
                }
            },
            onEnrolled = {
                viewModelScope.launch {
                    appLockManager.markBiometricInvalidated(false)
                    preferencesRepository.updateBiometricEnabled(true)
                    securityRevision.value += 1
                    _events.emit(
                        PrivacyEvent.ShowMessage(
                            UiText.StringResource(com.nizhal.gallery.core.ui.R.string.biometric_enrolled_msg)
                        )
                    )
                }
            },
            onError = { err ->
                viewModelScope.launch {
                    _events.emit(PrivacyEvent.ShowMessage(UiText.DynamicString(err)))
                }
            }
        )
    }

    fun triggerBiometricUnlock(
        activity: FragmentActivity,
        lockTarget: LockTarget,
        title: String,
        subtitle: String,
        negativeButtonText: String,
        onUnlocked: () -> Unit
    ) {
        if (appLockManager.isLockedOut() || appLockManager.isStoreCorrupted()) return
        if (appLockManager.biometricInvalidated.value) {
            pinError.value = UiText.StringResource(com.nizhal.gallery.core.ui.R.string.biometric_invalidated_message)
            return
        }
        var unwrappedVmkCopy: ByteArray? = null
        biometricHelper.showPrompt(
            activity = activity,
            title = title,
            subtitle = subtitle,
            negativeButtonText = negativeButtonText,
            onUnwrappedVmk = { vmk ->
                unwrappedVmkCopy = vmk
            },
            onSuccess = {
                val vmk = unwrappedVmkCopy
                unwrappedVmkCopy = null
                onBiometricSuccess(lockTarget, vmk)
                onUnlocked()
            },
            onKeyInvalidated = {
                appLockManager.markBiometricInvalidated(true)
                viewModelScope.launch {
                    preferencesRepository.updateBiometricEnabled(false)
                }
                pinError.value = UiText.StringResource(com.nizhal.gallery.core.ui.R.string.biometric_invalidated_message)
                securityRevision.value += 1
            },
            onError = { msg ->
                pinError.value = UiText.DynamicString(msg)
            }
        )
    }

    fun setVaultAutoLockSeconds(seconds: Int, verified: Boolean = false) {
        viewModelScope.launch {
            if (appLockManager.hasPinConfigured() && !verified) {
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(com.nizhal.gallery.core.ui.R.string.verify_pin_to_change_security)
                    )
                )
                return@launch
            }
            preferencesRepository.updateVaultAutoLockSeconds(seconds)
        }
    }

    fun toggleStripGpsByDefault(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.updateRemoveExifGps(enabled)
        }
    }

    fun toggleShowVaultInNav(show: Boolean, verified: Boolean = false) {
        viewModelScope.launch {
            if (appLockManager.hasPinConfigured() && !verified) {
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(com.nizhal.gallery.core.ui.R.string.verify_pin_to_change_security)
                    )
                )
                return@launch
            }
            preferencesRepository.updateShowVaultTab(show)
        }
    }

    @StringRes
    fun validateSecurityQuestionsError(question1: String, answer1: String, question2: String, answer2: String): Int? {
        return when (appLockManager.validateSecurityQuestions(question1, answer1, question2, answer2)) {
            null -> null
            SecurityQuestionValidationError.EMPTY_QUESTIONS -> com.nizhal.gallery.core.ui.R.string.sq_error_empty_questions
            SecurityQuestionValidationError.QUESTIONS_EQUAL -> com.nizhal.gallery.core.ui.R.string.sq_error_questions_equal
            SecurityQuestionValidationError.ANSWER_TOO_SHORT -> com.nizhal.gallery.core.ui.R.string.sq_error_answer_too_short
            SecurityQuestionValidationError.ANSWERS_EQUAL -> com.nizhal.gallery.core.ui.R.string.sq_error_answers_equal
            SecurityQuestionValidationError.ANSWER_IN_QUESTION -> com.nizhal.gallery.core.ui.R.string.sq_error_answer_in_question
        }
    }

    fun saveSecurityQuestions(question1: String, answer1: String, question2: String, answer2: String): Boolean {
        val errorRes = validateSecurityQuestionsError(question1, answer1, question2, answer2)
        if (errorRes != null) {
            return false
        }
        pinError.value = null
        viewModelScope.launch {
            appLockManager.setSecurityQuestionsOffMain(question1, answer1, question2, answer2)
            securityRevision.value += 1
            _events.emit(
                PrivacyEvent.ShowMessage(
                    UiText.StringResource(com.nizhal.gallery.core.ui.R.string.security_questions_saved)
                )
            )
        }
        return true
    }

    suspend fun verifySecurityAnswers(answer1: String, answer2: String, target: LockTarget = LockTarget.VAULT): Boolean {
        val ok = appLockManager.verifySecurityAnswersOffMain(answer1, answer2, target)
        if (ok && target == LockTarget.VAULT) {
            viewModelScope.launch { vaultManager.migrateLegacyArchivesToActiveKey() }
        }
        pinError.value = if (ok || appLockManager.isLockedOut()) {
            null
        } else {
            UiText.StringResource(com.nizhal.gallery.core.ui.R.string.security_answers_mismatch)
        }
        return ok
    }

    suspend fun verifyPin(pin: String, target: LockTarget = LockTarget.VAULT): Boolean {
        val ok = appLockManager.verifyPinOffMain(pin, target)
        if (ok && target == LockTarget.VAULT) {
            viewModelScope.launch { vaultManager.migrateLegacyArchivesToActiveKey() }
        }
        pinError.value = if (ok || appLockManager.isLockedOut()) {
            null
        } else {
            UiText.StringResource(com.nizhal.gallery.core.ui.R.string.credential_incorrect)
        }
        return ok
    }

    suspend fun verifyRecoveryCode(code: String, target: LockTarget = LockTarget.VAULT): Boolean {
        val ok = appLockManager.verifyRecoveryCodeOffMain(code, target)
        if (ok && target == LockTarget.VAULT) {
            viewModelScope.launch { vaultManager.migrateLegacyArchivesToActiveKey() }
        }
        pinError.value = if (ok || appLockManager.isLockedOut()) {
            null
        } else {
            UiText.StringResource(com.nizhal.gallery.core.ui.R.string.recovery_code_invalid)
        }
        return ok
    }

    fun onBiometricSuccess(target: LockTarget = LockTarget.VAULT, unwrappedVmk: ByteArray? = null) {
        appLockManager.markUnlockedViaBiometric(target, unwrappedVmk)
        pinError.value = null
        if (target == LockTarget.VAULT) {
            viewModelScope.launch { vaultManager.migrateLegacyArchivesToActiveKey() }
        }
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
            selectedVaultIds.value = emptySet()
        }
    }

    fun lockVaultNow() {
        appLockManager.lockVault()
        fullPreviewFiles.value = emptyMap()
        previewErrors.value = emptyMap()
        selectedVaultIds.value = emptySet()
    }

    fun isDirectStreamSupported(item: VaultMediaEntity): Boolean = item.isVideo && vaultManager.isSeekableEncrypted(item)

    fun openVaultVideoReader(item: VaultMediaEntity): VaultRandomAccessReader? = vaultManager.openRandomAccessReader(item).getOrNull()

    fun decryptFullPreview(item: VaultMediaEntity, forceRetry: Boolean = false) {
        if (appLockManager.vaultSessionMode.value != VaultSessionMode.REAL) return
        if (!forceRetry && (fullPreviewFiles.value.containsKey(item.id) || item.id in decryptingItemIds.value)) return
        viewModelScope.launch {
            previewErrors.value = previewErrors.value - item.id
            decryptingItemIds.value = decryptingItemIds.value + item.id
            processingMessage.value = UiText.StringResource(
                com.nizhal.gallery.core.ui.R.string.decrypting_item_please_wait,
                item.displayName
            )
            try {
                vaultManager.decryptToPreviewFile(item)
                    .onSuccess { file ->
                        fullPreviewFiles.value = fullPreviewFiles.value + (item.id to file)
                    }
                    .onFailure { err ->
                        val detail = err.message
                        val msg = if (detail != null) {
                            UiText.DynamicString(detail)
                        } else {
                            UiText.StringResource(com.nizhal.gallery.core.ui.R.string.failed_to_decrypt_preview)
                        }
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
        if (appLockManager.vaultSessionMode.value != VaultSessionMode.REAL) return
        viewModelScope.launch {
            processingMessage.value = UiText.StringResource(
                com.nizhal.gallery.core.ui.R.string.encrypting_please_wait,
                items.size
            )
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
            val successfullyEncrypted = items.filter { it.id in succeededIds }
            processingMessage.value = null

            if (batch.failures.isNotEmpty() && successfullyEncrypted.isNotEmpty()) {
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(
                            com.nizhal.gallery.core.ui.R.string.vault_partial_verification_failed,
                            batch.failures.size
                        )
                    )
                )
            }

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
                                UiText.StringResource(
                                    com.nizhal.gallery.core.ui.R.string.vault_encrypted_confirm_public_delete,
                                    successfullyEncrypted.size
                                )
                            )
                        )
                        _events.emit(PrivacyEvent.LaunchIntentSender(outcome.intentSender))
                    }
                    is DeleteRequestOutcome.Completed -> {
                        _events.emit(
                            PrivacyEvent.ShowMessage(
                                UiText.StringResource(
                                    com.nizhal.gallery.core.ui.R.string.encrypted_files_in_vault_count,
                                    successfullyEncrypted.size
                                )
                            )
                        )
                    }
                    is DeleteRequestOutcome.Failed -> {
                        _events.emit(
                            PrivacyEvent.ShowMessage(
                                UiText.StringResource(com.nizhal.gallery.core.ui.R.string.vault_encrypted_public_kept)
                            )
                        )
                    }
                }
            } else {
                val reason = batch.failures.values.firstOrNull()
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        if (reason != null) {
                            UiText.StringResource(
                                com.nizhal.gallery.core.ui.R.string.vault_verification_failed_reason,
                                reason
                            )
                        } else {
                            UiText.StringResource(com.nizhal.gallery.core.ui.R.string.vault_encrypt_failed_selected)
                        }
                    )
                )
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
        if (appLockManager.vaultSessionMode.value != VaultSessionMode.REAL) return
        viewModelScope.launch {
            if (decryptingItemIds.value.isNotEmpty() || processingMessage.value != null) {
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(com.nizhal.gallery.core.ui.R.string.wait_decrypt_before_restore)
                    )
                )
                return@launch
            }
            processingMessage.value = UiText.StringResource(
                com.nizhal.gallery.core.ui.R.string.restoring_please_wait,
                items.size
            )
            var successCount = 0
            var firstFailureMessage: String? = null
            items.forEach { item ->
                vaultManager.exportBackToGallery(item)
                    .onSuccess {
                        successCount++
                        fullPreviewFiles.value = fullPreviewFiles.value - item.id
                    }
                    .onFailure { err ->
                        if (firstFailureMessage == null) {
                            firstFailureMessage = err.message
                        }
                    }
            }
            if (successCount > 0) {
                mediaRepository.refreshMedia()
            }
            selectedVaultIds.value = emptySet()
            processingMessage.value = null
            if (successCount == items.size) {
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(com.nizhal.gallery.core.ui.R.string.restored_files_count, successCount)
                    )
                )
            } else {
                val detail = firstFailureMessage?.let { ": $it" }.orEmpty()
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(
                            com.nizhal.gallery.core.ui.R.string.restored_partial_count,
                            successCount,
                            items.size,
                            detail
                        )
                    )
                )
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

    fun rebuildVaultIndex() {
        if (processingMessage.value != null) return
        viewModelScope.launch {
            processingMessage.value = UiText.StringResource(com.nizhal.gallery.core.ui.R.string.rebuilding_vault_index)
            val result = vaultManager.rebuildVaultIndex()
            processingMessage.value = null
            result
                .onSuccess { summary ->
                    _events.emit(
                        PrivacyEvent.ShowMessage(
                            UiText.StringResource(
                                resId = com.nizhal.gallery.core.ui.R.string.rebuild_vault_index_result,
                                summary.scannedArchives,
                                summary.restoredCount,
                                summary.alreadyIndexedCount
                            )
                        )
                    )
                }
                .onFailure {
                    _events.emit(
                        PrivacyEvent.ShowMessage(
                            UiText.StringResource(
                                resId = com.nizhal.gallery.core.ui.R.string.rebuild_vault_index_failed
                            )
                        )
                    )
                }
        }
    }

    private fun deleteItemsFromVault(items: List<VaultMediaEntity>) {
        if (appLockManager.vaultSessionMode.value != VaultSessionMode.REAL) return
        viewModelScope.launch {
            processingMessage.value = UiText.StringResource(
                com.nizhal.gallery.core.ui.R.string.removing_encrypted_files_wait,
                items.size
            )
            var deletedCount = 0
            items.forEach { item ->
                if (vaultManager.deleteVaultItem(item.id)) {
                    deletedCount++
                    fullPreviewFiles.value = fullPreviewFiles.value - item.id
                }
            }
            selectedVaultIds.value = emptySet()
            processingMessage.value = null
            _events.emit(
                PrivacyEvent.ShowMessage(
                    UiText.StringResource(com.nizhal.gallery.core.ui.R.string.deleted_from_vault_count, deletedCount)
                )
            )
        }
    }

    fun onSystemConfirmResult(confirmed: Boolean) {
        if (!confirmed) {
            mediaRepository.clearPendingSystemConfirmation()
            return
        }
        viewModelScope.launch {
            when (val outcome = mediaRepository.completePendingSystemConfirmation()) {
                is DeleteRequestOutcome.RequiresConfirmation -> {
                    _events.emit(PrivacyEvent.LaunchIntentSender(outcome.intentSender))
                }
                is DeleteRequestOutcome.Completed -> {
                    mediaRepository.refreshMedia()
                }
                is DeleteRequestOutcome.Failed -> {
                    _events.emit(PrivacyEvent.ShowMessage(outcome.error))
                }
            }
        }
    }

    fun unlockVaultForVerifiedBackup() {
        appLockManager.promoteStagedVmkToVaultUnlock()
        securityRevision.value += 1
    }

    fun clearBackupInspection() {
        _backupInspection.value = null
    }

    fun setDecoyPin(decoyPin: String, verified: Boolean = false) {
        viewModelScope.launch {
            if (appLockManager.hasPinConfigured() && !verified) {
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(com.nizhal.gallery.core.ui.R.string.verify_pin_for_decoy)
                    )
                )
                return@launch
            }
            if (appLockManager.vaultSessionMode.value == VaultSessionMode.DECOY) return@launch
            runCatching {
                appLockManager.setDecoyPinOffMain(decoyPin)
            }.onSuccess {
                securityRevision.value += 1
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(com.nizhal.gallery.core.ui.R.string.decoy_pin_saved_msg)
                    )
                )
            }.onFailure { err ->
                _events.emit(PrivacyEvent.ShowMessage(UiText.DynamicString(err.message ?: "Invalid Decoy PIN")))
            }
        }
    }

    fun disableDecoyPin(verified: Boolean = false) {
        viewModelScope.launch {
            if (appLockManager.hasPinConfigured() && !verified) {
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(com.nizhal.gallery.core.ui.R.string.verify_pin_for_decoy)
                    )
                )
                return@launch
            }
            if (appLockManager.vaultSessionMode.value == VaultSessionMode.DECOY) return@launch
            appLockManager.clearDecoyPin()
            securityRevision.value += 1
            _events.emit(
                PrivacyEvent.ShowMessage(
                    UiText.StringResource(com.nizhal.gallery.core.ui.R.string.decoy_pin_removed_msg)
                )
            )
        }
    }

    fun exportVaultBackup(destinationUri: Uri, passphrase: CharArray) {
        if (appLockManager.vaultSessionMode.value == VaultSessionMode.DECOY) {
            passphrase.fill('\u0000')
            return
        }
        val manager = backupManager ?: return
        viewModelScope.launch {
            processingMessage.value = UiText.StringResource(com.nizhal.gallery.core.ui.R.string.vault_backup_in_progress)
            val result = manager.exportBackup(destinationUri, passphrase)
            processingMessage.value = null
            result.onSuccess { summary ->
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(com.nizhal.gallery.core.ui.R.string.vault_backup_export_success, summary.entryCount)
                    )
                )
            }.onFailure { err ->
                val detail = err.message ?: "Backup failed"
                _events.emit(PrivacyEvent.ShowMessage(UiText.DynamicString(detail)))
            }
        }
    }

    fun inspectVaultBackup(sourceUri: Uri, passphrase: CharArray) {
        if (appLockManager.vaultSessionMode.value == VaultSessionMode.DECOY) {
            passphrase.fill('\u0000')
            return
        }
        val manager = backupManager ?: return
        viewModelScope.launch {
            processingMessage.value = UiText.StringResource(com.nizhal.gallery.core.ui.R.string.vault_restore_in_progress)
            val result = manager.inspectBackup(sourceUri, passphrase)
            processingMessage.value = null
            result.onSuccess { inspection ->
                _backupInspection.value = inspection
            }.onFailure { err ->
                _backupInspection.value = null
                val detail = err.message ?: "Unable to verify backup"
                _events.emit(PrivacyEvent.ShowMessage(UiText.DynamicString(detail)))
            }
        }
    }

    fun restoreVaultBackup(sourceUri: Uri, passphrase: CharArray) {
        if (appLockManager.vaultSessionMode.value == VaultSessionMode.DECOY) {
            passphrase.fill('\u0000')
            return
        }
        val manager = backupManager ?: return
        viewModelScope.launch {
            processingMessage.value = UiText.StringResource(com.nizhal.gallery.core.ui.R.string.vault_restore_in_progress)
            val result = manager.restoreBackup(sourceUri, passphrase)
            processingMessage.value = null
            _backupInspection.value = null
            result.onSuccess { summary ->
                _events.emit(
                    PrivacyEvent.ShowMessage(
                        UiText.StringResource(com.nizhal.gallery.core.ui.R.string.vault_backup_restore_success, summary.entryCount)
                    )
                )
            }.onFailure { err ->
                val detail = err.message ?: "Backup restore failed"
                _events.emit(PrivacyEvent.ShowMessage(UiText.DynamicString(detail)))
            }
        }
    }
}

private data class QuadMeta(
    val first: Set<Long>,
    val second: Map<Long, UiText>,
    val third: LockoutState,
    val fourth: Boolean,
    val fifth: Boolean,
    val sixth: Boolean
)

private data class TransientMeta(
    val msg: UiText?,
    val err: UiText?,
    val rev: Int,
    val decryptIds: Set<Long>,
    val previewErrors: Map<Long, UiText>,
    val lockoutState: LockoutState,
    val lockResetRequiredNotice: Boolean,
    val isLockStoreCorrupted: Boolean,
    val isBiometricKeyInvalidated: Boolean
)

private data class TransientPrivacyState(
    val recoveryCode: String?,
    val isRecoveryExported: Boolean,
    val fulls: Map<Long, File>,
    val previewErrors: Map<Long, UiText>,
    val selectedIds: Set<Long>,
    val processingMessage: UiText?,
    val pinError: UiText?,
    val revision: Int,
    val decryptingItemIds: Set<Long>,
    val lockoutState: LockoutState,
    val lockResetRequiredNotice: Boolean,
    val isLockStoreCorrupted: Boolean,
    val isBiometricKeyInvalidated: Boolean
)
