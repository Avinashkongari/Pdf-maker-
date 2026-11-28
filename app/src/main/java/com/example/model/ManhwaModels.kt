package com.example.model

import kotlinx.serialization.Serializable

@Serializable
data class NormalizedCropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val isFullImage: Boolean
        get() = left <= 0.001f && top <= 0.001f && right >= 0.999f && bottom >= 0.999f

    val widthFraction: Float
        get() = (right - left).coerceIn(MIN_FRACTION, 1f)

    val heightFraction: Float
        get() = (bottom - top).coerceIn(MIN_FRACTION, 1f)

    fun sanitized(): NormalizedCropRect {
        val l = left.coerceIn(0f, 1f - MIN_FRACTION)
        val t = top.coerceIn(0f, 1f - MIN_FRACTION)
        val r = right.coerceIn(l + MIN_FRACTION, 1f)
        val b = bottom.coerceIn(t + MIN_FRACTION, 1f)
        return NormalizedCropRect(l, t, r, b)
    }

    fun rotated90Cw(): NormalizedCropRect {
        val s = sanitized()
        return NormalizedCropRect(
            left = 1f - s.bottom,
            top = s.left,
            right = 1f - s.top,
            bottom = s.right
        ).sanitized()
    }

    companion object {
        const val MIN_FRACTION = 0.05f
    }
}

@Serializable
data class ImportedImage(
    val id: String,
    val uriString: String,
    val cachedPath: String? = null,
    val displayName: String,
    val mimeType: String,
    val widthPx: Int,
    val heightPx: Int,
    val fileSizeBytes: Long,
    val exifOrientation: Int = 1,
    val manualRotationDegrees: Int = 0,
    val orderIndex: Int = 0,
    val cropRect: NormalizedCropRect? = null,
    val croppedCachePath: String? = null,
    val croppedWidthPx: Int? = null,
    val croppedHeightPx: Int? = null,
    val croppedFileSizeBytes: Long? = null,
    val cropRevision: Long = 0L
) {
    val hasCrop: Boolean
        get() = croppedCachePath != null && cropRect != null && !cropRect.isFullImage

    val uncroppedOrientedDimensions: Pair<Int, Int>
        get() {
            val exifSwaps = exifOrientation == 5 || exifOrientation == 6 || exifOrientation == 7 || exifOrientation == 8
            val manualSwaps = (manualRotationDegrees % 180) != 0
            return if (exifSwaps xor manualSwaps) {
                heightPx to widthPx
            } else {
                widthPx to heightPx
            }
        }

    val effectiveDimensions: Pair<Int, Int>
        get() = if (hasCrop && croppedWidthPx != null && croppedHeightPx != null) {
            croppedWidthPx to croppedHeightPx
        } else {
            uncroppedOrientedDimensions
        }

    val effectiveFileSizeBytes: Long
        get() = if (hasCrop && croppedFileSizeBytes != null && croppedFileSizeBytes > 0L) {
            croppedFileSizeBytes
        } else {
            fileSizeBytes
        }

    val effectiveExifOrientation: Int
        get() = if (hasCrop) 1 else exifOrientation

    val effectiveManualRotationDegrees: Int
        get() = if (hasCrop) 0 else manualRotationDegrees

    val formatLabel: String
        get() = when {
            mimeType.contains("png", ignoreCase = true) || displayName.endsWith(".png", true) -> "PNG"
            mimeType.contains("webp", ignoreCase = true) || displayName.endsWith(".webp", true) -> "WEBP"
            mimeType.contains("jpeg", ignoreCase = true) || mimeType.contains("jpg", ignoreCase = true) ||
                displayName.endsWith(".jpg", true) || displayName.endsWith(".jpeg", true) -> "JPG"
            else -> mimeType.substringAfter("/", "IMG").uppercase()
        }
}

@Serializable
enum class ImageHandlingMode(val title: String, val description: String) {
    ORIGINAL_QUALITY(
        title = "Original Quality",
        description = "Preserves exact pixel dimensions, lossless PNG/WEBP streams, and raw JPEG data without recompression."
    ),
    HIGH_QUALITY_SMALL_SIZE(
        title = "High Quality + Small Size",
        description = "Keeps original resolution & sharp visuals. Preserves existing JPEGs without re-encoding and applies smart compression for smaller PDFs."
    ),
    OPTIMIZED_LOSSLESS(
        title = "Optimized Lossless",
        description = "Mathematically identical pixels with maximum Deflate predictor & grayscale detection to trim PDF overhead."
    )
}

fun estimatePdfSizeBytes(images: List<ImportedImage>, mode: ImageHandlingMode): Long {
    if (images.isEmpty()) return 0L
    val baseOverhead = 4096L + images.size * 900L
    val imageBytes = images.sumOf { img ->
        val raw = img.effectiveFileSizeBytes.coerceAtLeast(1024L)
        if (!img.hasCrop && img.formatLabel == "JPG") {
            when (mode) {
                ImageHandlingMode.ORIGINAL_QUALITY -> raw
                ImageHandlingMode.HIGH_QUALITY_SMALL_SIZE,
                ImageHandlingMode.OPTIMIZED_LOSSLESS -> (raw * 0.96).toLong().coerceAtLeast(1024L)
            }
        } else {
            when (mode) {
                ImageHandlingMode.ORIGINAL_QUALITY -> (raw * 1.15).toLong().coerceAtLeast(2048L)
                ImageHandlingMode.HIGH_QUALITY_SMALL_SIZE -> (raw * 0.45).toLong().coerceAtLeast(1024L)
                ImageHandlingMode.OPTIMIZED_LOSSLESS -> (raw * 0.88).toLong().coerceAtLeast(1024L)
            }
        }
    }
    return baseOverhead + imageBytes
}

@Serializable
enum class PdfPageSizePreset(val label: String) {
    ORIGINAL_IMAGE_SIZE("Original Image Size"),
    A4_PORTRAIT("A4 Portrait"),
    A4_LANDSCAPE("A4 Landscape"),
    FIT_TO_PAGE("Fit to Page"),
    CUSTOM("Custom Dimensions")
}

@Serializable
enum class PageOrientation(val label: String) {
    PORTRAIT("Portrait"),
    LANDSCAPE("Landscape")
}

@Serializable
enum class PageBackground(val label: String, val colorArgb: Long) {
    WHITE("White", 0xFFFFFFFF),
    BLACK("Black", 0xFF0E0D12)
}

@Serializable
enum class PageNumberPrefix(val token: String) {
    PG("PG"),
    PAGE("PAGE"),
    CHAPTER("CHAPTER")
}

@Serializable
enum class PageNumberFontStyle(val label: String) {
    NORMAL("Normal"),
    BOLD("Bold"),
    ITALIC("Italic"),
    BOLD_ITALIC("Bold Italic")
}

@Serializable
enum class PageNumberPosition(val label: String) {
    TOP("Top"),
    BOTTOM("Bottom"),
    LEFT("Left"),
    RIGHT("Right")
}

@Serializable
enum class HorizontalAlign(val label: String) {
    LEFT("Left"),
    CENTER("Center"),
    RIGHT("Right")
}

@Serializable
enum class VerticalAlign(val label: String) {
    TOP("Top"),
    CENTER("Center"),
    BOTTOM("Bottom")
}

@Serializable
data class PageNumberConfig(
    val enabled: Boolean = true,
    val prefix: PageNumberPrefix = PageNumberPrefix.PG,
    val startNumber: Int = 1,
    val fontSizeSp: Float = 12f,
    val fontStyle: PageNumberFontStyle = PageNumberFontStyle.BOLD,
    val textColorHex: Long = 0xFFFFFFFF,
    val backgroundColorHex: Long = 0xCC1B1924,
    val position: PageNumberPosition = PageNumberPosition.BOTTOM,
    val horizontalAlign: HorizontalAlign = HorizontalAlign.CENTER,
    val verticalAlign: VerticalAlign = VerticalAlign.BOTTOM,
    val marginDp: Float = 14f,
    val reserveSafeBand: Boolean = true
) {
    fun formatLabel(zeroBasedPageIndex: Int): String {
        val number = startNumber + zeroBasedPageIndex
        return "${prefix.token} $number"
    }
}

@Serializable
data class PdfExportConfig(
    val imageHandlingMode: ImageHandlingMode = ImageHandlingMode.ORIGINAL_QUALITY,
    val pageSizePreset: PdfPageSizePreset = PdfPageSizePreset.ORIGINAL_IMAGE_SIZE,
    val orientation: PageOrientation = PageOrientation.PORTRAIT,
    val customWidthMm: Float = 210f,
    val customHeightMm: Float = 297f,
    val background: PageBackground = PageBackground.WHITE,
    val outputFileName: String = "Manhwa_Chapter_01",
    val pageNumberConfig: PageNumberConfig = PageNumberConfig(),
    val enableOcrSearchablePdf: Boolean = false
)

@Serializable
enum class OcrLanguage(val displayName: String, val scriptName: String, val modelFootprintMb: Int) {
    ENGLISH("English", "Latin", 18),
    HINDI("Hindi", "Devanagari", 22),
    JAPANESE("Japanese", "Japanese", 28),
    CHINESE("Chinese", "Chinese", 27)
}

enum class OcrModelStatus(val label: String) {
    BUNDLED_READY("Bundled Offline Ready"),
    INITIALIZING("Initializing"),
    UNAVAILABLE("Unavailable")
}

data class OcrLanguageStatus(
    val language: OcrLanguage,
    val status: OcrModelStatus,
    val isSelected: Boolean
)

@Serializable
data class OcrSettings(
    val enabled: Boolean = false,
    val selectedLanguages: Set<OcrLanguage> = setOf(OcrLanguage.ENGLISH)
)

@Serializable
data class OcrTextElement(
    val text: String,
    val leftNorm: Float,
    val topNorm: Float,
    val widthNorm: Float,
    val heightNorm: Float
)

@Serializable
data class OcrPageResult(
    val pageNumber: Int,
    val pageLabel: String,
    val imageId: String,
    val displayName: String,
    val extractedText: String,
    val languagesUsed: List<String>,
    val textElements: List<OcrTextElement> = emptyList()
)

@Serializable
enum class ExportStatus {
    IDLE,
    RUNNING,
    VALIDATING,
    COMPLETED,
    CANCELLED,
    FAILED
}

data class ExportProgressState(
    val status: ExportStatus = ExportStatus.IDLE,
    val currentPage: Int = 0,
    val totalPages: Int = 0,
    val phaseLabel: String = "",
    val progressFraction: Float = 0f,
    val outputUriString: String? = null,
    val outputFileName: String = "",
    val outputSizeBytes: Long = 0L,
    val ocrPagesCompleted: Int = 0,
    val errorMessage: String? = null,
    val validationSummary: String? = null,
    val wasInterrupted: Boolean = false
)
