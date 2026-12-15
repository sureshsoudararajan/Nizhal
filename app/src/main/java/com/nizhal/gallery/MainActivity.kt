package com.nizhal.gallery

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.Rational
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import coil.compose.AsyncImage
import com.nizhal.gallery.core.common.update.AppUpdateController
import com.nizhal.gallery.core.common.update.GitHubReleaseParser
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.media.repository.MediaRepository
import com.nizhal.gallery.core.security.AppLockManager
import com.nizhal.gallery.core.security.LockStoreStatus
import com.nizhal.gallery.core.security.LockTarget
import com.nizhal.gallery.core.security.VaultManager
import com.nizhal.gallery.core.ui.LocalIsInPictureInPictureMode
import com.nizhal.gallery.core.ui.LocalPipPlaybackActiveSetter
import com.nizhal.gallery.core.ui.LocalRequestPip
import com.nizhal.gallery.core.ui.LocalShowRemainingVideoTime
import com.nizhal.gallery.core.ui.LocalShowRemainingVideoTimeSetter
import com.nizhal.gallery.core.ui.LocalSubtitleBackground
import com.nizhal.gallery.core.ui.LocalSubtitleBackgroundSetter
import com.nizhal.gallery.core.ui.R as UiR
import com.nizhal.gallery.core.ui.components.AppLockRecentsGuardEffect
import com.nizhal.gallery.core.ui.components.AutoUpdateConsentDialog
import com.nizhal.gallery.core.ui.components.SecureScreenEffect
import com.nizhal.gallery.core.ui.components.UpdateAvailableDialog
import com.nizhal.gallery.core.ui.components.openReleaseInBrowser
import com.nizhal.gallery.core.ui.theme.NizhalTheme
import com.nizhal.gallery.feature.privacy.AppLockScreen
import com.nizhal.gallery.feature.privacy.LockStoreRecoveryScreen
import com.nizhal.gallery.feature.viewer.VideoPlayerView
import com.nizhal.gallery.navigation.NizhalNavHost
import com.nizhal.gallery.update.AppUpdateNotifier
import com.nizhal.gallery.widget.GalleryWidgetProvider
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject
    lateinit var preferencesRepository: UserPreferencesRepository

    @Inject
    lateinit var mediaRepository: MediaRepository

    @Inject
    lateinit var appLockManager: AppLockManager

    @Inject
    lateinit var vaultManager: VaultManager

    @Inject
    lateinit var appUpdateController: AppUpdateController

    private var hasStoragePermission by mutableStateOf(false)
    private var isLimitedMediaAccess by mutableStateOf(false)
    private var hasAllFilesAccess by mutableStateOf(false)
    private var latestPrefs: UserPreferences = UserPreferences()
    private var externalViewUri by mutableStateOf<Uri?>(null)
    private var externalViewMime by mutableStateOf<String?>(null)
    private var pendingWidgetMediaId by mutableStateOf(-1L)
    private var pendingReleaseDownloadUrl by mutableStateOf<String?>(null)
    private var isInPipMode by mutableStateOf(false)
    private var isAutoPipVideoActive by mutableStateOf(false)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            evaluatePermissions()
            if (hasStoragePermission) {
                lifecycleScope.launch { mediaRepository.refreshMedia() }
            }
        }

    private val allFilesAccessLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            evaluatePermissions()
            lifecycleScope.launch { mediaRepository.refreshMedia() }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)

        var isThemeReady by mutableStateOf(false)
        var startupPrefs by mutableStateOf(UserPreferences())
        splashScreen.setKeepOnScreenCondition { !isThemeReady }

        enableEdgeToEdge()
        evaluatePermissions()
        handleIncomingIntent(intent)
        if (!hasStoragePermission && externalViewUri == null) {
            requestMediaPermissions()
        }

        lifecycleScope.launch {
            appLockManager.warmUp()
            val prefs = preferencesRepository.userPreferences.first()
            latestPrefs = prefs
            startupPrefs = prefs
            appLockManager.syncAppLockEnabled(prefs.appLockEnabled)
            if (prefs.appLockEnabled && appLockManager.hasPinConfigured()) {
                appLockManager.lockApp()
            }
            isThemeReady = true
        }

        setContent {
            val prefs by preferencesRepository.userPreferences.collectAsState(initial = startupPrefs)
            latestPrefs = prefs

            if (!isThemeReady) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {}
                return@setContent
            }

            val isAppUnlocked by appLockManager.isAppUnlocked.collectAsState()
            val lockStoreStatus by appLockManager.lockStoreStatus.collectAsState()
            val isLockStoreCorrupted = lockStoreStatus == LockStoreStatus.CORRUPTED_LOCKED
            val appLockActive = isLockStoreCorrupted || (prefs.appLockEnabled && appLockManager.hasPinConfigured())
            var wasUnlocked by remember { mutableStateOf(isAppUnlocked) }
            LaunchedEffect(isAppUnlocked) {
                if (wasUnlocked && !isAppUnlocked) {
                    externalViewUri = null
                    externalViewMime = null
                }
                wasUnlocked = isAppUnlocked
                if (prefs.widgetRespectAppLock) {
                    GalleryWidgetProvider.refreshAllWidgets(this@MainActivity)
                }
            }
            AppLockRecentsGuardEffect(enabled = appLockActive)
            if (appLockActive && !isAppUnlocked) {
                SecureScreenEffect()
            }

            CompositionLocalProvider(
                LocalIsInPictureInPictureMode provides isInPipMode,
                LocalPipPlaybackActiveSetter provides { active -> updateAutoPipState(active) },
                LocalRequestPip provides { enterVideoPipMode() },
                LocalSubtitleBackground provides prefs.subtitleBackground,
                LocalSubtitleBackgroundSetter provides { style ->
                    lifecycleScope.launch { preferencesRepository.updateSubtitleBackground(style) }
                },
                LocalShowRemainingVideoTime provides prefs.showRemainingVideoTime,
                LocalShowRemainingVideoTimeSetter provides { showRemaining ->
                    lifecycleScope.launch { preferencesRepository.updateShowRemainingVideoTime(showRemaining) }
                }
            ) {
                NizhalTheme(
                    themeMode = prefs.themeMode,
                    colorPreset = prefs.colorPreset,
                    customAccentColor = Color(prefs.customAccentColor),
                    customDarkSurface = prefs.customDarkSurface,
                    customAmoledSurface = prefs.customAmoledSurface,
                    useDynamicColor = prefs.dynamicColorEnabled,
                    reduceAnimations = prefs.reduceAnimations
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        val pendingExternalUri = externalViewUri
                        val updateUiState by appUpdateController.updateUiState.collectAsState()
                        val isBlockedByLock = isLockStoreCorrupted ||
                            (prefs.appLockEnabled && appLockManager.hasPinConfigured() && !isAppUnlocked)
                        val releaseUrlToOpen = pendingReleaseDownloadUrl
                        LaunchedEffect(releaseUrlToOpen, isBlockedByLock) {
                            if (releaseUrlToOpen != null && !isBlockedByLock) {
                                pendingReleaseDownloadUrl = null
                                openReleaseInBrowser(this@MainActivity, releaseUrlToOpen)
                                appUpdateController.dismissBackgroundAvailableUpdate()
                            }
                        }
                        val showAllFilesPrompt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                            hasStoragePermission &&
                            !hasAllFilesAccess &&
                            !prefs.hasPromptedAllFilesAccess &&
                            pendingExternalUri == null &&
                            !isBlockedByLock
                        val showAutoUpdatePrompt = hasStoragePermission &&
                            !showAllFilesPrompt &&
                            !prefs.hasPromptedAutoUpdateCheck &&
                            pendingExternalUri == null &&
                            !isBlockedByLock
                        val backgroundAvailableUpdate = updateUiState.backgroundAvailableUpdate
                        val showBackgroundUpdateDialog = !showAllFilesPrompt &&
                            !showAutoUpdatePrompt &&
                            backgroundAvailableUpdate != null &&
                            pendingExternalUri == null &&
                            !isBlockedByLock

                        if (showAllFilesPrompt) {
                            AlertDialog(
                                onDismissRequest = {
                                    lifecycleScope.launch {
                                        preferencesRepository.updateHasPromptedAllFilesAccess(true)
                                    }
                                },
                                title = { Text(stringResource(UiR.string.all_files_permission_title)) },
                                text = { Text(stringResource(UiR.string.all_files_permission_message)) },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            lifecycleScope.launch {
                                                preferencesRepository.updateHasPromptedAllFilesAccess(true)
                                            }
                                            requestAllFilesAccessSettings()
                                        }
                                    ) {
                                        Text(stringResource(UiR.string.grant_access))
                                    }
                                },
                                dismissButton = {
                                    TextButton(
                                        onClick = {
                                            lifecycleScope.launch {
                                                preferencesRepository.updateHasPromptedAllFilesAccess(true)
                                            }
                                        }
                                    ) {
                                        Text(stringResource(UiR.string.not_now))
                                    }
                                }
                            )
                        } else if (showAutoUpdatePrompt) {
                            AutoUpdateConsentDialog(
                                onEnable = {
                                    lifecycleScope.launch {
                                        appUpdateController.setAutomaticChecksEnabled(true)
                                    }
                                    requestPostNotificationsPermissionIfNeeded()
                                },
                                onNotNow = {
                                    lifecycleScope.launch {
                                        appUpdateController.setAutomaticChecksEnabled(false)
                                    }
                                }
                            )
                        } else if (showBackgroundUpdateDialog && backgroundAvailableUpdate != null) {
                            UpdateAvailableDialog(
                                release = backgroundAvailableUpdate,
                                onDownload = {
                                    openReleaseInBrowser(this@MainActivity, backgroundAvailableUpdate.htmlUrl)
                                    lifecycleScope.launch {
                                        appUpdateController.dismissBackgroundAvailableUpdate()
                                    }
                                },
                                onDismiss = {
                                    lifecycleScope.launch {
                                        appUpdateController.dismissBackgroundAvailableUpdate()
                                    }
                                }
                            )
                        }

                        if (isLockStoreCorrupted) {
                            LockStoreRecoveryScreen()
                        } else if (prefs.appLockEnabled && appLockManager.hasPinConfigured() && !isAppUnlocked) {
                            AppLockScreen(
                                onUnlocked = {},
                                lockTarget = LockTarget.APP
                            )
                        } else if (pendingExternalUri != null) {
                            val isVideo = externalViewMime?.startsWith("video/") == true ||
                                contentResolver.getType(pendingExternalUri)?.startsWith("video/") == true
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black)
                            ) {
                                if (isVideo) {
                                    var externalControlsVisible by remember { mutableStateOf(true) }
                                    VideoPlayerView(
                                        uri = pendingExternalUri,
                                        mediaId = -1L,
                                        isActivePage = true,
                                        startMuted = prefs.startVideoMuted,
                                        resumePositionMs = 0L,
                                        onSavePosition = {},
                                        onOpenExternal = {},
                                        controlsVisible = !isInPipMode && externalControlsVisible,
                                        onToggleControls = {
                                            if (!isInPipMode) {
                                                externalControlsVisible = !externalControlsVisible
                                            }
                                        },
                                        onRequestPip = { enterVideoPipMode() },
                                        enableAutoPip = true,
                                        bottomOverlayPadding = 16.dp,
                                        onAutoHideControls = { externalControlsVisible = false }
                                    )
                                } else {
                                    AsyncImage(
                                        model = pendingExternalUri,
                                        contentDescription = stringResource(UiR.string.cd_external_image_preview),
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                if (!isInPipMode) {
                                    IconButton(
                                        onClick = { externalViewUri = null },
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .statusBarsPadding()
                                            .padding(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = stringResource(UiR.string.cd_back),
                                            tint = Color.White
                                        )
                                    }
                                }
                            }
                        } else {
                            val navController = rememberNavController()
                            NizhalNavHost(
                                navController = navController,
                                hasStoragePermission = hasStoragePermission,
                                isLimitedMediaAccess = isLimitedMediaAccess,
                                onRequestPermission = ::requestMediaPermissions,
                                userPreferences = prefs,
                                pendingWidgetMediaId = pendingWidgetMediaId,
                                onConsumeWidgetMediaId = { pendingWidgetMediaId = -1L },
                                onToggleBottomBar = { show ->
                                    lifecycleScope.launch {
                                        preferencesRepository.updateShowBottomBar(show)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val widgetMediaId = intent?.getLongExtra(GalleryWidgetProvider.EXTRA_WIDGET_MEDIA_ID, -1L) ?: -1L
        if (widgetMediaId > 0L) {
            pendingWidgetMediaId = widgetMediaId
        }
        val releaseDownloadUrl = intent?.getStringExtra(AppUpdateNotifier.EXTRA_OPEN_RELEASE_URL)
        if (!releaseDownloadUrl.isNullOrBlank() &&
            GitHubReleaseParser.isValidHttpsReleaseUrl(releaseDownloadUrl)
        ) {
            pendingReleaseDownloadUrl = releaseDownloadUrl
            intent.removeExtra(AppUpdateNotifier.EXTRA_OPEN_RELEASE_URL)
        }
        if (intent?.action != Intent.ACTION_VIEW) return
        val validated = ExternalIntentValidator.validate(this, intent)
        if (validated != null) {
            externalViewUri = validated.uri
            externalViewMime = validated.mimeType
        } else {
            externalViewUri = null
            externalViewMime = null
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            isAutoPipVideoActive &&
            !isInPictureInPictureMode
        ) {
            enterVideoPipMode()
        }
    }

    private fun canAllowPipNow(): Boolean {
        if (appLockManager.lockStoreStatus.value == LockStoreStatus.CORRUPTED_LOCKED) {
            return false
        }
        return !(
            latestPrefs.appLockEnabled &&
                appLockManager.hasPinConfigured() &&
                !appLockManager.isAppUnlocked.value
            )
    }

    private fun hasPipFeature(): Boolean {
        return runCatching {
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        }.getOrDefault(false)
    }

    private fun buildPipParams(autoEnter: Boolean): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(emptyList())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter && canAllowPipNow())
        }
        return builder.build()
    }

    private fun updateAutoPipState(active: Boolean) {
        isAutoPipVideoActive = active
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            hasPipFeature() &&
            !isInPictureInPictureMode
        ) {
            runCatching { setPictureInPictureParams(buildPipParams(active)) }
        }
    }

    private fun enterVideoPipMode() {
        if (hasPipFeature() && canAllowPipNow() && !isInPictureInPictureMode) {
            runCatching { enterPictureInPictureMode(buildPipParams(isAutoPipVideoActive)) }
        }
    }

    override fun onStart() {
        super.onStart()
        evaluatePermissions()
        appLockManager.onAppForegrounded(
            appLockEnabled = latestPrefs.appLockEnabled,
            autoLockSeconds = latestPrefs.vaultAutoLockSeconds
        )
    }

    override fun onStop() {
        super.onStop()
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        isInPipMode = false
        if (latestPrefs.appLockEnabled && appLockManager.hasPinConfigured()) {
            externalViewUri = null
            externalViewMime = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching { setRecentsScreenshotEnabled(false) }
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        appLockManager.onAppBackgrounded(latestPrefs.vaultAutoLockSeconds)
        if (latestPrefs.vaultAutoLockSeconds == 0) {
            vaultManager.clearDecryptedPreviews()
        } else {
            vaultManager.clearFullPreviewsOnly()
        }
    }

    override fun onDestroy() {
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    private fun evaluatePermissions() {
        hasAllFilesAccess = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        } else {
            true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val fullImages = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
            val fullVideo = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_MEDIA_VIDEO
            ) == PackageManager.PERMISSION_GRANTED
            val partial = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                false
            }

            hasStoragePermission = fullImages || fullVideo || partial
            isLimitedMediaAccess = !(fullImages || fullVideo) && partial
        } else {
            hasStoragePermission = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            isLimitedMediaAccess = false
        }
    }

    private fun requestMediaPermissions() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.READ_MEDIA_IMAGES)
                add(Manifest.permission.READ_MEDIA_VIDEO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                }
            } else {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                    add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(Manifest.permission.ACCESS_MEDIA_LOCATION)
            }
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun requestPostNotificationsPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !AppUpdateNotifier.hasNotificationPermission(this)
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestAllFilesAccessSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val pkgIntent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:$packageName")
        )
        runCatching {
            allFilesAccessLauncher.launch(pkgIntent)
        }.onFailure {
            runCatching {
                allFilesAccessLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        }
    }
}
