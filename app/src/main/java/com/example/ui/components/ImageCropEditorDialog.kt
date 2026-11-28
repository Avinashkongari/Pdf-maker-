package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.engine.ImageCropProcessor
import com.example.model.ImportedImage
import com.example.model.NormalizedCropRect
import com.example.ui.theme.CharcoalDeep
import com.example.ui.theme.CharcoalOutline
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CharcoalSurfaceHigh
import com.example.ui.theme.TealTertiary
import com.example.ui.theme.VioletPrimary
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private enum class CropDragHandle {
    NONE,
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    LEFT,
    RIGHT,
    TOP,
    BOTTOM,
    MOVE
}

@Composable
fun ImageCropEditorDialog(
    image: ImportedImage,
    onApply: (cropRect: NormalizedCropRect, manualRotationDegrees: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current

    var pendingRotation by remember(image.id) { mutableIntStateOf(image.manualRotationDegrees) }
    var cropRect by remember(image.id) {
        mutableStateOf(image.cropRect?.sanitized() ?: NormalizedCropRect())
    }
    var loadedBitmap by remember(image.id) { mutableStateOf<Bitmap?>(null) }
    var imageBitmap by remember(image.id) { mutableStateOf<ImageBitmap?>(null) }
    var isLoading by remember(image.id) { mutableStateOf(true) }
    var isApplying by remember(image.id) { mutableStateOf(false) }

    LaunchedEffect(image.id, pendingRotation) {
        isLoading = true
        val prev = loadedBitmap
        val next = ImageCropProcessor.loadOrientedPreviewBitmap(
            context = context,
            image = image,
            manualRotationDegrees = pendingRotation,
            maxSidePx = 1600
        )
        loadedBitmap = next
        imageBitmap = next?.asImageBitmap()
        if (prev != null && prev !== next && !prev.isRecycled) {
            prev.recycle()
        }
        isLoading = false
    }

    DisposableEffect(image.id) {
        onDispose {
            loadedBitmap?.let { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
            loadedBitmap = null
            imageBitmap = null
        }
    }

    // Compute exact full-resolution dimensions for the current pending rotation & crop selection
    val orientedOrigDims = remember(image, pendingRotation) {
        val exifSwaps = image.exifOrientation in listOf(5, 6, 7, 8)
        val manualSwaps = (pendingRotation % 180) != 0
        if (exifSwaps xor manualSwaps) {
            image.heightPx to image.widthPx
        } else {
            image.widthPx to image.heightPx
        }
    }
    val outCropWidthPx = (orientedOrigDims.first * cropRect.widthFraction).roundToInt().coerceAtLeast(1)
    val outCropHeightPx = (orientedOrigDims.second * cropRect.heightFraction).roundToInt().coerceAtLeast(1)
    val areaPercent = ((cropRect.widthFraction * cropRect.heightFraction) * 100f).roundToInt().coerceIn(1, 100)

    Dialog(
        onDismissRequest = { if (!isApplying) onDismiss() },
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
                .testTag("image_crop_editor_dialog")
        ) {
            // Top Bar
            Surface(
                color = CharcoalSurface,
                border = BorderStroke(1.dp, CharcoalOutline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = { if (!isApplying) onDismiss() },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("crop_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel crop",
                            tint = Color.White
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Crop,
                                contentDescription = null,
                                tint = VioletPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Crop Editor",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Text(
                            text = "${image.displayName} • ${outCropWidthPx}×${outCropHeightPx}px",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("crop_dimensions_label")
                        )
                    }

                    Button(
                        onClick = {
                            if (!isApplying) {
                                isApplying = true
                                onApply(cropRect.sanitized(), pendingRotation)
                            }
                        },
                        enabled = !isApplying,
                        colors = ButtonDefaults.buttonColors(containerColor = VioletPrimary),
                        modifier = Modifier.testTag("crop_apply_button")
                    ) {
                        if (isApplying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Apply")
                    }
                }
            }

            // Interactive Free-Form Crop Canvas
            var canvasSize by remember { mutableStateOf(IntSize.Zero) }
            var activeHandle by remember { mutableStateOf(CropDragHandle.NONE) }
            val handleHitRadiusPx = with(density) { 30.dp.toPx() }
            val minCropFraction = NormalizedCropRect.MIN_FRACTION

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(12.dp)
                    .onSizeChanged { canvasSize = it }
                    .testTag("crop_editor_canvas"),
                contentAlignment = Alignment.Center
            ) {
                val bmp = imageBitmap
                if (isLoading || bmp == null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(color = VioletPrimary)
                        Text(
                            text = "Loading original image...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    val imgBounds = remember(canvasSize, bmp.width, bmp.height) {
                        computeFittedImageRect(
                            containerW = canvasSize.width.toFloat(),
                            containerH = canvasSize.height.toFloat(),
                            imageW = bmp.width.toFloat(),
                            imageH = bmp.height.toFloat(),
                            paddingPx = with(density) { 14.dp.toPx() }
                        )
                    }

                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(imgBounds) {
                                detectDragGestures(
                                    onDragStart = { startPos ->
                                        activeHandle = detectCropHandle(
                                            point = startPos,
                                            imageRect = imgBounds,
                                            crop = cropRect,
                                            hitRadiusPx = handleHitRadiusPx
                                        )
                                    },
                                    onDragEnd = { activeHandle = CropDragHandle.NONE },
                                    onDragCancel = { activeHandle = CropDragHandle.NONE },
                                    onDrag = { change, dragAmount ->
                                        if (activeHandle == CropDragHandle.NONE || imgBounds.width <= 1f || imgBounds.height <= 1f) {
                                            return@detectDragGestures
                                        }
                                        change.consume()
                                        val dx = dragAmount.x / imgBounds.width
                                        val dy = dragAmount.y / imgBounds.height
                                        cropRect = applyDragToCropRect(
                                            current = cropRect,
                                            handle = activeHandle,
                                            dx = dx,
                                            dy = dy,
                                            minFraction = minCropFraction
                                        )
                                    }
                                )
                            }
                    ) {
                        if (imgBounds.width <= 1f || imgBounds.height <= 1f) return@Canvas

                        // 1. Draw full original oriented image
                        drawImage(
                            image = bmp,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(bmp.width, bmp.height),
                            dstOffset = IntOffset(imgBounds.left.roundToInt(), imgBounds.top.roundToInt()),
                            dstSize = IntSize(imgBounds.width.roundToInt(), imgBounds.height.roundToInt())
                        )

                        val cropLeft = imgBounds.left + cropRect.left * imgBounds.width
                        val cropTop = imgBounds.top + cropRect.top * imgBounds.height
                        val cropRight = imgBounds.left + cropRect.right * imgBounds.width
                        val cropBottom = imgBounds.top + cropRect.bottom * imgBounds.height
                        val cropW = (cropRight - cropLeft).coerceAtLeast(1f)
                        val cropH = (cropBottom - cropTop).coerceAtLeast(1f)

                        // 2. Dimmed scrim outside the active crop area
                        val scrimColor = Color.Black.copy(alpha = 0.62f)
                        // Top band
                        if (cropTop > imgBounds.top) {
                            drawRect(
                                color = scrimColor,
                                topLeft = Offset(imgBounds.left, imgBounds.top),
                                size = Size(imgBounds.width, cropTop - imgBounds.top)
                            )
                        }
                        // Bottom band
                        if (cropBottom < imgBounds.bottom) {
                            drawRect(
                                color = scrimColor,
                                topLeft = Offset(imgBounds.left, cropBottom),
                                size = Size(imgBounds.width, imgBounds.bottom - cropBottom)
                            )
                        }
                        // Left band
                        if (cropLeft > imgBounds.left) {
                            drawRect(
                                color = scrimColor,
                                topLeft = Offset(imgBounds.left, cropTop),
                                size = Size(cropLeft - imgBounds.left, cropH)
                            )
                        }
                        // Right band
                        if (cropRight < imgBounds.right) {
                            drawRect(
                                color = scrimColor,
                                topLeft = Offset(cropRight, cropTop),
                                size = Size(imgBounds.right - cropRight, cropH)
                            )
                        }

                        // 3. Rule-of-thirds interior guide lines
                        val gridColor = Color.White.copy(alpha = 0.35f)
                        val thirdW = cropW / 3f
                        val thirdH = cropH / 3f
                        for (i in 1..2) {
                            drawLine(
                                color = gridColor,
                                start = Offset(cropLeft + thirdW * i, cropTop),
                                end = Offset(cropLeft + thirdW * i, cropBottom),
                                strokeWidth = 1.dp.toPx()
                            )
                            drawLine(
                                color = gridColor,
                                start = Offset(cropLeft, cropTop + thirdH * i),
                                end = Offset(cropRight, cropTop + thirdH * i),
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        // 4. Crisp crop rectangle border
                        drawRect(
                            color = Color.White,
                            topLeft = Offset(cropLeft, cropTop),
                            size = Size(cropW, cropH),
                            style = Stroke(width = 2.dp.toPx())
                        )

                        // 5. Bold L-shaped handles on all 4 corners
                        val cornerLen = min(22.dp.toPx(), min(cropW, cropH) * 0.35f)
                        val cornerStroke = 4.dp.toPx()
                        val accent = VioletPrimary

                        // Top-Left
                        drawLine(accent, Offset(cropLeft, cropTop), Offset(cropLeft + cornerLen, cropTop), cornerStroke, StrokeCap.Round)
                        drawLine(accent, Offset(cropLeft, cropTop), Offset(cropLeft, cropTop + cornerLen), cornerStroke, StrokeCap.Round)
                        // Top-Right
                        drawLine(accent, Offset(cropRight, cropTop), Offset(cropRight - cornerLen, cropTop), cornerStroke, StrokeCap.Round)
                        drawLine(accent, Offset(cropRight, cropTop), Offset(cropRight, cropTop + cornerLen), cornerStroke, StrokeCap.Round)
                        // Bottom-Left
                        drawLine(accent, Offset(cropLeft, cropBottom), Offset(cropLeft + cornerLen, cropBottom), cornerStroke, StrokeCap.Round)
                        drawLine(accent, Offset(cropLeft, cropBottom), Offset(cropLeft, cropBottom - cornerLen), cornerStroke, StrokeCap.Round)
                        // Bottom-Right
                        drawLine(accent, Offset(cropRight, cropBottom), Offset(cropRight - cornerLen, cropBottom), cornerStroke, StrokeCap.Round)
                        drawLine(accent, Offset(cropRight, cropBottom), Offset(cropRight, cropBottom - cornerLen), cornerStroke, StrokeCap.Round)

                        // 6. Mid-edge drag bars on all 4 edges
                        val edgeLen = min(24.dp.toPx(), min(cropW, cropH) * 0.3f)
                        val edgeStroke = 4.dp.toPx()
                        val midX = (cropLeft + cropRight) / 2f
                        val midY = (cropTop + cropBottom) / 2f
                        drawLine(Color.White, Offset(midX - edgeLen / 2f, cropTop), Offset(midX + edgeLen / 2f, cropTop), edgeStroke, StrokeCap.Round)
                        drawLine(Color.White, Offset(midX - edgeLen / 2f, cropBottom), Offset(midX + edgeLen / 2f, cropBottom), edgeStroke, StrokeCap.Round)
                        drawLine(Color.White, Offset(cropLeft, midY - edgeLen / 2f), Offset(cropLeft, midY + edgeLen / 2f), edgeStroke, StrokeCap.Round)
                        drawLine(Color.White, Offset(cropRight, midY - edgeLen / 2f), Offset(cropRight, midY + edgeLen / 2f), edgeStroke, StrokeCap.Round)
                    }
                }
            }

            // Live Crop Preview Bar
            Surface(
                color = CharcoalSurface,
                border = BorderStroke(1.dp, CharcoalOutline),
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(74.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CharcoalSurfaceHigh)
                            .padding(8.dp)
                            .testTag("crop_live_preview"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(CharcoalDeep),
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = imageBitmap
                            if (bmp != null) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val srcLeft = (cropRect.left * bmp.width).roundToInt().coerceIn(0, (bmp.width - 1).coerceAtLeast(0))
                                    val srcTop = (cropRect.top * bmp.height).roundToInt().coerceIn(0, (bmp.height - 1).coerceAtLeast(0))
                                    val srcW = (cropRect.widthFraction * bmp.width).roundToInt().coerceIn(1, (bmp.width - srcLeft).coerceAtLeast(1))
                                    val srcH = (cropRect.heightFraction * bmp.height).roundToInt().coerceIn(1, (bmp.height - srcTop).coerceAtLeast(1))
                                    val dstRect = computeFittedImageRect(
                                        containerW = size.width,
                                        containerH = size.height,
                                        imageW = srcW.toFloat(),
                                        imageH = srcH.toFloat(),
                                        paddingPx = 2f
                                    )
                                    drawImage(
                                        image = bmp,
                                        srcOffset = IntOffset(srcLeft, srcTop),
                                        srcSize = IntSize(srcW, srcH),
                                        dstOffset = IntOffset(dstRect.left.roundToInt(), dstRect.top.roundToInt()),
                                        dstSize = IntSize(dstRect.width.roundToInt().coerceAtLeast(1), dstRect.height.roundToInt().coerceAtLeast(1))
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Live Crop Preview",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                StatusPill(
                                    text = if (cropRect.isFullImage) "ORIGINAL" else "$areaPercent% AREA",
                                    containerColor = if (cropRect.isFullImage) CharcoalDeep else TealTertiary.copy(alpha = 0.18f),
                                    contentColor = if (cropRect.isFullImage) MaterialTheme.colorScheme.onSurfaceVariant else TealTertiary
                                )
                            }
                            Text(
                                text = "Output: ${outCropWidthPx}×${outCropHeightPx}px • Rotation: ${pendingRotation}°",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Bottom Action Buttons: Rotate 90°, Reset Crop, Cancel, Apply
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                pendingRotation = (pendingRotation + 90) % 360
                                cropRect = cropRect.rotated90Cw()
                            },
                            enabled = !isApplying,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("crop_rotate_button")
                        ) {
                            Icon(Icons.Default.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Rotate 90°")
                        }

                        OutlinedButton(
                            onClick = {
                                cropRect = NormalizedCropRect()
                                pendingRotation = 0
                            },
                            enabled = !isApplying,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("crop_reset_button")
                        ) {
                            Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reset Crop")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { if (!isApplying) onDismiss() },
                            enabled = !isApplying,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("crop_cancel_button")
                        ) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = {
                                if (!isApplying) {
                                    isApplying = true
                                    onApply(cropRect.sanitized(), pendingRotation)
                                }
                            },
                            enabled = !isApplying,
                            colors = ButtonDefaults.buttonColors(containerColor = VioletPrimary),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("crop_apply_bottom_button")
                        ) {
                            Text("Apply Crop")
                        }
                    }
                }
            }
        }
    }
}

private fun computeFittedImageRect(
    containerW: Float,
    containerH: Float,
    imageW: Float,
    imageH: Float,
    paddingPx: Float
): Rect {
    val availW = (containerW - paddingPx * 2f).coerceAtLeast(1f)
    val availH = (containerH - paddingPx * 2f).coerceAtLeast(1f)
    val safeImgW = imageW.coerceAtLeast(1f)
    val safeImgH = imageH.coerceAtLeast(1f)
    val scale = min(availW / safeImgW, availH / safeImgH)
    val drawW = safeImgW * scale
    val drawH = safeImgH * scale
    val left = (containerW - drawW) / 2f
    val top = (containerH - drawH) / 2f
    return Rect(left, top, left + drawW, top + drawH)
}

private fun detectCropHandle(
    point: Offset,
    imageRect: Rect,
    crop: NormalizedCropRect,
    hitRadiusPx: Float
): CropDragHandle {
    val left = imageRect.left + crop.left * imageRect.width
    val top = imageRect.top + crop.top * imageRect.height
    val right = imageRect.left + crop.right * imageRect.width
    val bottom = imageRect.top + crop.bottom * imageRect.height

    val corners = listOf(
        CropDragHandle.TOP_LEFT to Offset(left, top),
        CropDragHandle.TOP_RIGHT to Offset(right, top),
        CropDragHandle.BOTTOM_LEFT to Offset(left, bottom),
        CropDragHandle.BOTTOM_RIGHT to Offset(right, bottom)
    )
    val nearestCorner = corners.minByOrNull { hypot(point.x - it.second.x, point.y - it.second.y) }
    if (nearestCorner != null && hypot(point.x - nearestCorner.second.x, point.y - nearestCorner.second.y) <= hitRadiusPx) {
        return nearestCorner.first
    }

    val withinVert = point.y in (top - hitRadiusPx)..(bottom + hitRadiusPx)
    val withinHoriz = point.x in (left - hitRadiusPx)..(right + hitRadiusPx)

    if (withinVert && abs(point.x - left) <= hitRadiusPx) return CropDragHandle.LEFT
    if (withinVert && abs(point.x - right) <= hitRadiusPx) return CropDragHandle.RIGHT
    if (withinHoriz && abs(point.y - top) <= hitRadiusPx) return CropDragHandle.TOP
    if (withinHoriz && abs(point.y - bottom) <= hitRadiusPx) return CropDragHandle.BOTTOM

    if (point.x in left..right && point.y in top..bottom) {
        return CropDragHandle.MOVE
    }
    return CropDragHandle.NONE
}

private fun applyDragToCropRect(
    current: NormalizedCropRect,
    handle: CropDragHandle,
    dx: Float,
    dy: Float,
    minFraction: Float
): NormalizedCropRect {
    return when (handle) {
        CropDragHandle.TOP_LEFT -> current.copy(
            left = (current.left + dx).coerceIn(0f, current.right - minFraction),
            top = (current.top + dy).coerceIn(0f, current.bottom - minFraction)
        )
        CropDragHandle.TOP_RIGHT -> current.copy(
            right = (current.right + dx).coerceIn(current.left + minFraction, 1f),
            top = (current.top + dy).coerceIn(0f, current.bottom - minFraction)
        )
        CropDragHandle.BOTTOM_LEFT -> current.copy(
            left = (current.left + dx).coerceIn(0f, current.right - minFraction),
            bottom = (current.bottom + dy).coerceIn(current.top + minFraction, 1f)
        )
        CropDragHandle.BOTTOM_RIGHT -> current.copy(
            right = (current.right + dx).coerceIn(current.left + minFraction, 1f),
            bottom = (current.bottom + dy).coerceIn(current.top + minFraction, 1f)
        )
        CropDragHandle.LEFT -> current.copy(
            left = (current.left + dx).coerceIn(0f, current.right - minFraction)
        )
        CropDragHandle.RIGHT -> current.copy(
            right = (current.right + dx).coerceIn(current.left + minFraction, 1f)
        )
        CropDragHandle.TOP -> current.copy(
            top = (current.top + dy).coerceIn(0f, current.bottom - minFraction)
        )
        CropDragHandle.BOTTOM -> current.copy(
            bottom = (current.bottom + dy).coerceIn(current.top + minFraction, 1f)
        )
        CropDragHandle.MOVE -> {
            val w = current.right - current.left
            val h = current.bottom - current.top
            val newLeft = (current.left + dx).coerceIn(0f, 1f - w)
            val newTop = (current.top + dy).coerceIn(0f, 1f - h)
            NormalizedCropRect(newLeft, newTop, newLeft + w, newTop + h)
        }
        CropDragHandle.NONE -> current
    }.sanitized()
}
