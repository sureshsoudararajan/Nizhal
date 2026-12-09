package com.nizhal.gallery.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoAlbum
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nizhal.gallery.core.datastore.ColorPreset
import com.nizhal.gallery.core.datastore.ThemeMode
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import com.nizhal.gallery.core.ui.theme.NizhalTheme
import com.nizhal.gallery.core.ui.theme.getColorPresetSeedColor
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

@Composable
fun AppearanceScreen(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs = uiState.preferences
    val extended = LocalNizhalColors.current

    // Live-staged HSV & surface state for instant wheel/slider/hex preview before applying
    val initialHsv = remember(prefs.customAccentColor) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(prefs.customAccentColor.toInt(), it) }
    }
    var stagedHue by remember(prefs.customAccentColor) { mutableFloatStateOf(initialHsv[0]) }
    var stagedSaturation by remember(prefs.customAccentColor) { mutableFloatStateOf(initialHsv[1]) }
    var stagedValue by remember(prefs.customAccentColor) { mutableFloatStateOf(initialHsv[2].coerceAtLeast(0.2f)) }
    var stagedHexInput by remember(prefs.customAccentColor) {
        mutableStateOf(String.format("#%06X", prefs.customAccentColor.toInt() and 0xFFFFFF))
    }
    var stagedDarkBase by remember(prefs.themeMode, prefs.customDarkSurface) {
        mutableStateOf(
            when (prefs.themeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK, ThemeMode.AMOLED -> true
                ThemeMode.SYSTEM, ThemeMode.CUSTOM -> prefs.customDarkSurface
            }
        )
    }
    var stagedAmoledBase by remember(prefs.themeMode, prefs.customAmoledSurface) {
        mutableStateOf(
            when (prefs.themeMode) {
                ThemeMode.AMOLED -> true
                ThemeMode.LIGHT, ThemeMode.DARK -> false
                ThemeMode.SYSTEM, ThemeMode.CUSTOM -> prefs.customAmoledSurface
            }
        )
    }

    val stagedColor = Color.hsv(
        hue = stagedHue.coerceIn(0f, 360f),
        saturation = stagedSaturation.coerceIn(0f, 1f),
        value = stagedValue.coerceIn(0f, 1f)
    )

    fun syncHexFromHsv(h: Float, s: Float, v: Float) {
        val c = Color.hsv(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))
        stagedHexInput = String.format("#%06X", c.toArgb() and 0xFFFFFF)
    }

    var isEditingCustomWheel by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            NizhalTopBar(
                title = stringResource(R.string.appearance),
                onNavigateBack = onBack
            )
        }
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // 1. Theme Mode
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.theme_mode),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val modes = listOf(
                                ThemeMode.SYSTEM to stringResource(R.string.system_default),
                                ThemeMode.LIGHT to stringResource(R.string.light_theme),
                                ThemeMode.DARK to stringResource(R.string.dark_theme),
                                ThemeMode.AMOLED to stringResource(R.string.amoled_black),
                                ThemeMode.CUSTOM to stringResource(R.string.custom_theme)
                            )
                            modes.forEach { (mode, label) ->
                                FilterChip(
                                    selected = prefs.themeMode == mode,
                                    onClick = {
                                        isEditingCustomWheel = false
                                        when (mode) {
                                            ThemeMode.LIGHT -> {
                                                stagedDarkBase = false
                                                stagedAmoledBase = false
                                            }
                                            ThemeMode.DARK -> {
                                                stagedDarkBase = true
                                                stagedAmoledBase = false
                                            }
                                            ThemeMode.AMOLED -> {
                                                stagedDarkBase = true
                                                stagedAmoledBase = true
                                            }
                                            ThemeMode.SYSTEM, ThemeMode.CUSTOM -> Unit
                                        }
                                        viewModel.setThemeMode(mode)
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
            }

            // 2. Expanded Color Presets Library (18 palettes across the spectrum + Dynamic)
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = stringResource(R.string.color_preset),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        val presetLabels = mapOf(
                            ColorPreset.MATERIAL_PURPLE to stringResource(R.string.material_purple),
                            ColorPreset.OCEAN_BLUE to stringResource(R.string.ocean_blue),
                            ColorPreset.EMERALD_GREEN to stringResource(R.string.emerald_green),
                            ColorPreset.SUNSET_ORANGE to stringResource(R.string.sunset_orange),
                            ColorPreset.ROSE_PINK to stringResource(R.string.rose_pink),
                            ColorPreset.MONOCHROME to stringResource(R.string.monochrome),
                            ColorPreset.CRIMSON_RED to stringResource(R.string.crimson_red),
                            ColorPreset.CORAL_BLOSSOM to stringResource(R.string.coral_blossom),
                            ColorPreset.AMBER_GOLD to stringResource(R.string.amber_gold),
                            ColorPreset.LIME_MOSS to stringResource(R.string.lime_moss),
                            ColorPreset.TEAL_CYAN to stringResource(R.string.teal_cyan),
                            ColorPreset.SKY_AZURE to stringResource(R.string.sky_azure),
                            ColorPreset.INDIGO_NIGHT to stringResource(R.string.indigo_night),
                            ColorPreset.LAVENDER_MIST to stringResource(R.string.lavender_mist),
                            ColorPreset.PLUM_BERRY to stringResource(R.string.plum_berry),
                            ColorPreset.CHOCOLATE_ESPRESSO to stringResource(R.string.chocolate_espresso),
                            ColorPreset.SLATE_GRAPHITE to stringResource(R.string.slate_graphite),
                            ColorPreset.DYNAMIC to stringResource(R.string.dynamic_color)
                        )
                        val dynamicSwatch = MaterialTheme.colorScheme.tertiary
                        ColorPreset.entries.chunked(2).forEach { row ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                row.forEach { preset ->
                                    val selected = prefs.themeMode != ThemeMode.CUSTOM && prefs.colorPreset == preset
                                    val swatch = if (preset == ColorPreset.DYNAMIC) dynamicSwatch else getColorPresetSeedColor(preset)
                                    val label = presetLabels[preset] ?: preset.key
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainer
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                isEditingCustomWheel = false
                                                viewModel.setColorPreset(preset)
                                            }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(10.dp)
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .background(swatch)
                                            ) {
                                                if (selected) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Check,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 2
                                            )
                                        }
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.dynamic_color),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = prefs.dynamicColorEnabled && prefs.themeMode != ThemeMode.CUSTOM,
                                onCheckedChange = { enabled ->
                                    isEditingCustomWheel = false
                                    viewModel.setDynamicColor(enabled)
                                }
                            )
                        }
                    }
                }
            }

            // 3. Custom Accent Color Wheel + Sliders + Hex Picker
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = extended.cardSurface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = stringResource(R.string.custom_accent),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(stagedColor)
                                    .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = String.format("#%06X", stagedColor.toArgb() and 0xFFFFFF),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        Text(
                            text = stringResource(R.string.color_wheel_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ColorWheelPicker(
                                hue = stagedHue,
                                saturation = stagedSaturation,
                                value = stagedValue,
                                onHueSaturationChanged = { h, s ->
                                    isEditingCustomWheel = true
                                    stagedHue = h
                                    stagedSaturation = s
                                    syncHexFromHsv(h, s, stagedValue)
                                }
                            )
                        }

                        Text("${stringResource(R.string.hue)}: ${stagedHue.toInt()}°", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = stagedHue,
                            onValueChange = {
                                isEditingCustomWheel = true
                                stagedHue = it
                                syncHexFromHsv(it, stagedSaturation, stagedValue)
                            },
                            valueRange = 0f..360f
                        )

                        Text(
                            "${stringResource(R.string.saturation_slider)}: ${(stagedSaturation * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Slider(
                            value = stagedSaturation,
                            onValueChange = {
                                isEditingCustomWheel = true
                                stagedSaturation = it
                                syncHexFromHsv(stagedHue, it, stagedValue)
                            },
                            valueRange = 0f..1f
                        )

                        Text(
                            "${stringResource(R.string.brightness_slider)}: ${(stagedValue * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Slider(
                            value = stagedValue,
                            onValueChange = {
                                isEditingCustomWheel = true
                                stagedValue = it
                                syncHexFromHsv(stagedHue, stagedSaturation, it)
                            },
                            valueRange = 0.15f..1f
                        )

                        OutlinedTextField(
                            value = stagedHexInput,
                            onValueChange = { raw ->
                                isEditingCustomWheel = true
                                stagedHexInput = raw.uppercase().take(7)
                                val cleaned = stagedHexInput.removePrefix("#")
                                if (cleaned.length == 6) {
                                    cleaned.toLongOrNull(16)?.let { rgb ->
                                        val hsv = FloatArray(3)
                                        android.graphics.Color.colorToHSV((0xFF000000L or rgb).toInt(), hsv)
                                        stagedHue = hsv[0]
                                        stagedSaturation = hsv[1]
                                        stagedValue = hsv[2].coerceAtLeast(0.15f)
                                    }
                                }
                            },
                            label = { Text(stringResource(R.string.hex_color_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        val quickSwatches = listOf(
                            Color(0xFF6750A4), Color(0xFF00695C), Color(0xFF1E88E5),
                            Color(0xFFD81B60), Color(0xFFF4511E), Color(0xFF3949AB),
                            Color(0xFF43A047), Color(0xFFC62828), Color(0xFF00838F),
                            Color(0xFF8E24AA), Color(0xFFF9A825), Color(0xFF455A64)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            quickSwatches.forEachIndexed { index, sw ->
                                val swatchCd = stringResource(R.string.cd_color_swatch_index, index + 1)
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .semantics { contentDescription = swatchCd }
                                        .clickable(role = Role.Button) {
                                            isEditingCustomWheel = true
                                            val hsv = FloatArray(3)
                                            android.graphics.Color.colorToHSV(sw.toArgb(), hsv)
                                            stagedHue = hsv[0]
                                            stagedSaturation = hsv[1]
                                            stagedValue = hsv[2].coerceAtLeast(0.15f)
                                            syncHexFromHsv(stagedHue, stagedSaturation, stagedValue)
                                        }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(sw)
                                    )
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.custom_dark_base), modifier = Modifier.weight(1f))
                            Switch(checked = stagedDarkBase, onCheckedChange = {
                                isEditingCustomWheel = true
                                stagedDarkBase = it
                                if (!it) stagedAmoledBase = false
                            })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.custom_amoled_base), modifier = Modifier.weight(1f))
                            Switch(checked = stagedAmoledBase, onCheckedChange = {
                                isEditingCustomWheel = true
                                stagedAmoledBase = it
                                if (it) stagedDarkBase = true
                            })
                        }

                        Button(
                            onClick = {
                                isEditingCustomWheel = false
                                val argbLong = stagedColor.toArgb().toLong() and 0xFFFFFFFFL
                                viewModel.applyCustomColor(argbLong, stagedDarkBase, stagedAmoledBase)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.apply_custom_color))
                        }
                    }
                }
            }

            // 4. Live Theme Preview (Section 3.6 - Buttons, Cards, Nav Bar, Thumbnails, Dialogs, Typography, Backgrounds)
            item {
                val previewMode = if (isEditingCustomWheel || prefs.themeMode == ThemeMode.CUSTOM) {
                    ThemeMode.CUSTOM
                } else {
                    prefs.themeMode
                }
                NizhalTheme(
                    themeMode = previewMode,
                    colorPreset = prefs.colorPreset,
                    customAccentColor = stagedColor,
                    customDarkSurface = stagedDarkBase,
                    customAmoledSurface = stagedAmoledBase,
                    useDynamicColor = prefs.dynamicColorEnabled && previewMode != ThemeMode.CUSTOM
                ) {
                    val previewColors = LocalNizhalColors.current
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.background,
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, previewColors.dividerColor, RoundedCornerShape(20.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.live_preview),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stringResource(R.string.appearance_preview_typography),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )

                            // Buttons preview
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {}) { Text(stringResource(R.string.appearance_preview_primary)) }
                                FilledTonalButton(onClick = {}) { Text(stringResource(R.string.appearance_preview_tonal)) }
                                TextButton(onClick = {}) { Text(stringResource(R.string.appearance_preview_text)) }
                            }

                            // Card + Media Thumbnails preview
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = previewColors.cardSurface),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = stringResource(R.string.appearance_preview_card),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        repeat(4) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(52.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Photo,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Dialog preview card
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = if (previewColors.isAmoled) {
                                    previewColors.cardSurface
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.appearance_preview_dialog),
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = stringResource(R.string.appearance_preview_dialog_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(onClick = {}) { Text(stringResource(R.string.ok)) }
                                }
                            }

                            // Navigation bar preview
                            NavigationBar(
                                containerColor = if (previewColors.isAmoled) {
                                    Color.Black
                                } else {
                                    MaterialTheme.colorScheme.surface
                                }
                            ) {
                                NavigationBarItem(
                                    selected = true,
                                    onClick = {},
                                    icon = { Icon(Icons.Filled.Home, null) },
                                    label = { Text(stringResource(R.string.nav_photos)) }
                                )
                                NavigationBarItem(
                                    selected = false,
                                    onClick = {},
                                    icon = { Icon(Icons.Filled.PhotoAlbum, null) },
                                    label = { Text(stringResource(R.string.nav_albums)) }
                                )
                                NavigationBarItem(
                                    selected = false,
                                    onClick = {},
                                    icon = { Icon(Icons.Filled.Folder, null) },
                                    label = { Text(stringResource(R.string.nav_manage)) }
                                )
                                NavigationBarItem(
                                    selected = false,
                                    onClick = {},
                                    icon = { Icon(Icons.Filled.Settings, null) },
                                    label = { Text(stringResource(R.string.nav_settings)) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorWheelPicker(
    hue: Float,
    saturation: Float,
    value: Float,
    onHueSaturationChanged: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val hueColors = remember {
        listOf(
            Color.Red,
            Color.Yellow,
            Color.Green,
            Color.Cyan,
            Color.Blue,
            Color.Magenta,
            Color.Red
        )
    }

    fun updateFromOffset(offset: Offset, width: Float, height: Float) {
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(cx, cy).coerceAtLeast(1f)
        val dx = offset.x - cx
        val dy = offset.y - cy
        val dist = hypot(dx, dy).coerceAtMost(radius)
        val newSat = (dist / radius).coerceIn(0f, 1f)
        val deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        val newHue = (deg + 360f) % 360f
        onHueSaturationChanged(newHue, newSat)
    }

    Canvas(
        modifier = modifier
            .size(220.dp)
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    updateFromOffset(pos, size.width.toFloat(), size.height.toFloat())
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    updateFromOffset(change.position, size.width.toFloat(), size.height.toFloat())
                }
            }
    ) {
        val radius = minOf(size.width, size.height) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        drawCircle(
            brush = Brush.sweepGradient(colors = hueColors, center = center),
            radius = radius,
            center = center
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White, Color.Transparent),
                center = center,
                radius = radius
            ),
            radius = radius,
            center = center
        )
        val dimAlpha = (1f - value).coerceIn(0f, 0.85f)
        if (dimAlpha > 0f) {
            drawCircle(
                color = Color.Black.copy(alpha = dimAlpha),
                radius = radius,
                center = center
            )
        }

        val angleRad = Math.toRadians(hue.toDouble())
        val selectorRadius = saturation.coerceIn(0f, 1f) * radius
        val thumbCenter = Offset(
            x = center.x + (cos(angleRad) * selectorRadius).toFloat(),
            y = center.y + (sin(angleRad) * selectorRadius).toFloat()
        )
        drawCircle(
            color = Color.hsv(hue.coerceIn(0f, 360f), saturation.coerceIn(0f, 1f), value.coerceIn(0f, 1f)),
            radius = 12.dp.toPx(),
            center = thumbCenter
        )
        drawCircle(
            color = Color.White,
            radius = 12.dp.toPx(),
            center = thumbCenter,
            style = Stroke(width = 3.dp.toPx())
        )
        drawCircle(
            color = Color.Black.copy(alpha = 0.65f),
            radius = 13.5.dp.toPx(),
            center = thumbCenter,
            style = Stroke(width = 1.dp.toPx())
        )
    }
}
