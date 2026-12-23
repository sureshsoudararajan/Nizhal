package com.nizhal.gallery.feature.about

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nizhal.gallery.core.common.ProjectMetadata
import com.nizhal.gallery.core.common.formatTimestamp
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.components.NizhalDivider
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.components.SupportDeveloperCard
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import kotlinx.coroutines.launch

@Composable
fun AboutScreen(onBack: () -> Unit, onNavigateToDeviceInfo: () -> Unit) {
    val context = LocalContext.current
    val extended = LocalNizhalColors.current

    val pkgInfo = remember(context) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
        }.getOrNull()
    }
    val versionName = pkgInfo?.versionName ?: "1.0.0"
    val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        pkgInfo?.longVersionCode ?: 1L
    } else {
        @Suppress("DEPRECATION")
        pkgInfo?.versionCode?.toLong() ?: 1L
    }
    val isDebug = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    val buildType = if (isDebug) "debug" else "release"
    val buildDate = (pkgInfo?.lastUpdateTime ?: 0L).let { ts ->
        if (ts > 0L) ts.formatTimestamp(context) else "—"
    }

    var licensesExpanded by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun openUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NizhalTopBar(
                title = stringResource(R.string.about_title),
                onNavigateBack = onBack
            )
        }
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Header
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(76.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PhotoLibrary,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(stringResource(R.string.app_display_name), style = MaterialTheme.typography.headlineMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.app_tagline),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Device Information Diagnostic Card
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onNavigateToDeviceInfo)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Smartphone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.device_information),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = stringResource(R.string.device_information_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            // Build & Metadata Card
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetadataLine(stringResource(R.string.version), versionName)
                        MetadataLine(stringResource(R.string.version_code), versionCode.toString(), mono = true)
                        MetadataLine(stringResource(R.string.build_type), buildType, mono = true)
                        MetadataLine(stringResource(R.string.build_date), buildDate)
                        MetadataLine(stringResource(R.string.package_name_label), context.packageName, mono = true)
                        MetadataLine(stringResource(R.string.developer), ProjectMetadata.DEVELOPER_NAME)
                        MetadataLine(stringResource(R.string.license), ProjectMetadata.LICENSE_NAME)
                    }
                }
            }

            // Privacy & Changelog
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Security, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.privacy_policy), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = stringResource(R.string.privacy_policy_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        NizhalDivider()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.History, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.changelog), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = stringResource(R.string.about_release_summary, versionName, buildType),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(R.string.changelog_highlights_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(
                                R.string.changelog_item_smart_ml,
                                R.string.changelog_item_ocr,
                                R.string.changelog_item_video,
                                R.string.changelog_item_vault,
                                R.string.changelog_item_cleanup,
                                R.string.changelog_item_ux
                            ).forEach { resId ->
                                Text(
                                    text = stringResource(resId),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Project Links
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        AboutLinkRow(Icons.Filled.Code, stringResource(R.string.source_code), ProjectMetadata.REPOSITORY_GIT_URL) {
                            openUrl(ProjectMetadata.REPOSITORY_URL)
                        }
                        NizhalDivider()
                        AboutLinkRow(Icons.Filled.Gavel, stringResource(R.string.license), ProjectMetadata.LICENSE_URL) {
                            openUrl(ProjectMetadata.LICENSE_URL)
                        }
                        NizhalDivider()
                        AboutLinkRow(Icons.Filled.BugReport, stringResource(R.string.report_bug), ProjectMetadata.BUG_REPORT_URL) {
                            openUrl(ProjectMetadata.BUG_REPORT_URL)
                        }
                        NizhalDivider()
                        AboutLinkRow(
                            Icons.Filled.Lightbulb,
                            stringResource(R.string.feature_request),
                            ProjectMetadata.FEATURE_REQUEST_URL
                        ) {
                            openUrl(ProjectMetadata.FEATURE_REQUEST_URL)
                        }
                        NizhalDivider()
                        AboutLinkRow(Icons.Filled.VolunteerActivism, stringResource(R.string.contribute), ProjectMetadata.CONTRIBUTE_URL) {
                            openUrl(ProjectMetadata.CONTRIBUTE_URL)
                        }
                    }
                }
            }

            // Third-Party Licenses & Acknowledgements
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        val expandedStateLabel = stringResource(R.string.state_expanded)
                        val collapsedStateLabel = stringResource(R.string.state_collapsed)
                        val toggleLicensesLabel = stringResource(
                            if (licensesExpanded) R.string.cd_collapse_section else R.string.cd_expand_section
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .semantics(mergeDescendants = true) {
                                    stateDescription = if (licensesExpanded) expandedStateLabel else collapsedStateLabel
                                }
                                .clickable(onClickLabel = toggleLicensesLabel) {
                                    licensesExpanded = !licensesExpanded
                                }
                        ) {
                            Icon(Icons.Filled.Favorite, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.open_source_licenses),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = if (licensesExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = null
                            )
                        }
                        AnimatedVisibility(visible = licensesExpanded) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(top = 12.dp)
                            ) {
                                val libs = listOf(
                                    stringResource(R.string.oss_lib_kotlin),
                                    stringResource(R.string.oss_lib_compose),
                                    stringResource(R.string.oss_lib_androidx_core),
                                    stringResource(R.string.oss_lib_androidx_data),
                                    stringResource(R.string.oss_lib_androidx_security),
                                    stringResource(R.string.oss_lib_media3),
                                    stringResource(R.string.oss_lib_coil),
                                    stringResource(R.string.oss_lib_hilt),
                                    stringResource(R.string.oss_lib_testing)
                                )
                                libs.forEach { lib ->
                                    Text(
                                        text = "• $lib",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Support the Developer
            item {
                SupportDeveloperCard(
                    onStatusMessage = { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                )
            }
        }
    }
}

@Composable
private fun MetadataLine(label: String, value: String, mono: Boolean = false) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun AboutLinkRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(16.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace
            )
        }
        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
    }
}
