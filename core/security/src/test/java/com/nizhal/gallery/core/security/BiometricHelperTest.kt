package com.nizhal.gallery.core.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BiometricHelperTest {

    private lateinit var context: Context
    private lateinit var helper: BiometricHelper

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        helper = BiometricHelper(context)
        File(context.noBackupFilesDir, "nizhal_biometric_token.bin").delete()
    }

    @Test
    fun `verifyBiometricCryptoResult seals challenge and authenticates subsequent decrypt`() {
        val secretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val challenge = ByteArray(32) { (it + 7).toByte() }

        val encryptCipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, secretKey)
        }
        val enrollSession = BiometricHelper.CryptoSession(
            cipher = encryptCipher,
            pendingChallenge = challenge,
            ciphertext = null,
            expectedChallengeHash = null
        )
        assertTrue(helper.verifyBiometricCryptoResult(encryptCipher, enrollSession))

        val tokenFile = File(context.noBackupFilesDir, "nizhal_biometric_token.bin")
        assertTrue(tokenFile.exists())

        // Parse IV + ciphertext + hash from stored record by re-encrypting & decrypting with same key
        val raw = tokenFile.readBytes()
        val ivLen = raw[0].toInt() and 0xFF
        val iv = raw.copyOfRange(1, 1 + ivLen)
        val ctLen = ((raw[1 + ivLen].toInt() and 0xFF) shl 24) or
            ((raw[2 + ivLen].toInt() and 0xFF) shl 16) or
            ((raw[3 + ivLen].toInt() and 0xFF) shl 8) or
            (raw[4 + ivLen].toInt() and 0xFF)
        val ciphertext = raw.copyOfRange(5 + ivLen, 5 + ivLen + ctLen)
        val expectedHash = raw.copyOfRange(5 + ivLen + ctLen, raw.size)

        val decryptCipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        }
        val authSession = BiometricHelper.CryptoSession(
            cipher = decryptCipher,
            pendingChallenge = null,
            ciphertext = ciphertext,
            expectedChallengeHash = expectedHash
        )
        assertTrue(helper.verifyBiometricCryptoResult(decryptCipher, authSession))

        // Tampered ciphertext must fail verification cleanly
        val tamperedCt = ciphertext.copyOf().apply { this[0] = (this[0].toInt() xor 0xFF).toByte() }
        val tamperCipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        }
        val tamperSession = BiometricHelper.CryptoSession(
            cipher = tamperCipher,
            pendingChallenge = null,
            ciphertext = tamperedCt,
            expectedChallengeHash = expectedHash
        )
        assertFalse(helper.verifyBiometricCryptoResult(tamperCipher, tamperSession))

        helper.resetBiometricKeyMaterial()
        assertFalse(tokenFile.exists())
    }
}
