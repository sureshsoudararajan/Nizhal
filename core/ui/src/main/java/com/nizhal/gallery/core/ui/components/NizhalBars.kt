package com.nizhal.gallery.core.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NizhalTopBar(
    title: String,
    onNavigateBack: (() -> Unit)? = null,
    selectionCount: Int = 0,
    onClearSelection: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val extended = LocalNizhalColors.current
    val inSelection = selectionCount > 0
    val containerColor = when {
        inSelection && extended.isAmoled -> extended.cardSurface
        inSelection -> MaterialTheme.colorScheme.surfaceContainerHigh
        extended.isAmoled -> MaterialTheme.colorScheme.background
        else -> MaterialTheme.colorScheme.surface
    }

    TopAppBar(
        title = {
            Text(
                text = if (inSelection) {
                    stringResource(R.string.items_selected, selectionCount)
                } else {
                    title
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        navigationIcon = {
            if (inSelection && onClearSelection != null) {
                IconButton(onClick = onClearSelection) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.deselect_all)
                    )
                }
            } else if (onNavigateBack != null) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back)
                    )
                }
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = containerColor,
            scrolledContainerColor = if (extended.isAmoled) extended.secondarySurface else MaterialTheme.colorScheme.surfaceContainer,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = MaterialTheme.colorScheme.onSurface
        )
    )
}

@Composable
fun NizhalDivider(modifier: Modifier = Modifier) {
    val extended = LocalNizhalColors.current
    HorizontalDivider(
        modifier = modifier.fillMaxWidth(),
        color = extended.dividerColor,
        thickness = 1.dp
    )
}

@Composable
fun NizhalSectionHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String = stringResource(R.string.confirm),
    dismissLabel: String = stringResource(R.string.cancel),
    isDestructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val extended = LocalNizhalColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(text = title) },
        text = { Text(text = message) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmLabel,
                    color = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = dismissLabel)
            }
        }
    )
}
