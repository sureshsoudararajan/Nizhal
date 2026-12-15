package com.nizhal.gallery.core.ui.components

import androidx.annotation.StringRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nizhal.gallery.core.common.download.DownloadFailureReason
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors

@StringRes
fun downloadFailureMessageRes(reason: DownloadFailureReason): Int = when (reason) {
    DownloadFailureReason.OFFLINE -> R.string.download_error_offline
    DownloadFailureReason.WIFI_REQUIRED -> R.string.download_error_wifi_required
    DownloadFailureReason.INSUFFICIENT_STORAGE -> R.string.download_error_low_storage
    DownloadFailureReason.CHECKSUM_MISMATCH -> R.string.download_error_checksum
    DownloadFailureReason.MOBILE_DATA_CONFIRMATION_REQUIRED,
    DownloadFailureReason.NETWORK_ERROR,
    DownloadFailureReason.INVALID_URL -> R.string.download_error_network
}

@Composable
fun MobileDataDownloadConfirmDialog(itemName: String, sizeBytes: Long, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val extended = LocalNizhalColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.mobile_data_confirm_title)) },
        text = {
            Text(
                stringResource(
                    R.string.mobile_data_confirm_message,
                    itemName,
                    sizeBytes.formatFileSize()
                )
            )
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(stringResource(R.string.mobile_data_confirm_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
