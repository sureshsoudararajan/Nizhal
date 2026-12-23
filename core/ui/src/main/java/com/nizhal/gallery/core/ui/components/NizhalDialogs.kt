package com.nizhal.gallery.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nizhal.gallery.core.common.UiText
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.asString

/**
 * Prompts the user to choose between moving selected media to Recycle Bin
 * or erasing permanently (with an explicit second-step confirmation for permanent erase).
 */
@Composable
fun DeleteChoiceDialog(itemCount: Int = 1, onMoveToRecycleBin: () -> Unit, onDeletePermanently: () -> Unit, onDismiss: () -> Unit) {
    var confirmPermanent by remember { mutableStateOf(false) }

    if (confirmPermanent) {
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
            text = { Text(stringResource(R.string.permanent_delete_warning_message)) },
            confirmButton = {
                Button(
                    onClick = onDeletePermanently,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.delete_permanently))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmPermanent = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            icon = {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text(stringResource(R.string.delete_options_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = if (itemCount <= 1) {
                            stringResource(R.string.delete_options_message_single)
                        } else {
                            stringResource(R.string.delete_options_message_multi, itemCount)
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(
                        onClick = onMoveToRecycleBin,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.move_to_recycle_bin))
                    }
                    OutlinedButton(
                        onClick = { confirmPermanent = true },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteForever,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.delete_permanently))
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

/**
 * Displays MD5, SHA-1, SHA-256, and SHA-512 checksums with 1-tap copy and a live hash verifier.
 */
@Composable
fun HashVerificationCard(
    title: String? = null,
    md5: String?,
    sha1: String?,
    sha256: String?,
    sha512: String?,
    isComputing: Boolean,
    errorMessage: UiText? = null,
    onGenerateClick: (() -> Unit)? = null,
    onGenerateAlgorithm: ((String) -> Unit)? = null,
    computingAlgorithmName: String? = null,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var expectedInput by remember { mutableStateOf("") }
    var copiedLabel by remember { mutableStateOf<String?>(null) }
    var showAlgoMenu by remember { mutableStateOf(false) }

    val normalized = expectedInput.trim().lowercase().replace(" ", "")
    val matchedAlgo: String? = remember(normalized, md5, sha1, sha256, sha512) {
        if (normalized.isBlank()) {
            null
        } else {
            when {
                !md5.isNullOrBlank() && normalized == md5.lowercase() -> "MD5"
                !sha1.isNullOrBlank() && normalized == sha1.lowercase() -> "SHA-1"
                !sha256.isNullOrBlank() && normalized == sha256.lowercase() -> "SHA-256"
                !sha512.isNullOrBlank() && normalized == sha512.lowercase() -> "SHA-512"
                else -> ""
            }
        }
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Fingerprint,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = title ?: stringResource(R.string.file_checksums),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            if (isComputing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        text = if (!computingAlgorithmName.isNullOrBlank()) {
                            stringResource(R.string.computing_algorithm, computingAlgorithmName)
                        } else {
                            stringResource(R.string.computing_hashes)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (errorMessage != null && !isComputing) {
                Text(
                    text = errorMessage.asString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            val hasAnyDigest = !md5.isNullOrBlank() || !sha1.isNullOrBlank() || !sha256.isNullOrBlank() || !sha512.isNullOrBlank()
            val missingAlgorithms = listOfNotNull(
                "MD5".takeIf { md5.isNullOrBlank() },
                "SHA-1".takeIf { sha1.isNullOrBlank() },
                "SHA-256".takeIf { sha256.isNullOrBlank() },
                "SHA-512".takeIf { sha512.isNullOrBlank() }
            )

            if (!isComputing && onGenerateAlgorithm != null && missingAlgorithms.isNotEmpty()) {
                androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxWidth()) {
                    androidx.compose.material3.FilledTonalButton(
                        onClick = { showAlgoMenu = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Fingerprint,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.compute_checksum_choose))
                    }
                    androidx.compose.material3.DropdownMenu(
                        expanded = showAlgoMenu,
                        onDismissRequest = { showAlgoMenu = false }
                    ) {
                        missingAlgorithms.forEach { algo ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(algo) },
                                onClick = {
                                    showAlgoMenu = false
                                    onGenerateAlgorithm(algo)
                                }
                            )
                        }
                    }
                }
            } else if (!isComputing && !hasAnyDigest && onGenerateClick != null) {
                androidx.compose.material3.FilledTonalButton(
                    onClick = onGenerateClick,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Filled.Fingerprint,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.compute_checksums))
                }
            }

            if (hasAnyDigest) {
                listOf(
                    "MD5" to md5,
                    "SHA-1" to sha1,
                    "SHA-256" to sha256,
                    "SHA-512" to sha512
                ).forEach { (algo, digest) ->
                    if (!digest.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = algo,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = digest,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(digest))
                                        copiedLabel = algo
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = stringResource(R.string.copy_hash, algo),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                copiedLabel?.let { label ->
                    Text(
                        text = stringResource(R.string.copied_with_label, label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (!md5.isNullOrBlank() || !sha256.isNullOrBlank()) {
                    OutlinedTextField(
                        value = expectedInput,
                        onValueChange = { expectedInput = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.verify_hash_hint)) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (normalized.isNotBlank() && matchedAlgo != null) {
                        val isMatch = matchedAlgo.isNotEmpty()
                        Surface(
                            color = if (isMatch) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(
                                    imageVector = if (isMatch) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                                    contentDescription = null,
                                    tint = if (isMatch) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (isMatch) {
                                        stringResource(R.string.hash_match_ok, matchedAlgo)
                                    } else {
                                        stringResource(R.string.hash_mismatch_wrong)
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isMatch) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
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

/**
 * Modal wrapper for inspecting checksums and verifying a hash of any media or SAF file.
 */
@Composable
fun HashVerificationDialog(
    fileName: String,
    md5: String?,
    sha1: String?,
    sha256: String?,
    sha512: String?,
    isComputing: Boolean,
    errorMessage: UiText? = null,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = fileName,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            HashVerificationCard(
                md5 = md5,
                sha1 = sha1,
                sha256 = sha256,
                sha512 = sha512,
                isComputing = isComputing,
                errorMessage = errorMessage
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

/**
 * Reusable dialog to rename a single photo, video, album, or SAF entry.
 */
@Composable
fun RenameMediaDialog(
    initialName: String,
    title: String = stringResource(R.string.rename),
    fieldLabel: String = stringResource(R.string.new_name),
    containerColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = containerColor,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text(fieldLabel) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = input.isNotBlank() && input.trim() != initialName.trim(),
                onClick = { onConfirm(input.trim()) }
            ) {
                Text(stringResource(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
