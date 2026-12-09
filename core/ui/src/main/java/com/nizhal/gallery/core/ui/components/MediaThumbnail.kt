package com.nizhal.gallery.core.ui.components

import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.nizhal.gallery.core.common.formatDuration
import com.nizhal.gallery.core.ui.R
import com.nizhal.gallery.core.ui.theme.LocalNizhalColors
import com.nizhal.gallery.core.ui.theme.NizhalShapeTokens

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaThumbnail(
    uri: Uri,
    contentDescription: String,
    isVideo: Boolean,
    durationMs: Long,
    isFavorite: Boolean,
    isPinned: Boolean = false,
    isSelected: Boolean,
    inSelectionMode: Boolean,
    showOverlayInfo: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    decodeSizePx: Int = 384
) {
    val context = LocalContext.current
    val extended = LocalNizhalColors.current
    val innerPadding by animateDpAsState(
        targetValue = if (isSelected) 6.dp else 0.dp,
        label = "thumbPadding"
    )
    val cornerRadius by animateDpAsState(
        targetValue = if (isSelected) 14.dp else 6.dp,
        label = "thumbRadius"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
        label = "thumbBorder"
    )

    val selectedState = stringResource(R.string.state_selected)
    val notSelectedState = stringResource(R.string.state_not_selected)
    val clickActionLabel = stringResource(
        if (inSelectionMode) R.string.cd_toggle_selection else R.string.cd_open_media
    )
    val selectActionLabel = stringResource(R.string.cd_select_item)
    var thumbnailFailed by remember(uri) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(NizhalShapeTokens.Thumbnail)
            .background(extended.cardSurface)
            .semantics(mergeDescendants = true) {
                if (inSelectionMode || isSelected) {
                    stateDescription = if (isSelected) selectedState else notSelectedState
                }
            }
            .combinedClickable(
                onClickLabel = clickActionLabel,
                onLongClickLabel = selectActionLabel,
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(uri)
                .size(decodeSizePx)
                .apply {
                    if (isVideo) {
                        decoderFactory { result, options, _ ->
                            VideoFrameDecoder(result.source, options)
                        }
                    }
                }
                .crossfade(!extended.reduceAnimations)
                .build(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            onError = { thumbnailFailed = true },
            onSuccess = { thumbnailFailed = false },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .clip(RoundedCornerShape(cornerRadius))
                .then(
                    if (isSelected) {
                        Modifier.border(2.dp, borderColor, RoundedCornerShape(cornerRadius))
                    } else {
                        Modifier
                    }
                )
        )

        if (thumbnailFailed && isVideo) {
            Icon(
                imageVector = Icons.Filled.Movie,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(32.dp)
            )
        }

        if (isVideo && showOverlayInfo) {
            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.cd_video_badge),
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                    if (durationMs > 0L) {
                        Text(
                            text = durationMs.formatDuration(),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
        }

        if (showOverlayInfo && (isFavorite || isPinned) && !inSelectionMode) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isPinned) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PushPin,
                            contentDescription = stringResource(R.string.cd_pinned_badge),
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
                if (isFavorite) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = stringResource(R.string.cd_favorite_badge),
                            tint = Color(0xFFFF5A79),
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
        }

        if (inSelectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) {
                            MaterialTheme.colorScheme.surface
                        } else {
                            Color.Black.copy(alpha = 0.35f)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = if (isSelected) stringResource(R.string.cd_selected) else null,
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
