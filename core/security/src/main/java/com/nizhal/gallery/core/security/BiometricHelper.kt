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

/**
 * Hardware-bound Class 3 biometric authentication helper.
 *
 * Every biometric prompt binds an [AndroidKeyStore] AES-256-GCM key configured with
 * `setUserAuthenticationRequired(true)` and `setInvalidatedByBiometricEnrollment(true)`
 * into [BiometricPrompt.CryptoObject]. The authentication callback performs an authenticated
 * cipher operation and verifies the sealed challenge before unlocking.
 */
@Singleton
class BiometricHelper @Inject constructor(@ApplicationContext private val context: Context) {
    private val secureRandom = SecureRandom()

    fun isBiometricAvailable(): Boolean {
        val manager = BiometricManager.from(context)
        val result = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        return result == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun showPrompt(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        negativeButtonText: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val session = runCatching { prepareCryptoSession() }.getOrElse { err ->
            if (err is KeyPermanentlyInvalidatedException) {
                resetBiometricKeyMaterial()
            }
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
                        onSuccess()
                    } else {
                        resetBiometricKeyMaterial()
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

    @VisibleForTesting
    internal data class CryptoSession(
        val cipher: Cipher,
        val pendingChallenge: ByteArray?,
        val ciphertext: ByteArray?,
        val expectedChallengeHash: ByteArray?
    )

    private fun prepareCryptoSession(): CryptoSession {
        val key = getOrCreateBiometricKey()
        val existingRecord = loadSealedTokenRecord()
        if (existingRecord != null) {
            return runCatching {
                val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, existingRecord.iv))
                CryptoSession(
                    cipher = cipher,
                    pendingChallenge = null,
                    ciphertext = existingRecord.ciphertext,
                    expectedChallengeHash = existingRecord.challengeHash
                )
            }.getOrElse {
                resetBiometricKeyMaterial()
                prepareEnrollmentEncryptSession(getOrCreateBiometricKey())
            }
        }
        return prepareEnrollmentEncryptSession(key)
    }

    private fun prepareEnrollmentEncryptSession(key: SecretKey): CryptoSession {
        val challenge = ByteArray(CHALLENGE_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return CryptoSession(
            cipher = cipher,
            pendingChallenge = challenge,
            ciphertext = null,
            expectedChallengeHash = null
        )
    }

    @VisibleForTesting
    internal fun verifyBiometricCryptoResult(cipher: Cipher, session: CryptoSession): Boolean {
        return try {
            val challengeToSeal = session.pendingChallenge
            if (challengeToSeal != null) {
                val ciphertext = cipher.doFinal(challengeToSeal)
                val iv = cipher.iv ?: return false
                val hash = sha256(challengeToSeal)
                saveSealedTokenRecord(SealedTokenRecord(iv = iv, ciphertext = ciphertext, challengeHash = hash))
                true
            } else {
                val ciphertext = session.ciphertext ?: return false
                val expectedHash = session.expectedChallengeHash ?: return false
                val decrypted = cipher.doFinal(ciphertext)
                val actualHash = sha256(decrypted)
                MessageDigest.isEqual(actualHash, expectedHash)
            }
        } catch (_: GeneralSecurityException) {
            false
        }
    }

    @VisibleForTesting
    internal fun resetBiometricKeyMaterial() {
        runCatching { tokenFile().delete() }
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(BIOMETRIC_KEY_ALIAS)) {
                ks.deleteEntry(BIOMETRIC_KEY_ALIAS)
            }
        }
    }

    private fun getOrCreateBiometricKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(BIOMETRIC_KEY_ALIAS, null) as? SecretKey)?.let { return it }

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
        private const val SHA256_BYTES = 32
        private const val BIOMETRIC_CRYPTO_UNAVAILABLE = "Hardware biometric key unavailable"
        private const val BIOMETRIC_VERIFICATION_FAILED = "Biometric cryptographic verification failed"
    }
}
