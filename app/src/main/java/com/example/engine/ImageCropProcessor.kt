package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.example.model.ImportedImage
import com.example.model.NormalizedCropRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import kotlin.math.roundToInt

data class CropApplyResult(
    val croppedFile: File?,
    val widthPx: Int?,
    val heightPx: Int?,
    val fileSizeBytes: Long?,
    val cropRect: NormalizedCropRect?
)

/**
 * Offline full-resolution non-destructive image crop engine.
 * Always reads from the untouched original image source so users can re-crop or reset freely.
 */
object ImageCropProcessor {

    private const val CROPPED_DIR_NAME = "cropped_pages"

    fun croppedCacheDir(context: Context): File =
        File(context.cacheDir, CROPPED_DIR_NAME).apply { mkdirs() }

    /**
     * Loads a display-safe oriented preview bitmap from the original image (never modifies original).
     */
    suspend fun loadOrientedPreviewBitmap(
        context: Context,
        image: ImportedImage,
        manualRotationDegrees: Int,
        maxSidePx: Int = 1600
    ): Bitmap? = withContext(Dispatchers.IO) {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openOriginalStream(context, image)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return@withContext null

        var sampleSize = 1
        while ((rawW / sampleSize > maxSidePx) || (rawH / sampleSize > maxSidePx)) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBitmap = openOriginalStream(context, image)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return@withContext null

        val oriented = applyOrientation(rawBitmap, image.exifOrientation, manualRotationDegrees)
        if (oriented !== rawBitmap && !rawBitmap.isRecycled) {
            rawBitmap.recycle()
        }
        oriented
    }

    /**
     * Applies [cropRect] and [manualRotationDegrees] to the full-resolution original image and saves
     * a lossless PNG copy in cache. If [cropRect] covers the full image, deletes any old cropped copy
     * and returns null crop metadata so the untouched original is used directly.
     */
    suspend fun applyCropToOriginal(
        context: Context,
        image: ImportedImage,
        cropRect: NormalizedCropRect,
        manualRotationDegrees: Int
    ): CropApplyResult = withContext(Dispatchers.IO) {
        val sanitized = cropRect.sanitized()
        if (sanitized.isFullImage) {
            image.croppedCachePath?.let { oldPath ->
                runCatching { File(oldPath).delete() }
            }
            return@withContext CropApplyResult(
                croppedFile = null,
                widthPx = null,
                heightPx = null,
                fileSizeBytes = null,
                cropRect = null
            )
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inScaled = false
            inSampleSize = 1
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBitmap = openOriginalStream(context, image)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: throw IllegalStateException("Unable to decode original image for cropping: ${image.displayName}")

        val oriented = try {
            applyOrientation(rawBitmap, image.exifOrientation, manualRotationDegrees)
        } finally {
            // Delay recycle until we verify whether applyOrientation returned a new bitmap
        }
        if (oriented !== rawBitmap && !rawBitmap.isRecycled) {
            rawBitmap.recycle()
        }

        val cropped = try {
            cropBitmap(oriented, sanitized)
        } finally {
            if (!oriented.isRecycled) oriented.recycle()
        }

        val outDir = croppedCacheDir(context)
        val outFile = File(outDir, "crop_${image.id}_${System.currentTimeMillis()}.png")
        try {
            FileOutputStream(outFile).use { fos ->
                val ok = cropped.compress(Bitmap.CompressFormat.PNG, 100, fos)
                if (!ok) throw IllegalStateException("Failed to write lossless cropped image.")
                fos.flush()
            }
            val outW = cropped.width
            val outH = cropped.height

            // Remove previous cropped file for this image after the new file succeeds
            image.croppedCachePath?.let { oldPath ->
                if (oldPath != outFile.absolutePath) {
                    runCatching { File(oldPath).delete() }
                }
            }

            CropApplyResult(
                croppedFile = outFile,
                widthPx = outW,
                heightPx = outH,
                fileSizeBytes = outFile.length(),
                cropRect = sanitized
            )
        } catch (t: Throwable) {
            runCatching { if (outFile.exists()) outFile.delete() }
            throw t
        } finally {
            if (!cropped.isRecycled) cropped.recycle()
        }
    }

    /**
     * Slices [source] at full pixel resolution according to [cropRect].
     */
    fun cropBitmap(source: Bitmap, cropRect: NormalizedCropRect): Bitmap {
        val s = cropRect.sanitized()
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val leftPx = (s.left * w).roundToInt().coerceIn(0, (w - 1).coerceAtLeast(0))
        val topPx = (s.top * h).roundToInt().coerceIn(0, (h - 1).coerceAtLeast(0))
        val rightPx = (s.right * w).roundToInt().coerceIn(leftPx + 1, w)
        val bottomPx = (s.bottom * h).roundToInt().coerceIn(topPx + 1, h)
        val cropW = (rightPx - leftPx).coerceAtLeast(1)
        val cropH = (bottomPx - topPx).coerceAtLeast(1)
        return Bitmap.createBitmap(source, leftPx, topPx, cropW, cropH)
    }

    fun applyOrientation(
        bitmap: Bitmap,
        exifOrientation: Int,
        manualRotationDegrees: Int
    ): Bitmap {
        val matrix = Matrix()
        when (exifOrientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        }
        val normalizedManual = ((manualRotationDegrees % 360) + 360) % 360
        if (normalizedManual != 0) {
            matrix.postRotate(normalizedManual.toFloat())
        }
        if (matrix.isIdentity) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun openOriginalStream(context: Context, image: ImportedImage): InputStream? {
        val cached = image.cachedPath?.let { File(it) }
        if (cached != null && cached.exists() && cached.canRead()) {
            return FileInputStream(cached)
        }
        if (image.uriString.startsWith("file:")) {
            val file = runCatching { File(Uri.parse(image.uriString).path ?: "") }.getOrNull()
            if (file != null && file.exists() && file.canRead()) {
                return FileInputStream(file)
            }
        }
        return context.contentResolver.openInputStream(Uri.parse(image.uriString))
    }
}
