package com.nizhal.gallery.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nizhal.gallery.core.datastore.GalleryWidgetSource
import com.nizhal.gallery.core.datastore.UserPreferences
import com.nizhal.gallery.core.datastore.UserPreferencesRepository
import com.nizhal.gallery.core.ui.R as UiR
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import com.nizhal.gallery.core.ui.theme.NizhalTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

/**
 * Configuration activity launched when placing or reconfiguring the Nizhal Home Screen Widget.
 */
@AndroidEntryPoint
class GalleryWidgetConfigActivity : ComponentActivity() {

    @Inject
    lateinit var preferencesRepository: UserPreferencesRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setResult(RESULT_CANCELED)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        setContent {
            val prefs by preferencesRepository.userPreferences.collectAsStateWithLifecycle(
                initialValue = UserPreferences()
            )
            val scope = rememberCoroutineScope()

            val existingInstanceConfig = remember(appWidgetId, prefs) {
                WidgetConfigStore.loadConfig(this@GalleryWidgetConfigActivity, appWidgetId, prefs)
            }

            NizhalTheme(
                themeMode = prefs.themeMode,
                colorPreset = prefs.colorPreset,
                customAccentColor = Color(prefs.customAccentColor),
                customDarkSurface = prefs.customDarkSurface,
                customAmoledSurface = prefs.customAmoledSurface,
                useDynamicColor = prefs.dynamicColorEnabled,
                reduceAnimations = prefs.reduceAnimations
            ) {
                WidgetConfigScreen(
                    initialConfig = existingInstanceConfig,
                    initialRefreshHours = prefs.widgetRefreshHours,
                    initialRespectLock = prefs.widgetRespectAppLock,
                    onSave = { source, shape, refreshHours, showCaption, respectLock ->
                        scope.launch {
                            WidgetConfigStore.saveConfig(
                                context = this@GalleryWidgetConfigActivity,
                                appWidgetId = appWidgetId,
                                config = WidgetInstanceConfig(
                                    source = source,
                                    shape = shape,
                                    showCaption = showCaption
                                )
                            )
                            preferencesRepository.updateWidgetRefreshHours(refreshHours)
                            preferencesRepository.updateWidgetRespectAppLock(respectLock)
                            GalleryWidgetProvider.schedulePeriodicRefresh(this@GalleryWidgetConfigActivity, refreshHours)
                            GalleryWidgetProvider.refreshAllWidgets(this@GalleryWidgetConfigActivity)
                            val resultValue = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                            setResult(RESULT_OK, resultValue)
                            finish()
                        }
                    },
                    onCancel = { finish() }
                )
            }
        }
    }
}

@Composable
private fun WidgetConfigScreen(
    initialConfig: WidgetInstanceConfig,
    initialRefreshHours: Int,
    initialRespectLock: Boolean,
    onSave: (GalleryWidgetSource, WidgetShape, Int, Boolean, Boolean) -> Unit,
    onCancel: () -> Unit
) {
    val extended = LocalNizhalColors.current
    var source by remember(initialConfig) { mutableStateOf(initialConfig.source) }
    var shape by remember(initialConfig) { mutableStateOf(initialConfig.shape) }
    var refreshHours by remember(initialRefreshHours) { mutableIntStateOf(initialRefreshHours) }
    var showCaption by remember(initialConfig) { mutableStateOf(initialConfig.showCaption) }
    var respectLock by remember(initialRespectLock) { mutableStateOf(initialRespectLock) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            NizhalTopBar(
                title = stringResource(UiR.string.widget_options_title),
                onNavigateBack = onCancel
            )
        }
    ) { innerPadding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = stringResource(UiR.string.widget_options_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(UiR.string.widget_shape_label),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        WidgetShape.entries.forEach { option ->
                            val selected = shape == option
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                border = if (selected) {
                                    BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                } else {
                                    null
                                },
                                modifier = Modifier
                                    .width(82.dp)
                                    .clickable { shape = option }
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp)
                                ) {
                                    val previewFill = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                                    }
                                    Box(modifier = Modifier.size(38.dp)) {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val path = WidgetBitmapRenderer.createShapePath(
                                                option,
                                                size.width,
                                                size.height
                                            ).asComposePath()
                                            drawPath(path = path, color = previewFill)
                                        }
                                    }
                                    Text(
                                        text = stringResource(widgetShapeLabelRes(option)),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = stringResource(UiR.string.widget_source_label),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        listOf(
                            GalleryWidgetSource.RECENT to stringResource(UiR.string.widget_source_recent),
                            GalleryWidgetSource.FAVORITES to stringResource(UiR.string.widget_source_favorites),
                            GalleryWidgetSource.RANDOM to stringResource(UiR.string.widget_source_random)
                        ).forEach { (option, label) ->
                            FilterChip(
                                selected = source == option,
                                onClick = { source = option },
                                label = { Text(label) }
                            )
                        }
                    }

                    Text(
                        text = stringResource(UiR.string.widget_refresh_label),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        listOf(
                            0 to stringResource(UiR.string.widget_refresh_manual),
                            1 to stringResource(UiR.string.widget_refresh_1h),
                            6 to stringResource(UiR.string.widget_refresh_6h),
                            24 to stringResource(UiR.string.widget_refresh_24h)
                        ).forEach { (hrs, label) ->
                            FilterChip(
                                selected = refreshHours == hrs,
                                onClick = { refreshHours = hrs },
                                label = { Text(label) }
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(UiR.string.widget_show_caption),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(checked = showCaption, onCheckedChange = { showCaption = it })
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(UiR.string.widget_respect_lock),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(checked = respectLock, onCheckedChange = { respectLock = it })
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                    Text(stringResource(UiR.string.cancel))
                }
                Button(
                    onClick = { onSave(source, shape, refreshHours, showCaption, respectLock) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(UiR.string.widget_save_button))
                }
            }
        }
    }
}

private fun widgetShapeLabelRes(shape: WidgetShape): Int = when (shape) {
    WidgetShape.ROUNDED_SQUARE -> UiR.string.widget_shape_rounded_square
    WidgetShape.SQUARE -> UiR.string.widget_shape_square
    WidgetShape.CIRCLE -> UiR.string.widget_shape_circle
    WidgetShape.SQUIRCLE -> UiR.string.widget_shape_squircle
    WidgetShape.HEXAGON -> UiR.string.widget_shape_hexagon
    WidgetShape.DIAMOND -> UiR.string.widget_shape_diamond
}
