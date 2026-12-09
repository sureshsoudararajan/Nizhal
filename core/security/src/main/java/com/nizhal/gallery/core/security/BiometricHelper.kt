package com.nizhal.gallery.core.security

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.annotation.VisibleForTesting
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

enum class BiometricSessionFailure {
    NOT_ENROLLED,
    KEY_INVALIDATED,
    CRYPTO_UNAVAILABLE,
    VERIFICATION_FAILED
}

/**
 * Hardware-bound Class 3 biometric authentication helper.
 *
 * Security invariants:
 * - Unlock prompts strictly require an already-enrolled [AndroidKeyStore] AES-256-GCM key
 *   (`setUserAuthenticationRequired(true)` + `setInvalidatedByBiometricEnrollment(true)`) and a
 *   valid sealed token record.
 * - On [KeyPermanentlyInvalidatedException] or missing/corrupt token material during unlock,
 *   this helper ALWAYS fails closed and NEVER silently replaces the key or auto-enrolls a new
 *   biometric credential.
 * - Generating and sealing a new biometric key is only permitted through [showEnrollmentPrompt]
 *   after the caller has verified the user's PIN/passphrase.
 */
@Singleton
class BiometricHelper @Inject constructor(@ApplicationContext private val context: Context) {
    private val secureRandom = SecureRandom()

    @VisibleForTesting
    internal var keyStoreProvider: (() -> KeyStore)? = null

    @VisibleForTesting
    internal var unlockCipherInitHook: ((SecretKey, ByteArray) -> Cipher)? = null

    fun isBiometricAvailable(): Boolean {
        val manager = BiometricManager.from(context)
        val result = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        return result == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun isBiometricEnrolled(): Boolean {
        if (loadSealedTokenRecord() == null) return false
        return getExistingBiometricKeyOrNull() != null
    }

    fun isBiometricKeyInvalidated(): Boolean {
        val record = loadSealedTokenRecord() ?: return false
        val key = getExistingBiometricKeyOrNull() ?: return true
        return try {
            initDecryptCipher(key, record.iv)
            false
        } catch (_: KeyPermanentlyInvalidatedException) {
            true
        } catch (_: GeneralSecurityException) {
            true
        }
    }

    fun showPrompt(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        negativeButtonText: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
        onKeyInvalidated: (() -> Unit)? = null,
        onUnwrappedVmk: ((ByteArray?) -> Unit)? = null
    ) {
        val (session, failure) = prepareUnlockSession()
        if (session == null) {
            if (failure == BiometricSessionFailure.KEY_INVALIDATED ||
                failure == BiometricSessionFailure.NOT_ENROLLED
            ) {
                onKeyInvalidated?.invoke()
            }
            val msg = when (failure) {
                BiometricSessionFailure.KEY_INVALIDATED -> BIOMETRIC_KEY_INVALIDATED
                BiometricSessionFailure.NOT_ENROLLED -> BIOMETRIC_NOT_ENROLLED
                else -> BIOMETRIC_CRYPTO_UNAVAILABLE
            }
            onError(msg)
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    val authedCipher = result.cryptoObject?.cipher
                    val outcome = if (authedCipher != null) {
                        verifyAndExtractBiometricResult(authedCipher, session)
                    } else {
                        null
                    }
                    if (outcome != null && outcome.verified) {
                        onUnwrappedVmk?.invoke(outcome.unwrappedVmk)
                        onSuccess()
                    } else {
                        onError(BIOMETRIC_VERIFICATION_FAILED)
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    onError(errString.toString())
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                }
            }
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText(negativeButtonText)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        prompt.authenticate(promptInfo, BiometricPrompt.CryptoObject(session.cipher))
    }

    /**
     * Explicit biometric enrollment / re-enrollment flow.
     * Callers MUST verify the user's PIN/passphrase before invoking this method.
     */
    fun showEnrollmentPrompt(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        negativeButtonText: String,
        vmkToSeal: ByteArray? = null,
        onEnrolled: () -> Unit,
        onError: (String) -> Unit
    ) {
        val session = runCatching {
            resetBiometricKeyMaterial()
            val freshKey = generateFreshBiometricKey()
            prepareEnrollmentEncryptSession(freshKey, vmkToSeal)
        }.getOrElse { err ->
            onError(err.message ?: BIOMETRIC_CRYPTO_UNAVAILABLE)
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    val authedCipher = result.cryptoObject?.cipher
                    if (authedCipher != null && verifyBiometricCryptoResult(authedCipher, session)) {
                        onEnrolled()
                    } else {
                        resetBiometricKeyMaterial()
                        onError(BIOMETRIC_VERIFICATION_FAILED)
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    resetBiometricKeyMaterial()
                    onError(errString.toString())
                }
            }
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText(negativeButtonText)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        prompt.authenticate(promptInfo, BiometricPrompt.CryptoObject(session.cipher))
    }

    /**
     * Explicit biometric enrollment bound to [appLockManager]'s unlocked or staged VMK.
     * Refuses enrollment when a credential is configured without verified PIN/passphrase state.
     */
    fun showEnrollmentPromptForVault(
        activity: FragmentActivity,
        appLockManager: AppLockManager,
        title: String,
        subtitle: String,
        negativeButtonText: String,
        onMissingPinAuth: () -> Unit,
        onEnrolled: () -> Unit,
        onError: (String) -> Unit
    ) {
        val vmk = appLockManager.getStagedOrActiveVmkBytesCopy()
        if (appLockManager.hasPinConfigured() && vmk == null) {
            onMissingPinAuth()
            return
        }
        try {
            showEnrollmentPrompt(
                activity = activity,
                title = title,
                subtitle = subtitle,
                negativeButtonText = negativeButtonText,
                vmkToSeal = vmk,
                onEnrolled = onEnrolled,
                onError = onError
            )
        } finally {
            vmk?.fill(0)
        }
    }

    @VisibleForTesting
    internal data class CryptoSession(
        val cipher: Cipher,
        val pendingChallenge: ByteArray?,
        val ciphertext: ByteArray?,
        val expectedChallengeHash: ByteArray?,
        val pendingVmkBytes: ByteArray? = null
    )

    internal data class VerifiedBiometricOutcome(val verified: Boolean, val unwrappedVmk: ByteArray?)

    @VisibleForTesting
    internal fun prepareUnlockSession(): Pair<CryptoSession?, BiometricSessionFailure?> {
        val existingRecord = loadSealedTokenRecord()
            ?: return null to BiometricSessionFailure.NOT_ENROLLED
        val existingKey = getExistingBiometricKeyOrNull()
            ?: return null to BiometricSessionFailure.KEY_INVALIDATED

        return try {
            val cipher = initDecryptCipher(existingKey, existingRecord.iv)
            CryptoSession(
                cipher = cipher,
                pendingChallenge = null,
                ciphertext = existingRecord.ciphertext,
                expectedChallengeHash = existingRecord.challengeHash
            ) to null
        } catch (_: KeyPermanentlyInvalidatedException) {
            // Never reset or auto-replace an invalidated key during unlock; require PIN auth first.
            null to BiometricSessionFailure.KEY_INVALIDATED
        } catch (_: GeneralSecurityException) {
            null to BiometricSessionFailure.KEY_INVALIDATED
        } catch (_: Throwable) {
            null to BiometricSessionFailure.CRYPTO_UNAVAILABLE
        }
    }

    private fun initDecryptCipher(key: SecretKey, iv: ByteArray): Cipher {
        unlockCipherInitHook?.let { return it(key, iv) }
        return Cipher.getInstance(CIPHER_TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
    }

    private fun prepareEnrollmentEncryptSession(key: SecretKey, vmkToSeal: ByteArray? = null): CryptoSession {
        val challenge = ByteArray(CHALLENGE_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return CryptoSession(
            cipher = cipher,
            pendingChallenge = challenge,
            ciphertext = null,
            expectedChallengeHash = null,
            pendingVmkBytes = vmkToSeal?.copyOf()
        )
    }

    @VisibleForTesting
    internal fun verifyBiometricCryptoResult(cipher: Cipher, session: CryptoSession): Boolean {
        return verifyAndExtractBiometricResult(cipher, session)?.verified == true
    }

    internal fun verifyAndExtractBiometricResult(cipher: Cipher, session: CryptoSession): VerifiedBiometricOutcome? {
        return try {
            val challengeToSeal = session.pendingChallenge
            if (challengeToSeal != null) {
                val hash = sha256(challengeToSeal)
                val vmk = session.pendingVmkBytes
                val plainToSeal = if (vmk != null && vmk.size == VMK_BYTES) {
                    ByteArray(CHALLENGE_BYTES + VMK_BYTES).apply {
                        System.arraycopy(challengeToSeal, 0, this, 0, CHALLENGE_BYTES)
                        System.arraycopy(vmk, 0, this, CHALLENGE_BYTES, VMK_BYTES)
                    }
                } else {
                    challengeToSeal.copyOf()
                }
                val ciphertext = try {
                    cipher.doFinal(plainToSeal)
                } finally {
                    plainToSeal.fill(0)
                }
                val iv = cipher.iv ?: return null
                saveSealedTokenRecord(SealedTokenRecord(iv = iv, ciphertext = ciphertext, challengeHash = hash))
                VerifiedBiometricOutcome(verified = true, unwrappedVmk = vmk?.copyOf())
            } else {
                val ciphertext = session.ciphertext ?: return null
                val expectedHash = session.expectedChallengeHash ?: return null
                val decrypted = cipher.doFinal(ciphertext)
                try {
                    if (decrypted.size != CHALLENGE_BYTES && decrypted.size != CHALLENGE_BYTES + VMK_BYTES) {
                        return null
                    }
                    val challengePart = decrypted.copyOfRange(0, CHALLENGE_BYTES)
                    val actualHash = sha256(challengePart)
                    challengePart.fill(0)
                    if (!MessageDigest.isEqual(actualHash, expectedHash)) {
                        return null
                    }
                    val vmk = if (decrypted.size == CHALLENGE_BYTES + VMK_BYTES) {
                        decrypted.copyOfRange(CHALLENGE_BYTES, decrypted.size)
                    } else {
                        null
                    }
                    VerifiedBiometricOutcome(verified = true, unwrappedVmk = vmk)
                } finally {
                    decrypted.fill(0)
                }
            }
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    fun resetBiometricKeyMaterial() {
        runCatching { tokenFile().delete() }
        runCatching {
            val ks = loadKeyStore()
            if (ks.containsAlias(BIOMETRIC_KEY_ALIAS)) {
                ks.deleteEntry(BIOMETRIC_KEY_ALIAS)
            }
        }
    }

    private fun loadKeyStore(): KeyStore {
        keyStoreProvider?.let { return it() }
        return KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    }

    private fun getExistingBiometricKeyOrNull(): SecretKey? {
        return runCatching {
            loadKeyStore().getKey(BIOMETRIC_KEY_ALIAS, null) as? SecretKey
        }.getOrNull()
    }

    private fun generateFreshBiometricKey(): SecretKey {
        val specBuilder = KeyGenParameterSpec.Builder(
            BIOMETRIC_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_BITS)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            specBuilder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(specBuilder.build())
        return generator.generateKey()
    }

    private data class SealedTokenRecord(val iv: ByteArray, val ciphertext: ByteArray, val challengeHash: ByteArray)

    private fun tokenFile(): File = File(context.noBackupFilesDir, TOKEN_FILE_NAME)

    private fun saveSealedTokenRecord(record: SealedTokenRecord) {
        val file = tokenFile()
        file.parentFile?.mkdirs()
        val payload = ByteArray(1 + record.iv.size + 4 + record.ciphertext.size + record.challengeHash.size)
        var offset = 0
        payload[offset++] = record.iv.size.toByte()
        System.arraycopy(record.iv, 0, payload, offset, record.iv.size)
        offset += record.iv.size
        val ctLen = record.ciphertext.size
        payload[offset++] = (ctLen ushr 24).toByte()
        payload[offset++] = (ctLen ushr 16).toByte()
        payload[offset++] = (ctLen ushr 8).toByte()
        payload[offset++] = ctLen.toByte()
        System.arraycopy(record.ciphertext, 0, payload, offset, ctLen)
        offset += ctLen
        System.arraycopy(record.challengeHash, 0, payload, offset, record.challengeHash.size)
        file.writeBytes(payload)
    }

    private fun loadSealedTokenRecord(): SealedTokenRecord? {
        val file = tokenFile()
        if (!file.exists()) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (bytes.size < 1 + 12 + 4 + 16 + SHA256_BYTES) return null
        var offset = 0
        val ivLen = bytes[offset++].toInt() and 0xFF
        if (ivLen <= 0 || offset + ivLen + 4 + SHA256_BYTES > bytes.size) return null
        val iv = bytes.copyOfRange(offset, offset + ivLen)
        offset += ivLen
        val ctLen = ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
        offset += 4
        if (ctLen <= 0 || offset + ctLen + SHA256_BYTES != bytes.size) return null
        val ciphertext = bytes.copyOfRange(offset, offset + ctLen)
        offset += ctLen
        val hash = bytes.copyOfRange(offset, offset + SHA256_BYTES)
        return SealedTokenRecord(iv = iv, ciphertext = ciphertext, challengeHash = hash)
    }

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val BIOMETRIC_KEY_ALIAS = "nizhal_biometric_auth_key_v1"
        private const val TOKEN_FILE_NAME = "nizhal_biometric_token.bin"
        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val AES_KEY_BITS = 256
        private const val GCM_TAG_BITS = 128
        private const val CHALLENGE_BYTES = 32
        private const val VMK_BYTES = 32
        private const val SHA256_BYTES = 32
        internal const val BIOMETRIC_KEY_INVALIDATED = "Biometrics changed on device. Unlock with PIN and re-enroll biometrics."
        internal const val BIOMETRIC_NOT_ENROLLED = "Biometrics not enrolled. Unlock with PIN and enable biometrics in Settings."
        private const val BIOMETRIC_CRYPTO_UNAVAILABLE = "Hardware biometric key unavailable"
        private const val BIOMETRIC_VERIFICATION_FAILED = "Biometric cryptographic verification failed"
    }
}
