package com.nizhal.gallery.feature.viewer

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.util.Rational
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.nizhal.gallery.core.media.model.MediaItem
import com.nizhal.gallery.core.ui.LocalIsInPictureInPictureMode
import com.nizhal.gallery.core.ui.LocalRequestPip
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.components.EmptyState
import com.nizhal.gallery.core.ui.components.LoadingState
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@Composable
fun MediaViewerScreen(
    mediaId: Long,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onInfo: (Long) -> Unit,
    onManageOcrLanguages: () -> Unit = {},
    viewModel: MediaViewerViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val extended = LocalNizhalColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    var chromeVisible by remember { mutableStateOf(true) }
    var isCurrentZoomed by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showWallpaperDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    val deleteConfirmLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onSystemConfirmResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(mediaId) {
        viewModel.setInitialMediaId(mediaId)
    }

    // Immersive system bar control (only alter system bars when hiding chrome to avoid transition jank on back swipe)
    DisposableEffect(chromeVisible) {
        val activity = view.context as? Activity
        val insetsController = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        if (!chromeVisible && insetsController != null) {
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        } else if (chromeVisible && insetsController != null) {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (!chromeVisible) {
                insetsController?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    if (uiState.isLoading) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            LoadingState()
        }
        return
    }
    if (uiState.items.isEmpty()) {
        EmptyState(
            title = stringResource(R.string.no_media_title),
            subtitle = stringResource(R.string.no_media_subtitle),
            actionLabel = stringResource(R.string.back),
            onAction = onBack
        )
        return
    }

    val pagerState = rememberPagerState(
        initialPage = uiState.initialIndex.coerceIn(0, uiState.items.lastIndex),
        pageCount = { uiState.items.size }
    )
    val currentItem = uiState.items.getOrNull(pagerState.currentPage) ?: uiState.items.first()

    LaunchedEffect(pagerState.currentPage, uiState.items) {
        isCurrentZoomed = false
        val item = uiState.items.getOrNull(pagerState.currentPage)
        if (item != null) {
            if (item.isImage) chromeVisible = true
            viewModel.onPageSettled(item)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collectLatest { event ->
            when (event) {
                is ViewerEvent.LaunchIntentSender -> deleteConfirmLauncher.launch(
                    IntentSenderRequest.Builder(event.intentSender).build()
                )
                is ViewerEvent.ShareUri -> {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = event.mimeType
                        putExtra(Intent.EXTRA_STREAM, event.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, null))
                }
                is ViewerEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message.asString(context))
                ViewerEvent.AdvanceSlideshow -> {
                    val nextPage = pagerState.currentPage + 1
                    if (nextPage < uiState.items.size) {
                        pagerState.animateScrollToPage(nextPage)
                    } else if (uiState.preferences.slideshowLoop && uiState.items.isNotEmpty()) {
                        pagerState.animateScrollToPage(0)
                    }
                }
                ViewerEvent.CloseViewer -> onBack()
            }
        }
    }

    if (showDeleteConfirm) {
        com.nizhal.gallery.core.ui.components.DeleteChoiceDialog(
            itemCount = 1,
            onMoveToRecycleBin = {
                showDeleteConfirm = false
                viewModel.deleteItem(currentItem, moveToTrash = true)
            },
            onDeletePermanently = {
                showDeleteConfirm = false
                viewModel.deleteItem(currentItem, moveToTrash = false)
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }

    if (showRenameDialog) {
        com.nizhal.gallery.core.ui.components.RenameMediaDialog(
            initialName = currentItem.name,
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            onConfirm = { newName ->
                showRenameDialog = false
                viewModel.renameItem(currentItem, newName)
            },
            onDismiss = { showRenameDialog = false }
        )
    }

    if (showWallpaperDialog) {
        AlertDialog(
            onDismissRequest = { showWallpaperDialog = false },
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.set_as_wallpaper)) },
            text = {
                Column {
                    TextButton(
                        onClick = {
                            showWallpaperDialog = false
                            viewModel.setWallpaper(currentItem, WallpaperTarget.HOME)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.wallpaper_home)) }
                    TextButton(
                        onClick = {
                            showWallpaperDialog = false
                            viewModel.setWallpaper(currentItem, WallpaperTarget.LOCK)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.wallpaper_lock)) }
                    TextButton(
                        onClick = {
                            showWallpaperDialog = false
                            viewModel.setWallpaper(currentItem, WallpaperTarget.BOTH)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.wallpaper_both)) }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWallpaperDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    val ocrDialogState = uiState.ocrState
    if (ocrDialogState !is OcrDialogState.Hidden) {
        val clipboardScope = rememberCoroutineScope()
        val copiedMessage = stringResource(R.string.text_copied_to_clipboard)
        val extractedClipLabel = stringResource(R.string.extracted_text_title)
        AlertDialog(
            onDismissRequest = viewModel::dismissOcrDialog,
            containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.extracted_text_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        FilterChip(
                            selected = uiState.activeOcrLanguageCode == null,
                            onClick = {
                                if (uiState.activeOcrLanguageCode != null || ocrDialogState !is OcrDialogState.Processing) {
                                    viewModel.extractTextWithLanguageCode(currentItem, null)
                                }
                            },
                            label = { Text(stringResource(R.string.ocr_lang_auto_selected)) }
                        )
                        uiState.installedOcrLanguages.forEach { pack ->
                            val isSelected = uiState.activeOcrLanguageCode == pack.code
                            val chipLabel = if (pack.nativeName == pack.englishName) {
                                pack.englishName
                            } else {
                                "${pack.nativeName} (${pack.englishName})"
                            }
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    if (!isSelected || ocrDialogState !is OcrDialogState.Processing) {
                                        viewModel.extractTextWithLanguageCode(currentItem, pack.code)
                                    }
                                },
                                label = { Text(chipLabel) }
                            )
                        }
                    }

                    if (uiState.pendingTamilOcrDownload) {
                        Text(
                            text = stringResource(R.string.ocr_tamil_migration_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    when (ocrDialogState) {
                        is OcrDialogState.Processing -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp))
                                Text(stringResource(R.string.extracting_text))
                            }
                        }
                        is OcrDialogState.Failure -> {
                            Text(
                                text = ocrDialogState.message.asString(context),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        is OcrDialogState.Success -> {
                            if (ocrDialogState.text.isBlank()) {
                                Text(
                                    text = stringResource(R.string.no_text_detected),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                var textFieldValue by remember(ocrDialogState.text) {
                                    mutableStateOf(TextFieldValue(text = ocrDialogState.text))
                                }
                                OutlinedTextField(
                                    value = textFieldValue,
                                    onValueChange = { updated ->
                                        textFieldValue = TextFieldValue(
                                            text = ocrDialogState.text,
                                            selection = updated.selection,
                                            composition = updated.composition
                                        )
                                    },
                                    readOnly = true,
                                    maxLines = 12,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 260.dp)
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    TextButton(
                                        onClick = {
                                            textFieldValue = TextFieldValue(
                                                text = ocrDialogState.text,
                                                selection = TextRange(0, ocrDialogState.text.length)
                                            )
                                        }
                                    ) {
                                        Text(stringResource(R.string.select_all))
                                    }
                                    TextButton(
                                        onClick = {
                                            val cm = context.getSystemService(ClipboardManager::class.java)
                                            cm?.setPrimaryClip(
                                                ClipData.newPlainText(extractedClipLabel, ocrDialogState.text)
                                            )
                                            clipboardScope.launch {
                                                snackbarHostState.showSnackbar(copiedMessage)
                                            }
                                        }
                                    ) {
                                        Text(stringResource(R.string.copy_all))
                                    }
                                    TextButton(
                                        onClick = {
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, ocrDialogState.text)
                                            }
                                            context.startActivity(Intent.createChooser(shareIntent, null))
                                        }
                                    ) {
                                        Text(stringResource(R.string.share))
                                    }
                                }
                            }
                        }
                        OcrDialogState.Hidden -> Unit
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissOcrDialog) {
                    Text(stringResource(R.string.close))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        viewModel.dismissOcrDialog()
                        onManageOcrLanguages()
                    }
                ) {
                    Text(stringResource(R.string.ocr_manage_languages))
                }
            }
        )
    }

    fun openWithExternal(item: MediaItem) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(item.uri, item.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val isInPipMode = LocalIsInPictureInPictureMode.current
    val requestHostPip = LocalRequestPip.current

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = {
            if (!isInPipMode) {
                SnackbarHost(snackbarHostState)
            }
        }
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !isInPipMode && uiState.preferences.swipeToNavigate && !isCurrentZoomed,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val item = uiState.items[page]
                val isActive = page == pagerState.currentPage
                if (item.isVideo) {
                    val persistedPos = viewModel.getPlaybackPosition(item.id)
                    VideoPlayerView(
                        uri = item.uri,
                        mediaId = item.id,
                        isActivePage = isActive,
                        startMuted = uiState.preferences.startVideoMuted,
                        resumePositionMs = if (uiState.preferences.resumeVideoPosition) {
                            persistedPos
                        } else {
                            0L
                        },
                        onSavePosition = { pos -> viewModel.savePlaybackPosition(item.id, pos) },
                        reduceAnimations = uiState.preferences.reduceAnimations,
                        onOpenExternal = { openWithExternal(item) },
                        controlsVisible = !isInPipMode && chromeVisible,
                        onToggleControls = {
                            if (!isInPipMode && uiState.preferences.immersiveViewerOnTap) {
                                chromeVisible = !chromeVisible
                            }
                        },
                        onRequestPip = {
                            if (requestHostPip != null) {
                                requestHostPip()
                            } else {
                                val activity = context as? Activity
                                if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    val params = PictureInPictureParams.Builder()
                                        .setAspectRatio(Rational(16, 9))
                                        .setActions(emptyList())
                                        .build()
                                    activity.enterPictureInPictureMode(params)
                                }
                            }
                        },
                        enableAutoPip = true,
                        bottomOverlayPadding = if (isLandscape) 10.dp else 16.dp,
                        onAutoHideControls = {
                            if (!showMoreMenu) chromeVisible = false
                        }
                    )
                } else {
                    ZoomableImagePage(
                        item = item,
                        rotationDegrees = if (isActive) uiState.currentRotationDegrees else 0,
                        doubleTapZoomEnabled = uiState.preferences.doubleTapToZoom,
                        onZoomChanged = { zoomed -> if (isActive) isCurrentZoomed = zoomed },
                        onSingleTap = {
                            if (uiState.preferences.immersiveViewerOnTap) chromeVisible = !chromeVisible
                        }
                    )
                }
            }

            // Top Chrome Bar (hidden automatically during Picture-in-Picture)
            AnimatedVisibility(
                visible = !isInPipMode && chromeVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                val safeTopInsets = WindowInsets.statusBars
                    .union(WindowInsets.displayCutout)
                    .union(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                            )
                        )
                        .windowInsetsPadding(safeTopInsets)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                                tint = Color.White
                            )
                        }
                        Text(
                            text = currentItem.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (currentItem.isImage) {
                            IconButton(onClick = { viewModel.extractTextFromImage(currentItem) }) {
                                Icon(
                                    imageVector = Icons.Filled.TextFields,
                                    contentDescription = stringResource(R.string.extract_text),
                                    tint = Color.White
                                )
                            }
                            IconButton(onClick = viewModel::toggleSlideshow) {
                                Icon(
                                    imageVector = if (uiState.isSlideshowPlaying) Icons.Filled.Stop else Icons.Filled.Slideshow,
                                    contentDescription = stringResource(
                                        if (uiState.isSlideshowPlaying) R.string.stop_slideshow else R.string.slideshow
                                    ),
                                    tint = Color.White
                                )
                            }
                        }
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(
                                    imageVector = Icons.Filled.MoreVert,
                                    contentDescription = stringResource(R.string.cd_more),
                                    tint = Color.White
                                )
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
                                containerColor = if (extended.isAmoled) extended.cardSurface else MaterialTheme.colorScheme.surfaceContainer
                            ) {
                                if (currentItem.isImage) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.extract_text)) },
                                        onClick = {
                                            showMoreMenu = false
                                            viewModel.extractTextFromImage(currentItem)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.rotate_right)) },
                                        onClick = {
                                            showMoreMenu = false
                                            viewModel.rotatePreview90()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.set_as_wallpaper)) },
                                        onClick = {
                                            showMoreMenu = false
                                            showWallpaperDialog = true
                                        }
                                    )
                                } else {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(
                                                    if (currentItem.isFavorite) R.string.unfavorite else R.string.favorite
                                                )
                                            )
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            viewModel.toggleFavorite(currentItem)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.share)) },
                                        onClick = {
                                            showMoreMenu = false
                                            viewModel.shareItem(currentItem)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.info)) },
                                        onClick = {
                                            showMoreMenu = false
                                            onInfo(currentItem.id)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.rename)) },
                                    onClick = {
                                        showMoreMenu = false
                                        showRenameDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.open_with)) },
                                    onClick = {
                                        showMoreMenu = false
                                        openWithExternal(currentItem)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.move_to_vault)) },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.moveToVault(currentItem)
                                    }
                                )
                                if (!currentItem.isImage) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.delete)) },
                                        onClick = {
                                            showMoreMenu = false
                                            showDeleteConfirm = true
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Action Bar (images only; hidden during video playback and Picture-in-Picture)
            AnimatedVisibility(
                visible = !isInPipMode && chromeVisible && currentItem.isImage,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(vertical = if (isLandscape && currentItem.isVideo) 2.dp else 8.dp)
                    ) {
                        IconButton(onClick = { viewModel.shareItem(currentItem) }) {
                            Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.share), tint = Color.White)
                        }
                        if (currentItem.isImage) {
                            IconButton(onClick = { onEdit(currentItem.uri.toString()) }) {
                                Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.edit), tint = Color.White)
                            }
                        } else {
                            IconButton(onClick = { viewModel.rotatePreview90() }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.RotateRight,
                                    contentDescription = stringResource(R.string.rotate_right),
                                    tint = Color.White
                                )
                            }
                        }
                        IconButton(onClick = { viewModel.toggleFavorite(currentItem) }) {
                            Icon(
                                imageVector = if (currentItem.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                contentDescription = stringResource(
                                    if (currentItem.isFavorite) R.string.unfavorite else R.string.favorite
                                ),
                                tint = if (currentItem.isFavorite) Color(0xFFFF5A79) else Color.White
                            )
                        }
                        IconButton(onClick = { onInfo(currentItem.id) }) {
                            Icon(Icons.Filled.Info, contentDescription = stringResource(R.string.info), tint = Color.White)
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete), tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImagePage(
    item: MediaItem,
    rotationDegrees: Int,
    doubleTapZoomEnabled: Boolean,
    onZoomChanged: (Boolean) -> Unit,
    onSingleTap: () -> Unit
) {
    val context = LocalContext.current
    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(scale) {
        onZoomChanged(scale > 1.05f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(item.id, doubleTapZoomEnabled) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        if (doubleTapZoomEnabled) {
                            if (scale > 1.05f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                            }
                        }
                    }
                )
            }
            .pointerInput(item.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        if (pressedCount > 1 || zoomChange != 1f) {
                            val newScale = (scale * zoomChange).coerceIn(1f, 5f)
                            scale = newScale
                            offset = if (newScale > 1.05f) {
                                Offset(
                                    x = (offset.x + panChange.x).coerceIn(-800f * newScale, 800f * newScale),
                                    y = (offset.y + panChange.y).coerceIn(-800f * newScale, 800f * newScale)
                                )
                            } else {
                                Offset.Zero
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else if (scale > 1.05f && panChange != Offset.Zero) {
                            offset = Offset(
                                x = (offset.x + panChange.x).coerceIn(-800f * scale, 800f * scale),
                                y = (offset.y + panChange.y).coerceIn(-800f * scale, 800f * scale)
                            )
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(item.uri)
                .crossfade(false)
                .build(),
            contentDescription = item.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y,
                    rotationZ = rotationDegrees.toFloat()
                )
        )
    }
}
