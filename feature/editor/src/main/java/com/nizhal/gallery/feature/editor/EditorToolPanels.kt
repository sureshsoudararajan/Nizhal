package com.nizhal.gallery.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nizhal.gallery.core.common.formatFileSize
import com.nizhal.gallery.core.ui.R
import java.util.Locale

@Composable
internal fun EditorAdjustPanel(uiState: EditorUiState, viewModel: EditorViewModel) {
    val p = uiState.params
    Column(
        modifier = Modifier
            .heightIn(max = 220.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
        ) {
            FilterChip(
                selected = false,
                onClick = viewModel::autoEnhance,
                leadingIcon = { Icon(Icons.Filled.AutoFixHigh, null, Modifier.size(16.dp)) },
                label = { Text(stringResource(R.string.editor_auto_enhance)) }
            )
            FilterChip(
                selected = uiState.showHistogram,
                onClick = viewModel::toggleHistogram,
                leadingIcon = { Icon(Icons.Filled.BarChart, null, Modifier.size(16.dp)) },
                label = { Text(stringResource(R.string.editor_histogram)) }
            )
        }
        AdjustSliderRow(
            stringResource(R.string.editor_exposure),
            p.exposure,
            -2f..2f,
            { viewModel.setProAdjustments(exposure = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            stringResource(R.string.brightness),
            p.brightness,
            -100f..100f,
            { viewModel.setAdjustments(brightness = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            stringResource(R.string.contrast),
            p.contrast,
            0.5f..2f,
            { viewModel.setAdjustments(contrast = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            stringResource(R.string.editor_highlights),
            p.highlights,
            -1f..1f,
            { viewModel.setProAdjustments(highlights = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            stringResource(R.string.editor_shadows),
            p.shadows,
            -1f..1f,
            { viewModel.setProAdjustments(shadows = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            stringResource(R.string.editor_black_point),
            p.blackPoint,
            0f..0.4f,
            { viewModel.setProAdjustments(blackPoint = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            stringResource(R.string.editor_white_point),
            p.whitePoint,
            0.6f..1f,
            { viewModel.setProAdjustments(whitePoint = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            stringResource(R.string.saturation),
            p.saturation,
            0f..2f,
            { viewModel.setAdjustments(saturation = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            stringResource(R.string.editor_vibrance),
            p.vibrance,
            -1f..1f,
            { viewModel.setProAdjustments(vibrance = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            stringResource(R.string.temperature),
            p.temperature,
            -50f..50f,
            { viewModel.setAdjustments(temperature = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            stringResource(R.string.editor_tint),
            p.tint,
            -50f..50f,
            { viewModel.setProAdjustments(tint = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            stringResource(R.string.hue),
            p.hueShiftDegrees,
            -180f..180f,
            { viewModel.setAdjustments(hueShiftDegrees = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            stringResource(R.string.editor_clarity),
            p.clarity,
            0f..1f,
            { viewModel.setProAdjustments(clarity = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            stringResource(R.string.fade),
            p.fadeAmount,
            0f..0.7f,
            { viewModel.setAdjustments(fadeAmount = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            stringResource(R.string.editor_grain),
            p.grainAmount,
            0f..1f,
            { viewModel.setProAdjustments(grainAmount = it, commitUndo = false) },
            viewModel::commitPendingTransaction
        )
    }
}

@Composable
internal fun EditorFiltersPanel(uiState: EditorUiState, viewModel: EditorViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            EditorFilter.entries.forEach { filter ->
                val selected = uiState.params.filter == filter
                val thumb = uiState.filterThumbnails[filter]?.takeUnless { it.isRecycled }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(66.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { viewModel.setFilter(filter) }
                        .padding(2.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(
                                width = if (selected) 2.5.dp else 0.5.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(8.dp)
                            )
                    ) {
                        if (thumb != null) {
                            Image(
                                bitmap = thumb.asImageBitmap(),
                                contentDescription = stringResource(filter.labelRes),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(filter.labelRes),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (uiState.params.filter != EditorFilter.ORIGINAL) {
            AdjustSliderRow(
                label = stringResource(R.string.editor_filter_intensity),
                value = uiState.params.filterIntensity,
                range = 0f..1f,
                onChange = { viewModel.setFilterIntensity(it, commitUndo = false) },
                onChangeFinished = viewModel::commitPendingTransaction
            )
        }
    }
}

@Composable
internal fun EditorDrawPanel(
    drawMode: DrawToolMode,
    onDrawModeChange: (DrawToolMode) -> Unit,
    drawColor: Color,
    onDrawColorChange: (Color) -> Unit,
    brushSize: Float,
    onBrushSizeChange: (Float) -> Unit,
    brushAlpha: Float,
    onBrushAlphaChange: (Float) -> Unit,
    strokeCount: Int,
    onUndoStroke: () -> Unit,
    onClearStrokes: () -> Unit
) {
    val palette = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color(0xFFFF6B00), Color.White, Color.Black)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            DrawToolMode.entries.forEach { mode ->
                FilterChip(
                    selected = drawMode == mode,
                    onClick = { onDrawModeChange(mode) },
                    label = { Text(stringResource(mode.labelRes)) }
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            ColorSwatchRow(palette, drawColor.toArgb()) { onDrawColorChange(Color(it)) }
            IconButton(onClick = onUndoStroke, enabled = strokeCount > 0) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = stringResource(R.string.editor_undo_stroke))
            }
            IconButton(onClick = onClearStrokes, enabled = strokeCount > 0) {
                Icon(Icons.Filled.DeleteSweep, contentDescription = stringResource(R.string.editor_clear_strokes))
            }
        }
        val supportsStrokeControls = drawMode in setOf(
            DrawToolMode.PEN,
            DrawToolMode.HIGHLIGHTER,
            DrawToolMode.ERASER,
            DrawToolMode.LINE,
            DrawToolMode.ARROW,
            DrawToolMode.RECT,
            DrawToolMode.CIRCLE
        )
        if (supportsStrokeControls) {
            AdjustSliderRow(
                label = stringResource(R.string.brush_size),
                value = brushSize,
                range = 2f..32f,
                onChange = onBrushSizeChange
            )
            AdjustSliderRow(
                label = stringResource(R.string.editor_opacity),
                value = brushAlpha,
                range = 0.2f..1f,
                onChange = onBrushAlphaChange
            )
        }
    }
}

@Composable
internal fun EditorTextPanel(
    textInput: String,
    onTextInputChange: (String) -> Unit,
    textColor: Color,
    onTextColorChange: (Color) -> Unit,
    textBgColor: Int?,
    onTextBgColorChange: (Int?) -> Unit,
    textSizeSp: Float,
    onTextSizeChange: (Float) -> Unit,
    isBold: Boolean,
    onToggleBold: () -> Unit,
    isItalic: Boolean,
    onToggleItalic: () -> Unit,
    selectedOverlay: TextOverlay?,
    onAddText: () -> Unit,
    onDeleteSelected: () -> Unit,
    onUpdateSelected: ((TextOverlay) -> TextOverlay) -> Unit
) {
    val palette = listOf(Color.White, Color.Black, Color.Yellow, Color.Red, Color.Cyan, Color.Green, Color(0xFFFF6B00))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = textInput,
                onValueChange = onTextInputChange,
                label = { Text(stringResource(R.string.enter_text)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = onAddText, enabled = textInput.isNotBlank()) {
                Text(stringResource(R.string.apply))
            }
            if (selectedOverlay != null) {
                IconButton(onClick = onDeleteSelected) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error)
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            ColorSwatchRow(palette, textColor.toArgb()) { argb ->
                onTextColorChange(Color(argb))
                if (selectedOverlay != null) onUpdateSelected { it.copy(colorArgb = argb) }
            }
            FilterChip(
                selected = isBold,
                onClick = {
                    onToggleBold()
                    if (selectedOverlay != null) onUpdateSelected { it.copy(isBold = !it.isBold) }
                },
                label = { Icon(Icons.Filled.FormatBold, null, Modifier.size(16.dp)) }
            )
            FilterChip(
                selected = isItalic,
                onClick = {
                    onToggleItalic()
                    if (selectedOverlay != null) onUpdateSelected { it.copy(isItalic = !it.isItalic) }
                },
                label = { Icon(Icons.Filled.FormatItalic, null, Modifier.size(16.dp)) }
            )
            FilterChip(
                selected = textBgColor != null,
                onClick = {
                    val next = if (textBgColor == null) 0xAA000000.toInt() else null
                    onTextBgColorChange(next)
                    if (selectedOverlay != null) onUpdateSelected { it.copy(backgroundArgb = next) }
                },
                label = { Text(stringResource(R.string.editor_text_pill)) }
            )
        }
        AdjustSliderRow(
            label = stringResource(R.string.editor_text_size),
            value = textSizeSp,
            range = 14f..60f,
            onChange = { size ->
                onTextSizeChange(size)
                if (selectedOverlay != null) onUpdateSelected { it.copy(textSizeSp = size) }
            }
        )
    }
}

@Composable
internal fun EditorWatermarkPanel(
    watermarkInput: String,
    onWatermarkInputChange: (String) -> Unit,
    params: EditorParams,
    viewModel: EditorViewModel
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = watermarkInput,
                onValueChange = onWatermarkInputChange,
                label = { Text(stringResource(R.string.enter_watermark)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = { viewModel.setWatermark(watermarkInput) }) {
                Text(stringResource(R.string.apply))
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            WatermarkPosition.entries.forEach { pos ->
                FilterChip(
                    selected = params.watermarkPosition == pos,
                    onClick = { viewModel.setWatermarkStyle(position = pos) },
                    label = { Text(stringResource(pos.labelRes)) }
                )
            }
        }
        AdjustSliderRow(
            label = stringResource(R.string.editor_opacity),
            value = params.watermarkOpacity,
            range = 0.1f..1f,
            onChange = { viewModel.setWatermarkStyle(opacity = it, commitUndo = false) },
            onChangeFinished = viewModel::commitPendingTransaction
        )
        AdjustSliderRow(
            label = stringResource(R.string.editor_text_size),
            value = params.watermarkSizeScale,
            range = 0.5f..2f,
            onChange = { viewModel.setWatermarkStyle(sizeScale = it, commitUndo = false) },
            onChangeFinished = viewModel::commitPendingTransaction
        )
    }
}

@Composable
internal fun EditorResizePanel(
    uiState: EditorUiState,
    currentWidth: Int,
    currentHeight: Int,
    widthInput: String,
    onWidthInputChange: (String) -> Unit,
    heightInput: String,
    onHeightInputChange: (String) -> Unit,
    viewModel: EditorViewModel
) {
    val targetWLabel = uiState.params.targetWidth ?: uiState.sourceWidth
    val targetHLabel = uiState.params.targetHeight ?: uiState.sourceHeight
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.editor_output_size, targetWLabel, targetHLabel),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            listOf(0.25f to "25%", 0.5f to "50%", 0.75f to "75%").forEach { (factor, label) ->
                FilterChip(
                    selected = false,
                    onClick = {
                        val w = (uiState.sourceWidth.coerceAtLeast(1) * factor).toInt().coerceAtLeast(1)
                        val h = (uiState.sourceHeight.coerceAtLeast(1) * factor).toInt().coerceAtLeast(1)
                        onWidthInputChange(w.toString())
                        onHeightInputChange(h.toString())
                        viewModel.setResizeDimensions(w, h)
                    },
                    label = { Text(label) }
                )
            }
            FilterChip(
                selected = uiState.params.targetWidth == null && uiState.params.targetHeight == null,
                onClick = {
                    onWidthInputChange(uiState.sourceWidth.takeIf { it > 0 }?.toString().orEmpty())
                    onHeightInputChange(uiState.sourceHeight.takeIf { it > 0 }?.toString().orEmpty())
                    viewModel.setResizeDimensions(null, null)
                },
                label = { Text(stringResource(R.string.filter_original)) }
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = widthInput,
                onValueChange = { onWidthInputChange(it.filter(Char::isDigit)) },
                label = { Text(stringResource(R.string.width_px)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = heightInput,
                onValueChange = { onHeightInputChange(it.filter(Char::isDigit)) },
                label = { Text(stringResource(R.string.height_px)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    val w = widthInput.toIntOrNull()
                    val h = heightInput.toIntOrNull()
                    viewModel.setResizeDimensions(w, h)
                    val refW = currentWidth.coerceAtLeast(1)
                    val refH = currentHeight.coerceAtLeast(1)
                    val validW = w?.takeIf { it > 0 }
                    val validH = h?.takeIf { it > 0 }
                    if (validW != null && validH == null) {
                        onHeightInputChange(((validW.toFloat() * refH) / refW).toInt().coerceAtLeast(1).toString())
                    } else if (validH != null && validW == null) {
                        onWidthInputChange(((validH.toFloat() * refW) / refH).toInt().coerceAtLeast(1).toString())
                    }
                }
            ) {
                Text(stringResource(R.string.apply))
            }
        }
    }
}

@Composable
internal fun EditorHistogramOverlay(histogram: EditorHistogram, modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .size(width = 132.dp, height = 56.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            .padding(6.dp)
    ) {
        val w = size.width
        val h = size.height
        val channels = listOf(
            histogram.red to Color(0xFFFF5252).copy(alpha = 0.72f),
            histogram.green to Color(0xFF69F0AE).copy(alpha = 0.72f),
            histogram.blue to Color(0xFF40C4FF).copy(alpha = 0.72f),
            histogram.luma to Color.White.copy(alpha = 0.9f)
        )
        channels.forEach { (bins, color) ->
            if (bins.isEmpty()) return@forEach
            val path = Path()
            val step = w / (bins.size - 1).coerceAtLeast(1)
            bins.forEachIndexed { idx, v ->
                val pt = Offset(idx * step, h - (v.coerceIn(0f, 1f) * h))
                if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            drawPath(path = path, color = color, style = Stroke(width = 1.6f))
        }
    }
}

@Composable
internal fun EditorExportDialog(
    options: ExportOptions,
    estimatedBytes: Long?,
    containerColor: Color,
    onOptionsChange: (ExportOptions) -> Unit,
    onSave: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = containerColor,
        title = { Text(stringResource(R.string.editor_export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = options.format == fmt,
                            onClick = { onOptionsChange(options.copy(format = fmt)) },
                            label = { Text(fmt.label) }
                        )
                    }
                }
                if (options.format != ExportFormat.PNG) {
                    AdjustSliderRow(
                        label = stringResource(R.string.editor_export_quality),
                        value = options.quality.toFloat(),
                        range = 50f..100f,
                        onChange = { onOptionsChange(options.copy(quality = it.toInt())) }
                    )
                }
                if (estimatedBytes != null) {
                    Text(
                        text = stringResource(R.string.editor_estimated_size, estimatedBytes.formatFileSize()),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (options.format == ExportFormat.JPEG) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.editor_preserve_exif),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Switch(
                            checked = options.preserveExif,
                            onCheckedChange = { onOptionsChange(options.copy(preserveExif = it)) }
                        )
                    }
                    if (options.preserveExif) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.editor_strip_gps),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Switch(
                                checked = options.stripGps,
                                onCheckedChange = { onOptionsChange(options.copy(stripGps = it)) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onSave(true) }) {
                    Text(stringResource(R.string.editor_save_and_share))
                }
                Button(onClick = { onSave(false) }) {
                    Text(stringResource(R.string.save_copy))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
internal fun ColorSwatchRow(palette: List<Color>, selectedArgb: Int, onSelect: (Int) -> Unit) {
    val selectedState = stringResource(R.string.state_selected)
    val notSelectedState = stringResource(R.string.state_not_selected)
    palette.forEachIndexed { index, c ->
        val argb = c.toArgb()
        val isColorSelected = selectedArgb == argb
        val swatchCd = stringResource(R.string.cd_color_swatch_index, index + 1)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .semantics {
                    contentDescription = swatchCd
                    stateDescription = if (isColorSelected) selectedState else notSelectedState
                }
                .clickable(role = Role.RadioButton) { onSelect(argb) }
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(c)
                    .border(
                        width = if (isColorSelected) 3.dp else 1.dp,
                        color = if (isColorSelected) MaterialTheme.colorScheme.primary else Color.Gray,
                        shape = CircleShape
                    )
            )
        }
    }
}

@Composable
internal fun AdjustSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onChangeFinished: (() -> Unit)? = null
) {
    Column {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = label, style = MaterialTheme.typography.labelMedium)
            Text(
                text = String.format(Locale.US, "%.2f", value),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            onValueChangeFinished = onChangeFinished
        )
    }
}
