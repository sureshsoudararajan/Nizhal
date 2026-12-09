package com.nizhal.gallery.core.security

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import java.io.File
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppLockManagerTest {

    @Test
    fun `pin hashing verifies valid pin never stores plaintext and generates working recovery code`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_secure_lock", Context.MODE_PRIVATE)
        val manager = AppLockManager(context, prefs)
        manager.clearPin()
        assertFalse(manager.hasPinConfigured())

        val recovery = manager.setPin("2580")
        assertTrue(manager.hasPinConfigured())
        assertEquals(4, manager.getConfiguredPinLength())
        assertTrue(manager.hasRecoveryCodeConfigured())
        assertNotEquals("2580", recovery)
        // Verify raw prefs do NOT store plaintext PIN
        assertFalse(prefs.all.values.any { it.toString() == "2580" })

        // Strictly enforce 4 or 6 digits
        var rejectedFiveDigit = false
        try {
            manager.setPin("12345")
        } catch (_: IllegalArgumentException) {
            rejectedFiveDigit = true
        }
        assertTrue(rejectedFiveDigit)

        assertTrue(manager.checkCurrentPin("2580"))
        assertFalse(manager.checkCurrentPin("9999"))

        manager.lockApp()
        assertFalse(manager.isAppUnlocked.value)
        assertFalse(manager.isVaultUnlocked.value)

        assertFalse(manager.verifyPin("1111", LockTarget.APP))
        assertFalse(manager.isAppUnlocked.value)

        // Unlocking App must NOT automatically unlock Private Vault
        assertTrue(manager.verifyPin("2580", LockTarget.APP))
        assertTrue(manager.isAppUnlocked.value)
        assertFalse(manager.isVaultUnlocked.value)

        // Unlocking Private Vault specifically unlocks Vault
        assertTrue(manager.verifyPin("2580", LockTarget.VAULT))
        assertTrue(manager.isVaultUnlocked.value)

        // Immediate auto-lock when autoLockSeconds == 0 vs stays unlocked on timed delay
        manager.onVaultScreenLeft(autoLockSeconds = 60)
        assertTrue(manager.isVaultUnlocked.value)
        manager.onVaultScreenLeft(autoLockSeconds = 0)
        assertFalse(manager.isVaultUnlocked.value)

        // Credentials check helpers (for Change PIN & Disable Lock)
        assertTrue(manager.checkRecoveryCode(recovery))
        assertFalse(manager.checkRecoveryCode("INVALID-CODE"))

        // Security questions unlock Vault cleanly
        manager.setSecurityQuestions("First pet?", "NizhalDog", "Birth city?", "Chennai")
        assertTrue(manager.hasSecurityQuestionsConfigured())
        assertFalse(manager.verifySecurityAnswers("wrong", "Chennai", LockTarget.VAULT))
        assertTrue(manager.verifySecurityAnswers("nizhaldog", "chennai", LockTarget.VAULT))
        assertTrue(manager.isVaultUnlocked.value)

        // 6-digit PIN support
        val recovery6 = manager.setPin("258014")
        assertEquals(6, manager.getConfiguredPinLength())
        manager.lockVault()
        assertFalse(manager.isVaultUnlocked.value)
        assertTrue(manager.verifyRecoveryCode(recovery6, LockTarget.VAULT))
        assertTrue(manager.isVaultUnlocked.value)

        manager.clearPin()
        assertFalse(manager.hasPinConfigured())
    }

    @Test
    fun `legacy 8-digit PIN keeps verifying while new 5-digit PIN creation throws`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_legacy_pin_length", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val legacyPin = "12345678"
        val legacySalt = ByteArray(16) { (it + 3).toByte() }
        val legacyHash = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(javax.crypto.spec.PBEKeySpec(legacyPin.toCharArray(), legacySalt, 65_536, 256))
            .encoded
        prefs.edit()
            .putString("pin_salt", android.util.Base64.encodeToString(legacySalt, android.util.Base64.NO_WRAP))
            .putString("pin_hash", android.util.Base64.encodeToString(legacyHash, android.util.Base64.NO_WRAP))
            .putInt("pin_length", 8)
            .commit()

        val manager = AppLockManager(context, prefs)
        assertTrue(manager.hasPinConfigured())
        assertEquals(8, manager.getConfiguredPinLength())
        manager.lockApp()
        assertTrue(manager.verifyPin(legacyPin, LockTarget.APP))
        assertTrue(manager.isAppUnlocked.value)

        var threwForFiveDigits = false
        try {
            manager.setPin("12345")
        } catch (_: IllegalArgumentException) {
            threwForFiveDigits = true
        }
        assertTrue("New 5-digit PIN must be rejected", threwForFiveDigits)
    }

    @Test
    fun `versioned pbkdf2 hash round-trips and silently upgrades legacy 65536 iteration entries`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_pbkdf2_versioned", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val manager = AppLockManager(context, prefs)
        val expectedPrefix = "v2:${AppLockManager.CURRENT_PBKDF2_ITERATIONS}:"
        val recovery = manager.setPinOffMain("4920")
        val storedPinRecord = prefs.getString("pin_hash", null) ?: ""
        val storedRecoveryRecord = prefs.getString("recovery_hash", null) ?: ""
        assertTrue(storedPinRecord.startsWith(expectedPrefix))
        assertTrue(storedRecoveryRecord.startsWith(expectedPrefix))
        assertFalse(prefs.contains("pin_salt"))
        assertFalse(prefs.contains("recovery_salt"))

        assertTrue(manager.verifyPinOffMain("4920", LockTarget.APP))
        assertTrue(manager.checkRecoveryCodeOffMain(recovery))

        // Populate legacy unversioned 65,536-iteration PIN + recovery + security questions
        prefs.edit().clear().commit()
        fun legacyHashB64(secret: String, saltByte: Byte): Pair<String, String> {
            val salt = ByteArray(16) { saltByte }
            val hash = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(javax.crypto.spec.PBEKeySpec(secret.toCharArray(), salt, 65_536, 256))
                .encoded
            return android.util.Base64.encodeToString(salt, android.util.Base64.NO_WRAP) to
                android.util.Base64.encodeToString(hash, android.util.Base64.NO_WRAP)
        }
        val (pSalt, pHash) = legacyHashB64("6410", 11)
        val (rSalt, rHash) = legacyHashB64("ABCD-EFGH-2345", 22)
        val (s1Salt, s1Hash) = legacyHashB64("nizhalpet", 33)
        val (s2Salt, s2Hash) = legacyHashB64("madurai", 44)
        prefs.edit()
            .putString("pin_salt", pSalt)
            .putString("pin_hash", pHash)
            .putInt("pin_length", 4)
            .putString("recovery_salt", rSalt)
            .putString("recovery_hash", rHash)
            .putString("sq_q1", "First pet?")
            .putString("sq_a1_salt", s1Salt)
            .putString("sq_a1_hash", s1Hash)
            .putString("sq_q2", "Birth city?")
            .putString("sq_a2_salt", s2Salt)
            .putString("sq_a2_hash", s2Hash)
            .commit()

        assertTrue(manager.verifyPinOffMain("6410", LockTarget.VAULT))
        assertTrue((prefs.getString("pin_hash", "") ?: "").startsWith(expectedPrefix))
        assertFalse(prefs.contains("pin_salt"))

        assertTrue(manager.checkRecoveryCodeOffMain("ABCD-EFGH-2345"))
        assertTrue((prefs.getString("recovery_hash", "") ?: "").startsWith(expectedPrefix))
        assertFalse(prefs.contains("recovery_salt"))

        assertTrue(manager.verifySecurityAnswersOffMain("NizhalPet", "Madurai", LockTarget.VAULT))
        assertTrue((prefs.getString("sq_a1_hash", "") ?: "").startsWith(expectedPrefix))
        assertTrue((prefs.getString("sq_a2_hash", "") ?: "").startsWith(expectedPrefix))
        assertFalse(prefs.contains("sq_a1_salt"))
        assertFalse(prefs.contains("sq_a2_salt"))

        // Re-verify upgraded entries succeed without downgrade
        assertTrue(manager.checkCurrentPinOffMain("6410"))

        // Existing v2:600000: entries also verify cleanly and migrate down to fast CURRENT_PBKDF2_ITERATIONS
        val slowSalt = ByteArray(16) { 77 }
        val slowHash = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(javax.crypto.spec.PBEKeySpec("1357".toCharArray(), slowSalt, 600_000, 256))
            .encoded
        val slowRecord = "v2:600000:${android.util.Base64.encodeToString(slowSalt, android.util.Base64.NO_WRAP)}:" +
            android.util.Base64.encodeToString(slowHash, android.util.Base64.NO_WRAP)
        prefs.edit().putString("pin_hash", slowRecord).commit()
        assertTrue(manager.verifyPinOffMain("1357", LockTarget.VAULT))
        assertTrue((prefs.getString("pin_hash", "") ?: "").startsWith(expectedPrefix))
    }

    @Test
    fun `security question validation rejects short equal or question-derived answers`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_sq_validation", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val manager = AppLockManager(context, prefs)
        fun expectRejected(q1: String, a1: String, q2: String, a2: String, expected: SecurityQuestionValidationError) {
            assertEquals(expected, manager.validateSecurityQuestions(q1, a1, q2, a2))
            var threw = false
            try {
                manager.setSecurityQuestions(q1, a1, q2, a2)
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue("Expected IllegalArgumentException for $expected", threw)
        }

        // Empty or matching questions
        expectRejected(" ", "validanswer1", "Second question?", "validanswer2", SecurityQuestionValidationError.EMPTY_QUESTIONS)
        expectRejected(
            "Favorite color?",
            "blueocean",
            "  favorite color?  ",
            "greenvalley",
            SecurityQuestionValidationError.QUESTIONS_EQUAL
        )

        // < 6 chars after trim/lowercase
        expectRejected("First school?", "  ab12  ", "Birth city?", "chennai", SecurityQuestionValidationError.ANSWER_TOO_SHORT)
        expectRejected("First school?", "nizhal1", "Birth city?", "12345", SecurityQuestionValidationError.ANSWER_TOO_SHORT)

        // Normalized identical answers
        expectRejected("First school?", "  Kaveri  ", "Birth city?", "kaveri", SecurityQuestionValidationError.ANSWERS_EQUAL)

        // Equal to or substring of question text
        expectRejected(
            "Favorite childhood pet?",
            "childhood",
            "Mother maiden city?",
            "coimbatore",
            SecurityQuestionValidationError.ANSWER_IN_QUESTION
        )
        expectRejected(
            "Favorite childhood pet?",
            "shadowdog",
            "Mother maiden city?",
            "maiden city",
            SecurityQuestionValidationError.ANSWER_IN_QUESTION
        )

        // Strong valid answers succeed
        assertEquals(null, manager.validateSecurityQuestions("Favorite childhood pet?", "ShadowDog", "Mother maiden city?", "Coimbatore"))
        manager.setSecurityQuestions("Favorite childhood pet?", "ShadowDog", "Mother maiden city?", "Coimbatore")
        assertTrue(manager.verifySecurityAnswers("shadowdog", "  COIMBATORE ", LockTarget.VAULT))
    }

    @Test
    fun `lockout limits attempts across pin recovery and security answers and survives restart and reboot`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_lockout_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        var nowMs = 1_000_000L
        var bootCount = 10
        val manager = AppLockManager(
            context = context,
            overridePrefs = prefs,
            elapsedRealtimeProvider = { nowMs },
            bootCountProvider = { bootCount }
        )

        val recovery = manager.setPin("2580")
        manager.setSecurityQuestions("First pet?", "NizhalDog", "Birth city?", "Chennai")
        manager.lockApp()

        // 4 failed attempts across PIN, recovery code, and security answers do not lock yet
        assertFalse(manager.verifyPin("0000", LockTarget.APP))
        assertFalse(manager.verifyRecoveryCode("WRONG-CODE-1", LockTarget.APP))
        assertFalse(manager.verifySecurityAnswers("wrong", "Chennai", LockTarget.APP))
        assertFalse(manager.checkCurrentPin("1111"))
        assertEquals(4, manager.lockoutState.value.failedAttempts)
        assertFalse(manager.isLockedOut())

        // 5th failure triggers 30s lockout
        assertFalse(manager.verifyPin("2222", LockTarget.APP))
        assertTrue(manager.isLockedOut())
        assertEquals(30_000L, manager.getRemainingLockoutMs())

        // 6th attempt must be rejected even with CORRECT PIN/recovery/answers without invoking PBKDF2
        val pbkdf2Before = manager.pbkdf2InvocationCount
        assertFalse(manager.verifyPin("2580", LockTarget.APP))
        assertFalse(manager.checkCurrentPin("2580"))
        assertFalse(manager.verifyRecoveryCode(recovery, LockTarget.APP))
        assertFalse(manager.checkRecoveryCode(recovery))
        assertFalse(manager.verifySecurityAnswers("nizhaldog", "chennai", LockTarget.APP))
        assertFalse(manager.checkSecurityAnswers("nizhaldog", "chennai"))
        assertEquals(pbkdf2Before, manager.pbkdf2InvocationCount)

        // Simulate process restart while still locked
        nowMs += 10_000L
        val restartedManager = AppLockManager(
            context = context,
            overridePrefs = prefs,
            elapsedRealtimeProvider = { nowMs },
            bootCountProvider = { bootCount }
        )
        assertTrue(restartedManager.isLockedOut())
        assertEquals(20_000L, restartedManager.getRemainingLockoutMs())
        assertFalse(restartedManager.verifyPin("2580", LockTarget.APP))

        // Simulate device reboot: elapsedRealtime resets to 0 and bootCount increments; lockout must NOT be bypassed
        nowMs = 500L
        bootCount = 11
        val rebootedManager = AppLockManager(
            context = context,
            overridePrefs = prefs,
            elapsedRealtimeProvider = { nowMs },
            bootCountProvider = { bootCount }
        )
        assertTrue(rebootedManager.isLockedOut())
        assertEquals(30_000L, rebootedManager.getRemainingLockoutMs())
        assertFalse(rebootedManager.verifyPin("2580", LockTarget.APP))

        // Advance past 30s lockout: 6th wrong attempt escalates to 60s
        nowMs += 30_000L
        assertFalse(rebootedManager.isLockedOut())
        assertFalse(rebootedManager.verifyRecoveryCode("STILL-WRONG", LockTarget.APP))
        assertTrue(rebootedManager.isLockedOut())
        assertEquals(60_000L, rebootedManager.getRemainingLockoutMs())

        // Advance past 60s, wrong 7th -> 5m, wrong 8th -> 15m, wrong 9th -> 1h cap, wrong 10th -> 1h cap
        nowMs += 60_000L
        assertFalse(rebootedManager.verifyPin("9999", LockTarget.APP))
        assertEquals(300_000L, rebootedManager.getRemainingLockoutMs())

        nowMs += 300_000L
        assertFalse(rebootedManager.verifySecurityAnswers("bad", "bad", LockTarget.APP))
        assertEquals(900_000L, rebootedManager.getRemainingLockoutMs())

        nowMs += 900_000L
        assertFalse(rebootedManager.checkCurrentPin("9999"))
        assertEquals(3_600_000L, rebootedManager.getRemainingLockoutMs())

        nowMs += 3_600_000L
        assertFalse(rebootedManager.checkRecoveryCode("BAD"))
        assertEquals(3_600_000L, rebootedManager.getRemainingLockoutMs())

        // Advance past 1h cap and succeed -> resets failure counter back to 0
        nowMs += 3_600_000L
        assertTrue(rebootedManager.verifyPin("2580", LockTarget.APP))
        assertTrue(rebootedManager.isAppUnlocked.value)
        assertEquals(0, rebootedManager.lockoutState.value.failedAttempts)
        assertEquals(0L, rebootedManager.getRemainingLockoutMs())

        // After reset, 4 more failures should not trigger lockout again
        repeat(4) { assertFalse(rebootedManager.checkCurrentPin("0000")) }
        assertFalse(rebootedManager.isLockedOut())
        assertTrue(rebootedManager.checkCurrentPin("2580"))
    }

    @Test
    fun `vault manager encrypts with AES-GCM and decrypts identically`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = MutableStateFlow<List<VaultMediaEntity>>(emptyList())
        var nextId = 1L
        val fakeDao = object : VaultMediaDao {
            override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = store
            override suspend fun getById(id: Long): VaultMediaEntity? = store.value.find { it.id == id }
            override suspend fun insert(item: VaultMediaEntity): Long {
                val id = nextId++
                store.value = store.value + item.copy(id = id)
                return id
            }
            override suspend fun deleteById(id: Long) {
                store.value = store.value.filterNot { it.id == id }
            }
        }

        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val vault = VaultManager(context, fakeDao, key)

        val plainBytes = ByteArray(150_000) { (it % 251).toByte() }
        val sourceFile = File(context.cacheDir, "secret_src.jpg").apply { writeBytes(plainBytes) }

        val stored = vault.encryptAndStore(
            sourceUri = Uri.fromFile(sourceFile),
            originalMediaId = 55L,
            originalPath = sourceFile.absolutePath,
            displayName = "secret_src.jpg",
            mimeType = "image/jpeg",
            sizeBytes = plainBytes.size.toLong(),
            isVideo = false
        ).getOrThrow()

        val vaultFile = File(File(context.filesDir, "nizhal_vault"), stored.encryptedFileName)
        assertTrue(vaultFile.exists())
        val rawVaultBytes = vaultFile.readBytes()
        assertFalse(rawVaultBytes.contentEquals(plainBytes))
        // Confirm new archives write authenticated NZL4 envelope header
        assertEquals('N'.code.toByte(), rawVaultBytes[0])
        assertEquals('Z'.code.toByte(), rawVaultBytes[1])
        assertEquals('L'.code.toByte(), rawVaultBytes[2])
        assertEquals('4'.code.toByte(), rawVaultBytes[3])

        val decrypted = vault.decryptToPreviewFile(stored).getOrThrow()
        assertArrayEquals(plainBytes, decrypted.readBytes())

        // Also verify legacy v1 format ([ivLen(12..16)][iv][direct ciphertext]) still decrypts identically
        val legacyFileName = "legacy_v1_item.nzl"
        val legacyArchive = File(File(context.filesDir, "nizhal_vault"), legacyFileName)
        val legacyCipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key)
        }
        val legacyIv = legacyCipher.iv
        val legacyCipherBytes = legacyCipher.doFinal(plainBytes)
        legacyArchive.outputStream().use { fos ->
            fos.write(legacyIv.size)
            fos.write(legacyIv)
            fos.write(legacyCipherBytes)
        }
        val legacyEntity = stored.copy(id = 999L, encryptedFileName = legacyFileName, displayName = "legacy_src.jpg")
        val legacyDecrypted = vault.decryptToPreviewFile(legacyEntity).getOrThrow()
        assertArrayEquals(plainBytes, legacyDecrypted.readBytes())
        // Confirm legacy archive auto-migrated cleanly to NZL2 envelope format and still decrypts identically
        val upgradedHeader = legacyArchive.readBytes().take(4).toByteArray()
        assertArrayEquals(byteArrayOf('N'.code.toByte(), 'Z'.code.toByte(), 'L'.code.toByte(), '2'.code.toByte()), upgradedHeader)
        val reDecrypted = vault.decryptToPreviewFile(legacyEntity.copy(id = 1000L)).getOrThrow()
        assertArrayEquals(plainBytes, reDecrypted.readBytes())

        // Verify NZL3 seekable chunked encryption & random-access reads across multiple 1MB chunks for videos
        val videoPlain = ByteArray(2_400_000) { ((it * 31) % 253).toByte() }
        val videoFile = File(context.cacheDir, "movie_src.mp4").apply { writeBytes(videoPlain) }
        val videoStored = vault.encryptAndStore(
            sourceUri = Uri.fromFile(videoFile),
            originalMediaId = 77L,
            originalPath = videoFile.absolutePath,
            displayName = "movie_src.mp4",
            mimeType = "video/mp4",
            sizeBytes = videoPlain.size.toLong(),
            isVideo = true
        ).getOrThrow()
        assertTrue(vault.isSeekableEncrypted(videoStored))
        vault.openRandomAccessReader(videoStored).getOrThrow().use { reader ->
            assertEquals(videoPlain.size.toLong(), reader.totalPlainSize)
            val probePositions = listOf(1_500_000L to 4096, 0L to 128, 1_048_570L to 64, 2_399_900L to 100)
            probePositions.forEach { (pos, len) ->
                val slice = ByteArray(len)
                val readCount = reader.readAt(pos, slice, 0, len)
                assertTrue(readCount > 0)
                val expected = videoPlain.copyOfRange(pos.toInt(), pos.toInt() + readCount)
                assertArrayEquals(expected, slice.copyOf(readCount))
            }
        }
        val fullVideoOut = vault.decryptToPreviewFile(videoStored).getOrThrow()
        assertArrayEquals(videoPlain, fullVideoOut.readBytes())
        assertTrue(vault.deleteVaultItem(videoStored.id))
        videoFile.delete()
        fullVideoOut.delete()

        assertTrue(vault.deleteVaultItem(stored.id))
        assertFalse(vaultFile.exists())
        legacyArchive.delete()
        legacyDecrypted.delete()
        reDecrypted.delete()
        assertTrue(fakeDao.getAllVaultMedia().first().isEmpty())
    }
}
