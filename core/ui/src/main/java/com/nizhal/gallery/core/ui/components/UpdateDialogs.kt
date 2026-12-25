package com.nizhal.gallery.core.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nizhal.gallery.core.common.update.GitHubReleaseInfo
import com.nizhal.gallery.core.common.update.GitHubReleaseParser
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors

@Composable
fun AutoUpdateConsentDialog(onEnable: () -> Unit, onNotNow: () -> Unit) {
    val extended = LocalNizhalColors.current
    AlertDialog(
        onDismissRequest = onNotNow,
        containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.update_prompt_title)) },
        text = { Text(stringResource(R.string.update_prompt_message)) },
        confirmButton = {
            Button(onClick = onEnable) {
                Text(stringResource(R.string.enable))
            }
        },
        dismissButton = {
            TextButton(onClick = onNotNow) {
                Text(stringResource(R.string.not_now))
            }
        }
    )
}

@Composable
fun UpdateAvailableDialog(release: GitHubReleaseInfo, onDownload: () -> Unit, onDismiss: () -> Unit) {
    val extended = LocalNizhalColors.current
    val notes = release.releaseNotes.ifBlank {
        stringResource(R.string.update_release_notes_empty)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(stringResource(R.string.update_available_title, release.tagName))
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (release.releaseName.isNotBlank() && release.releaseName != release.tagName) {
                    Text(
                        text = release.releaseName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                }
                MarkdownText(
                    markdown = notes,
                    bodyStyle = MaterialTheme.typography.bodySmall,
                    bodyColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = onDownload) {
                Text(stringResource(R.string.download))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.later))
            }
        }
    )
}

fun openReleaseInBrowser(context: Context, htmlUrl: String): Boolean {
    if (!GitHubReleaseParser.isValidHttpsReleaseUrl(htmlUrl)) return false
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(htmlUrl)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
