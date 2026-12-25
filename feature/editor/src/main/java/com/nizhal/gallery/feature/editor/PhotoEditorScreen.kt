package com.nizhal.gallery.feature.editor

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.BrandingWatermark
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.BorderOuter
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.asString
import com.nizhal.gallery.core.ui.components.ConfirmDialog
import com.nizhal.gallery.core.ui.components.ErrorState
import com.nizhal.gallery.core.ui.components.LoadingState
import com.nizhal.gallery.core.ui.components.NizhalTopBar
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.flow.collectLatest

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

private enum class CropDragHandle { NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, MOVE }

@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod")
fun PhotoEditorScreen(mediaUri: String, onBack: () -> Unit, viewModel: EditorViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    var activeTool by remember { mutableStateOf(EditorTool.ADJUST) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var showCompareOriginal by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var exportOptions by remember { mutableStateOf(ExportOptions()) }

    // Interactive crop state
    var draftCropRect by remember { mutableStateOf(CropRectNorm.FULL) }

    // Draw & privacy redact state
    var drawMode by remember { mutableStateOf(DrawToolMode.PEN) }
    var drawColor by remember { mutableStateOf(Color.Red) }
    var brushSize by remember { mutableFloatStateOf(8f) }
    var brushAlpha by remember { mutableFloatStateOf(1f) }
    val activeStroke = remember { mutableStateListOf<Offset>() }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    // Text overlay state
    var textInput by remember { mutableStateOf("") }
    var textColor by remember { mutableStateOf(Color.White) }
    var textBgColor by remember { mutableStateOf<Int?>(null) }
    var textSizeSp by remember { mutableFloatStateOf(28f) }
    var textBold by remember { mutableStateOf(false) }
    var textItalic by remember { mutableStateOf(false) }
    var selectedTextId by remember { mutableStateOf<Long?>(null) }

    // Watermark & resize
    var watermarkInput by remember { mutableStateOf("") }
    var widthInput by remember { mutableStateOf("") }
    var heightInput by remember { mutableStateOf("") }

    LaunchedEffect(mediaUri) { viewModel.loadImage(mediaUri) }

    LaunchedEffect(activeTool) {
        if (activeTool == EditorTool.CROP) {
            draftCropRect = uiState.params.cropRect
            viewModel.setCropEditingMode(true)
        } else {
            viewModel.setCropEditingMode(false)
        }
    }

    LaunchedEffect(showExportDialog, exportOptions.format, exportOptions.quality) {
        if (showExportDialog) viewModel.estimateExportSize(exportOptions)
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

    val shareTitle by rememberUpdatedState(stringResource(R.string.share))

    LaunchedEffect(Unit) {
        viewModel.events.collectLatest { event ->
            if (event is EditorEvent.ShareSavedUri) {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = event.mimeType
                    putExtra(Intent.EXTRA_STREAM, event.uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching {
                    context.startActivity(Intent.createChooser(shareIntent, shareTitle))
                }
            }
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

    if (showExportDialog) {
        EditorExportDialog(
            options = exportOptions,
            estimatedBytes = uiState.estimatedExportBytes,
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            onOptionsChange = { exportOptions = it },
            onSave = { shareAfter ->
                showExportDialog = false
                viewModel.saveWithOptions(exportOptions.copy(shareAfterSave = shareAfter))
            },
            onDismiss = { showExportDialog = false }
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
                        IconButton(
                            onClick = {
                                draftCropRect = CropRectNorm.FULL
                                selectedTextId = null
                                viewModel.resetAllEdits()
                            }
                        ) {
                            Icon(Icons.Filled.RestartAlt, contentDescription = stringResource(R.string.reset_edits))
                        }
                    }
                    IconButton(onClick = viewModel::undo, enabled = uiState.canUndo) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = stringResource(R.string.undo))
                    }
                    IconButton(onClick = viewModel::redo, enabled = uiState.canRedo) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = stringResource(R.string.redo))
                    }
                    IconButton(onClick = { showExportDialog = true }, enabled = !uiState.isSaving) {
                        Icon(Icons.Filled.Save, contentDescription = stringResource(R.string.save_copy))
                    }
                }
            )
        }
    ) { innerPadding ->
        val currentPreview = if (showCompareOriginal) {
            uiState.originalBitmap?.takeUnless { it.isRecycled } ?: uiState.previewBitmap?.takeUnless { it.isRecycled }
        } else {
            uiState.previewBitmap?.takeUnless { it.isRecycled }
        }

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
                        val containerAspect = if (containerH.value > 0f) containerW.value / containerH.value else 1f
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
                                    when {
                                        activeTool == EditorTool.DRAW && !showCompareOriginal -> Modifier.pointerInput(
                                            activeTool,
                                            drawMode,
                                            drawColor,
                                            brushSize,
                                            brushAlpha,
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
                                                        val norm = Offset(
                                                            (change.position.x / size.width).coerceIn(0f, 1f),
                                                            (change.position.y / size.height).coerceIn(0f, 1f)
                                                        )
                                                        if (drawMode == DrawToolMode.PEN ||
                                                            drawMode == DrawToolMode.HIGHLIGHTER ||
                                                            drawMode == DrawToolMode.ERASER
                                                        ) {
                                                            activeStroke.add(norm)
                                                        } else if (activeStroke.size >= 2) {
                                                            activeStroke[activeStroke.lastIndex] = norm
                                                        } else {
                                                            activeStroke.add(norm)
                                                        }
                                                    }
                                                },
                                                onDragCancel = { activeStroke.clear() },
                                                onDragEnd = {
                                                    if (activeStroke.size >= 2) {
                                                        viewModel.addStroke(
                                                            points = activeStroke.toList(),
                                                            color = drawColor,
                                                            strokeWidth = brushSize,
                                                            alpha = brushAlpha,
                                                            mode = drawMode
                                                        )
                                                    }
                                                    activeStroke.clear()
                                                }
                                            )
                                        }
                                        activeTool == EditorTool.TEXT && !showCompareOriginal && uiState.params.textOverlays.isNotEmpty() ->
                                            Modifier.pointerInput(uiState.params.textOverlays, selectedTextId) {
                                                detectDragGestures(
                                                    onDragStart = { start ->
                                                        if (size.width > 0 && size.height > 0) {
                                                            val nx = start.x / size.width
                                                            val ny = start.y / size.height
                                                            val hit = uiState.params.textOverlays.minByOrNull { ov ->
                                                                hypot(ov.xFraction - nx, ov.yFraction - ny)
                                                            }
                                                            if (hit != null) {
                                                                selectedTextId = hit.id
                                                                textColor = Color(hit.colorArgb)
                                                                textBgColor = hit.backgroundArgb
                                                                textSizeSp = hit.textSizeSp
                                                                textBold = hit.isBold
                                                                textItalic = hit.isItalic
                                                            }
                                                        }
                                                    },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
                                                        val targetId =
                                                            selectedTextId ?: uiState.params.textOverlays.lastOrNull()?.id
                                                                ?: return@detectDragGestures
                                                        if (size.width > 0 && size.height > 0) {
                                                            val dx = dragAmount.x / size.width
                                                            val dy = dragAmount.y / size.height
                                                            viewModel.updateTextOverlay(targetId, commitUndo = false) { ov ->
                                                                ov.copy(
                                                                    xFraction = (ov.xFraction + dx).coerceIn(0.05f, 0.95f),
                                                                    yFraction = (ov.yFraction + dy).coerceIn(0.05f, 0.95f)
                                                                )
                                                            }
                                                        }
                                                    },
                                                    onDragEnd = { viewModel.commitPendingTransaction() }
                                                )
                                            }
                                        else -> Modifier
                                    }
                                )
                        ) {
                            Image(
                                bitmap = currentPreview.asImageBitmap(),
                                contentDescription = stringResource(R.string.photo_editor),
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )

                            if (activeTool == EditorTool.CROP && !showCompareOriginal) {
                                InteractiveCropOverlay(
                                    rect = draftCropRect,
                                    onRectChange = { draftCropRect = it }
                                )
                            }

                            if (activeStroke.size >= 2 && canvasSize.width > 0 && canvasSize.height > 0) {
                                LiveStrokePreviewCanvas(
                                    points = activeStroke,
                                    mode = drawMode,
                                    color = drawColor,
                                    brushSize = brushSize,
                                    brushAlpha = brushAlpha
                                )
                            }
                        }

                        if (uiState.showHistogram && uiState.histogram != null) {
                            EditorHistogramOverlay(
                                histogram = uiState.histogram!!,
                                modifier = Modifier.align(Alignment.TopStart)
                            )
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
                                                onClick = {
                                                    val ratio = aspect.ratio
                                                    val imgRatio =
                                                        currentPreview.width.toFloat() / currentPreview.height.coerceAtLeast(1).toFloat()
                                                    draftCropRect = if (ratio == null) {
                                                        CropRectNorm.FULL
                                                    } else if (imgRatio > ratio) {
                                                        val wFrac = (ratio / imgRatio).coerceIn(0.1f, 1f)
                                                        val pad = (1f - wFrac) / 2f
                                                        CropRectNorm(pad, 0f, 1f - pad, 1f)
                                                    } else {
                                                        val hFrac = (imgRatio / ratio).coerceIn(0.1f, 1f)
                                                        val pad = (1f - hFrac) / 2f
                                                        CropRectNorm(0f, pad, 1f, 1f - pad)
                                                    }
                                                    viewModel.setCropRect(draftCropRect, aspect = aspect, commitUndo = false)
                                                },
                                                label = { Text(stringResource(aspect.labelRes)) }
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                draftCropRect = CropRectNorm.FULL
                                                viewModel.resetCropRect()
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(stringResource(R.string.editor_crop_reset))
                                        }
                                        Button(
                                            onClick = {
                                                viewModel.setCropRect(draftCropRect, uiState.params.cropAspect, commitUndo = true)
                                                viewModel.setCropEditingMode(false)
                                                activeTool = EditorTool.ADJUST
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(stringResource(R.string.apply))
                                        }
                                    }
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
                                        AdjustSliderRow(
                                            label = stringResource(R.string.straighten),
                                            value = uiState.params.straightenDegrees,
                                            range = -45f..45f,
                                            onChange = { viewModel.setStraighten(it, commitUndo = false) },
                                            onChangeFinished = viewModel::commitPendingTransaction
                                        )
                                    }
                                }

                                EditorTool.ADJUST -> EditorAdjustPanel(uiState, viewModel)
                                EditorTool.FILTERS -> EditorFiltersPanel(uiState, viewModel)
                                EditorTool.EFFECTS -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        AdjustSliderRow(
                                            stringResource(R.string.vignette),
                                            uiState.params.vignetteAmount,
                                            0f..1f,
                                            { viewModel.setEffects(vignetteAmount = it, commitUndo = false) },
                                            viewModel::commitPendingTransaction
                                        )
                                        AdjustSliderRow(
                                            stringResource(R.string.sharpen),
                                            uiState.params.sharpenAmount,
                                            0f..1f,
                                            { viewModel.setEffects(sharpenAmount = it, commitUndo = false) },
                                            viewModel::commitPendingTransaction
                                        )
                                        AdjustSliderRow(
                                            stringResource(R.string.blur),
                                            uiState.params.blurRadius,
                                            0f..16f,
                                            { viewModel.setEffects(blurRadius = it, commitUndo = false) },
                                            viewModel::commitPendingTransaction
                                        )
                                        AdjustSliderRow(
                                            stringResource(R.string.pixelate),
                                            uiState.params.pixelateSize.toFloat(),
                                            0f..32f,
                                            { viewModel.setEffects(pixelateSize = it.toInt(), commitUndo = false) },
                                            viewModel::commitPendingTransaction
                                        )
                                    }
                                }

                                EditorTool.FRAME -> {
                                    val frameColors = listOf(
                                        Color.White,
                                        Color.Black,
                                        Color(0xFFF5EFE6),
                                        Color(0xFFDADCE0),
                                        Color(0xFF1E293B),
                                        Color(0xFF8C6D46)
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            ColorSwatchRow(frameColors, uiState.params.frameColorArgb) { argb ->
                                                viewModel.setFrame(frameColorArgb = argb)
                                            }
                                        }
                                    }
                                }

                                EditorTool.DRAW -> EditorDrawPanel(
                                    drawMode = drawMode,
                                    onDrawModeChange = { drawMode = it },
                                    drawColor = drawColor,
                                    onDrawColorChange = { drawColor = it },
                                    brushSize = brushSize,
                                    onBrushSizeChange = { brushSize = it },
                                    brushAlpha = brushAlpha,
                                    onBrushAlphaChange = { brushAlpha = it },
                                    strokeCount = uiState.params.strokes.size,
                                    onUndoStroke = viewModel::undoLastStroke,
                                    onClearStrokes = viewModel::clearStrokes
                                )

                                EditorTool.TEXT -> {
                                    val selectedOverlay = uiState.params.textOverlays.firstOrNull { it.id == selectedTextId }
                                        ?: uiState.params.textOverlays.lastOrNull()
                                    EditorTextPanel(
                                        textInput = textInput,
                                        onTextInputChange = { textInput = it },
                                        textColor = textColor,
                                        onTextColorChange = { textColor = it },
                                        textBgColor = textBgColor,
                                        onTextBgColorChange = { textBgColor = it },
                                        textSizeSp = textSizeSp,
                                        onTextSizeChange = { textSizeSp = it },
                                        isBold = textBold,
                                        onToggleBold = { textBold = !textBold },
                                        isItalic = textItalic,
                                        onToggleItalic = { textItalic = !textItalic },
                                        selectedOverlay = selectedOverlay,
                                        onAddText = {
                                            val newId = viewModel.addTextAnnotation(
                                                text = textInput,
                                                color = textColor,
                                                sizeSp = textSizeSp,
                                                backgroundArgb = textBgColor,
                                                isBold = textBold,
                                                isItalic = textItalic
                                            )
                                            if (newId != null) selectedTextId = newId
                                            textInput = ""
                                        },
                                        onDeleteSelected = {
                                            selectedOverlay?.let { viewModel.removeTextOverlay(it.id) }
                                            selectedTextId = null
                                        },
                                        onUpdateSelected = { transform ->
                                            selectedOverlay?.let {
                                                viewModel.updateTextOverlay(it.id, commitUndo = true, transform = transform)
                                            }
                                        }
                                    )
                                }

                                EditorTool.WATERMARK -> EditorWatermarkPanel(
                                    watermarkInput = watermarkInput,
                                    onWatermarkInputChange = { watermarkInput = it },
                                    params = uiState.params,
                                    viewModel = viewModel
                                )

                                EditorTool.RESIZE -> EditorResizePanel(
                                    uiState = uiState,
                                    currentWidth = currentPreview.width,
                                    currentHeight = currentPreview.height,
                                    widthInput = widthInput,
                                    onWidthInputChange = { widthInput = it },
                                    heightInput = heightInput,
                                    onHeightInputChange = { heightInput = it },
                                    viewModel = viewModel
                                )
                            }

                            Spacer(Modifier.height(8.dp))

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
                                    Triple(
                                        EditorTool.WATERMARK,
                                        Icons.AutoMirrored.Filled.BrandingWatermark,
                                        stringResource(R.string.watermark)
                                    )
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
private fun InteractiveCropOverlay(rect: CropRectNorm, onRectChange: (CropRectNorm) -> Unit) {
    var activeHandle by remember { mutableStateOf(CropDragHandle.NONE) }
    var liveRect by remember(rect) { mutableStateOf(rect) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { pos ->
                        if (size.width <= 0 || size.height <= 0) return@detectDragGestures
                        val nx = pos.x / size.width
                        val ny = pos.y / size.height
                        val tol = 0.09f
                        activeHandle = when {
                            hypot(nx - liveRect.left, ny - liveRect.top) < tol -> CropDragHandle.TOP_LEFT
                            hypot(nx - liveRect.right, ny - liveRect.top) < tol -> CropDragHandle.TOP_RIGHT
                            hypot(nx - liveRect.left, ny - liveRect.bottom) < tol -> CropDragHandle.BOTTOM_LEFT
                            hypot(nx - liveRect.right, ny - liveRect.bottom) < tol -> CropDragHandle.BOTTOM_RIGHT
                            nx in liveRect.left..liveRect.right && ny in liveRect.top..liveRect.bottom -> CropDragHandle.MOVE
                            else -> CropDragHandle.NONE
                        }
                    },
                    onDrag = { change, drag ->
                        if (size.width <= 0 || size.height <= 0 || activeHandle == CropDragHandle.NONE) return@detectDragGestures
                        change.consume()
                        val dx = drag.x / size.width
                        val dy = drag.y / size.height
                        val updated = when (activeHandle) {
                            CropDragHandle.TOP_LEFT -> liveRect.copy(
                                left = (liveRect.left + dx).coerceIn(0f, liveRect.right - CropRectNorm.MIN_SIZE),
                                top = (liveRect.top + dy).coerceIn(0f, liveRect.bottom - CropRectNorm.MIN_SIZE)
                            )
                            CropDragHandle.TOP_RIGHT -> liveRect.copy(
                                right = (liveRect.right + dx).coerceIn(liveRect.left + CropRectNorm.MIN_SIZE, 1f),
                                top = (liveRect.top + dy).coerceIn(0f, liveRect.bottom - CropRectNorm.MIN_SIZE)
                            )
                            CropDragHandle.BOTTOM_LEFT -> liveRect.copy(
                                left = (liveRect.left + dx).coerceIn(0f, liveRect.right - CropRectNorm.MIN_SIZE),
                                bottom = (liveRect.bottom + dy).coerceIn(liveRect.top + CropRectNorm.MIN_SIZE, 1f)
                            )
                            CropDragHandle.BOTTOM_RIGHT -> liveRect.copy(
                                right = (liveRect.right + dx).coerceIn(liveRect.left + CropRectNorm.MIN_SIZE, 1f),
                                bottom = (liveRect.bottom + dy).coerceIn(liveRect.top + CropRectNorm.MIN_SIZE, 1f)
                            )
                            CropDragHandle.MOVE -> {
                                val w = liveRect.width
                                val h = liveRect.height
                                val nl = (liveRect.left + dx).coerceIn(0f, 1f - w)
                                val nt = (liveRect.top + dy).coerceIn(0f, 1f - h)
                                CropRectNorm(nl, nt, nl + w, nt + h)
                            }
                            CropDragHandle.NONE -> liveRect
                        }
                        liveRect = updated
                        onRectChange(updated)
                    },
                    onDragEnd = { activeHandle = CropDragHandle.NONE },
                    onDragCancel = { activeHandle = CropDragHandle.NONE }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val l = liveRect.left * size.width
            val t = liveRect.top * size.height
            val r = liveRect.right * size.width
            val b = liveRect.bottom * size.height
            val mask = Color.Black.copy(alpha = 0.55f)
            drawRect(mask, Offset.Zero, Size(size.width, t))
            drawRect(mask, Offset(0f, b), Size(size.width, size.height - b))
            drawRect(mask, Offset(0f, t), Size(l, b - t))
            drawRect(mask, Offset(r, t), Size(size.width - r, b - t))

            // Rule-of-thirds grid
            val thirdW = (r - l) / 3f
            val thirdH = (b - t) / 3f
            val gridColor = Color.White.copy(alpha = 0.45f)
            drawLine(gridColor, Offset(l + thirdW, t), Offset(l + thirdW, b), strokeWidth = 1.2f)
            drawLine(gridColor, Offset(l + thirdW * 2f, t), Offset(l + thirdW * 2f, b), strokeWidth = 1.2f)
            drawLine(gridColor, Offset(l, t + thirdH), Offset(r, t + thirdH), strokeWidth = 1.2f)
            drawLine(gridColor, Offset(l, t + thirdH * 2f), Offset(r, t + thirdH * 2f), strokeWidth = 1.2f)

            drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(width = 2.5f))
            listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)).forEach { corner ->
                drawCircle(Color.White, radius = 10f, center = corner)
            }
        }
    }
}

@Composable
private fun LiveStrokePreviewCanvas(points: List<Offset>, mode: DrawToolMode, color: Color, brushSize: Float, brushAlpha: Float) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val strokeW = brushSize * (w / 400f)
        val previewColor = when (mode) {
            DrawToolMode.ERASER -> Color.White.copy(alpha = 0.65f)
            DrawToolMode.HIGHLIGHTER -> color.copy(alpha = (brushAlpha * 0.42f).coerceAtLeast(0.15f))
            DrawToolMode.PIXELATE_RECT, DrawToolMode.BLUR_RECT -> Color.White.copy(alpha = 0.85f)
            else -> color.copy(alpha = brushAlpha)
        }
        val p0 = Offset(points.first().x * w, points.first().y * h)
        val p1 = Offset(points.last().x * w, points.last().y * h)
        when (mode) {
            DrawToolMode.PEN, DrawToolMode.HIGHLIGHTER, DrawToolMode.ERASER -> {
                val path = Path()
                points.forEachIndexed { idx, pt ->
                    val px = pt.x * w
                    val py = pt.y * h
                    if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                drawPath(
                    path = path,
                    color = previewColor,
                    style = Stroke(
                        width = if (mode == DrawToolMode.HIGHLIGHTER) strokeW * 1.9f else strokeW,
                        cap = if (mode == DrawToolMode.HIGHLIGHTER) StrokeCap.Square else StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
            DrawToolMode.LINE -> drawLine(previewColor, p0, p1, strokeWidth = strokeW)
            DrawToolMode.ARROW -> {
                drawLine(previewColor, p0, p1, strokeWidth = strokeW)
                val angle = atan2((p1.y - p0.y).toDouble(), (p1.x - p0.x).toDouble())
                val len = max(18f, strokeW * 3.8f)
                drawLine(
                    previewColor,
                    p1,
                    Offset(p1.x - (len * cos(angle - PI / 6)).toFloat(), p1.y - (len * sin(angle - PI / 6)).toFloat()),
                    strokeWidth = strokeW
                )
                drawLine(
                    previewColor,
                    p1,
                    Offset(p1.x - (len * cos(angle + PI / 6)).toFloat(), p1.y - (len * sin(angle + PI / 6)).toFloat()),
                    strokeWidth = strokeW
                )
            }
            DrawToolMode.RECT, DrawToolMode.PIXELATE_RECT, DrawToolMode.BLUR_RECT -> {
                drawRect(
                    previewColor,
                    Offset(min(p0.x, p1.x), min(p0.y, p1.y)),
                    Size(max(p0.x, p1.x) - min(p0.x, p1.x), max(p0.y, p1.y) - min(p0.y, p1.y)),
                    style = Stroke(width = strokeW)
                )
            }
            DrawToolMode.BLACKOUT -> {
                drawRect(
                    color,
                    Offset(min(p0.x, p1.x), min(p0.y, p1.y)),
                    Size(max(p0.x, p1.x) - min(p0.x, p1.x), max(p0.y, p1.y) - min(p0.y, p1.y))
                )
            }
            DrawToolMode.CIRCLE -> {
                drawOval(
                    previewColor,
                    Offset(min(p0.x, p1.x), min(p0.y, p1.y)),
                    Size(max(p0.x, p1.x) - min(p0.x, p1.x), max(p0.y, p1.y) - min(p0.y, p1.y)),
                    style = Stroke(width = strokeW)
                )
            }
        }
    }
}
