package com.example.ui.components

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.ViewDay
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Scale
import com.example.model.ImportedImage
import com.example.model.PageNumberConfig
import com.example.ui.theme.CharcoalDeep
import com.example.ui.theme.CharcoalOutline
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.ErrorCoral
import com.example.ui.theme.VioletPrimary
import java.io.File
import java.util.Locale

@Composable
fun FullScreenImageViewerDialog(
    images: List<ImportedImage>,
    initialIndex: Int,
    pageNumberConfig: PageNumberConfig,
    onRotateImage: (String) -> Unit,
    onRemoveImage: (String) -> Unit,
    onDismiss: () -> Unit,
    onCropImage: ((ImportedImage) -> Unit)? = null
) {
    if (images.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    val safeInitial = initialIndex.coerceIn(0, images.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { images.size })
    val currentIndex = pagerState.currentPage.coerceIn(0, images.lastIndex)
    val currentImage = images[currentIndex]
    val dims = currentImage.effectiveDimensions
    val isTallStrip = dims.second > dims.first * 2.2f

    var webtoonScrollMode by remember(currentImage.id) { mutableStateOf(isTallStrip) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(pagerState.currentPage, webtoonScrollMode) {
        zoomScale = 1f
        panOffset = Offset.Zero
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(CharcoalDeep)
                .safeDrawingPadding()
                .testTag("full_image_viewer_dialog")
        ) {
            // Top Info & Close Bar
            Surface(
                color = CharcoalSurface,
                border = BorderStroke(1.dp, CharcoalOutline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("viewer_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close image viewer",
                            tint = Color.White
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StatusPill(
                                text = pageNumberConfig.formatLabel(currentIndex),
                                containerColor = VioletPrimary.copy(alpha = 0.22f),
                                contentColor = VioletPrimary
                            )
                            Text(
                                text = "${currentIndex + 1} / ${images.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = currentImage.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("viewer_image_name")
                        )
                        Text(
                            text = "${dims.first}×${dims.second}px • ${currentImage.formatLabel} • ${formatFileSize(currentImage.effectiveFileSizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Full-Resolution Swipeable Image Canvas
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = webtoonScrollMode || zoomScale <= 1.05f,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { pageIdx ->
                val img = images[pageIdx]
                val imgDims = img.effectiveDimensions
                val maxSide = maxOf(imgDims.first, imgDims.second).coerceAtLeast(1)
                val decodeScale = if (maxSide > 4096) 4096f / maxSide else 1f
                val targetW = (imgDims.first * decodeScale).toInt().coerceAtLeast(1)
                val targetH = (imgDims.second * decodeScale).toInt().coerceAtLeast(1)
                val context = LocalContext.current
                val modelData: Any = img.croppedCachePath?.takeIf { img.hasCrop }?.let { File(it) }?.takeIf { it.exists() }
                    ?: img.cachedPath?.let { File(it) }?.takeIf { it.exists() }
                    ?: Uri.parse(img.uriString)
                val cacheKey = "${img.id}_${img.cropRevision}_${if (img.hasCrop) "crop" else "orig"}_${targetW}x$targetH"

                if (webtoonScrollMode && pageIdx == currentIndex) {
                    val scrollState = rememberScrollState()
                    val ratio = (imgDims.first.toFloat() / imgDims.second.toFloat().coerceAtLeast(1f))
                        .coerceIn(0.05f, 4f)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(modelData)
                                .memoryCacheKey(cacheKey)
                                .diskCacheKey(cacheKey)
                                .size(targetW, targetH)
                                .scale(Scale.FIT)
                                .crossfade(120)
                                .build(),
                            contentDescription = img.displayName,
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(ratio)
                                .graphicsLayer {
                                    rotationZ = img.effectiveManualRotationDegrees.toFloat()
                                }
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(pageIdx) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (zoomScale > 1.2f) {
                                            zoomScale = 1f
                                            panOffset = Offset.Zero
                                        } else {
                                            zoomScale = 2.5f
                                        }
                                    }
                                )
                            }
                            .pointerInput(pageIdx, zoomScale) {
                                if (zoomScale > 1.05f) {
                                    detectTransformGestures { _, pan, zoom, _ ->
                                        val nextZoom = (zoomScale * zoom).coerceIn(1f, 5f)
                                        zoomScale = nextZoom
                                        panOffset = if (nextZoom <= 1.02f) Offset.Zero else panOffset + pan
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(modelData)
                                .memoryCacheKey(cacheKey)
                                .diskCacheKey(cacheKey)
                                .size(targetW, targetH)
                                .scale(Scale.FIT)
                                .crossfade(120)
                                .build(),
                            contentDescription = img.displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp)
                                .graphicsLayer {
                                    scaleX = if (pageIdx == currentIndex) zoomScale else 1f
                                    scaleY = if (pageIdx == currentIndex) zoomScale else 1f
                                    translationX = if (pageIdx == currentIndex) panOffset.x else 0f
                                    translationY = if (pageIdx == currentIndex) panOffset.y else 0f
                                    rotationZ = img.effectiveManualRotationDegrees.toFloat()
                                }
                        )

                        if (pageIdx == currentIndex && zoomScale > 1.05f) {
                            Surface(
                                color = CharcoalSurface.copy(alpha = 0.88f),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = String.format(Locale.US, "%.1fx • Double-tap reset", zoomScale),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = VioletPrimary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Action Toolbar
            Surface(
                color = CharcoalSurface,
                border = BorderStroke(1.dp, CharcoalOutline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Toggle Webtoon Scroll vs Fit Page
                    Surface(
                        onClick = { webtoonScrollMode = !webtoonScrollMode },
                        shape = RoundedCornerShape(12.dp),
                        color = VioletPrimary.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, VioletPrimary.copy(alpha = 0.5f)),
                        modifier = Modifier.testTag("viewer_mode_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (webtoonScrollMode) Icons.Default.FitScreen else Icons.Default.ViewDay,
                                contentDescription = if (webtoonScrollMode) "Switch to fit page" else "Switch to webtoon scroll",
                                tint = VioletPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (webtoonScrollMode) "Fit View" else "Scroll Strip",
                                style = MaterialTheme.typography.labelLarge,
                                color = VioletPrimary
                            )
                        }
                    }

                    if (!webtoonScrollMode) {
                        IconButton(
                            onClick = {
                                zoomScale = (zoomScale - 0.5f).coerceIn(1f, 5f)
                                if (zoomScale <= 1.02f) panOffset = Offset.Zero
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Default.ZoomOut, contentDescription = "Zoom out")
                        }
                        IconButton(
                            onClick = { zoomScale = (zoomScale + 0.5f).coerceIn(1f, 5f) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Default.ZoomIn, contentDescription = "Zoom in")
                        }
                    }

                    if (onCropImage != null) {
                        IconButton(
                            onClick = { onCropImage(currentImage) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("viewer_crop_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Crop,
                                contentDescription = "Crop image",
                                tint = VioletPrimary
                            )
                        }
                    }

                    IconButton(
                        onClick = { onRotateImage(currentImage.id) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("viewer_rotate_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.RotateRight,
                            contentDescription = "Rotate 90 degrees"
                        )
                    }

                    IconButton(
                        onClick = {
                            val wasLast = images.size <= 1
                            onRemoveImage(currentImage.id)
                            if (wasLast) onDismiss()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("viewer_delete_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Remove image",
                            tint = ErrorCoral
                        )
                    }
                }
            }
        }
    }
}
