package com.nizhal.gallery.core.security

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import androidx.annotation.VisibleForTesting
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject
import javax.inject.Singleton

enum class LockTarget {
    APP,
    VAULT
}

enum class SecurityQuestionValidationError {
    EMPTY_QUESTIONS,
    QUESTIONS_EQUAL,
    ANSWER_TOO_SHORT,
    ANSWERS_EQUAL,
    ANSWER_IN_QUESTION
}

data class LockoutState(
    val failedAttempts: Int = 0,
    val remainingLockoutMs: Long = 0L
) {
    val isLockedOut: Boolean get() = remainingLockoutMs > 0L
    val remainingSecondsCeil: Long get() = if (remainingLockoutMs <= 0L) 0L else (remainingLockoutMs + 999L) / 1000L
}

@Singleton
class AppLockManager @VisibleForTesting internal constructor(
    private val context: Context,
    private val overridePrefs: SharedPreferences?,
    private val elapsedRealtimeProvider: () -> Long,
    private val bootCountProvider: () -> Int,
    private val targetPbkdf2Iterations: Int
) {
    @VisibleForTesting
    internal constructor(
        context: Context,
        overridePrefs: SharedPreferences?,
        elapsedRealtimeProvider: () -> Long,
        bootCountProvider: () -> Int
    ) : this(
        context = context,
        overridePrefs = overridePrefs,
        elapsedRealtimeProvider = elapsedRealtimeProvider,
        bootCountProvider = bootCountProvider,
        targetPbkdf2Iterations = CURRENT_PBKDF2_ITERATIONS
    )

    @VisibleForTesting
    internal constructor(
        context: Context,
        overridePrefs: SharedPreferences?
    ) : this(
        context = context,
        overridePrefs = overridePrefs,
        elapsedRealtimeProvider = { SystemClock.elapsedRealtime() },
        bootCountProvider = { readDeviceBootCount(context) },
        targetPbkdf2Iterations = CURRENT_PBKDF2_ITERATIONS
    )

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        context = context,
        overridePrefs = null,
        elapsedRealtimeProvider = { SystemClock.elapsedRealtime() },
        bootCountProvider = { readDeviceBootCount(context) },
        targetPbkdf2Iterations = CURRENT_PBKDF2_ITERATIONS
    )

    internal val secureStore: SecureLockStore? = if (overridePrefs == null) {
        SecureLockStore(context)
    } else {
        null
    }

    private val prefs: SharedPreferences
        get() = overridePrefs ?: checkNotNull(secureStore) { "AppLockManager requires overridePrefs or secureStore" }

    val lockResetRequiredNotice: StateFlow<Boolean>
        get() = secureStore?.lockResetRequiredNotice ?: noResetNoticeFlow

    private val noResetNoticeFlow = MutableStateFlow(false).asStateFlow()

    /**
     * Initializes encrypted lock preferences off the caller's UI thread and runs one-time
     * migration or corruption recovery without crashing app startup.
     */
    suspend fun warmUp() = withContext(Dispatchers.IO) {
        secureStore?.warmUp()
        _isAppUnlocked.value = computeColdStartUnlockedState()
        refreshLockoutState()
    }

    fun acknowledgeLockResetNotice() {
        secureStore?.acknowledgeResetNotice()
    }

    fun setAppLockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_APP_LOCK_ENABLED, enabled).commit()
        if (!enabled) {
            _isAppUnlocked.value = true
        }
    }

    fun syncAppLockEnabled(enabled: Boolean) {
        if (prefs.getBoolean(KEY_APP_LOCK_ENABLED, false) != enabled) {
            prefs.edit().putBoolean(KEY_APP_LOCK_ENABLED, enabled).commit()
        }
    }

    private fun computeColdStartUnlockedState(): Boolean {
        if (!hasPinConfigured()) return true
        val appLockEnabled = prefs.getBoolean(KEY_APP_LOCK_ENABLED, false)
        return !appLockEnabled
    }

    private val _isAppUnlocked: MutableStateFlow<Boolean> by lazy {
        MutableStateFlow(computeColdStartUnlockedState())
    }
    val isAppUnlocked: StateFlow<Boolean> get() = _isAppUnlocked.asStateFlow()

    private val _isVaultUnlocked = MutableStateFlow(false)
    val isVaultUnlocked: StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()

    private val _lockoutState: MutableStateFlow<LockoutState> by lazy {
        MutableStateFlow(computeAndSyncLockoutState())
    }
    val lockoutState: StateFlow<LockoutState> get() = _lockoutState.asStateFlow()

    @VisibleForTesting
    internal var pbkdf2InvocationCount: Int = 0
        private set

    private var lastBackgroundTimestamp: Long = UNSET_TIMESTAMP
    private var lastVaultExitTimestamp: Long = UNSET_TIMESTAMP

    fun hasPinConfigured(): Boolean {
        return !prefs.getString(KEY_PIN_HASH, null).isNullOrBlank()
    }

    /**
     * Returns configured PIN length. Preserves legacy 4..8 range (e.g., 5/7/8-digit PINs created
     * by earlier versions) while new PIN creation in [setPin] is strictly 4 or 6 digits.
     */
    fun getConfiguredPinLength(): Int {
        val saved = prefs.getInt(KEY_PIN_LENGTH, 0)
        return if (saved in 4..8) saved else 4
    }

    fun hasRecoveryCodeConfigured(): Boolean {
        return !prefs.getString(KEY_RECOVERY_HASH, null).isNullOrBlank()
    }

    fun hasSecurityQuestionsConfigured(): Boolean {
        return !prefs.getString(KEY_SQ_Q1, null).isNullOrBlank() &&
            !prefs.getString(KEY_SQ_A1_HASH, null).isNullOrBlank() &&
            !prefs.getString(KEY_SQ_Q2, null).isNullOrBlank() &&
            !prefs.getString(KEY_SQ_A2_HASH, null).isNullOrBlank()
    }

    fun getSecurityQuestions(): Pair<String, String>? {
        val q1 = prefs.getString(KEY_SQ_Q1, null)?.takeIf { it.isNotBlank() } ?: return null
        val q2 = prefs.getString(KEY_SQ_Q2, null)?.takeIf { it.isNotBlank() } ?: return null
        return q1 to q2
    }

    fun refreshLockoutState(): LockoutState {
        val synced = computeAndSyncLockoutState()
        _lockoutState.value = synced
        return synced
    }

    fun getRemainingLockoutMs(): Long = refreshLockoutState().remainingLockoutMs

    fun isLockedOut(): Boolean = refreshLockoutState().isLockedOut

    /**
     * Stores a salted PBKDF2-HMAC-SHA256 hash of a 4- or 6-digit [pin] and returns a freshly
     * generated one-time offline recovery code.
     */
    fun setPin(pin: String): String {
        require((pin.length == 4 || pin.length == 6) && pin.all { it.isDigit() }) {
            "PIN must be strictly 4 or 6 digits"
        }
        val pinRecord = encodeVersionedHash(pin.toCharArray())
        val recoveryCode = generateRecoveryCode()
        val recoveryRecord = encodeVersionedHash(recoveryCode.toCharArray())

        prefs.edit()
            .remove(KEY_PIN_SALT)
            .putString(KEY_PIN_HASH, pinRecord)
            .putInt(KEY_PIN_LENGTH, pin.length)
            .remove(KEY_RECOVERY_SALT)
            .putString(KEY_RECOVERY_HASH, recoveryRecord)
            .remove(KEY_FAILED_ATTEMPTS)
            .remove(KEY_LOCKED_UNTIL_ELAPSED_MS)
            .remove(KEY_LOCKOUT_STARTED_ELAPSED_MS)
            .remove(KEY_LOCKOUT_DURATION_MS)
            .remove(KEY_LOCKOUT_BOOT_COUNT)
            .commit()

        _lockoutState.value = LockoutState(failedAttempts = 0, remainingLockoutMs = 0L)
        // Configuring/updating PIN unlocks the active session safely without cross-unlocking Vault from App lock
        _isAppUnlocked.value = true
        _isVaultUnlocked.value = true
        lastVaultExitTimestamp = UNSET_TIMESTAMP
        lastBackgroundTimestamp = UNSET_TIMESTAMP
        return recoveryCode
    }

    suspend fun setPinOffMain(pin: String): String = withContext(Dispatchers.Default) {
        setPin(pin)
    }

    fun validateSecurityQuestions(
        q1: String,
        a1: String,
        q2: String,
        a2: String
    ): SecurityQuestionValidationError? {
        val cleanQ1 = q1.trim()
        val cleanQ2 = q2.trim()
        val normQ1 = normalizeAnswer(cleanQ1)
        val normQ2 = normalizeAnswer(cleanQ2)
        val cleanA1 = normalizeAnswer(a1)
        val cleanA2 = normalizeAnswer(a2)
        if (cleanQ1.isBlank() || cleanQ2.isBlank()) return SecurityQuestionValidationError.EMPTY_QUESTIONS
        if (normQ1 == normQ2) return SecurityQuestionValidationError.QUESTIONS_EQUAL
        if (cleanA1.length < MIN_SECURITY_ANSWER_LENGTH || cleanA2.length < MIN_SECURITY_ANSWER_LENGTH) {
            return SecurityQuestionValidationError.ANSWER_TOO_SHORT
        }
        if (cleanA1 == cleanA2) return SecurityQuestionValidationError.ANSWERS_EQUAL
        if (normQ1.contains(cleanA1) || normQ2.contains(cleanA1) ||
            normQ1.contains(cleanA2) || normQ2.contains(cleanA2)
        ) {
            return SecurityQuestionValidationError.ANSWER_IN_QUESTION
        }
        return null
    }

    fun setSecurityQuestions(q1: String, a1: String, q2: String, a2: String) {
        validateSecurityQuestions(q1, a1, q2, a2)?.let { error ->
            val message = when (error) {
                SecurityQuestionValidationError.EMPTY_QUESTIONS -> "Security questions cannot be empty"
                SecurityQuestionValidationError.QUESTIONS_EQUAL -> "Security questions must be distinct"
                SecurityQuestionValidationError.ANSWER_TOO_SHORT ->
                    "Security answers must be at least $MIN_SECURITY_ANSWER_LENGTH characters"
                SecurityQuestionValidationError.ANSWERS_EQUAL -> "Security answers must be distinct"
                SecurityQuestionValidationError.ANSWER_IN_QUESTION ->
                    "Security answers must not match or appear inside the question text"
            }
            throw IllegalArgumentException(message)
        }
        val cleanQ1 = q1.trim()
        val cleanQ2 = q2.trim()
        val cleanA1 = normalizeAnswer(a1)
        val cleanA2 = normalizeAnswer(a2)

        val a1Record = encodeVersionedHash(cleanA1.toCharArray())
        val a2Record = encodeVersionedHash(cleanA2.toCharArray())

        prefs.edit()
            .putString(KEY_SQ_Q1, cleanQ1)
            .remove(KEY_SQ_A1_SALT)
            .putString(KEY_SQ_A1_HASH, a1Record)
            .putString(KEY_SQ_Q2, cleanQ2)
            .remove(KEY_SQ_A2_SALT)
            .putString(KEY_SQ_A2_HASH, a2Record)
            .apply()
    }

    suspend fun setSecurityQuestionsOffMain(q1: String, a1: String, q2: String, a2: String) =
        withContext(Dispatchers.Default) {
            setSecurityQuestions(q1, a1, q2, a2)
        }

    /**
     * Checks [pin] against the stored hash without changing unlock flags.
     */
    fun checkCurrentPin(pin: String): Boolean {
        if (refreshLockoutState().isLockedOut) return false
        val storedRecord = prefs.getString(KEY_PIN_HASH, null) ?: return false
        val legacySalt = prefs.getString(KEY_PIN_SALT, null)
        val (matches, needsUpgrade) = verifyHashRecord(pin.toCharArray(), storedRecord, legacySalt)
        if (matches) {
            if (needsUpgrade) {
                prefs.edit()
                    .remove(KEY_PIN_SALT)
                    .putString(KEY_PIN_HASH, encodeVersionedHash(pin.toCharArray()))
                    .commit()
            }
            resetLockoutFailures()
        } else {
            recordLockoutFailure()
        }
        return matches
    }

    suspend fun checkCurrentPinOffMain(pin: String): Boolean = withContext(Dispatchers.Default) {
        checkCurrentPin(pin)
    }

    fun verifyPin(pin: String, target: LockTarget = LockTarget.VAULT): Boolean {
        val matches = checkCurrentPin(pin)
        if (matches) {
            // Preserve legacy 4..8-digit PINs (including 5/7/8-digit PINs) on upgrade/migration
            if (prefs.getInt(KEY_PIN_LENGTH, 0) == 0 && pin.length in 4..8) {
                prefs.edit().putInt(KEY_PIN_LENGTH, pin.length).apply()
            }
            applyUnlock(target)
        }
        return matches
    }

    suspend fun verifyPinOffMain(pin: String, target: LockTarget = LockTarget.VAULT): Boolean =
        withContext(Dispatchers.Default) {
            verifyPin(pin, target)
        }

    fun checkRecoveryCode(code: String): Boolean {
        if (refreshLockoutState().isLockedOut) return false
        val normalized = code.trim().uppercase()
        val storedRecord = prefs.getString(KEY_RECOVERY_HASH, null) ?: return false
        val legacySalt = prefs.getString(KEY_RECOVERY_SALT, null)
        val (matches, needsUpgrade) = verifyHashRecord(normalized.toCharArray(), storedRecord, legacySalt)
        if (matches) {
            if (needsUpgrade) {
                prefs.edit()
                    .remove(KEY_RECOVERY_SALT)
                    .putString(KEY_RECOVERY_HASH, encodeVersionedHash(normalized.toCharArray()))
                    .commit()
            }
            resetLockoutFailures()
        } else {
            recordLockoutFailure()
        }
        return matches
    }

    suspend fun checkRecoveryCodeOffMain(code: String): Boolean = withContext(Dispatchers.Default) {
        checkRecoveryCode(code)
    }

    fun checkSecurityAnswers(a1: String, a2: String): Boolean {
        if (refreshLockoutState().isLockedOut) return false
        val r1 = prefs.getString(KEY_SQ_A1_HASH, null) ?: return false
        val s1 = prefs.getString(KEY_SQ_A1_SALT, null)
        val r2 = prefs.getString(KEY_SQ_A2_HASH, null) ?: return false
        val s2 = prefs.getString(KEY_SQ_A2_SALT, null)

        val norm1 = normalizeAnswer(a1)
        val norm2 = normalizeAnswer(a2)
        val (m1, u1) = verifyHashRecord(norm1.toCharArray(), r1, s1)
        val (m2, u2) = verifyHashRecord(norm2.toCharArray(), r2, s2)
        val matches = m1 && m2
        if (matches) {
            if (u1 || u2) {
                prefs.edit()
                    .apply {
                        if (u1) {
                            remove(KEY_SQ_A1_SALT)
                            putString(KEY_SQ_A1_HASH, encodeVersionedHash(norm1.toCharArray()))
                        }
                        if (u2) {
                            remove(KEY_SQ_A2_SALT)
                            putString(KEY_SQ_A2_HASH, encodeVersionedHash(norm2.toCharArray()))
                        }
                    }
                    .commit()
            }
            resetLockoutFailures()
        } else {
            recordLockoutFailure()
        }
        return matches
    }

    suspend fun checkSecurityAnswersOffMain(a1: String, a2: String): Boolean =
        withContext(Dispatchers.Default) {
            checkSecurityAnswers(a1, a2)
        }

    fun verifyRecoveryCode(code: String, target: LockTarget = LockTarget.VAULT): Boolean {
        val matches = checkRecoveryCode(code)
        if (matches) {
            applyUnlock(target)
        }
        return matches
    }

    suspend fun verifyRecoveryCodeOffMain(code: String, target: LockTarget = LockTarget.VAULT): Boolean =
        withContext(Dispatchers.Default) {
            verifyRecoveryCode(code, target)
        }

    fun verifySecurityAnswers(a1: String, a2: String, target: LockTarget = LockTarget.VAULT): Boolean {
        val matches = checkSecurityAnswers(a1, a2)
        if (matches) {
            applyUnlock(target)
        }
        return matches
    }

    suspend fun verifySecurityAnswersOffMain(
        a1: String,
        a2: String,
        target: LockTarget = LockTarget.VAULT
    ): Boolean = withContext(Dispatchers.Default) {
        verifySecurityAnswers(a1, a2, target)
    }

    fun clearPin() {
        prefs.edit()
            .remove(KEY_PIN_SALT)
            .remove(KEY_PIN_HASH)
            .remove(KEY_PIN_LENGTH)
            .remove(KEY_RECOVERY_SALT)
            .remove(KEY_RECOVERY_HASH)
            .remove(KEY_SQ_Q1)
            .remove(KEY_SQ_A1_SALT)
            .remove(KEY_SQ_A1_HASH)
            .remove(KEY_SQ_Q2)
            .remove(KEY_SQ_A2_SALT)
            .remove(KEY_SQ_A2_HASH)
            .remove(KEY_FAILED_ATTEMPTS)
            .remove(KEY_LOCKED_UNTIL_ELAPSED_MS)
            .remove(KEY_LOCKOUT_STARTED_ELAPSED_MS)
            .remove(KEY_LOCKOUT_DURATION_MS)
            .remove(KEY_LOCKOUT_BOOT_COUNT)
            .remove(KEY_APP_LOCK_ENABLED)
            .commit()
        _lockoutState.value = LockoutState(failedAttempts = 0, remainingLockoutMs = 0L)
        _isAppUnlocked.value = true
        setVaultLocked()
    }

    fun markUnlockedViaBiometric(target: LockTarget = LockTarget.VAULT) {
        resetLockoutFailures()
        applyUnlock(target)
    }

    private fun computeAndSyncLockoutState(): LockoutState {
        val attempts = prefs.getInt(KEY_FAILED_ATTEMPTS, 0).coerceAtLeast(0)
        val lockedUntil = prefs.getLong(KEY_LOCKED_UNTIL_ELAPSED_MS, 0L)
        val startedAt = prefs.getLong(KEY_LOCKOUT_STARTED_ELAPSED_MS, 0L)
        val duration = prefs.getLong(KEY_LOCKOUT_DURATION_MS, 0L)
        val storedBoot = prefs.getInt(KEY_LOCKOUT_BOOT_COUNT, NO_BOOT_COUNT)

        if (lockedUntil <= 0L || duration <= 0L) {
            return LockoutState(failedAttempts = attempts, remainingLockoutMs = 0L)
        }

        val nowElapsed = elapsedRealtimeProvider()
        val currentBoot = bootCountProvider()
        val bootChanged = storedBoot != NO_BOOT_COUNT &&
            currentBoot != NO_BOOT_COUNT &&
            currentBoot != storedBoot

        // On reboot or non-monotonic elapsed clock, re-anchor the lockout window instead of bypassing it
        if (bootChanged || nowElapsed < startedAt || nowElapsed < 0L) {
            val rebasedUntil = nowElapsed + duration
            prefs.edit()
                .putLong(KEY_LOCKOUT_STARTED_ELAPSED_MS, nowElapsed)
                .putLong(KEY_LOCKED_UNTIL_ELAPSED_MS, rebasedUntil)
                .putInt(KEY_LOCKOUT_BOOT_COUNT, currentBoot)
                .commit()
            return LockoutState(failedAttempts = attempts, remainingLockoutMs = duration)
        }

        val remaining = (lockedUntil - nowElapsed).coerceAtLeast(0L)
        if (remaining == 0L) {
            // Clear deadline while keeping failedAttempts so subsequent failures escalate until a success occurs
            prefs.edit()
                .remove(KEY_LOCKED_UNTIL_ELAPSED_MS)
                .remove(KEY_LOCKOUT_STARTED_ELAPSED_MS)
                .remove(KEY_LOCKOUT_DURATION_MS)
                .remove(KEY_LOCKOUT_BOOT_COUNT)
                .commit()
        }
        return LockoutState(failedAttempts = attempts, remainingLockoutMs = remaining)
    }

    private fun recordLockoutFailure() {
        val nextAttempts = prefs.getInt(KEY_FAILED_ATTEMPTS, 0).coerceAtLeast(0) + 1
        val delayMs = lockoutDurationForAttempts(nextAttempts)
        val editor = prefs.edit().putInt(KEY_FAILED_ATTEMPTS, nextAttempts)
        if (delayMs > 0L) {
            val nowElapsed = elapsedRealtimeProvider()
            val bootCount = bootCountProvider()
            editor
                .putLong(KEY_LOCKOUT_STARTED_ELAPSED_MS, nowElapsed)
                .putLong(KEY_LOCKED_UNTIL_ELAPSED_MS, nowElapsed + delayMs)
                .putLong(KEY_LOCKOUT_DURATION_MS, delayMs)
                .putInt(KEY_LOCKOUT_BOOT_COUNT, bootCount)
        }
        editor.commit()
        _lockoutState.value = LockoutState(failedAttempts = nextAttempts, remainingLockoutMs = delayMs)
    }

    private fun resetLockoutFailures() {
        prefs.edit()
            .remove(KEY_FAILED_ATTEMPTS)
            .remove(KEY_LOCKED_UNTIL_ELAPSED_MS)
            .remove(KEY_LOCKOUT_STARTED_ELAPSED_MS)
            .remove(KEY_LOCKOUT_DURATION_MS)
            .remove(KEY_LOCKOUT_BOOT_COUNT)
            .commit()
        _lockoutState.value = LockoutState(failedAttempts = 0, remainingLockoutMs = 0L)
    }

    private fun lockoutDurationForAttempts(attempts: Int): Long = when {
        attempts < LOCKOUT_THRESHOLD -> 0L
        attempts == 5 -> 30_000L
        attempts == 6 -> 60_000L
        attempts == 7 -> 300_000L
        attempts == 8 -> 900_000L
        else -> 3_600_000L
    }

    private fun applyUnlock(target: LockTarget) {
        when (target) {
            LockTarget.APP -> _isAppUnlocked.value = true
            // Unlocking the Private Vault does not force-unlock an independent App lock, and resets Vault timer
            LockTarget.VAULT -> {
                _isVaultUnlocked.value = true
                lastVaultExitTimestamp = UNSET_TIMESTAMP
                lastBackgroundTimestamp = UNSET_TIMESTAMP
            }
        }
    }

    private fun setVaultLocked() {
        _isVaultUnlocked.value = false
        lastVaultExitTimestamp = UNSET_TIMESTAMP
        lastBackgroundTimestamp = UNSET_TIMESTAMP
        VaultManager.wipePreviewCaches(context)
    }

    private fun isElapsedExpired(savedElapsedMs: Long, timeoutSeconds: Int): Boolean {
        if (savedElapsedMs < 0L) return false
        if (timeoutSeconds == 0) return true
        if (timeoutSeconds < 0) return false
        val deltaMs = elapsedRealtimeProvider() - savedElapsedMs
        // Monotonic clock went backwards or rolled unpredictably: lock conservatively
        if (deltaMs < 0L) return true
        return deltaMs / 1000L >= timeoutSeconds.toLong()
    }

    fun lockApp() {
        if (hasPinConfigured()) {
            _isAppUnlocked.value = false
        }
        setVaultLocked()
    }

    fun lockVault() {
        setVaultLocked()
    }

    fun onVaultScreenEntered(autoLockSeconds: Int) {
        enforceVaultTimeoutIfExpired(autoLockSeconds)
        if (_isVaultUnlocked.value) {
            lastVaultExitTimestamp = UNSET_TIMESTAMP
        }
    }

    fun onVaultScreenLeft(autoLockSeconds: Int) {
        if (!hasPinConfigured()) return
        if (autoLockSeconds == 0) {
            setVaultLocked()
        } else if (_isVaultUnlocked.value) {
            lastVaultExitTimestamp = elapsedRealtimeProvider()
        }
    }

    fun enforceVaultTimeoutIfExpired(autoLockSeconds: Int) {
        if (!_isVaultUnlocked.value) return
        if (autoLockSeconds == 0 && (lastVaultExitTimestamp >= 0L || lastBackgroundTimestamp >= 0L)) {
            setVaultLocked()
            return
        }
        if (autoLockSeconds > 0 && isElapsedExpired(lastVaultExitTimestamp, autoLockSeconds)) {
            setVaultLocked()
        }
    }

    fun onAppBackgrounded(autoLockSeconds: Int = -1) {
        val nowElapsed = elapsedRealtimeProvider()
        lastBackgroundTimestamp = nowElapsed
        if (autoLockSeconds == 0) {
            setVaultLocked()
        } else if (_isVaultUnlocked.value) {
            lastVaultExitTimestamp = nowElapsed
        }
    }

    fun onAppForegrounded(appLockEnabled: Boolean, autoLockSeconds: Int) {
        if (appLockEnabled && hasPinConfigured()) {
            _isAppUnlocked.value = false
        }
        enforceVaultTimeoutIfExpired(autoLockSeconds)
        if (lastBackgroundTimestamp >= 0L && _isVaultUnlocked.value) {
            if (autoLockSeconds >= 0 && isElapsedExpired(lastBackgroundTimestamp, autoLockSeconds)) {
                setVaultLocked()
            }
        }
        lastBackgroundTimestamp = UNSET_TIMESTAMP
    }

    private fun normalizeAnswer(answer: String): String = answer.trim().lowercase()

    private fun encodeVersionedHash(
        chars: CharArray,
        iterations: Int = targetPbkdf2Iterations
    ): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = pbkdf2Hash(chars, salt, iterations)
        return buildString {
            append(HASH_FORMAT_VERSION)
            append(':')
            append(iterations)
            append(':')
            append(Base64.encodeToString(salt, Base64.NO_WRAP))
            append(':')
            append(Base64.encodeToString(hash, Base64.NO_WRAP))
        }
    }

    private fun verifyHashRecord(
        chars: CharArray,
        storedHashOrRecord: String?,
        legacySaltB64: String?
    ): Pair<Boolean, Boolean> {
        if (storedHashOrRecord.isNullOrBlank()) return false to false
        if (storedHashOrRecord.startsWith("$HASH_FORMAT_VERSION:")) {
            val parts = storedHashOrRecord.split(':')
            if (parts.size != 4) return false to false
            val iterations = parts[1].toIntOrNull()?.takeIf { it in 10_000..5_000_000 }
                ?: return false to false
            val salt = runCatching { Base64.decode(parts[2], Base64.NO_WRAP) }.getOrNull()
                ?: return false to false
            val expectedHash = runCatching { Base64.decode(parts[3], Base64.NO_WRAP) }.getOrNull()
                ?: return false to false
            val actualHash = pbkdf2Hash(chars, salt, iterations)
            val matches = MessageDigest.isEqual(expectedHash, actualHash)
            val needsIterationSync = matches && (
                iterations < targetPbkdf2Iterations ||
                    (iterations > targetPbkdf2Iterations && targetPbkdf2Iterations == CURRENT_PBKDF2_ITERATIONS)
                )
            return matches to needsIterationSync
        }
        if (legacySaltB64.isNullOrBlank()) return false to false
        val salt = runCatching { Base64.decode(legacySaltB64, Base64.NO_WRAP) }.getOrNull()
            ?: return false to false
        val expectedHash = runCatching { Base64.decode(storedHashOrRecord, Base64.NO_WRAP) }.getOrNull()
            ?: return false to false
        val actualHash = pbkdf2Hash(chars, salt, LEGACY_PBKDF2_ITERATIONS)
        val matches = MessageDigest.isEqual(expectedHash, actualHash)
        return matches to matches
    }

    private fun pbkdf2Hash(
        chars: CharArray,
        salt: ByteArray,
        iterations: Int = targetPbkdf2Iterations
    ): ByteArray {
        pbkdf2InvocationCount += 1
        val spec = PBEKeySpec(chars, salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec)
                .encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun generateRecoveryCode(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()
        return buildString {
            repeat(12) { index ->
                if (index > 0 && index % 4 == 0) append('-')
                append(alphabet[random.nextInt(alphabet.length)])
            }
        }
    }

    companion object {
        @JvmStatic
        @VisibleForTesting(otherwise = VisibleForTesting.NONE)
        fun createForTesting(
            context: Context,
            overridePrefs: SharedPreferences,
            elapsedRealtimeProvider: () -> Long = { SystemClock.elapsedRealtime() },
            bootCountProvider: () -> Int = { readDeviceBootCount(context) },
            targetPbkdf2Iterations: Int = 10_000
        ): AppLockManager = AppLockManager(
            context = context,
            overridePrefs = overridePrefs,
            elapsedRealtimeProvider = elapsedRealtimeProvider,
            bootCountProvider = bootCountProvider,
            targetPbkdf2Iterations = targetPbkdf2Iterations
        )

        internal const val HASH_FORMAT_VERSION = "v2"
        internal const val LEGACY_PBKDF2_ITERATIONS = 65_536
        internal const val CURRENT_PBKDF2_ITERATIONS = 100_000
        internal const val MIN_SECURITY_ANSWER_LENGTH = 6
        internal const val LOCKOUT_THRESHOLD = 5
        internal const val NO_BOOT_COUNT = -1
        internal const val UNSET_TIMESTAMP = -1L

        internal const val KEY_PIN_SALT = "pin_salt"
        internal const val KEY_PIN_HASH = "pin_hash"
        internal const val KEY_PIN_LENGTH = "pin_length"
        internal const val KEY_RECOVERY_SALT = "recovery_salt"
        internal const val KEY_RECOVERY_HASH = "recovery_hash"
        internal const val KEY_SQ_Q1 = "sq_q1"
        internal const val KEY_SQ_A1_SALT = "sq_a1_salt"
        internal const val KEY_SQ_A1_HASH = "sq_a1_hash"
        internal const val KEY_SQ_Q2 = "sq_q2"
        internal const val KEY_SQ_A2_SALT = "sq_a2_salt"
        internal const val KEY_SQ_A2_HASH = "sq_a2_hash"

        internal const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        internal const val KEY_LOCKED_UNTIL_ELAPSED_MS = "locked_until_elapsed_ms"
        internal const val KEY_LOCKOUT_STARTED_ELAPSED_MS = "lockout_started_elapsed_ms"
        internal const val KEY_LOCKOUT_DURATION_MS = "lockout_duration_ms"
        internal const val KEY_LOCKOUT_BOOT_COUNT = "lockout_boot_count"
        internal const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"

        internal fun readDeviceBootCount(context: Context): Int = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, NO_BOOT_COUNT)
        }.getOrDefault(NO_BOOT_COUNT)
    }
}
