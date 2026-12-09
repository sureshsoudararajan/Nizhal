package com.nizhal.gallery.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.BorderOuter
import androidx.compose.material.icons.filled.BrandingWatermark
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.asString
import com.nizhal.gallery.core.ui.components.ConfirmDialog
import com.nizhal.gallery.core.ui.components.ErrorState
import com.nizhal.gallery.core.ui.components.LoadingState
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors

private enum class EditorTool {
    CROP,
    TRANSFORM,
    ADJUST,
    FILTERS,
    EFFECTS,
    FRAME,
    DRAW,
    TEXT,
    WATERMARK,
    RESIZE
}

@Composable
fun PhotoEditorScreen(mediaUri: String, onBack: () -> Unit, viewModel: EditorViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    var activeTool by remember { mutableStateOf(EditorTool.ADJUST) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var showCompareOriginal by remember { mutableStateOf(false) }

    // Draw state
    var drawColor by remember { mutableStateOf(Color.Red) }
    var brushSize by remember { mutableFloatStateOf(8f) }
    val activeStroke = remember { mutableStateListOf<Offset>() }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    // Text & watermark dialogs
    var textInput by remember { mutableStateOf("") }
    var textColor by remember { mutableStateOf(Color.White) }
    var watermarkInput by remember { mutableStateOf("") }
    var widthInput by remember { mutableStateOf("") }
    var heightInput by remember { mutableStateOf("") }

    LaunchedEffect(mediaUri) {
        viewModel.loadImage(mediaUri)
    }

    LaunchedEffect(uiState.sourceWidth, uiState.sourceHeight) {
        if (widthInput.isEmpty() && uiState.sourceWidth > 0) {
            widthInput = uiState.sourceWidth.toString()
            heightInput = uiState.sourceHeight.toString()
        }
    }

    LaunchedEffect(uiState.savedMessage, uiState.errorMessage) {
        val msg = (uiState.savedMessage ?: uiState.errorMessage)?.asString(context)
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }

    fun handleBack() {
        if (uiState.hasChanges) showDiscardConfirm = true else onBack()
    }

    BackHandler(onBack = ::handleBack)

    if (showDiscardConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.discard_changes),
            message = stringResource(R.string.unsaved_changes_message),
            confirmLabel = stringResource(R.string.discard),
            dismissLabel = stringResource(R.string.keep_editing),
            isDestructive = true,
            onConfirm = {
                showDiscardConfirm = false
                onBack()
            },
            onDismiss = { showDiscardConfirm = false }
        )
    }

    Scaffold(
        containerColor = if (extended.isAmoled) Color.Black else MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NizhalTopBar(
                title = stringResource(R.string.photo_editor),
                onNavigateBack = ::handleBack,
                actions = {
                    if (uiState.hasChanges) {
                        IconButton(onClick = { showCompareOriginal = !showCompareOriginal }) {
                            Icon(
                                Icons.Filled.Compare,
                                contentDescription = stringResource(R.string.compare_original),
                                tint = if (showCompareOriginal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(onClick = viewModel::resetAllEdits) {
                            Icon(Icons.Filled.RestartAlt, contentDescription = stringResource(R.string.reset_edits))
                        }
                    }
                    IconButton(onClick = viewModel::undo, enabled = uiState.canUndo) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = stringResource(R.string.undo))
                    }
                    IconButton(onClick = viewModel::redo, enabled = uiState.canRedo) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = stringResource(R.string.redo))
                    }
                    IconButton(onClick = viewModel::saveAsCopy, enabled = !uiState.isSaving) {
                        Icon(Icons.Filled.Save, contentDescription = stringResource(R.string.save_copy))
                    }
                }
            )
        }
    ) { innerPadding ->
        val displayPreview = if (showCompareOriginal) {
            uiState.originalBitmap?.takeUnless { it.isRecycled } ?: uiState.previewBitmap?.takeUnless { it.isRecycled }
        } else {
            uiState.previewBitmap?.takeUnless { it.isRecycled }
        }
        val currentPreview = displayPreview
        when {
            uiState.isLoading -> LoadingState(modifier = Modifier.padding(innerPadding))
            currentPreview == null -> ErrorState(
                message = uiState.errorMessage?.asString() ?: stringResource(R.string.editor_source_unavailable),
                modifier = Modifier.padding(innerPadding)
            )
            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (uiState.isSaving) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    // Preview Canvas (exact fitted image bounds so freehand draw tracks finger 1:1)
                    BoxWithConstraints(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(Color.Black)
                            .padding(12.dp)
                    ) {
                        val imgAspect = currentPreview.width.coerceAtLeast(1).toFloat() /
                            currentPreview.height.coerceAtLeast(1).toFloat()
                        val containerW = maxWidth
                        val containerH = maxHeight
                        val containerAspect = if (containerH.value > 0f) {
                            containerW.value / containerH.value
                        } else {
                            1f
                        }
                        val (fitW, fitH) = if (imgAspect > containerAspect) {
                            containerW to (containerW / imgAspect)
                        } else {
                            (containerH * imgAspect) to containerH
                        }

                        Box(
                            modifier = Modifier
                                .size(fitW, fitH)
                                .onSizeChanged { canvasSize = it }
                                .then(
                                    if (activeTool == EditorTool.DRAW && !showCompareOriginal) {
                                        Modifier.pointerInput(
                                            activeTool,
                                            drawColor,
                                            brushSize,
                                            currentPreview.width,
                                            currentPreview.height
                                        ) {
                                            detectDragGestures(
                                                onDragStart = { start ->
                                                    activeStroke.clear()
                                                    if (size.width > 0 && size.height > 0) {
                                                        activeStroke.add(
                                                            Offset(
                                                                (start.x / size.width).coerceIn(0f, 1f),
                                                                (start.y / size.height).coerceIn(0f, 1f)
                                                            )
                                                        )
                                                    }
                                                },
                                                onDrag = { change, _ ->
                                                    change.consume()
                                                    if (size.width > 0 && size.height > 0) {
                                                        activeStroke.add(
                                                            Offset(
                                                                (change.position.x / size.width).coerceIn(0f, 1f),
                                                                (change.position.y / size.height).coerceIn(0f, 1f)
                                                            )
                                                        )
                                                    }
                                                },
                                                onDragCancel = {
                                                    activeStroke.clear()
                                                },
                                                onDragEnd = {
                                                    if (activeStroke.size >= 2) {
                                                        viewModel.addStroke(activeStroke.toList(), drawColor, brushSize)
                                                    }
                                                    activeStroke.clear()
                                                }
                                            )
                                        }
                                    } else {
                                        Modifier
                                    }
                                )
                        ) {
                            Image(
                                bitmap = currentPreview.asImageBitmap(),
                                contentDescription = stringResource(R.string.photo_editor),
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )

                            if (activeStroke.size >= 2 && canvasSize.width > 0 && canvasSize.height > 0) {
                                Canvas(modifier = Modifier.matchParentSize()) {
                                    val path = Path()
                                    activeStroke.forEachIndexed { idx, pt ->
                                        val px = pt.x * size.width
                                        val py = pt.y * size.height
                                        if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                                    }
                                    drawPath(
                                        path = path,
                                        color = drawColor,
                                        style = Stroke(
                                            width = brushSize * (size.width / 400f),
                                            cap = StrokeCap.Round,
                                            join = StrokeJoin.Round
                                        )
                                    )
                                }
                            }
                        }
                    }

                    // Active Tool Panel
                    Surface(
                        color = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            when (activeTool) {
                                EditorTool.CROP -> {
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CropAspect.entries.forEach { aspect ->
                                            FilterChip(
                                                selected = uiState.params.cropAspect == aspect,
                                                onClick = { viewModel.setCrop(aspect) },
                                                label = { Text(stringResource(aspect.labelRes)) }
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "${stringResource(R.string.crop)}: ${(uiState.params.cropScale * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    Slider(
                                        value = uiState.params.cropScale.coerceIn(0.4f, 1.0f),
                                        onValueChange = { viewModel.setCrop(uiState.params.cropAspect, it) },
                                        valueRange = 0.4f..1.0f
                                    )
                                }

                                EditorTool.TRANSFORM -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            FilterChip(
                                                selected = false,
                                                onClick = viewModel::rotateLeft90,
                                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.RotateLeft, null, Modifier.size(16.dp)) },
                                                label = { Text(stringResource(R.string.rotate_left)) }
                                            )
                                            FilterChip(
                                                selected = false,
                                                onClick = viewModel::rotate90,
                                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.RotateRight, null, Modifier.size(16.dp)) },
                                                label = { Text(stringResource(R.string.rotate)) }
                                            )
                                            FilterChip(
                                                selected = uiState.params.rotationDegrees == 180,
                                                onClick = viewModel::rotate180,
                                                label = { Text(stringResource(R.string.rotate_180)) }
                                            )
                                            FilterChip(
                                                selected = uiState.params.flipHorizontal,
                                                onClick = viewModel::toggleFlipHorizontal,
                                                leadingIcon = { Icon(Icons.Filled.Flip, null, Modifier.size(16.dp)) },
                                                label = { Text(stringResource(R.string.flip_horizontal)) }
                                            )
                                            FilterChip(
                                                selected = uiState.params.flipVertical,
                                                onClick = viewModel::toggleFlipVertical,
                                                leadingIcon = { Icon(Icons.Filled.Flip, null, Modifier.size(16.dp)) },
                                                label = { Text(stringResource(R.string.flip_vertical)) }
                                            )
                                        }
                                        AdjustSlider(
                                            label = stringResource(R.string.straighten),
                                            value = uiState.params.straightenDegrees,
                                            range = -45f..45f,
                                            onChange = viewModel::setStraighten
                                        )
                                    }
                                }

                                EditorTool.ADJUST -> {
                                    Column(
                                        modifier = Modifier
                                            .heightIn(max = 210.dp)
                                            .verticalScroll(rememberScrollState())
                                    ) {
                                        AdjustSlider(
                                            label = stringResource(R.string.brightness),
                                            value = uiState.params.brightness,
                                            range = -100f..100f,
                                            onChange = { viewModel.setAdjustments(brightness = it) }
                                        )
                                        AdjustSlider(
                                            label = stringResource(R.string.contrast),
                                            value = uiState.params.contrast,
                                            range = 0.5f..2.0f,
                                            onChange = { viewModel.setAdjustments(contrast = it) }
                                        )
                                        AdjustSlider(
                                            label = stringResource(R.string.saturation),
                                            value = uiState.params.saturation,
                                            range = 0.0f..2.0f,
                                            onChange = { viewModel.setAdjustments(saturation = it) }
                                        )
                                        AdjustSlider(
                                            label = stringResource(R.string.temperature),
                                            value = uiState.params.temperature,
                                            range = -50f..50f,
                                            onChange = { viewModel.setAdjustments(temperature = it) }
                                        )
                                        AdjustSlider(
                                            label = stringResource(R.string.fade),
                                            value = uiState.params.fadeAmount,
                                            range = 0f..0.7f,
                                            onChange = { viewModel.setAdjustments(fadeAmount = it) }
                                        )
                                        AdjustSlider(
                                            label = stringResource(R.string.hue),
                                            value = uiState.params.hueShiftDegrees,
                                            range = -180f..180f,
                                            onChange = { viewModel.setAdjustments(hueShiftDegrees = it) }
                                        )
                                    }
                                }

                                EditorTool.FILTERS -> {
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        EditorFilter.entries.forEach { filter ->
                                            FilterChip(
                                                selected = uiState.params.filter == filter,
                                                onClick = { viewModel.setFilter(filter) },
                                                label = { Text(stringResource(filter.labelRes)) }
                                            )
                                        }
                                    }
                                }

                                EditorTool.EFFECTS -> {
                                    Column(
                                        modifier = Modifier
                                            .heightIn(max = 210.dp)
                                            .verticalScroll(rememberScrollState())
                                    ) {
                                        AdjustSlider(
                                            label = stringResource(R.string.vignette),
                                            value = uiState.params.vignetteAmount,
                                            range = 0f..1f,
                                            onChange = { viewModel.setEffects(vignetteAmount = it) }
                                        )
                                        AdjustSlider(
                                            label = stringResource(R.string.sharpen),
                                            value = uiState.params.sharpenAmount,
                                            range = 0f..1f,
                                            onChange = { viewModel.setEffects(sharpenAmount = it) }
                                        )
                                        AdjustSlider(
                                            label = stringResource(R.string.blur),
                                            value = uiState.params.blurRadius,
                                            range = 0f..16f,
                                            onChange = { viewModel.setEffects(blurRadius = it) }
                                        )
                                        AdjustSlider(
                                            label = stringResource(R.string.pixelate),
                                            value = uiState.params.pixelateSize.toFloat(),
                                            range = 0f..32f,
                                            onChange = { viewModel.setEffects(pixelateSize = it.toInt()) }
                                        )
                                    }
                                }

                                EditorTool.FRAME -> {
                                    val frameColors = listOf(
                                        android.graphics.Color.WHITE,
                                        android.graphics.Color.BLACK,
                                        0xFFF5EFE6.toInt(),
                                        0xFFDADCE0.toInt(),
                                        0xFF1E293B.toInt(),
                                        0xFF8C6D46.toInt()
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            EditorFrameStyle.entries.forEach { style ->
                                                FilterChip(
                                                    selected = uiState.params.frameStyle == style,
                                                    onClick = { viewModel.setFrame(frameStyle = style) },
                                                    label = { Text(stringResource(style.labelRes)) }
                                                )
                                            }
                                        }
                                        val selectedState = stringResource(R.string.state_selected)
                                        val notSelectedState = stringResource(R.string.state_not_selected)
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            frameColors.forEachIndexed { index, argb ->
                                                val isColorSelected = uiState.params.frameColorArgb == argb
                                                val swatchCd = stringResource(R.string.cd_color_swatch_index, index + 1)
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .clip(CircleShape)
                                                        .semantics {
                                                            contentDescription = swatchCd
                                                            stateDescription = if (isColorSelected) selectedState else notSelectedState
                                                        }
                                                        .clickable(role = Role.RadioButton) {
                                                            viewModel.setFrame(frameColorArgb = argb)
                                                        }
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(28.dp)
                                                            .clip(CircleShape)
                                                            .background(Color(argb))
                                                            .border(
                                                                width = if (isColorSelected) 3.dp else 1.dp,
                                                                color = if (isColorSelected) {
                                                                    MaterialTheme.colorScheme.primary
                                                                } else {
                                                                    Color.Gray
                                                                },
                                                                shape = CircleShape
                                                            )
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                EditorTool.DRAW -> {
                                    val palette =
                                        listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.White, Color.Black)
                                    val selectedState = stringResource(R.string.state_selected)
                                    val notSelectedState = stringResource(R.string.state_not_selected)
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.horizontalScroll(rememberScrollState())
                                    ) {
                                        palette.forEachIndexed { index, c ->
                                            val isColorSelected = drawColor == c
                                            val swatchCd = stringResource(R.string.cd_color_swatch_index, index + 1)
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .clip(CircleShape)
                                                    .semantics {
                                                        contentDescription = swatchCd
                                                        stateDescription = if (isColorSelected) selectedState else notSelectedState
                                                    }
                                                    .clickable(role = Role.RadioButton) { drawColor = c }
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(30.dp)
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
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        "${stringResource(R.string.brush_size)}: ${brushSize.toInt()}",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    Slider(
                                        value = brushSize,
                                        onValueChange = { brushSize = it },
                                        valueRange = 2f..24f
                                    )
                                }

                                EditorTool.TEXT -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        OutlinedTextField(
                                            value = textInput,
                                            onValueChange = { textInput = it },
                                            label = { Text(stringResource(R.string.enter_text)) },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            onClick = {
                                                viewModel.addTextAnnotation(textInput, textColor)
                                                textInput = ""
                                            }
                                        ) {
                                            Text(stringResource(R.string.apply))
                                        }
                                    }
                                }

                                EditorTool.WATERMARK -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        OutlinedTextField(
                                            value = watermarkInput,
                                            onValueChange = { watermarkInput = it },
                                            label = { Text(stringResource(R.string.enter_watermark)) },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            onClick = { viewModel.setWatermark(watermarkInput) }
                                        ) {
                                            Text(stringResource(R.string.apply))
                                        }
                                    }
                                }

                                EditorTool.RESIZE -> {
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
                                                        widthInput = w.toString()
                                                        heightInput = h.toString()
                                                        viewModel.setResizeDimensions(w, h)
                                                    },
                                                    label = { Text(label) }
                                                )
                                            }
                                            FilterChip(
                                                selected = uiState.params.targetWidth == null && uiState.params.targetHeight == null,
                                                onClick = {
                                                    widthInput = uiState.sourceWidth.takeIf { it > 0 }?.toString().orEmpty()
                                                    heightInput = uiState.sourceHeight.takeIf { it > 0 }?.toString().orEmpty()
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
                                                onValueChange = { widthInput = it.filter(Char::isDigit) },
                                                label = { Text(stringResource(R.string.width_px)) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            OutlinedTextField(
                                                value = heightInput,
                                                onValueChange = { heightInput = it.filter(Char::isDigit) },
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
                                                    val refW = currentPreview.width.coerceAtLeast(1)
                                                    val refH = currentPreview.height.coerceAtLeast(1)
                                                    if (w != null && w > 0 && (h == null || h <= 0)) {
                                                        heightInput = ((w.toFloat() * refH) / refW).toInt().coerceAtLeast(1).toString()
                                                    } else if (h != null && h > 0 && (w == null || w <= 0)) {
                                                        widthInput = ((h.toFloat() * refW) / refH).toInt().coerceAtLeast(1).toString()
                                                    }
                                                }
                                            ) {
                                                Text(stringResource(R.string.apply))
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // Tool selector strip
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val tools = listOf(
                                    Triple(EditorTool.ADJUST, Icons.Filled.Tune, stringResource(R.string.adjust)),
                                    Triple(EditorTool.FILTERS, Icons.Filled.AutoFixHigh, stringResource(R.string.filters)),
                                    Triple(EditorTool.EFFECTS, Icons.Filled.BlurOn, stringResource(R.string.effects)),
                                    Triple(EditorTool.FRAME, Icons.Filled.BorderOuter, stringResource(R.string.frame)),
                                    Triple(EditorTool.CROP, Icons.Filled.Crop, stringResource(R.string.crop)),
                                    Triple(EditorTool.TRANSFORM, Icons.AutoMirrored.Filled.RotateRight, stringResource(R.string.rotate)),
                                    Triple(EditorTool.RESIZE, Icons.Filled.AspectRatio, stringResource(R.string.resize)),
                                    Triple(EditorTool.DRAW, Icons.Filled.Brush, stringResource(R.string.draw)),
                                    Triple(EditorTool.TEXT, Icons.Filled.TextFields, stringResource(R.string.text_annotation)),
                                    Triple(EditorTool.WATERMARK, Icons.Filled.BrandingWatermark, stringResource(R.string.watermark))
                                )
                                tools.forEach { (tool, icon, label) ->
                                    FilterChip(
                                        selected = activeTool == tool,
                                        onClick = { activeTool = tool },
                                        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                        label = { Text(label) }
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

@Composable
private fun AdjustSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = label, style = MaterialTheme.typography.labelMedium)
            Text(
                text = String.format(java.util.Locale.US, "%.2f", value),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range
        )
    }
}
