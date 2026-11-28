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
    private val bootCountProvider: () -> Int
) {
    @VisibleForTesting
    internal constructor(
        context: Context,
        overridePrefs: SharedPreferences?
    ) : this(
        context = context,
        overridePrefs = overridePrefs,
        elapsedRealtimeProvider = { SystemClock.elapsedRealtime() },
        bootCountProvider = { readDeviceBootCount(context) }
    )

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        context = context,
        overridePrefs = null,
        elapsedRealtimeProvider = { SystemClock.elapsedRealtime() },
        bootCountProvider = { readDeviceBootCount(context) }
    )

    internal val secureStore: SecureLockStore? = if (overridePrefs == null) {
        SecureLockStore(context)
    } else {
        null
    }

    private val prefs: SharedPreferences
        get() = overridePrefs ?: secureStore!!

    val lockResetRequiredNotice: StateFlow<Boolean>
        get() = secureStore?.lockResetRequiredNotice ?: noResetNoticeFlow

    private val noResetNoticeFlow = MutableStateFlow(false).asStateFlow()

    /**
     * Initializes encrypted lock preferences off the caller's UI thread and runs one-time
     * migration or corruption recovery without crashing app startup.
     */
    suspend fun warmUp() = withContext(Dispatchers.IO) {
        secureStore?.warmUp()
        refreshLockoutState()
    }

    fun acknowledgeLockResetNotice() {
        secureStore?.acknowledgeResetNotice()
    }

    private val _isAppUnlocked = MutableStateFlow(true)
    val isAppUnlocked: StateFlow<Boolean> = _isAppUnlocked.asStateFlow()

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
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = pbkdf2Hash(pin.toCharArray(), salt)
        val recoveryCode = generateRecoveryCode()
        val recoverySalt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val recoveryHash = pbkdf2Hash(recoveryCode.toCharArray(), recoverySalt)

        prefs.edit()
            .putString(KEY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .putInt(KEY_PIN_LENGTH, pin.length)
            .putString(KEY_RECOVERY_SALT, Base64.encodeToString(recoverySalt, Base64.NO_WRAP))
            .putString(KEY_RECOVERY_HASH, Base64.encodeToString(recoveryHash, Base64.NO_WRAP))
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

    fun setSecurityQuestions(q1: String, a1: String, q2: String, a2: String) {
        val cleanQ1 = q1.trim()
        val cleanQ2 = q2.trim()
        val cleanA1 = normalizeAnswer(a1)
        val cleanA2 = normalizeAnswer(a2)
        require(cleanQ1.isNotBlank() && cleanQ2.isNotBlank()) { "Security questions cannot be empty" }
        require(cleanA1.isNotBlank() && cleanA2.isNotBlank()) { "Security answers cannot be empty" }

        val s1 = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val h1 = pbkdf2Hash(cleanA1.toCharArray(), s1)
        val s2 = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val h2 = pbkdf2Hash(cleanA2.toCharArray(), s2)

        prefs.edit()
            .putString(KEY_SQ_Q1, cleanQ1)
            .putString(KEY_SQ_A1_SALT, Base64.encodeToString(s1, Base64.NO_WRAP))
            .putString(KEY_SQ_A1_HASH, Base64.encodeToString(h1, Base64.NO_WRAP))
            .putString(KEY_SQ_Q2, cleanQ2)
            .putString(KEY_SQ_A2_SALT, Base64.encodeToString(s2, Base64.NO_WRAP))
            .putString(KEY_SQ_A2_HASH, Base64.encodeToString(h2, Base64.NO_WRAP))
            .apply()
    }

    /**
     * Checks [pin] against the stored hash without changing unlock flags.
     */
    fun checkCurrentPin(pin: String): Boolean {
        if (refreshLockoutState().isLockedOut) return false
        val saltB64 = prefs.getString(KEY_PIN_SALT, null) ?: return false
        val expectedHashB64 = prefs.getString(KEY_PIN_HASH, null) ?: return false
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val expectedHash = Base64.decode(expectedHashB64, Base64.NO_WRAP)
        val actualHash = pbkdf2Hash(pin.toCharArray(), salt)
        val matches = MessageDigest.isEqual(expectedHash, actualHash)
        if (matches) {
            resetLockoutFailures()
        } else {
            recordLockoutFailure()
        }
        return matches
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

    fun checkRecoveryCode(code: String): Boolean {
        if (refreshLockoutState().isLockedOut) return false
        val normalized = code.trim().uppercase()
        val saltB64 = prefs.getString(KEY_RECOVERY_SALT, null) ?: return false
        val expectedHashB64 = prefs.getString(KEY_RECOVERY_HASH, null) ?: return false
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val expectedHash = Base64.decode(expectedHashB64, Base64.NO_WRAP)
        val actualHash = pbkdf2Hash(normalized.toCharArray(), salt)
        val matches = MessageDigest.isEqual(expectedHash, actualHash)
        if (matches) {
            resetLockoutFailures()
        } else {
            recordLockoutFailure()
        }
        return matches
    }

    fun checkSecurityAnswers(a1: String, a2: String): Boolean {
        if (refreshLockoutState().isLockedOut) return false
        val s1B64 = prefs.getString(KEY_SQ_A1_SALT, null) ?: return false
        val h1B64 = prefs.getString(KEY_SQ_A1_HASH, null) ?: return false
        val s2B64 = prefs.getString(KEY_SQ_A2_SALT, null) ?: return false
        val h2B64 = prefs.getString(KEY_SQ_A2_HASH, null) ?: return false

        val expected1 = Base64.decode(h1B64, Base64.NO_WRAP)
        val actual1 = pbkdf2Hash(normalizeAnswer(a1).toCharArray(), Base64.decode(s1B64, Base64.NO_WRAP))
        val expected2 = Base64.decode(h2B64, Base64.NO_WRAP)
        val actual2 = pbkdf2Hash(normalizeAnswer(a2).toCharArray(), Base64.decode(s2B64, Base64.NO_WRAP))

        val matches = MessageDigest.isEqual(expected1, actual1) && MessageDigest.isEqual(expected2, actual2)
        if (matches) {
            resetLockoutFailures()
        } else {
            recordLockoutFailure()
        }
        return matches
    }

    fun verifyRecoveryCode(code: String, target: LockTarget = LockTarget.VAULT): Boolean {
        val matches = checkRecoveryCode(code)
        if (matches) {
            applyUnlock(target)
        }
        return matches
    }

    fun verifySecurityAnswers(a1: String, a2: String, target: LockTarget = LockTarget.VAULT): Boolean {
        val matches = checkSecurityAnswers(a1, a2)
        if (matches) {
            applyUnlock(target)
        }
        return matches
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

    private fun pbkdf2Hash(chars: CharArray, salt: ByteArray): ByteArray {
        pbkdf2InvocationCount += 1
        val spec = PBEKeySpec(chars, salt, 65536, 256)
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

    private companion object {
        const val LOCKOUT_THRESHOLD = 5
        const val NO_BOOT_COUNT = -1
        const val UNSET_TIMESTAMP = -1L

        const val KEY_PIN_SALT = "pin_salt"
        const val KEY_PIN_HASH = "pin_hash"
        const val KEY_PIN_LENGTH = "pin_length"
        const val KEY_RECOVERY_SALT = "recovery_salt"
        const val KEY_RECOVERY_HASH = "recovery_hash"
        const val KEY_SQ_Q1 = "sq_q1"
        const val KEY_SQ_A1_SALT = "sq_a1_salt"
        const val KEY_SQ_A1_HASH = "sq_a1_hash"
        const val KEY_SQ_Q2 = "sq_q2"
        const val KEY_SQ_A2_SALT = "sq_a2_salt"
        const val KEY_SQ_A2_HASH = "sq_a2_hash"

        const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        const val KEY_LOCKED_UNTIL_ELAPSED_MS = "locked_until_elapsed_ms"
        const val KEY_LOCKOUT_STARTED_ELAPSED_MS = "lockout_started_elapsed_ms"
        const val KEY_LOCKOUT_DURATION_MS = "lockout_duration_ms"
        const val KEY_LOCKOUT_BOOT_COUNT = "lockout_boot_count"

        fun readDeviceBootCount(context: Context): Int = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, NO_BOOT_COUNT)
        }.getOrDefault(NO_BOOT_COUNT)
    }
}
