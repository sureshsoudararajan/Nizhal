package com.nizhal.gallery.core.security

import android.content.Context
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.security.KeyStore
import java.security.KeyStoreSpi
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun `prepareUnlockSession fails closed when biometric key is permanently invalidated and preserves token`() {
        val secretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val challenge = ByteArray(32) { (it + 11).toByte() }
        val vmk = ByteArray(32) { (0x40 + it).toByte() }

        val encryptCipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, secretKey)
        }
        val enrollSession = BiometricHelper.CryptoSession(
            cipher = encryptCipher,
            pendingChallenge = challenge,
            ciphertext = null,
            expectedChallengeHash = null,
            pendingVmkBytes = vmk
        )
        val sealedOutcome = helper.verifyAndExtractBiometricResult(encryptCipher, enrollSession)
        assertTrue(sealedOutcome?.verified == true)
        assertArrayEquals(vmk, sealedOutcome?.unwrappedVmk)

        val tokenFile = File(context.noBackupFilesDir, "nizhal_biometric_token.bin")
        assertTrue(tokenFile.exists())

        // Simulate existing Keystore entry whose cipher init throws KeyPermanentlyInvalidatedException
        helper.keyStoreProvider = { fakeKeyStoreWithKey("nizhal_biometric_auth_key_v1", secretKey) }
        helper.unlockCipherInitHook = { _, _ ->
            throw KeyPermanentlyInvalidatedException("Simulated newly enrolled fingerprint")
        }

        val (unlockSession, failure) = helper.prepareUnlockSession()
        assertNull(unlockSession)
        assertEquals(BiometricSessionFailure.KEY_INVALIDATED, failure)
        // Must NEVER delete or auto-replace the sealed token on unlock failure
        assertTrue(tokenFile.exists())

        // Without hook, decryption unwraps exact VMK
        helper.unlockCipherInitHook = null
        val (validSession, validFailure) = helper.prepareUnlockSession()
        assertNull(validFailure)
        val verifiedOutcome = helper.verifyAndExtractBiometricResult(validSession!!.cipher, validSession)
        assertTrue(verifiedOutcome?.verified == true)
        assertArrayEquals(vmk, verifiedOutcome?.unwrappedVmk)
    }

    @Test
    fun `prepareUnlockSession returns NOT_ENROLLED when token file is missing`() {
        val (session, failure) = helper.prepareUnlockSession()
        assertNull(session)
        assertEquals(BiometricSessionFailure.NOT_ENROLLED, failure)
    }

    @Suppress("EmptyFunctionBlock")
    private fun fakeKeyStoreWithKey(alias: String, key: SecretKey): KeyStore {
        val spi = object : KeyStoreSpi() {
            override fun engineGetKey(a: String?, p: CharArray?): java.security.Key? = if (a == alias) key else null
            override fun engineGetCertificateChain(a: String?) = null
            override fun engineGetCertificate(a: String?) = null
            override fun engineGetCreationDate(a: String?) = null
            override fun engineSetKeyEntry(
                a: String?,
                k: java.security.Key?,
                p: CharArray?,
                c: Array<out java.security.cert.Certificate>?
            ) {}
            override fun engineSetKeyEntry(a: String?, k: ByteArray?, c: Array<out java.security.cert.Certificate>?) {}
            override fun engineSetCertificateEntry(a: String?, c: java.security.cert.Certificate?) {}
            override fun engineDeleteEntry(a: String?) {}
            override fun engineAliases() = java.util.Collections.enumeration(listOf(alias))
            override fun engineContainsAlias(a: String?) = a == alias
            override fun engineSize() = 1
            override fun engineIsKeyEntry(a: String?) = a == alias
            override fun engineIsCertificateEntry(a: String?) = false
            override fun engineGetCertificateAlias(c: java.security.cert.Certificate?) = null
            override fun engineStore(s: java.io.OutputStream?, p: CharArray?) {}
            override fun engineLoad(s: java.io.InputStream?, p: CharArray?) {}
        }
        return object : KeyStore(spi, java.security.Security.getProvider("BC") ?: keyStoreDefaultProvider(), "FakeKS") {}.apply {
            load(ByteArrayInputStream(ByteArray(0)), null)
        }
    }

    private fun keyStoreDefaultProvider() = KeyStore.getInstance(KeyStore.getDefaultType()).provider
}
