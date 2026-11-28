package com.nizhal.gallery.core.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.annotation.VisibleForTesting
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

@Singleton
class AppLockManager @VisibleForTesting internal constructor(
    private val context: Context,
    private val overridePrefs: SharedPreferences?
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context, null)

    @Suppress("DEPRECATION")
    private val prefs: SharedPreferences by lazy {
        overridePrefs ?: run {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "nizhal_secure_lock_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
    }

    private val _isAppUnlocked = MutableStateFlow(true)
    val isAppUnlocked: StateFlow<Boolean> = _isAppUnlocked.asStateFlow()

    private val _isVaultUnlocked = MutableStateFlow(false)
    val isVaultUnlocked: StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()

    private var lastBackgroundTimestamp: Long = 0L
    private var lastVaultExitTimestamp: Long = 0L

    fun hasPinConfigured(): Boolean {
        return !prefs.getString(KEY_PIN_HASH, null).isNullOrBlank()
    }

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
            .apply()

        // Configuring/updating PIN unlocks the active session safely without cross-unlocking Vault from App lock
        _isAppUnlocked.value = true
        _isVaultUnlocked.value = true
        lastVaultExitTimestamp = 0L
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
        val saltB64 = prefs.getString(KEY_PIN_SALT, null) ?: return false
        val expectedHashB64 = prefs.getString(KEY_PIN_HASH, null) ?: return false
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val expectedHash = Base64.decode(expectedHashB64, Base64.NO_WRAP)
        val actualHash = pbkdf2Hash(pin.toCharArray(), salt)
        return MessageDigest.isEqual(expectedHash, actualHash)
    }

    fun verifyPin(pin: String, target: LockTarget = LockTarget.VAULT): Boolean {
        val matches = checkCurrentPin(pin)
        if (matches) {
            if (prefs.getInt(KEY_PIN_LENGTH, 0) == 0 && pin.length in 4..8) {
                prefs.edit().putInt(KEY_PIN_LENGTH, pin.length).apply()
            }
            applyUnlock(target)
        }
        return matches
    }

    fun checkRecoveryCode(code: String): Boolean {
        val normalized = code.trim().uppercase()
        val saltB64 = prefs.getString(KEY_RECOVERY_SALT, null) ?: return false
        val expectedHashB64 = prefs.getString(KEY_RECOVERY_HASH, null) ?: return false
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val expectedHash = Base64.decode(expectedHashB64, Base64.NO_WRAP)
        val actualHash = pbkdf2Hash(normalized.toCharArray(), salt)
        return MessageDigest.isEqual(expectedHash, actualHash)
    }

    fun checkSecurityAnswers(a1: String, a2: String): Boolean {
        val s1B64 = prefs.getString(KEY_SQ_A1_SALT, null) ?: return false
        val h1B64 = prefs.getString(KEY_SQ_A1_HASH, null) ?: return false
        val s2B64 = prefs.getString(KEY_SQ_A2_SALT, null) ?: return false
        val h2B64 = prefs.getString(KEY_SQ_A2_HASH, null) ?: return false

        val expected1 = Base64.decode(h1B64, Base64.NO_WRAP)
        val actual1 = pbkdf2Hash(normalizeAnswer(a1).toCharArray(), Base64.decode(s1B64, Base64.NO_WRAP))
        val expected2 = Base64.decode(h2B64, Base64.NO_WRAP)
        val actual2 = pbkdf2Hash(normalizeAnswer(a2).toCharArray(), Base64.decode(s2B64, Base64.NO_WRAP))

        return MessageDigest.isEqual(expected1, actual1) && MessageDigest.isEqual(expected2, actual2)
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
            .apply()
        _isAppUnlocked.value = true
        _isVaultUnlocked.value = false
    }

    fun markUnlockedViaBiometric(target: LockTarget = LockTarget.VAULT) {
        applyUnlock(target)
    }

    private fun applyUnlock(target: LockTarget) {
        when (target) {
            LockTarget.APP -> _isAppUnlocked.value = true
            // Unlocking the Private Vault does not force-unlock an independent App lock, and resets Vault timer
            LockTarget.VAULT -> {
                _isVaultUnlocked.value = true
                lastVaultExitTimestamp = 0L
            }
        }
    }

    fun lockApp() {
        if (hasPinConfigured()) {
            _isAppUnlocked.value = false
        }
        _isVaultUnlocked.value = false
        lastVaultExitTimestamp = 0L
    }

    fun lockVault() {
        _isVaultUnlocked.value = false
        lastVaultExitTimestamp = 0L
    }

    fun onVaultScreenEntered(autoLockSeconds: Int) {
        enforceVaultTimeoutIfExpired(autoLockSeconds)
        if (_isVaultUnlocked.value) {
            lastVaultExitTimestamp = 0L
        }
    }

    fun onVaultScreenLeft(autoLockSeconds: Int) {
        if (!hasPinConfigured()) return
        if (autoLockSeconds == 0) {
            _isVaultUnlocked.value = false
            lastVaultExitTimestamp = 0L
        } else if (_isVaultUnlocked.value) {
            lastVaultExitTimestamp = System.currentTimeMillis()
        }
    }

    fun enforceVaultTimeoutIfExpired(autoLockSeconds: Int) {
        if (!_isVaultUnlocked.value) return
        if (autoLockSeconds == 0 && (lastVaultExitTimestamp > 0L || lastBackgroundTimestamp > 0L)) {
            _isVaultUnlocked.value = false
            lastVaultExitTimestamp = 0L
            return
        }
        if (autoLockSeconds > 0 && lastVaultExitTimestamp > 0L) {
            val elapsedSec = (System.currentTimeMillis() - lastVaultExitTimestamp) / 1000L
            if (elapsedSec >= autoLockSeconds) {
                _isVaultUnlocked.value = false
                lastVaultExitTimestamp = 0L
            }
        }
    }

    fun onAppBackgrounded(autoLockSeconds: Int = -1) {
        val now = System.currentTimeMillis()
        lastBackgroundTimestamp = now
        if (autoLockSeconds == 0) {
            _isVaultUnlocked.value = false
            lastVaultExitTimestamp = 0L
        } else if (_isVaultUnlocked.value) {
            lastVaultExitTimestamp = now
        }
    }

    fun onAppForegrounded(appLockEnabled: Boolean, autoLockSeconds: Int) {
        if (appLockEnabled && hasPinConfigured()) {
            _isAppUnlocked.value = false
        }
        enforceVaultTimeoutIfExpired(autoLockSeconds)
        if (lastBackgroundTimestamp > 0L && _isVaultUnlocked.value) {
            val elapsedSec = (System.currentTimeMillis() - lastBackgroundTimestamp) / 1000L
            if (autoLockSeconds >= 0 && elapsedSec >= autoLockSeconds) {
                _isVaultUnlocked.value = false
                lastVaultExitTimestamp = 0L
            }
        }
    }

    private fun normalizeAnswer(answer: String): String = answer.trim().lowercase()

    private fun pbkdf2Hash(chars: CharArray, salt: ByteArray): ByteArray {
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
    }
}
