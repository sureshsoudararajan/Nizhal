package com.nizhal.gallery.feature.privacy

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.common.formatDuration
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.database.entity.VaultMediaEntity
import com.nizhal.gallery.core.media.model.MediaFilter
import com.nizhal.gallery.core.security.AppLockManager
import com.nizhal.gallery.core.security.CredentialMode
import com.nizhal.gallery.core.security.LockTarget
import com.nizhal.gallery.core.security.VaultBackupManager
import com.nizhal.gallery.core.security.VaultRandomAccessReader
import com.nizhal.gallery.core.security.VaultThumbnailRequest
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.asString
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.ExpandableSettingsCard
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.components.SecureScreenEffect as SharedSecureScreenEffect
import com.nizhal.gallery.core.ui.components.VaultStorageWarningBanner
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import com.nizhal.gallery.feature.viewer.VideoPlayerView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SecureScreenEffect(allowScreenshot: Boolean = false) {
    SharedSecureScreenEffect(allowScreenshot = allowScreenshot)
}

@Composable
fun LockStoreRecoveryScreen(onBack: (() -> Unit)? = null, viewModel: PrivacyViewModel = hiltViewModel()) {
    SecureScreenEffect()
    val extended = LocalNizhalColors.current
    var showConfirmReset by remember { mutableStateOf(false) }

    if (showConfirmReset) {
        AlertDialog(
            onDismissRequest = { showConfirmReset = false },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            icon = { Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(R.string.reset_vault_confirm_title)) },
            text = { Text(stringResource(R.string.reset_vault_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirmReset = false
                        viewModel.confirmDestructiveVaultReset()
                    }
                ) {
                    Text(
                        text = stringResource(R.string.reset_vault_confirm_button),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmReset = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (onBack != null) {
                NizhalTopBar(
                    title = stringResource(R.string.private_vault),
                    onNavigateBack = onBack
                )
            }
        }
    ) { innerPadding ->
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(56.dp)
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.lock_store_corrupted_title),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.lock_store_corrupted_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = viewModel::retryLockStoreLoad,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.retry_verification))
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { showConfirmReset = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.reset_vault_and_lock))
            }
        }
    }
}

@Composable
fun AppLockScreen(
    onUnlocked: () -> Unit,
    onBack: (() -> Unit)? = null,
    lockTarget: LockTarget = LockTarget.VAULT,
    viewModel: PrivacyViewModel = hiltViewModel()
) {
    SecureScreenEffect()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val extended = LocalNizhalColors.current

    if (uiState.isLockStoreCorrupted) {
        LockStoreRecoveryScreen(onBack = onBack, viewModel = viewModel)
        return
    }

    var pinInput by remember { mutableStateOf("") }
    var passphraseInput by remember { mutableStateOf("") }
    var isVerifying by remember { mutableStateOf(false) }
    val verifyScope = rememberCoroutineScope()
    var showRecoveryDialog by remember { mutableStateOf(false) }
    var recoveryInput by remember { mutableStateOf("") }
    var showSecurityQuestionsUnlock by remember { mutableStateOf(false) }
    var answer1Input by remember { mutableStateOf("") }
    var answer2Input by remember { mutableStateOf("") }
    var showPostRecoveryResetPin by remember { mutableStateOf(false) }

    val configuredLen = uiState.configuredPinLength.coerceAtLeast(4)
    val maxPadLen = maxOf(6, configuredLen)
    val isPassphraseMode = uiState.credentialMode == CredentialMode.PASSPHRASE
    val isLockedOut = uiState.isLockedOut
    val canAttemptBiometric = uiState.preferences.biometricEnabled &&
        uiState.isBiometricAvailable &&
        !uiState.isBiometricKeyInvalidated
    val lockoutDisplay = if (isLockedOut) {
        stringResource(R.string.lockout_wait_message, formatLockoutDuration(uiState.lockoutRemainingSeconds))
    } else {
        null
    }
    val biometricTitle = stringResource(
        if (lockTarget == LockTarget.VAULT) R.string.unlock_private_vault else R.string.unlock_nizhal_app
    )
    val biometricSubtitle = stringResource(R.string.biometric_auth)
    val biometricCancel = stringResource(R.string.cancel)

    fun triggerBiometric() {
        if (isLockedOut || !canAttemptBiometric) return
        val activity = context as? FragmentActivity ?: return
        viewModel.triggerBiometricUnlock(
            activity = activity,
            lockTarget = lockTarget,
            title = biometricTitle,
            subtitle = biometricSubtitle,
            negativeButtonText = biometricCancel,
            onUnlocked = onUnlocked
        )
    }

    LaunchedEffect(canAttemptBiometric, isLockedOut) {
        if (canAttemptBiometric && !isLockedOut) {
            triggerBiometric()
        }
    }

    if (showRecoveryDialog) {
        AlertDialog(
            onDismissRequest = { showRecoveryDialog = false },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.use_recovery_code)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = recoveryInput,
                        onValueChange = {
                            recoveryInput = it
                            viewModel.clearPinError()
                        },
                        enabled = !isLockedOut,
                        label = { Text(stringResource(R.string.recovery_code)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    (lockoutDisplay ?: uiState.pinError?.asString())?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isLockedOut && !isVerifying && recoveryInput.isNotBlank(),
                    onClick = {
                        val candidate = recoveryInput
                        isVerifying = true
                        verifyScope.launch {
                            val ok = viewModel.verifyRecoveryCode(candidate, lockTarget)
                            isVerifying = false
                            if (ok) {
                                recoveryInput = ""
                                showRecoveryDialog = false
                                showPostRecoveryResetPin = true
                            }
                        }
                    }
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showRecoveryDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (showSecurityQuestionsUnlock) {
        val questions = uiState.securityQuestions
        AlertDialog(
            onDismissRequest = { showSecurityQuestionsUnlock = false },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.unlock_with_security_questions)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = questions?.first ?: stringResource(R.string.security_question_1),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = answer1Input,
                        onValueChange = {
                            answer1Input = it
                            viewModel.clearPinError()
                        },
                        enabled = !isLockedOut,
                        label = { Text(stringResource(R.string.security_answer_1)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = questions?.second ?: stringResource(R.string.security_question_2),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = answer2Input,
                        onValueChange = {
                            answer2Input = it
                            viewModel.clearPinError()
                        },
                        enabled = !isLockedOut,
                        label = { Text(stringResource(R.string.security_answer_2)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    (lockoutDisplay ?: uiState.pinError?.asString())?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isLockedOut && !isVerifying && answer1Input.isNotBlank() && answer2Input.isNotBlank(),
                    onClick = {
                        val a1 = answer1Input
                        val a2 = answer2Input
                        isVerifying = true
                        verifyScope.launch {
                            val ok = viewModel.verifySecurityAnswers(a1, a2, lockTarget)
                            isVerifying = false
                            if (ok) {
                                answer1Input = ""
                                answer2Input = ""
                                showSecurityQuestionsUnlock = false
                                showPostRecoveryResetPin = true
                            }
                        }
                    }
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showSecurityQuestionsUnlock = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showPostRecoveryResetPin) {
        PinSetupDialog(
            title = stringResource(R.string.change_pin),
            subtitle = stringResource(R.string.reset_pin_after_recovery),
            requireCurrentPin = false,
            onCheckCurrentPin = { _ -> true },
            onPinConfirmed = { newSecret, mode ->
                if (mode == CredentialMode.PASSPHRASE) {
                    viewModel.setPassphrase(newSecret, enableAppLock = uiState.preferences.appLockEnabled)
                } else {
                    viewModel.setPin(newSecret, enableAppLock = uiState.preferences.appLockEnabled)
                }
                showPostRecoveryResetPin = false
                onUnlocked()
            },
            onDismiss = {
                showPostRecoveryResetPin = false
                onUnlocked()
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (onBack != null) {
                NizhalTopBar(
                    title = stringResource(
                        if (lockTarget == LockTarget.VAULT) R.string.private_vault else R.string.app_lock
                    ),
                    onNavigateBack = onBack
                )
            }
        }
    ) { innerPadding ->
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(
                    if (lockTarget == LockTarget.VAULT) R.string.unlock_private_vault else R.string.unlock_nizhal_app
                ),
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (isPassphraseMode) {
                    stringResource(R.string.passphrase_configured)
                } else {
                    stringResource(R.string.pin_digits_option, configuredLen)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (uiState.isBiometricKeyInvalidated) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.biometric_invalidated_message),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(16.dp))

            if (isPassphraseMode) {
                OutlinedTextField(
                    value = passphraseInput,
                    onValueChange = {
                        passphraseInput = it
                        viewModel.clearPinError()
                    },
                    enabled = !isLockedOut && !isVerifying,
                    label = { Text(stringResource(R.string.unlock_with_passphrase)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (isVerifying) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(modifier = Modifier.width(120.dp))
                }
                (lockoutDisplay ?: uiState.pinError?.asString())?.let { err ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        enabled = !isLockedOut && !isVerifying && passphraseInput.isNotBlank(),
                        onClick = {
                            val candidate = passphraseInput
                            isVerifying = true
                            verifyScope.launch {
                                val ok = viewModel.verifyPin(candidate, lockTarget)
                                isVerifying = false
                                passphraseInput = ""
                                if (ok) onUnlocked()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.confirm))
                    }
                    if (canAttemptBiometric) {
                        FilledTonalButton(
                            enabled = !isLockedOut && !isVerifying,
                            onClick = { triggerBiometric() }
                        ) {
                            Icon(
                                Icons.Filled.Fingerprint,
                                contentDescription = stringResource(R.string.biometric_auth)
                            )
                        }
                    }
                }
            } else {
                // PIN dots dynamically match configured length (4, 5 legacy, or 6)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val dotCount = maxOf(configuredLen, pinInput.length)
                    repeat(dotCount) { idx ->
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(
                                    if (idx < pinInput.length) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    }
                                )
                        )
                    }
                }

                if (isVerifying) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(modifier = Modifier.width(120.dp))
                }

                (lockoutDisplay ?: uiState.pinError?.asString())?.let { err ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(Modifier.height(24.dp))

                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("BIO", "0", "DEL")
                )
                rows.forEach { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        modifier = Modifier.padding(vertical = 6.dp)
                    ) {
                        row.forEach { key ->
                            when (key) {
                                "BIO" -> {
                                    Surface(
                                        shape = CircleShape,
                                        color = extended.cardSurface,
                                        modifier = Modifier.size(68.dp).clickable(
                                            enabled = !isLockedOut && canAttemptBiometric
                                        ) { triggerBiometric() }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (canAttemptBiometric) {
                                                Icon(
                                                    Icons.Filled.Fingerprint,
                                                    contentDescription = stringResource(R.string.biometric_auth)
                                                )
                                            }
                                        }
                                    }
                                }
                                "DEL" -> {
                                    Surface(
                                        shape = CircleShape,
                                        color = extended.cardSurface,
                                        modifier = Modifier.size(68.dp).clickable(enabled = !isLockedOut) {
                                            if (pinInput.isNotEmpty()) {
                                                pinInput = pinInput.dropLast(1)
                                                viewModel.clearPinError()
                                            }
                                        }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = stringResource(R.string.delete))
                                        }
                                    }
                                }
                                else -> {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isLockedOut) extended.cardSurface.copy(alpha = 0.5f) else extended.cardSurface,
                                        modifier = Modifier.size(68.dp).clickable(enabled = !isLockedOut && !isVerifying) {
                                            if (pinInput.length < maxPadLen) {
                                                pinInput += key
                                                viewModel.clearPinError()
                                                if (pinInput.length == configuredLen) {
                                                    val candidate = pinInput
                                                    isVerifying = true
                                                    verifyScope.launch {
                                                        val ok = viewModel.verifyPin(candidate, lockTarget)
                                                        isVerifying = false
                                                        pinInput = ""
                                                        if (ok) {
                                                            onUnlocked()
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = key,
                                                style = MaterialTheme.typography.headlineSmall,
                                                color = if (isLockedOut) {
                                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    enabled = !isLockedOut,
                    onClick = { showRecoveryDialog = true }
                ) {
                    Text(stringResource(R.string.use_recovery_code))
                }
                if (uiState.hasSecurityQuestions) {
                    TextButton(
                        enabled = !isLockedOut,
                        onClick = { showSecurityQuestionsUnlock = true }
                    ) {
                        Text(stringResource(R.string.unlock_with_security_questions))
                    }
                }
            }
            if (!isPassphraseMode && pinInput.length >= 4 && pinInput.length != configuredLen) {
                Button(
                    enabled = !isLockedOut && !isVerifying,
                    onClick = {
                        val candidate = pinInput
                        isVerifying = true
                        verifyScope.launch {
                            val ok = viewModel.verifyPin(candidate, lockTarget)
                            isVerifying = false
                            pinInput = ""
                            if (ok) {
                                onUnlocked()
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.confirm))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VaultScreen(onBack: () -> Unit, showNavigateBack: Boolean = true, viewModel: PrivacyViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    SecureScreenEffect()

    LaunchedEffect(Unit) {
        viewModel.onVaultScreenEntered()
    }
    DisposableEffect(Unit) {
        onDispose {
            viewModel.onVaultScreenLeft()
        }
    }

    val extended = LocalNizhalColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showSetupPinDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var selectedToImport by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var previewItem by remember { mutableStateOf<VaultMediaEntity?>(null) }
    var pendingPermanentDeleteSingle by remember { mutableStateOf<VaultMediaEntity?>(null) }
    var showBatchPermanentDeleteConfirm by remember { mutableStateOf(false) }

    val deleteConfirmLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onSystemConfirmResult(result.resultCode == android.app.Activity.RESULT_OK)
    }

    val context = LocalContext.current
    LaunchedEffect(Unit) {
        viewModel.events.collectLatest { event ->
            when (event) {
                is PrivacyEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message.asString(context))
                is PrivacyEvent.LaunchIntentSender -> deleteConfirmLauncher.launch(
                    IntentSenderRequest.Builder(event.intentSender).build()
                )
            }
        }
    }

    if (uiState.isLockStoreCorrupted) {
        LockStoreRecoveryScreen(
            onBack = if (showNavigateBack) onBack else null,
            viewModel = viewModel
        )
        return
    } else if (!uiState.hasPinConfigured) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                NizhalTopBar(
                    title = stringResource(R.string.private_vault),
                    onNavigateBack = if (showNavigateBack) onBack else null
                )
            }
        ) { innerPadding ->
            EmptyState(
                title = stringResource(R.string.set_pin),
                subtitle = stringResource(R.string.vault_recovery_notice),
                icon = Icons.Outlined.Lock,
                actionLabel = stringResource(R.string.set_pin),
                onAction = { showSetupPinDialog = true },
                modifier = Modifier.padding(innerPadding)
            )
        }
    } else if (!uiState.isVaultUnlocked) {
        AppLockScreen(
            onUnlocked = {},
            onBack = if (showNavigateBack) onBack else null,
            lockTarget = LockTarget.VAULT,
            viewModel = viewModel
        )
        return
    }

    if (showSetupPinDialog) {
        PinSetupDialog(
            title = stringResource(R.string.set_pin),
            subtitle = stringResource(R.string.credential_mode_explanation),
            requireCurrentPin = false,
            onCheckCurrentPin = { _ -> true },
            onPinConfirmed = { newSecret, mode ->
                if (mode == CredentialMode.PASSPHRASE) {
                    viewModel.setPassphrase(newSecret, enableAppLock = false)
                } else {
                    viewModel.setPin(newSecret, enableAppLock = false)
                }
                showSetupPinDialog = false
            },
            onDismiss = { showSetupPinDialog = false }
        )
    }

    uiState.generatedRecoveryCode?.let { code ->
        RecoveryCodeDialog(
            code = code,
            onDone = viewModel::clearRecoveryBanner,
            initialExported = uiState.isRecoveryExported,
            onExportSuccess = viewModel::markRecoveryExported
        )
    }

    // Full-screen Public Media Import Picker
    if (showImportDialog) {
        FullScreenVaultImportDialog(
            publicMedia = uiState.publicMedia,
            selectedIds = selectedToImport,
            onToggleId = { id ->
                selectedToImport = if (id in selectedToImport) selectedToImport - id else selectedToImport + id
            },
            onSelectAll = { items ->
                selectedToImport = items.map { it.id }.toSet()
            },
            onClearSelection = { selectedToImport = emptySet() },
            onImport = {
                val chosen = uiState.publicMedia.filter { it.id in selectedToImport }
                viewModel.importMediaToVault(chosen)
                selectedToImport = emptySet()
                showImportDialog = false
            },
            onDismiss = {
                selectedToImport = emptySet()
                showImportDialog = false
            }
        )
    }

    // Full-screen Swipeable Decrypted Image & Direct-Streaming Video Pager Viewer
    previewItem?.let { initialItem ->
        VaultPagerViewerDialog(
            items = uiState.vaultItems,
            initialItem = initialItem,
            fullPreviewFiles = uiState.fullPreviewFiles,
            previewErrors = uiState.previewErrors,
            decryptingItemIds = uiState.decryptingItemIds,
            globalProcessingMessage = uiState.processingMessage,
            canStreamDirectly = viewModel::isDirectStreamSupported,
            onOpenStreamReader = viewModel::openVaultVideoReader,
            onRequestDecrypt = { target, force -> viewModel.decryptFullPreview(target, forceRetry = force) },
            onRestore = { target ->
                viewModel.restoreFromVault(target)
                if (uiState.vaultItems.size <= 1) {
                    previewItem = null
                }
            },
            onRequestDelete = { target ->
                pendingPermanentDeleteSingle = target
            },
            onDismiss = { previewItem = null }
        )
    }

    pendingPermanentDeleteSingle?.let { item ->
        VaultPermanentDeleteDialog(
            count = 1,
            onConfirm = {
                viewModel.deleteFromVault(item)
                pendingPermanentDeleteSingle = null
                if (uiState.vaultItems.size <= 1) {
                    previewItem = null
                }
            },
            onDismiss = { pendingPermanentDeleteSingle = null }
        )
    }

    if (showBatchPermanentDeleteConfirm) {
        VaultPermanentDeleteDialog(
            count = uiState.selectedVaultIds.size,
            onConfirm = {
                viewModel.deleteSelectedFromVault()
                showBatchPermanentDeleteConfirm = false
            },
            onDismiss = { showBatchPermanentDeleteConfirm = false }
        )
    }

    if (uiState.hasPinConfigured && uiState.isVaultUnlocked) {
        val inSelection = uiState.selectedVaultIds.isNotEmpty()
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                NizhalTopBar(
                    title = if (inSelection) {
                        stringResource(R.string.items_selected, uiState.selectedVaultIds.size)
                    } else {
                        stringResource(R.string.private_vault)
                    },
                    onNavigateBack = when {
                        inSelection -> ({ viewModel.clearVaultSelection() })
                        showNavigateBack -> onBack
                        else -> null
                    },
                    actions = {
                        if (inSelection) {
                            IconButton(onClick = viewModel::selectAllVault) {
                                Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.select_all))
                            }
                            IconButton(
                                onClick = viewModel::restoreSelectedFromVault,
                                enabled = uiState.canRestore
                            ) {
                                Icon(Icons.Filled.Restore, contentDescription = stringResource(R.string.export_from_vault))
                            }
                            IconButton(
                                onClick = { showBatchPermanentDeleteConfirm = true },
                                enabled = uiState.processingMessage == null
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.delete_permanently),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        } else {
                            if (uiState.vaultItems.isNotEmpty()) {
                                IconButton(onClick = viewModel::selectAllVault) {
                                    Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.select_all))
                                }
                            }
                            IconButton(onClick = viewModel::rebuildVaultIndex) {
                                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.rebuild_vault_index))
                            }
                            IconButton(onClick = {
                                viewModel.lockVaultNow()
                                if (showNavigateBack) onBack()
                            }) {
                                Icon(Icons.Filled.LockOpen, contentDescription = stringResource(R.string.vault_auto_lock))
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (inSelection) {
                    Surface(
                        color = extended.cardSurface,
                        tonalElevation = 3.dp,
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = viewModel::restoreSelectedFromVault,
                                enabled = uiState.canRestore,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.restore_selected, uiState.selectedVaultIds.size))
                            }
                            Button(
                                onClick = { showBatchPermanentDeleteConfirm = true },
                                enabled = uiState.processingMessage == null,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.delete_selected, uiState.selectedVaultIds.size))
                            }
                        }
                    }
                }
            },
            floatingActionButton = {
                if (!inSelection) {
                    FloatingActionButton(
                        onClick = { showImportDialog = true },
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.add_to_vault))
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                val bannerText = uiState.processingMessage
                bannerText?.let { status ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(
                                text = status.asString(),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }

                if (uiState.vaultItems.isEmpty()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            EmptyState(
                                title = stringResource(R.string.vault_empty),
                                subtitle = stringResource(R.string.vault_empty_subtitle),
                                icon = Icons.Filled.Security,
                                actionLabel = stringResource(R.string.add_to_vault),
                                onAction = { showImportDialog = true }
                            )
                        }
                        OutlinedButton(
                            onClick = viewModel::rebuildVaultIndex,
                            enabled = uiState.processingMessage == null,
                            modifier = Modifier.padding(bottom = 16.dp)
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.rebuild_vault_index))
                        }
                    }
                } else {
                    val context = LocalContext.current
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(uiState.vaultItems, key = { it.id }) { item ->
                            var thumbLoadFailed by remember(item.id, item.encryptedFileName) { mutableStateOf(false) }
                            val thumbRequest = remember(item.id, item.encryptedFileName) {
                                ImageRequest.Builder(context)
                                    .data(VaultThumbnailRequest(item))
                                    .diskCachePolicy(CachePolicy.DISABLED)
                                    .build()
                            }
                            val isSelected = item.id in uiState.selectedVaultIds
                            val selectedState = stringResource(R.string.state_selected)
                            val notSelectedState = stringResource(R.string.state_not_selected)
                            val clickActionLabel = stringResource(
                                if (inSelection) R.string.cd_toggle_selection else R.string.cd_open_media
                            )
                            val selectActionLabel = stringResource(R.string.cd_select_item)
                            Card(
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .then(
                                        if (isSelected) {
                                            Modifier.border(
                                                2.dp,
                                                MaterialTheme.colorScheme.primary,
                                                RoundedCornerShape(10.dp)
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .semantics(mergeDescendants = true) {
                                        if (inSelection || isSelected) {
                                            stateDescription = if (isSelected) selectedState else notSelectedState
                                        }
                                    }
                                    .combinedClickable(
                                        onClickLabel = clickActionLabel,
                                        onLongClickLabel = selectActionLabel,
                                        onClick = {
                                            if (inSelection) {
                                                viewModel.toggleVaultSelection(item.id)
                                            } else {
                                                previewItem = item
                                            }
                                        },
                                        onLongClick = { viewModel.toggleVaultSelection(item.id) }
                                    )
                            ) {
                                Box(Modifier.fillMaxSize()) {
                                    if (!thumbLoadFailed) {
                                        AsyncImage(
                                            model = thumbRequest,
                                            contentDescription = item.displayName,
                                            contentScale = ContentScale.Crop,
                                            onError = { thumbLoadFailed = true },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                            modifier = Modifier.fillMaxSize().padding(8.dp)
                                        ) {
                                            Icon(Icons.Filled.Lock, contentDescription = null)
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                item.displayName,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }

                                    if (item.isVideo) {
                                        Surface(
                                            color = Color.Black.copy(alpha = 0.55f),
                                            shape = CircleShape,
                                            modifier = Modifier.align(Alignment.Center).size(32.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Filled.PlayArrow,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }

                                    if (isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                                        )
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                                .size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FullScreenVaultImportDialog(
    publicMedia: List<com.nizhal.gallery.core.media.model.MediaItem>,
    selectedIds: Set<Long>,
    onToggleId: (Long) -> Unit,
    onSelectAll: (List<com.nizhal.gallery.core.media.model.MediaItem>) -> Unit,
    onClearSelection: () -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit
) {
    var filter by remember { mutableStateOf(MediaFilter.ALL) }
    val filtered = remember(publicMedia, filter) {
        when (filter) {
            MediaFilter.ALL -> publicMedia
            MediaFilter.PHOTOS -> publicMedia.filter { !it.isVideo }
            MediaFilter.VIDEOS -> publicMedia.filter { it.isVideo }
            else -> publicMedia
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            securePolicy = SecureFlagPolicy.SecureOn
        )
    ) {
        SecureScreenEffect()
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Scaffold(
                topBar = {
                    NizhalTopBar(
                        title = if (selectedIds.isEmpty()) {
                            stringResource(R.string.select_files_to_hide)
                        } else {
                            stringResource(R.string.items_selected, selectedIds.size)
                        },
                        onNavigateBack = onDismiss,
                        actions = {
                            if (selectedIds.isNotEmpty()) {
                                TextButton(onClick = onClearSelection) {
                                    Text(stringResource(R.string.cancel))
                                }
                            } else if (filtered.isNotEmpty()) {
                                IconButton(onClick = { onSelectAll(filtered) }) {
                                    Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.select_all))
                                }
                            }
                        }
                    )
                },
                bottomBar = {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        tonalElevation = 4.dp,
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                    ) {
                        Button(
                            onClick = onImport,
                            enabled = selectedIds.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.add_to_vault_count, selectedIds.size))
                        }
                    }
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        FilterChip(
                            selected = filter == MediaFilter.ALL,
                            onClick = { filter = MediaFilter.ALL },
                            label = { Text(stringResource(R.string.all_with_count, publicMedia.size)) }
                        )
                        FilterChip(
                            selected = filter == MediaFilter.PHOTOS,
                            onClick = { filter = MediaFilter.PHOTOS },
                            label = { Text(stringResource(R.string.all_photos)) }
                        )
                        FilterChip(
                            selected = filter == MediaFilter.VIDEOS,
                            onClick = { filter = MediaFilter.VIDEOS },
                            label = { Text(stringResource(R.string.all_videos)) }
                        )
                    }

                    if (filtered.isEmpty()) {
                        EmptyState(
                            title = stringResource(R.string.no_media_title),
                            subtitle = stringResource(R.string.no_media_subtitle)
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            contentPadding = PaddingValues(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filtered, key = { it.id }) { item ->
                                val isSel = item.id in selectedIds
                                val selectedState = stringResource(R.string.state_selected)
                                val notSelectedState = stringResource(R.string.state_not_selected)
                                val toggleLabel = stringResource(R.string.cd_toggle_selection)
                                Box(
                                    modifier = Modifier
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .then(
                                            if (isSel) {
                                                Modifier.border(
                                                    2.dp,
                                                    MaterialTheme.colorScheme.primary,
                                                    RoundedCornerShape(8.dp)
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .semantics(mergeDescendants = true) {
                                            stateDescription = if (isSel) selectedState else notSelectedState
                                        }
                                        .clickable(onClickLabel = toggleLabel) { onToggleId(item.id) }
                                ) {
                                    AsyncImage(
                                        model = item.uri,
                                        contentDescription = item.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (item.isVideo) {
                                        Surface(
                                            color = Color.Black.copy(alpha = 0.65f),
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .padding(4.dp)
                                        ) {
                                            Text(
                                                text = item.duration.formatDuration(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (isSel) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                                        )
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                                .size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultPagerViewerDialog(
    items: List<VaultMediaEntity>,
    initialItem: VaultMediaEntity,
    fullPreviewFiles: Map<Long, File>,
    previewErrors: Map<Long, UiText>,
    decryptingItemIds: Set<Long>,
    globalProcessingMessage: UiText?,
    canStreamDirectly: (VaultMediaEntity) -> Boolean,
    onOpenStreamReader: (VaultMediaEntity) -> VaultRandomAccessReader?,
    onRequestDecrypt: (VaultMediaEntity, Boolean) -> Unit,
    onRestore: (VaultMediaEntity) -> Unit,
    onRequestDelete: (VaultMediaEntity) -> Unit,
    onDismiss: () -> Unit
) {
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    val initialIndex = remember(initialItem.id) {
        items.indexOfFirst { it.id == initialItem.id }
            .coerceAtLeast(0)
            .coerceAtMost(items.lastIndex)
    }
    val pagerState = rememberPagerState(
        initialPage = initialIndex,
        pageCount = { items.size }
    )
    var isCurrentZoomed by remember { mutableStateOf(false) }
    var chromeVisible by remember { mutableStateOf(true) }

    LaunchedEffect(pagerState.currentPage, items.size) {
        isCurrentZoomed = false
        if (items.isNotEmpty() && pagerState.currentPage >= items.size) {
            pagerState.scrollToPage(items.lastIndex)
        }
    }

    val safeIndex = pagerState.currentPage.coerceIn(0, items.lastIndex)
    val currentItem = items[safeIndex]
    val canStreamCurrent = remember(currentItem.id, currentItem.encryptedFileName) {
        canStreamDirectly(currentItem)
    }
    LaunchedEffect(currentItem.id, canStreamCurrent) {
        if (!canStreamCurrent) {
            onRequestDecrypt(currentItem, false)
        }
    }

    val currentDecryptedFile = fullPreviewFiles[currentItem.id]
    val currentPreviewError = previewErrors[currentItem.id]
    val isCurrentDecrypting = if (canStreamCurrent) {
        globalProcessingMessage != null
    } else {
        currentPreviewError == null &&
            (
                currentDecryptedFile == null ||
                    currentItem.id in decryptingItemIds ||
                    globalProcessingMessage != null
                )
    }
    val showChrome = chromeVisible || isCurrentDecrypting || currentPreviewError != null
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            securePolicy = SecureFlagPolicy.SecureOn
        )
    ) {
        SecureScreenEffect()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            HorizontalPager(
                state = pagerState,
                key = { index -> items[index].id },
                userScrollEnabled = !isCurrentZoomed,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val pageItem = items.getOrNull(page) ?: return@HorizontalPager
                val isActivePage = page == pagerState.currentPage
                val canStreamPage = remember(pageItem.id, pageItem.encryptedFileName) {
                    canStreamDirectly(pageItem)
                }
                val decryptedFile = fullPreviewFiles[pageItem.id]
                val previewError = previewErrors[pageItem.id]
                val context = LocalContext.current

                Box(modifier = Modifier.fillMaxSize()) {
                    if (canStreamPage && pageItem.isVideo) {
                        VideoPlayerView(
                            uri = Uri.parse("vault://stream/${pageItem.id}/${Uri.encode(pageItem.displayName)}"),
                            mediaId = pageItem.id,
                            isActivePage = isActivePage,
                            startMuted = false,
                            resumePositionMs = 0L,
                            onSavePosition = {},
                            onOpenExternal = {},
                            controlsVisible = chromeVisible,
                            onToggleControls = { chromeVisible = !chromeVisible },
                            onRequestPip = null,
                            vaultReaderProvider = { onOpenStreamReader(pageItem) },
                            bottomOverlayPadding = if (isLandscape) 10.dp else 16.dp,
                            onAutoHideControls = { chromeVisible = false }
                        )
                    } else if (decryptedFile != null) {
                        if (pageItem.isVideo) {
                            VideoPlayerView(
                                uri = Uri.fromFile(decryptedFile),
                                mediaId = pageItem.id,
                                isActivePage = isActivePage,
                                startMuted = false,
                                resumePositionMs = 0L,
                                onSavePosition = {},
                                onOpenExternal = {},
                                controlsVisible = chromeVisible,
                                onToggleControls = { chromeVisible = !chromeVisible },
                                onRequestPip = null,
                                bottomOverlayPadding = if (isLandscape) 10.dp else 16.dp,
                                onAutoHideControls = { chromeVisible = false }
                            )
                        } else {
                            ZoomableVaultImagePage(
                                file = decryptedFile,
                                contentDescription = pageItem.displayName,
                                itemId = pageItem.id,
                                onZoomChanged = { zoomed ->
                                    if (isActivePage) isCurrentZoomed = zoomed
                                },
                                onSingleTap = { chromeVisible = !chromeVisible }
                            )
                        }
                    } else {
                        if (!pageItem.isVideo) {
                            val thumbRequest = remember(pageItem.id, pageItem.encryptedFileName) {
                                ImageRequest.Builder(context)
                                    .data(VaultThumbnailRequest(pageItem))
                                    .diskCachePolicy(CachePolicy.DISABLED)
                                    .build()
                            }
                            AsyncImage(
                                model = thumbRequest,
                                contentDescription = pageItem.displayName,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp)
                        ) {
                            if (previewError != null) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = null,
                                    tint = Color(0xFFFFD54F),
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = previewError.asString(),
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center
                                )
                                FilledTonalButton(onClick = { onRequestDecrypt(pageItem, true) }) {
                                    Text(stringResource(R.string.retry))
                                }
                            } else {
                                CircularProgressIndicator(color = Color.White)
                                Text(
                                    text = stringResource(R.string.loading),
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }

            if (showChrome) {
                // Top Bar with position indicator (plus video Restore/Delete actions when viewing video)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.65f))
                        .statusBarsPadding()
                        .padding(
                            horizontal = 8.dp,
                            vertical = if (isLandscape && currentItem.isVideo) 2.dp else 6.dp
                        )
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.close),
                            tint = Color.White
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentItem.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(
                                R.string.vault_pager_meta,
                                safeIndex + 1,
                                items.size,
                                currentItem.sizeBytes.formatFileSize(),
                                currentItem.mimeType
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (currentItem.isVideo) {
                        IconButton(
                            onClick = { onRestore(currentItem) },
                            enabled = !isCurrentDecrypting && (canStreamCurrent || currentDecryptedFile != null)
                        ) {
                            Icon(
                                Icons.Filled.Restore,
                                contentDescription = stringResource(R.string.export_from_vault),
                                tint = if (!isCurrentDecrypting && (canStreamCurrent || currentDecryptedFile != null)) {
                                    Color.White
                                } else {
                                    Color.White.copy(alpha = 0.38f)
                                }
                            )
                        }
                        IconButton(
                            onClick = { onRequestDelete(currentItem) },
                            enabled = !isCurrentDecrypting
                        ) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.delete_permanently),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                // Bottom Actions (hidden on unlocked ready videos so playback controls stay clean)
                if (!currentItem.isVideo || isCurrentDecrypting || (!canStreamCurrent && currentDecryptedFile == null)) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.72f))
                            .navigationBarsPadding()
                            .padding(
                                horizontal = 16.dp,
                                vertical = if (isLandscape && currentItem.isVideo) 4.dp else 10.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(if (isLandscape && currentItem.isVideo) 4.dp else 8.dp)
                    ) {
                        if (isCurrentDecrypting || (!canStreamCurrent && currentDecryptedFile == null)) {
                            Text(
                                text = stringResource(R.string.wait_decrypt_before_restore),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFFFD54F),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = { onRestore(currentItem) },
                                enabled = !isCurrentDecrypting && (canStreamCurrent || currentDecryptedFile != null),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color.White,
                                    disabledContentColor = Color.White.copy(alpha = 0.38f)
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.export_from_vault))
                            }
                            Button(
                                onClick = { onRequestDelete(currentItem) },
                                enabled = !isCurrentDecrypting,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.delete_permanently))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableVaultImagePage(
    file: File,
    contentDescription: String,
    itemId: Long,
    onZoomChanged: (Boolean) -> Unit,
    onSingleTap: () -> Unit
) {
    var scale by remember(itemId) { mutableFloatStateOf(1f) }
    var offset by remember(itemId) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(scale) {
        onZoomChanged(scale > 1.05f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(itemId) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .pointerInput(itemId) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        if (pressedCount > 1 || zoomChange != 1f) {
                            val newScale = (scale * zoomChange).coerceIn(1f, 5f)
                            scale = newScale
                            offset = if (newScale > 1.05f) {
                                Offset(
                                    x = (offset.x + panChange.x).coerceIn(-800f * newScale, 800f * newScale),
                                    y = (offset.y + panChange.y).coerceIn(-800f * newScale, 800f * newScale)
                                )
                            } else {
                                Offset.Zero
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (scale > 1.05f && panChange != Offset.Zero) {
                            offset = Offset(
                                x = (offset.x + panChange.x).coerceIn(-800f * scale, 800f * scale),
                                y = (offset.y + panChange.y).coerceIn(-800f * scale, 800f * scale)
                            )
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        val context = LocalContext.current
        val secureImageRequest = remember(file.absolutePath, itemId) {
            ImageRequest.Builder(context)
                .data(file)
                .diskCachePolicy(CachePolicy.DISABLED)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .build()
        }
        AsyncImage(
            model = secureImageRequest,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y
                )
        )
    }
}

@Composable
private fun VaultPermanentDeleteDialog(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = { Text(stringResource(R.string.permanent_delete_warning_title)) },
        text = { Text(stringResource(R.string.vault_permanent_delete_warning, count)) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text(stringResource(R.string.delete_permanently))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
internal fun RecoveryCodeDialog(code: String, onDone: () -> Unit, initialExported: Boolean = false, onExportSuccess: () -> Unit = {}) {
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val scope = rememberCoroutineScope()
    var isSavingFile by remember { mutableStateOf(false) }
    var showExportWarning by remember { mutableStateOf(false) }
    var isExported by rememberSaveable(code) { mutableStateOf(initialExported) }
    var exportStatus by rememberSaveable(code) { mutableStateOf<String?>(null) }

    LaunchedEffect(initialExported) {
        if (initialExported) isExported = true
    }

    // Keep screenshots blocked while recovery code is displayed.
    SecureScreenEffect(allowScreenshot = false)

    val savedMsg = stringResource(R.string.recovery_file_saved)
    val failedMsg = stringResource(R.string.recovery_file_save_failed)

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isSavingFile = true
        scope.launch {
            val saved = writeRecoveryBitmapToDocument(context, uri, code)
            if (saved) {
                isExported = true
                exportStatus = savedMsg
                onExportSuccess()
            } else {
                exportStatus = failedMsg
            }
            Toast.makeText(context, exportStatus, Toast.LENGTH_SHORT).show()
            isSavingFile = false
        }
    }

    if (showExportWarning) {
        AlertDialog(
            onDismissRequest = { showExportWarning = false },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.recovery_export_warning_title)) },
            text = { Text(stringResource(R.string.recovery_export_warning_message)) },
            dismissButton = {
                TextButton(onClick = { showExportWarning = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showExportWarning = false
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                        createDocumentLauncher.launch("nizhal_recovery_$stamp.png")
                    }
                ) {
                    Text(stringResource(R.string.confirm_export_recovery_code))
                }
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDone,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            securePolicy = SecureFlagPolicy.SecureOn
        ),
        containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.recovery_code)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.nizhal_bullet_prefix, stringResource(R.string.recovery_code)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = code,
                            style = MaterialTheme.typography.headlineSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = stringResource(R.string.vault_recovery_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                val displayStatus = when {
                    exportStatus != null -> exportStatus
                    isExported -> savedMsg
                    else -> null
                }
                Surface(
                    color = if (isExported) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = displayStatus ?: stringResource(R.string.recovery_write_down_warning),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isExported) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        },
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        dismissButton = if (!isExported) {
            {
                FilledTonalButton(
                    enabled = !isSavingFile,
                    onClick = { showExportWarning = true }
                ) {
                    Icon(Icons.Filled.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.export_recovery_code))
                }
            }
        } else {
            null
        },
        confirmButton = {
            if (isExported) {
                Button(onClick = onDone) { Text(stringResource(R.string.done)) }
            } else {
                TextButton(onClick = onDone) { Text(stringResource(R.string.done)) }
            }
        }
    )
}

internal suspend fun writeRecoveryBitmapToDocument(context: Context, uri: Uri, code: String): Boolean = withContext(Dispatchers.IO) {
    val bmp = renderFallbackRecoveryBitmap(context, code)
    try {
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) error("Bitmap compression failed")
            } ?: error("Unable to open SAF output stream")
            true
        }.getOrDefault(false)
    } finally {
        bmp.recycle()
    }
}

private fun renderFallbackRecoveryBitmap(context: Context, code: String): Bitmap {
    val bmp = Bitmap.createBitmap(960, 480, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    canvas.drawColor(android.graphics.Color.WHITE)
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF333333.toInt()
        textSize = 36f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF6750A4.toInt()
        textSize = 56f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }
    val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF555555.toInt()
        textSize = 26f
        textAlign = Paint.Align.CENTER
    }
    canvas.drawText(context.getString(R.string.recovery_bitmap_title), 480f, 120f, titlePaint)
    canvas.drawText(code, 480f, 240f, codePaint)
    canvas.drawText(context.getString(R.string.recovery_bitmap_note), 480f, 340f, notePaint)
    return bmp
}

private enum class IdentityVerifyMode {
    PIN,
    RECOVERY_CODE,
    SECURITY_QUESTIONS
}

private fun formatLockoutDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(1L)
    val hours = safe / 3600L
    val mins = (safe % 3600L) / 60L
    val secs = safe % 60L
    return when {
        hours > 0L -> String.format(Locale.US, "%dh %02dm %02ds", hours, mins, secs)
        mins > 0L -> String.format(Locale.US, "%dm %02ds", mins, secs)
        else -> "${secs}s"
    }
}

@Composable
private fun IdentityVerificationBlock(
    promptMessage: String,
    credentialMode: CredentialMode = CredentialMode.PIN,
    hasSecurityQuestions: Boolean,
    securityQuestions: Pair<String, String>?,
    isLockedOut: Boolean = false,
    lockoutRemainingSeconds: Long = 0L,
    onVerified: () -> Unit,
    onCheckPin: suspend (String) -> Boolean,
    onCheckRecoveryCode: suspend (String) -> Boolean,
    onCheckSecurityAnswers: suspend (String, String) -> Boolean,
    confirmLabel: String,
    isDestructiveConfirm: Boolean = false,
    onDismiss: () -> Unit
) {
    var mode by remember { mutableStateOf(IdentityVerifyMode.PIN) }
    var currentPin by remember { mutableStateOf("") }
    var recoveryCode by remember { mutableStateOf("") }
    var answer1 by remember { mutableStateOf("") }
    var answer2 by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var isVerifying by remember { mutableStateOf(false) }
    val verifyScope = rememberCoroutineScope()
    val msgPinIncorrect = stringResource(R.string.credential_incorrect)
    val msgRecoveryInvalid = stringResource(R.string.recovery_code_invalid)
    val msgAnswersMismatch = stringResource(R.string.security_answers_mismatch)
    val lockoutDisplay = if (isLockedOut) {
        stringResource(R.string.lockout_wait_message, formatLockoutDuration(lockoutRemainingSeconds))
    } else {
        null
    }
    LaunchedEffect(isLockedOut) {
        if (!isLockedOut) errorMsg = null
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(text = promptMessage, style = MaterialTheme.typography.bodySmall)

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            FilterChip(
                selected = mode == IdentityVerifyMode.PIN,
                onClick = {
                    mode = IdentityVerifyMode.PIN
                    errorMsg = null
                },
                label = {
                    Text(
                        stringResource(
                            if (credentialMode == CredentialMode.PASSPHRASE) {
                                R.string.credential_mode_passphrase
                            } else {
                                R.string.verify_with_pin
                            }
                        )
                    )
                }
            )
            FilterChip(
                selected = mode == IdentityVerifyMode.RECOVERY_CODE,
                onClick = {
                    mode = IdentityVerifyMode.RECOVERY_CODE
                    errorMsg = null
                },
                label = { Text(stringResource(R.string.verify_with_recovery)) }
            )
            if (hasSecurityQuestions && securityQuestions != null) {
                FilterChip(
                    selected = mode == IdentityVerifyMode.SECURITY_QUESTIONS,
                    onClick = {
                        mode = IdentityVerifyMode.SECURITY_QUESTIONS
                        errorMsg = null
                    },
                    label = { Text(stringResource(R.string.verify_with_questions)) }
                )
            }
        }

        when (mode) {
            IdentityVerifyMode.PIN -> {
                OutlinedTextField(
                    value = currentPin,
                    onValueChange = {
                        currentPin = if (credentialMode == CredentialMode.PASSPHRASE) {
                            it.take(128)
                        } else {
                            it.filter(Char::isDigit).take(8)
                        }
                        errorMsg = null
                    },
                    enabled = !isLockedOut,
                    label = {
                        Text(
                            stringResource(
                                if (credentialMode == CredentialMode.PASSPHRASE) {
                                    R.string.enter_passphrase
                                } else {
                                    R.string.enter_current_pin
                                }
                            )
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (credentialMode == CredentialMode.PASSPHRASE) {
                            KeyboardType.Password
                        } else {
                            KeyboardType.NumberPassword
                        }
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            IdentityVerifyMode.RECOVERY_CODE -> {
                OutlinedTextField(
                    value = recoveryCode,
                    onValueChange = {
                        recoveryCode = it
                        errorMsg = null
                    },
                    enabled = !isLockedOut,
                    label = { Text(stringResource(R.string.recovery_code)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            IdentityVerifyMode.SECURITY_QUESTIONS -> {
                Text(
                    text = securityQuestions?.first ?: stringResource(R.string.security_question_1),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = answer1,
                    onValueChange = {
                        answer1 = it
                        errorMsg = null
                    },
                    enabled = !isLockedOut,
                    label = { Text(stringResource(R.string.security_answer_1)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = securityQuestions?.second ?: stringResource(R.string.security_question_2),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = answer2,
                    onValueChange = {
                        answer2 = it
                        errorMsg = null
                    },
                    enabled = !isLockedOut,
                    label = { Text(stringResource(R.string.security_answer_2)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        (lockoutDisplay ?: errorMsg)?.let { err ->
            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        val inputReady = !isLockedOut &&
            when (mode) {
                IdentityVerifyMode.PIN -> if (credentialMode == CredentialMode.PASSPHRASE) {
                    currentPin.trim().isNotEmpty()
                } else {
                    currentPin.length >= 4
                }
                IdentityVerifyMode.RECOVERY_CODE -> recoveryCode.isNotBlank()
                IdentityVerifyMode.SECURITY_QUESTIONS -> answer1.isNotBlank() && answer2.isNotBlank()
            }

        Row(
            horizontalArrangement = Arrangement.End,
            modifier = Modifier.fillMaxWidth()
        ) {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
            TextButton(
                enabled = inputReady && !isVerifying,
                onClick = {
                    isVerifying = true
                    verifyScope.launch {
                        val ok = when (mode) {
                            IdentityVerifyMode.PIN -> onCheckPin(currentPin)
                            IdentityVerifyMode.RECOVERY_CODE -> onCheckRecoveryCode(recoveryCode)
                            IdentityVerifyMode.SECURITY_QUESTIONS -> onCheckSecurityAnswers(answer1, answer2)
                        }
                        isVerifying = false
                        if (ok) {
                            onVerified()
                        } else {
                            errorMsg = when (mode) {
                                IdentityVerifyMode.PIN -> msgPinIncorrect
                                IdentityVerifyMode.RECOVERY_CODE -> msgRecoveryInvalid
                                IdentityVerifyMode.SECURITY_QUESTIONS -> msgAnswersMismatch
                            }
                        }
                    }
                }
            ) {
                Text(
                    text = confirmLabel,
                    color = if (isDestructiveConfirm) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
fun SecurityVerificationDialog(
    title: String,
    promptMessage: String,
    onVerified: () -> Unit,
    onDismiss: () -> Unit,
    viewModel: PrivacyViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val extended = LocalNizhalColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(title) },
        text = {
            SecureScreenEffect()
            IdentityVerificationBlock(
                promptMessage = promptMessage,
                credentialMode = uiState.credentialMode,
                hasSecurityQuestions = uiState.hasSecurityQuestions,
                securityQuestions = uiState.securityQuestions,
                isLockedOut = uiState.isLockedOut,
                lockoutRemainingSeconds = uiState.lockoutRemainingSeconds,
                onVerified = onVerified,
                onCheckPin = viewModel::checkCurrentPin,
                onCheckRecoveryCode = viewModel::checkRecoveryCodeOnly,
                onCheckSecurityAnswers = viewModel::checkSecurityAnswersOnly,
                confirmLabel = stringResource(R.string.confirm),
                onDismiss = onDismiss
            )
        },
        confirmButton = {},
        dismissButton = {}
    )
}

@Composable
private fun PinSetupDialog(
    title: String,
    subtitle: String? = null,
    requireCurrentPin: Boolean,
    credentialMode: CredentialMode = CredentialMode.PIN,
    hasSecurityQuestions: Boolean = false,
    securityQuestions: Pair<String, String>? = null,
    isLockedOut: Boolean = false,
    lockoutRemainingSeconds: Long = 0L,
    onCheckCurrentPin: suspend (String) -> Boolean,
    onCheckRecoveryCode: suspend (String) -> Boolean = { false },
    onCheckSecurityAnswers: suspend (String, String) -> Boolean = { _, _ -> false },
    onPinConfirmed: (String, CredentialMode) -> Unit,
    onDismiss: () -> Unit
) {
    val extended = LocalNizhalColors.current
    var currentPinVerified by remember { mutableStateOf(!requireCurrentPin) }

    var selectedMode by remember { mutableStateOf(credentialMode) }
    var pinLengthChoice by remember { mutableIntStateOf(6) }
    var secret1 by remember { mutableStateOf("") }
    var secret2 by remember { mutableStateOf("") }

    val credentialValid = when (selectedMode) {
        CredentialMode.PIN -> secret1.length == pinLengthChoice && (secret1.length == 4 || secret1.length == 6)
        CredentialMode.PASSPHRASE -> secret1.trim().length >= AppLockManager.MIN_PASSPHRASE_LENGTH
    }
    val matchOk = secret1 == secret2

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(title) },
        text = {
            SecureScreenEffect()
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!currentPinVerified) {
                    IdentityVerificationBlock(
                        promptMessage = subtitle ?: stringResource(R.string.verify_current_pin_to_change),
                        credentialMode = credentialMode,
                        hasSecurityQuestions = hasSecurityQuestions,
                        securityQuestions = securityQuestions,
                        isLockedOut = isLockedOut,
                        lockoutRemainingSeconds = lockoutRemainingSeconds,
                        onVerified = { currentPinVerified = true },
                        onCheckPin = onCheckCurrentPin,
                        onCheckRecoveryCode = onCheckRecoveryCode,
                        onCheckSecurityAnswers = onCheckSecurityAnswers,
                        confirmLabel = stringResource(R.string.confirm),
                        onDismiss = onDismiss
                    )
                } else {
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        text = stringResource(R.string.credential_mode_label),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        FilterChip(
                            selected = selectedMode == CredentialMode.PIN,
                            onClick = {
                                if (selectedMode != CredentialMode.PIN) {
                                    selectedMode = CredentialMode.PIN
                                    secret1 = ""
                                    secret2 = ""
                                }
                            },
                            label = { Text(stringResource(R.string.credential_mode_pin)) }
                        )
                        FilterChip(
                            selected = selectedMode == CredentialMode.PASSPHRASE,
                            onClick = {
                                if (selectedMode != CredentialMode.PASSPHRASE) {
                                    selectedMode = CredentialMode.PASSPHRASE
                                    secret1 = ""
                                    secret2 = ""
                                }
                            },
                            label = { Text(stringResource(R.string.credential_mode_passphrase)) }
                        )
                    }
                    Text(
                        text = stringResource(R.string.credential_mode_explanation),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (selectedMode == CredentialMode.PIN) {
                        Text(
                            text = stringResource(R.string.pin_length_label),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(6, 4).forEach { len ->
                                FilterChip(
                                    selected = pinLengthChoice == len,
                                    onClick = {
                                        pinLengthChoice = len
                                        secret1 = secret1.take(len)
                                        secret2 = secret2.take(len)
                                    },
                                    label = { Text(stringResource(R.string.pin_digits_option, len)) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = secret1,
                            onValueChange = { secret1 = it.filter(Char::isDigit).take(pinLengthChoice) },
                            label = { Text(stringResource(R.string.enter_pin)) },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = secret2,
                            onValueChange = { secret2 = it.filter(Char::isDigit).take(pinLengthChoice) },
                            label = { Text(stringResource(R.string.confirm_pin)) },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        OutlinedTextField(
                            value = secret1,
                            onValueChange = { secret1 = it.take(128) },
                            label = { Text(stringResource(R.string.enter_passphrase)) },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = secret2,
                            onValueChange = { secret2 = it.take(128) },
                            label = { Text(stringResource(R.string.confirm_passphrase)) },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    val helperMsg = when {
                        secret1.isNotEmpty() && !credentialValid -> if (selectedMode == CredentialMode.PASSPHRASE) {
                            stringResource(R.string.passphrase_rule)
                        } else {
                            stringResource(R.string.pin_rule_4_or_6) + " ($pinLengthChoice)"
                        }
                        secret2.isNotEmpty() && !matchOk -> if (selectedMode == CredentialMode.PASSPHRASE) {
                            stringResource(R.string.passphrase_mismatch)
                        } else {
                            stringResource(R.string.pin_mismatch)
                        }
                        else -> if (selectedMode == CredentialMode.PASSPHRASE) {
                            stringResource(R.string.passphrase_rule)
                        } else {
                            stringResource(R.string.pin_rule_4_or_6)
                        }
                    }
                    val hasValidationError = (secret1.isNotEmpty() && !credentialValid) ||
                        (secret2.isNotEmpty() && !matchOk)
                    Text(
                        text = helperMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasValidationError) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        },
        confirmButton = {
            if (currentPinVerified) {
                TextButton(
                    enabled = credentialValid && matchOk,
                    onClick = { onPinConfirmed(secret1, selectedMode) }
                ) { Text(stringResource(R.string.save)) }
            }
        },
        dismissButton = {
            if (currentPinVerified) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        }
    )
}

private sealed interface PendingSecurityChange {
    data class ToggleAppLock(val targetEnabled: Boolean) : PendingSecurityChange
    data class ToggleBiometric(val targetEnabled: Boolean) : PendingSecurityChange
    data class SetAutoLock(val seconds: Int) : PendingSecurityChange
    data class ToggleShowVaultTab(val targetShow: Boolean) : PendingSecurityChange
    data object BackupExport : PendingSecurityChange
    data object BackupRestore : PendingSecurityChange
    data object SetDecoyPin : PendingSecurityChange
    data object DisableDecoyPin : PendingSecurityChange
}

@Composable
fun PrivacySecuritySettingsCard(
    onOpenVault: () -> Unit,
    expanded: Boolean = true,
    onToggleExpanded: (() -> Unit)? = null,
    reduceAnimations: Boolean = false,
    viewModel: PrivacyViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val backupInspection by viewModel.backupInspection.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    var showPinDialog by remember { mutableStateOf(false) }
    var showDecoyPinDialog by remember { mutableStateOf(false) }
    var showDisableConfirmDialog by remember { mutableStateOf(false) }
    var pendingSecurityChange by remember { mutableStateOf<PendingSecurityChange?>(null) }
    var pendingExportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    var restorePassphraseInput by remember { mutableStateOf("") }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            pendingExportUri = uri
        }
    }
    val restoreBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.clearBackupInspection()
            restorePassphraseInput = ""
            pendingRestoreUri = uri
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collectLatest { event ->
            if (event is PrivacyEvent.ShowMessage) {
                Toast.makeText(context, event.message.asString(context), Toast.LENGTH_LONG).show()
            }
        }
    }

    var showSecurityQuestionsDialog by remember { mutableStateOf(false) }
    var sqPinVerified by remember { mutableStateOf(false) }
    var q1Input by remember { mutableStateOf("What is your first pet's name?") }
    var a1Input by remember { mutableStateOf("") }
    var q2Input by remember { mutableStateOf("What city were you born in?") }
    var a2Input by remember { mutableStateOf("") }

    val biometricEnrollTitle = stringResource(R.string.biometric_reenroll_title)
    val biometricEnrollSubtitle = stringResource(R.string.biometric_reenroll_subtitle)
    val biometricCancel = stringResource(R.string.cancel)

    uiState.generatedRecoveryCode?.let { code ->
        RecoveryCodeDialog(
            code = code,
            onDone = viewModel::clearRecoveryBanner,
            initialExported = uiState.isRecoveryExported,
            onExportSuccess = viewModel::markRecoveryExported
        )
    }

    pendingSecurityChange?.let { pending ->
        val promptRes = when (pending) {
            is PendingSecurityChange.ToggleAppLock -> R.string.verify_pin_to_toggle_app_lock
            is PendingSecurityChange.ToggleBiometric -> if (pending.targetEnabled) {
                R.string.verify_pin_to_enable_biometric
            } else {
                R.string.verify_pin_to_disable_biometric
            }
            is PendingSecurityChange.SetAutoLock,
            is PendingSecurityChange.ToggleShowVaultTab -> R.string.verify_pin_to_change_security
            PendingSecurityChange.BackupExport,
            PendingSecurityChange.BackupRestore -> R.string.verify_pin_for_backup
            PendingSecurityChange.SetDecoyPin,
            PendingSecurityChange.DisableDecoyPin -> R.string.verify_pin_for_decoy
        }
        SecurityVerificationDialog(
            title = stringResource(R.string.privacy_and_security),
            promptMessage = stringResource(promptRes),
            onVerified = {
                pendingSecurityChange = null
                when (pending) {
                    is PendingSecurityChange.ToggleAppLock -> {
                        viewModel.toggleAppLock(pending.targetEnabled, verified = true)
                    }
                    is PendingSecurityChange.ToggleBiometric -> {
                        if (pending.targetEnabled) {
                            val activity = context as? FragmentActivity
                            if (activity != null) {
                                viewModel.enrollBiometricWithPrompt(
                                    activity = activity,
                                    title = biometricEnrollTitle,
                                    subtitle = biometricEnrollSubtitle,
                                    negativeButtonText = biometricCancel
                                )
                            }
                        } else {
                            viewModel.disableBiometric(verified = true)
                        }
                    }
                    is PendingSecurityChange.SetAutoLock -> {
                        viewModel.setVaultAutoLockSeconds(pending.seconds, verified = true)
                    }
                    is PendingSecurityChange.ToggleShowVaultTab -> {
                        viewModel.toggleShowVaultInNav(pending.targetShow, verified = true)
                    }
                    PendingSecurityChange.BackupExport -> {
                        viewModel.unlockVaultForVerifiedBackup()
                        exportBackupLauncher.launch("nizhal_vault_backup.nzlb")
                    }
                    PendingSecurityChange.BackupRestore -> {
                        viewModel.unlockVaultForVerifiedBackup()
                        restoreBackupLauncher.launch(arrayOf("*/*"))
                    }
                    PendingSecurityChange.SetDecoyPin -> {
                        showDecoyPinDialog = true
                    }
                    PendingSecurityChange.DisableDecoyPin -> {
                        viewModel.disableDecoyPin(verified = true)
                    }
                }
            },
            onDismiss = { pendingSecurityChange = null },
            viewModel = viewModel
        )
    }

    pendingExportUri?.let { destUri ->
        var pass1 by remember(destUri) { mutableStateOf("") }
        var pass2 by remember(destUri) { mutableStateOf("") }
        val passValid = pass1.length >= VaultBackupManager.MIN_BACKUP_PASSPHRASE_LENGTH
        val matchOk = pass1 == pass2
        AlertDialog(
            onDismissRequest = {
                pass1 = ""
                pass2 = ""
                pendingExportUri = null
            },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.vault_backup_export)) },
            text = {
                SecureScreenEffect()
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.vault_backup_passphrase_rule),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = pass1,
                        onValueChange = { pass1 = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text(stringResource(R.string.vault_backup_passphrase_hint)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pass2,
                        onValueChange = { pass2 = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text(stringResource(R.string.vault_backup_confirm_passphrase_hint)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = stringResource(R.string.vault_backup_forgot_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = passValid && matchOk,
                    onClick = {
                        val chars = pass1.toCharArray()
                        pass1 = ""
                        pass2 = ""
                        pendingExportUri = null
                        viewModel.exportVaultBackup(destUri, chars)
                    }
                ) {
                    Text(stringResource(R.string.vault_backup_export))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pass1 = ""
                        pass2 = ""
                        pendingExportUri = null
                    }
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    pendingRestoreUri?.let { srcUri ->
        val inspected = backupInspection
        AlertDialog(
            onDismissRequest = {
                restorePassphraseInput = ""
                viewModel.clearBackupInspection()
                pendingRestoreUri = null
            },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.vault_backup_restore)) },
            text = {
                SecureScreenEffect()
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (inspected == null) {
                        OutlinedTextField(
                            value = restorePassphraseInput,
                            onValueChange = { restorePassphraseInput = it },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            label = { Text(stringResource(R.string.vault_backup_passphrase_hint)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = stringResource(R.string.vault_backup_forgot_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = stringResource(
                                R.string.vault_backup_inspect_summary,
                                inspected.formatVersion,
                                inspected.entryCount,
                                inspected.totalPlainBytes.formatFileSize()
                            ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (inspected.existingVaultCount > 0) {
                            Text(
                                text = stringResource(
                                    R.string.vault_backup_existing_warning,
                                    inspected.existingVaultCount
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        if (!inspected.hasSufficientStorage) {
                            Text(
                                text = stringResource(
                                    R.string.vault_backup_insufficient_storage,
                                    inspected.requiredStorageBytes.formatFileSize()
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (inspected == null) {
                    TextButton(
                        enabled = restorePassphraseInput.length >= VaultBackupManager.MIN_BACKUP_PASSPHRASE_LENGTH,
                        onClick = {
                            viewModel.inspectVaultBackup(srcUri, restorePassphraseInput.toCharArray())
                        }
                    ) {
                        Text(stringResource(R.string.confirm))
                    }
                } else {
                    TextButton(
                        enabled = inspected.hasSufficientStorage,
                        onClick = {
                            val chars = restorePassphraseInput.toCharArray()
                            restorePassphraseInput = ""
                            pendingRestoreUri = null
                            viewModel.restoreVaultBackup(srcUri, chars)
                        }
                    ) {
                        Text(stringResource(R.string.vault_backup_confirm_restore))
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        restorePassphraseInput = ""
                        viewModel.clearBackupInspection()
                        pendingRestoreUri = null
                    }
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showDecoyPinDialog) {
        var decoy1 by remember { mutableStateOf("") }
        var decoy2 by remember { mutableStateOf("") }
        val decoyValid = decoy1.length in 4..8 && decoy1.all { it.isDigit() } && decoy1 == decoy2
        AlertDialog(
            onDismissRequest = { showDecoyPinDialog = false },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.decoy_pin_title)) },
            text = {
                SecureScreenEffect()
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.decoy_pin_rule),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = decoy1,
                        onValueChange = { if (it.length <= 8 && it.all { ch -> ch.isDigit() }) decoy1 = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text(stringResource(R.string.decoy_pin_hint)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = decoy2,
                        onValueChange = { if (it.length <= 8 && it.all { ch -> ch.isDigit() }) decoy2 = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text(stringResource(R.string.decoy_pin_confirm_hint)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = decoyValid,
                    onClick = {
                        showDecoyPinDialog = false
                        viewModel.setDecoyPin(decoy1, verified = true)
                    }
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDecoyPinDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showPinDialog) {
        PinSetupDialog(
            title = stringResource(if (uiState.hasPinConfigured) R.string.change_pin else R.string.set_pin),
            requireCurrentPin = uiState.hasPinConfigured,
            credentialMode = uiState.credentialMode,
            hasSecurityQuestions = uiState.hasSecurityQuestions,
            securityQuestions = uiState.securityQuestions,
            isLockedOut = uiState.isLockedOut,
            lockoutRemainingSeconds = uiState.lockoutRemainingSeconds,
            onCheckCurrentPin = viewModel::checkCurrentPin,
            onCheckRecoveryCode = viewModel::checkRecoveryCodeOnly,
            onCheckSecurityAnswers = viewModel::checkSecurityAnswersOnly,
            onPinConfirmed = { newSecret, mode ->
                if (mode == CredentialMode.PASSPHRASE) {
                    viewModel.setPassphrase(newSecret, enableAppLock = uiState.preferences.appLockEnabled)
                } else {
                    viewModel.setPin(newSecret, enableAppLock = uiState.preferences.appLockEnabled)
                }
                showPinDialog = false
            },
            onDismiss = { showPinDialog = false }
        )
    }

    if (showDisableConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDisableConfirmDialog = false },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.disable_pin)) },
            text = {
                SecureScreenEffect()
                var verifiedPin by remember { mutableStateOf<String?>(null) }
                var verifiedCode by remember { mutableStateOf<String?>(null) }
                var verifiedAnswers by remember { mutableStateOf<Pair<String, String>?>(null) }
                IdentityVerificationBlock(
                    promptMessage = stringResource(R.string.verify_current_pin_to_disable),
                    credentialMode = uiState.credentialMode,
                    hasSecurityQuestions = uiState.hasSecurityQuestions,
                    securityQuestions = uiState.securityQuestions,
                    isLockedOut = uiState.isLockedOut,
                    lockoutRemainingSeconds = uiState.lockoutRemainingSeconds,
                    onVerified = {
                        viewModel.disableAllLocks(
                            currentPin = verifiedPin,
                            recoveryCode = verifiedCode,
                            securityAnswers = verifiedAnswers
                        )
                        showDisableConfirmDialog = false
                    },
                    onCheckPin = { pin ->
                        verifiedPin = pin
                        verifiedCode = null
                        verifiedAnswers = null
                        viewModel.checkCurrentPin(pin)
                    },
                    onCheckRecoveryCode = { code ->
                        verifiedCode = code
                        verifiedPin = null
                        verifiedAnswers = null
                        viewModel.checkRecoveryCodeOnly(code)
                    },
                    onCheckSecurityAnswers = { a1, a2 ->
                        verifiedAnswers = a1 to a2
                        verifiedPin = null
                        verifiedCode = null
                        viewModel.checkSecurityAnswersOnly(a1, a2)
                    },
                    confirmLabel = stringResource(R.string.disable_pin),
                    isDestructiveConfirm = true,
                    onDismiss = { showDisableConfirmDialog = false }
                )
            },
            confirmButton = {},
            dismissButton = {}
        )
    }

    if (showSecurityQuestionsDialog) {
        val needVerify = uiState.hasPinConfigured && !sqPinVerified
        var sqValidationErrorRes by remember(showSecurityQuestionsDialog) { mutableStateOf<Int?>(null) }
        AlertDialog(
            onDismissRequest = { showSecurityQuestionsDialog = false },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.security_questions)) },
            text = {
                SecureScreenEffect()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (needVerify) {
                        IdentityVerificationBlock(
                            promptMessage = stringResource(R.string.verify_current_pin_to_change),
                            credentialMode = uiState.credentialMode,
                            hasSecurityQuestions = uiState.hasSecurityQuestions,
                            securityQuestions = uiState.securityQuestions,
                            isLockedOut = uiState.isLockedOut,
                            lockoutRemainingSeconds = uiState.lockoutRemainingSeconds,
                            onVerified = {
                                sqPinVerified = true
                                sqValidationErrorRes = null
                                uiState.securityQuestions?.let {
                                    q1Input = it.first
                                    q2Input = it.second
                                }
                            },
                            onCheckPin = viewModel::checkCurrentPin,
                            onCheckRecoveryCode = viewModel::checkRecoveryCodeOnly,
                            onCheckSecurityAnswers = viewModel::checkSecurityAnswersOnly,
                            confirmLabel = stringResource(R.string.confirm),
                            onDismiss = { showSecurityQuestionsDialog = false }
                        )
                    } else {
                        OutlinedTextField(
                            value = q1Input,
                            onValueChange = {
                                q1Input = it
                                sqValidationErrorRes = null
                            },
                            label = { Text(stringResource(R.string.security_question_1)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = a1Input,
                            onValueChange = {
                                a1Input = it
                                sqValidationErrorRes = null
                            },
                            label = { Text(stringResource(R.string.security_answer_1)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = q2Input,
                            onValueChange = {
                                q2Input = it
                                sqValidationErrorRes = null
                            },
                            label = { Text(stringResource(R.string.security_question_2)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = a2Input,
                            onValueChange = {
                                a2Input = it
                                sqValidationErrorRes = null
                            },
                            label = { Text(stringResource(R.string.security_answer_2)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = stringResource(R.string.security_answer_strength_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        sqValidationErrorRes?.let { errRes ->
                            Text(
                                text = stringResource(errRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (!needVerify) {
                    TextButton(
                        enabled = q1Input.isNotBlank() && a1Input.isNotBlank() && q2Input.isNotBlank() && a2Input.isNotBlank(),
                        onClick = {
                            val errRes = viewModel.validateSecurityQuestionsError(q1Input, a1Input, q2Input, a2Input)
                            if (errRes != null) {
                                sqValidationErrorRes = errRes
                            } else if (viewModel.saveSecurityQuestions(q1Input, a1Input, q2Input, a2Input)) {
                                sqValidationErrorRes = null
                                a1Input = ""
                                a2Input = ""
                                showSecurityQuestionsDialog = false
                            }
                        }
                    ) { Text(stringResource(R.string.save)) }
                }
            },
            dismissButton = {
                if (!needVerify) {
                    TextButton(onClick = { showSecurityQuestionsDialog = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        )
    }

    val cardBody: @Composable () -> Unit = {
        // Private Folder PIN / Passphrase management
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.private_folder_lock), style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = if (uiState.hasPinConfigured) {
                        if (uiState.credentialMode == CredentialMode.PASSPHRASE) {
                            stringResource(R.string.passphrase_configured)
                        } else {
                            stringResource(R.string.pin_digits_option, uiState.configuredPinLength)
                        }
                    } else {
                        stringResource(R.string.private_folder_lock_subtitle)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = { showPinDialog = true }) {
                Text(stringResource(if (uiState.hasPinConfigured) R.string.change_pin else R.string.set_pin))
            }
            if (uiState.hasPinConfigured) {
                TextButton(onClick = {
                    showDisableConfirmDialog = true
                }) {
                    Text(stringResource(R.string.disable_pin), color = MaterialTheme.colorScheme.error)
                }
            }
        }

        // Optional Whole-App Lock toggle (PIN-gated)
        if (uiState.hasPinConfigured) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.lock_entire_app), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.lock_entire_app_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = uiState.preferences.appLockEnabled,
                    onCheckedChange = { target ->
                        pendingSecurityChange = PendingSecurityChange.ToggleAppLock(target)
                    }
                )
            }

            // Private Folder Auto-Lock interval selector (PIN-gated)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.vault_auto_lock_title),
                    style = MaterialTheme.typography.labelLarge
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    val options = listOf(
                        0 to stringResource(R.string.immediately),
                        15 to stringResource(R.string.after_seconds, 15),
                        30 to stringResource(R.string.after_seconds, 30),
                        60 to stringResource(R.string.after_minute),
                        300 to stringResource(R.string.after_minutes, 5)
                    )
                    options.forEach { (secs, label) ->
                        FilterChip(
                            selected = uiState.preferences.vaultAutoLockSeconds == secs,
                            onClick = {
                                if (uiState.preferences.vaultAutoLockSeconds != secs) {
                                    pendingSecurityChange = PendingSecurityChange.SetAutoLock(secs)
                                }
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }

            // Backup Security Questions
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.security_questions), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = if (uiState.hasSecurityQuestions) {
                            stringResource(R.string.security_questions_saved)
                        } else {
                            stringResource(R.string.security_questions_subtitle)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = {
                    sqPinVerified = !uiState.hasPinConfigured
                    uiState.securityQuestions?.let {
                        q1Input = it.first
                        q2Input = it.second
                    }
                    showSecurityQuestionsDialog = true
                }) {
                    Text(stringResource(if (uiState.hasSecurityQuestions) R.string.update_label else R.string.set_label))
                }
            }

            // Isolated Decoy PIN (real PIN verified to configure or remove)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.decoy_pin_title), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = if (uiState.hasDecoyPinConfigured) {
                            stringResource(R.string.decoy_pin_configured)
                        } else {
                            stringResource(R.string.decoy_pin_subtitle)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = {
                    pendingSecurityChange = PendingSecurityChange.SetDecoyPin
                }) {
                    Text(stringResource(if (uiState.hasDecoyPinConfigured) R.string.decoy_pin_change else R.string.decoy_pin_set))
                }
                if (uiState.hasDecoyPinConfigured) {
                    TextButton(onClick = {
                        pendingSecurityChange = PendingSecurityChange.DisableDecoyPin
                    }) {
                        Text(stringResource(R.string.decoy_pin_disable), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        if (uiState.isBiometricAvailable && uiState.hasPinConfigured) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.biometric_auth))
                    if (uiState.isBiometricKeyInvalidated) {
                        Text(
                            text = stringResource(R.string.biometric_invalidated_message),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                Switch(
                    checked = uiState.preferences.biometricEnabled && !uiState.isBiometricKeyInvalidated,
                    onCheckedChange = { target ->
                        pendingSecurityChange = PendingSecurityChange.ToggleBiometric(target)
                    }
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.remove_exif_gps), modifier = Modifier.weight(1f))
            Switch(
                checked = uiState.preferences.removeExifGpsByDefault,
                onCheckedChange = viewModel::toggleStripGpsByDefault
            )
        }

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            val context = LocalContext.current
            val allFilesGranted = remember(uiState) {
                runCatching { android.os.Environment.isExternalStorageManager() }.getOrDefault(false)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.all_files_permission_title), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = if (allFilesGranted) {
                            stringResource(R.string.all_files_access_granted)
                        } else {
                            stringResource(R.string.all_files_permission_message)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!allFilesGranted) {
                    TextButton(
                        onClick = {
                            val intent = android.content.Intent(
                                android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            runCatching { context.startActivity(intent) }.onFailure {
                                context.startActivity(
                                    android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                                )
                            }
                        }
                    ) {
                        Text(stringResource(R.string.grant_access))
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.show_vault_tab), modifier = Modifier.weight(1f))
            Switch(
                checked = uiState.preferences.showVaultTab,
                onCheckedChange = { target ->
                    if (uiState.hasPinConfigured) {
                        pendingSecurityChange = PendingSecurityChange.ToggleShowVaultTab(target)
                    } else {
                        viewModel.toggleShowVaultInNav(target, verified = true)
                    }
                }
            )
        }

        FilledTonalButton(onClick = onOpenVault, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Security, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.private_vault))
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(R.string.vault_backup_title),
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = stringResource(R.string.vault_backup_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    enabled = !uiState.isLockStoreCorrupted,
                    onClick = {
                        if (uiState.hasPinConfigured) {
                            pendingSecurityChange = PendingSecurityChange.BackupExport
                        } else {
                            exportBackupLauncher.launch("nizhal_vault_backup.nzlb")
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.vault_backup_export))
                }
                OutlinedButton(
                    onClick = {
                        if (uiState.hasPinConfigured) {
                            pendingSecurityChange = PendingSecurityChange.BackupRestore
                        } else {
                            restoreBackupLauncher.launch(arrayOf("*/*"))
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.vault_backup_restore))
                }
            }
        }

        VaultStorageWarningBanner()

        Text(
            text = stringResource(R.string.hide_vs_encrypt_notice),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = stringResource(R.string.vault_recovery_notice),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (onToggleExpanded != null) {
        ExpandableSettingsCard(
            title = stringResource(R.string.privacy_and_security),
            leadingIcon = Icons.Filled.Security,
            expanded = expanded,
            onToggleExpanded = onToggleExpanded,
            reduceAnimations = reduceAnimations
        ) {
            cardBody()
        }
    } else {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.privacy_and_security),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                cardBody()
            }
        }
    }
}
