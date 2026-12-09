package com.nizhal.gallery.feature.privacy

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.nizhal.gallery.core.common.AlbumSortOrder
import com.nizhal.gallery.core.common.MediaSortOrder
import com.nizhal.gallery.core.database.dao.VaultMediaDao
import com.nizhal.gallery.core.database.entity.ExcludedFolderEntity
import com.nizhal.gallery.core.database.entity.RecentlyDeletedEntity
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.model.Album
import com.nizhal.gallery.core.media.model.FileHashInfo
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.media.model.MediaMetadataInfo
import com.nizhal.gallery.core.media.repository.DeleteRequestOutcome
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.media.repository.MoveOutcome
import com.nizhal.gallery.core.media.repository.RenameOutcome
import com.nizhal.gallery.core.security.AppLockManager
import com.nizhal.gallery.core.security.BiometricHelper
import com.nizhal.gallery.core.security.LockTarget
import com.nizhal.gallery.core.security.VaultManager
import java.io.File
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PrivacyViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private class MemoryVaultDao : VaultMediaDao {
        private val items = mutableListOf<VaultMediaEntity>()
        private val flow = MutableStateFlow<List<VaultMediaEntity>>(emptyList())
        private var nextId = 1L

        override fun getAllVaultMedia(): Flow<List<VaultMediaEntity>> = flow
        override suspend fun getById(id: Long): VaultMediaEntity? = items.find { it.id == id }
        override suspend fun insert(item: VaultMediaEntity): Long {
            val id = nextId++
            val stored = item.copy(id = id)
            items.add(stored)
            flow.value = items.toList()
            return id
        }
        override suspend fun deleteById(id: Long) {
            items.removeAll { it.id == id }
            flow.value = items.toList()
        }
    }

    private fun buildNoopMediaRepo(media: List<MediaItem>): MediaRepository = object : MediaRepository {
        override fun getMedia(filter: MediaFilter, sortOrder: MediaSortOrder, includeHidden: Boolean): Flow<List<MediaItem>> = flowOf(media)
        override fun getMediaById(id: Long): Flow<MediaItem?> = flowOf(media.find { it.id == id })
        override fun getMediaByAlbum(albumId: String, sortOrder: MediaSortOrder, includeHidden: Boolean): Flow<List<MediaItem>> =
            flowOf(emptyList())
        override fun searchMedia(query: String, includeHidden: Boolean): Flow<List<MediaItem>> = flowOf(emptyList())
        override fun getAlbums(sortOrder: AlbumSortOrder, includeHidden: Boolean): Flow<List<Album>> = flowOf(emptyList())
        override fun getAlbumById(albumId: String): Flow<Album?> = flowOf(null)
        override fun getExcludedFolders(): Flow<List<ExcludedFolderEntity>> = flowOf(emptyList())
        override fun getRecentlyDeleted(): Flow<List<RecentlyDeletedEntity>> = flowOf(emptyList())
        override suspend fun refreshMedia() {}
        override suspend fun recordViewed(item: MediaItem) {}
        override suspend fun toggleFavorite(item: MediaItem) {}
        override suspend fun togglePinned(item: MediaItem) {}
        override suspend fun setMediaHidden(items: List<MediaItem>, hidden: Boolean) {}
        override suspend fun createCustomAlbum(name: String, parentAlbumId: Long?): Long = 0L
        override suspend fun renameCustomAlbum(albumId: Long, newName: String) {}
        override suspend fun deleteCustomAlbum(albumId: Long) {}
        override suspend fun addMediaToCustomAlbum(albumId: Long, items: List<MediaItem>) {}
        override suspend fun removeMediaFromCustomAlbum(albumId: Long, mediaId: Long) {}
        override suspend fun setAlbumPinned(album: Album, pinned: Boolean) {}
        override suspend fun setAlbumHidden(album: Album, hidden: Boolean) {}
        override suspend fun setAlbumCover(album: Album, coverUri: String?) {}
        override suspend fun excludeFolder(path: String, bucketId: Long?) {}
        override suspend fun includeFolder(path: String) {}
        override suspend fun copyMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String, stripGps: Boolean): Result<Int> =
            Result.success(0)
        override suspend fun moveMediaToFolder(items: List<MediaItem>, targetRelativeFolder: String): MoveOutcome = MoveOutcome.Completed(0)
        override suspend fun renameMediaItem(item: MediaItem, newName: String): RenameOutcome = RenameOutcome.Success
        override suspend fun backupToLocalTrashAndCreateDeleteIntent(items: List<MediaItem>, moveToTrash: Boolean): DeleteRequestOutcome =
            DeleteRequestOutcome.Completed(0)
        override suspend fun restoreFromLocalTrash(entity: RecentlyDeletedEntity): Result<Uri> = Result.failure(IllegalStateException())
        override suspend fun permanentlyRemoveTrashItem(entity: RecentlyDeletedEntity) {}
        override suspend fun purgeExpiredTrash(nowMs: Long, maxAgeDays: Int): Int = 0
        override suspend fun extractMetadata(item: MediaItem): MediaMetadataInfo = MediaMetadataInfo(item, "JPG", "1:1")
        override suspend fun createGpsStrippedCopy(item: MediaItem): Result<Uri> = Result.failure(IllegalStateException())
        override suspend fun createShareableUri(item: MediaItem, stripGps: Boolean): Result<Uri> = Result.failure(IllegalStateException())
        override suspend fun computeFileHashes(uri: Uri): FileHashInfo? = null
    }

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `pin recovery security questions lockout and vault import decrypt lock lifecycle`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        File(app.filesDir, "nizhal_vault").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        VaultManager.wipePreviewCaches(app)

        val prefs = UserPreferencesRepository(app)
        val lockPrefs = app.getSharedPreferences("privacy_vm_test_lock", 0).apply { edit().clear().commit() }
        var now = 10_000L
        val appLock = AppLockManager.createForTesting(
            context = app,
            overridePrefs = lockPrefs,
            elapsedRealtimeProvider = { now },
            bootCountProvider = { 1 },
            targetPbkdf2Iterations = 10_000
        )
        val dao = MemoryVaultDao()
        val vault = VaultManager.createForTesting(app, dao, SecretKeySpec(ByteArray(32) { (it + 9).toByte() }, "AES"))
        val srcFile = File(app.cacheDir, "vault_vm_sample.jpg").apply {
            writeBytes("PRIVACY_VM_TEST_IMAGE".toByteArray())
        }
        val mediaItem = MediaItem(
            id = 42L,
            uri = Uri.fromFile(srcFile),
            name = "vault_vm_sample.jpg",
            path = srcFile.absolutePath,
            mimeType = "image/jpeg",
            dateAdded = 100L,
            dateModified = 100L,
            dateTaken = 100L,
            size = srcFile.length(),
            width = 100,
            height = 100
        )

        val vm = PrivacyViewModel(
            preferencesRepository = prefs,
            appLockManager = appLock,
            vaultManager = vault,
            biometricHelper = BiometricHelper(app),
            mediaRepository = buildNoopMediaRepo(listOf(mediaItem))
        )

        // Setup 4-digit PIN and verify recovery code issued
        vm.setPin("2580", enableAppLock = true)
        val afterPin = vm.uiState.first { it.hasPinConfigured && it.generatedRecoveryCode != null }
        val recovery = afterPin.generatedRecoveryCode!!
        vm.clearRecoveryBanner()
        assertNull(vm.uiState.first { it.generatedRecoveryCode == null }.generatedRecoveryCode)

        // Save valid security questions and test rejection of invalid questions
        assertFalse(vm.saveSecurityQuestions("Same?", "ans123", "Same?", "ans456"))
        assertTrue(vm.saveSecurityQuestions("First city?", "Madurai", "First school?", "Guindy"))
        assertTrue(vm.uiState.first { it.hasSecurityQuestions }.hasSecurityQuestions)
        assertTrue(vm.verifySecurityAnswers("madurai", "GUINDY", LockTarget.VAULT))

        // Lock vault, test wrong PIN error + correct unlock + recovery unlock
        vm.lockVaultNow()
        assertFalse(vm.uiState.first().isVaultUnlocked)
        assertFalse(vm.verifyPin("0000", LockTarget.VAULT))
        assertNotNull(vm.uiState.first().pinError)
        assertTrue(vm.verifyPin("2580", LockTarget.VAULT))
        assertTrue(vm.uiState.first().isVaultUnlocked)

        vm.lockVaultNow()
        assertTrue(vm.verifyRecoveryCode(recovery, LockTarget.VAULT))
        assertTrue(vm.uiState.first().isVaultUnlocked)

        // Import media item into vault, decrypt full preview, and verify locking wipes active previews
        vm.importMediaToVault(listOf(mediaItem))
        val vaultItem = dao.getAllVaultMedia().first { it.isNotEmpty() }.single()
        vm.decryptFullPreview(vaultItem)
        val withPreview = vm.uiState.first { it.fullPreviewFiles.containsKey(vaultItem.id) }
        assertTrue(withPreview.fullPreviewFiles[vaultItem.id]?.exists() == true)

        vm.lockVaultNow()
        val lockedState = vm.uiState.first { !it.isVaultUnlocked }
        assertTrue(lockedState.fullPreviewFiles.isEmpty())

        // Permanently delete vault entry cleans DB + disk
        assertTrue(vm.verifyPin("2580", LockTarget.VAULT))
        vm.deleteFromVault(vaultItem)
        assertTrue(dao.getAllVaultMedia().first { it.isEmpty() }.isEmpty())

        srcFile.delete()
        VaultManager.wipePreviewCaches(app)
    }

    @Test
    fun `security toggles reject unverified calls and passphrase setup preserves vault unlock`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = UserPreferencesRepository(app)
        prefs.updateAppLockEnabled(true)
        prefs.updateShowVaultTab(true)
        prefs.updateVaultAutoLockSeconds(0)
        prefs.updateBiometricEnabled(true)

        val lockPrefs = app.getSharedPreferences("privacy_vm_gate_test_lock", 0).apply { edit().clear().commit() }
        val appLock = AppLockManager.createForTesting(
            context = app,
            overridePrefs = lockPrefs,
            elapsedRealtimeProvider = { 10_000L },
            bootCountProvider = { 1 },
            targetPbkdf2Iterations = 10_000
        )
        val dao = MemoryVaultDao()
        val vault = VaultManager.createForTesting(app, dao, SecretKeySpec(ByteArray(32) { (it + 3).toByte() }, "AES"))
        val vm = PrivacyViewModel(
            preferencesRepository = prefs,
            appLockManager = appLock,
            vaultManager = vault,
            biometricHelper = BiometricHelper(app),
            mediaRepository = buildNoopMediaRepo(emptyList())
        )

        vm.setPassphrase("nizhal-strong-pass", enableAppLock = true)
        val stateAfterPass = vm.uiState.first { it.hasPinConfigured && it.generatedRecoveryCode != null }
        assertTrue(stateAfterPass.preferences.appLockEnabled)

        // Unverified mutations MUST be rejected when a credential is configured
        vm.toggleAppLock(false, verified = false)
        vm.disableBiometric(verified = false)
        vm.setVaultAutoLockSeconds(60, verified = false)
        vm.toggleShowVaultInNav(false, verified = false)
        assertTrue(prefs.userPreferences.first().appLockEnabled)
        assertTrue(prefs.userPreferences.first().biometricEnabled)
        assertEquals(0, prefs.userPreferences.first().vaultAutoLockSeconds)
        assertTrue(prefs.userPreferences.first().showVaultTab)

        // Verified mutations succeed cleanly
        vm.disableBiometric(verified = true)
        vm.setVaultAutoLockSeconds(60, verified = true)
        vm.toggleShowVaultInNav(false, verified = true)
        vm.toggleAppLock(false, verified = true)
        val updatedPrefs = prefs.userPreferences.first {
            !it.appLockEnabled && !it.biometricEnabled && it.vaultAutoLockSeconds == 60 && !it.showVaultTab
        }
        assertFalse(updatedPrefs.appLockEnabled)
        assertFalse(updatedPrefs.biometricEnabled)
        assertEquals(60, updatedPrefs.vaultAutoLockSeconds)
        assertFalse(updatedPrefs.showVaultTab)

        vm.lockVaultNow()
        assertFalse(vm.verifyPin("wrong-passphrase", LockTarget.VAULT))
        assertTrue(vm.verifyPin("nizhal-strong-pass", LockTarget.VAULT))

        // Insert a real vault record and test Decoy PIN isolation
        dao.insert(
            VaultMediaEntity(
                originalMediaId = 7L,
                originalPath = "/DCIM/secret.jpg",
                encryptedFileName = "secret.nzl",
                displayName = "secret.jpg",
                mimeType = "image/jpeg",
                sizeBytes = 1234L,
                isVideo = false,
                dateAdded = 100L
            )
        )
        assertEquals(1, vm.uiState.first { it.isVaultUnlocked && it.vaultItems.size == 1 }.vaultItems.size)

        vm.setDecoyPin("112233", verified = false)
        assertFalse(appLock.hasDecoyPinConfigured())
        vm.setDecoyPin("112233", verified = true)
        assertTrue(vm.uiState.first { it.hasDecoyPinConfigured }.hasDecoyPinConfigured)

        vm.lockVaultNow()
        assertTrue(vm.verifyPin("112233", LockTarget.VAULT))
        val decoyUi = vm.uiState.first { it.isVaultUnlocked }
        assertTrue("Decoy session must expose 0 real vault items", decoyUi.vaultItems.isEmpty())
        assertFalse(vm.checkCurrentPin("112233"))

        vm.lockVaultNow()
        assertTrue(vm.verifyPin("nizhal-strong-pass", LockTarget.VAULT))
        assertEquals(1, vm.uiState.first { it.isVaultUnlocked && it.vaultItems.size == 1 }.vaultItems.size)
        vm.disableDecoyPin(verified = true)
        assertFalse(vm.uiState.first { !it.hasDecoyPinConfigured }.hasDecoyPinConfigured)
    }
}
