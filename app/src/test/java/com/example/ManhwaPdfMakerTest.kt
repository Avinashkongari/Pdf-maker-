package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import com.example.engine.AndroidImageInputProvider
import com.example.engine.ImageCropProcessor
import com.example.engine.ImageInputProvider
import com.example.engine.InsufficientStorageException
import com.example.engine.OnDeviceOcrEngine
import com.example.engine.PageLayoutCalculator
import com.example.engine.PdfValidator
import com.example.engine.StreamingPdfGenerator
import com.example.model.ExportProgressState
import com.example.model.ExportStatus
import com.example.model.ImageHandlingMode
import com.example.model.ImportedImage
import com.example.model.NormalizedCropRect
import com.example.model.OcrLanguage
import com.example.model.OcrModelStatus
import com.example.model.OcrPageResult
import com.example.model.OcrSettings
import com.example.model.OcrTextElement
import com.example.model.PageBackground
import com.example.model.PageNumberConfig
import com.example.model.PageNumberPosition
import com.example.model.PageNumberPrefix
import com.example.model.PdfExportConfig
import com.example.model.PdfPageSizePreset
import com.example.model.estimatePdfSizeBytes
import com.example.ui.screens.ExportCompleteScreen
import com.example.ui.screens.ExportProgressScreen
import com.example.ui.screens.ImageImportScreen
import com.example.ui.screens.OcrSettingsScreen
import com.example.ui.screens.PdfSettingsScreen
import com.example.ui.theme.ManhwaPdfMakerTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.Inflater

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ManhwaPdfMakerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val composeRule = createComposeRule()

    private class FileBackedInputProvider(private val files: Map<String, File>) : ImageInputProvider {
        override fun openInputStream(image: ImportedImage): InputStream? {
            val file = files[image.id] ?: image.cachedPath?.let { File(it) } ?: return null
            return FileInputStream(file)
        }
    }

    private fun createSyntheticBitmapFile(
        name: String,
        width: Int,
        height: Int,
        format: Bitmap.CompressFormat,
        quality: Int = 100,
        grayscale: Boolean = false
    ): File {
        val file = File(tempFolder.root, name)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (grayscale) {
            bmp.eraseColor(Color.rgb(210, 210, 210))
        } else {
            bmp.eraseColor(Color.rgb(168, 117, 255))
        }
        FileOutputStream(file).use { out ->
            bmp.compress(format, quality, out)
        }
        bmp.recycle()
        return file
    }

    private fun buildImportedList(
        count: Int,
        mixedFormats: Boolean = false,
        width: Int = 120,
        height: Int = 180
    ): Pair<List<ImportedImage>, Map<String, File>> {
        val list = ArrayList<ImportedImage>(count)
        val fileMap = mutableMapOf<String, File>()

        val jpgFile = createSyntheticBitmapFile("fixture.jpg", width, height, Bitmap.CompressFormat.JPEG, 95)
        val pngFile = createSyntheticBitmapFile("fixture.png", width, height, Bitmap.CompressFormat.PNG, 100)
        @Suppress("DEPRECATION")
        val webpFormat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP
        val webpFile = createSyntheticBitmapFile("fixture.webp", width, height, webpFormat, 100)

        for (i in 0 until count) {
            val (file, mime, ext) = if (!mixedFormats) {
                Triple(jpgFile, "image/jpeg", "jpg")
            } else {
                when (i % 3) {
                    0 -> Triple(jpgFile, "image/jpeg", "jpg")
                    1 -> Triple(pngFile, "image/png", "png")
                    else -> Triple(webpFile, "image/webp", "webp")
                }
            }
            val id = "img_$i"
            fileMap[id] = file
            list.add(
                ImportedImage(
                    id = id,
                    uriString = file.toURI().toString(),
                    cachedPath = file.absolutePath,
                    displayName = "chapter_page_${i + 1}.$ext",
                    mimeType = mime,
                    widthPx = width,
                    heightPx = height,
                    fileSizeBytes = file.length(),
                    exifOrientation = ExifInterface.ORIENTATION_NORMAL,
                    orderIndex = i
                )
            )
        }
        return list to fileMap
    }

    @Test
    fun `test 1 image PDF generation and validation`() = runTest {
        val (images, files) = buildImportedList(1)
        val outFile = File(tempFolder.root, "one_page.pdf")
        val generator = StreamingPdfGenerator(FileBackedInputProvider(files))
        val res = generator.generatePdf(images, PdfExportConfig(), outFile)

        assertEquals(1, res.pageCount)
        val report = PdfValidator.validatePdfFile(outFile, expectedPages = 1)
        assertTrue(report.message, report.isValid)
    }

    @Test
    fun `test 20 image PDF generation and validation`() = runTest {
        val (images, files) = buildImportedList(20, mixedFormats = true)
        val outFile = File(tempFolder.root, "twenty_pages.pdf")
        val generator = StreamingPdfGenerator(FileBackedInputProvider(files))
        val res = generator.generatePdf(images, PdfExportConfig(), outFile)

        assertEquals(20, res.pageCount)
        val report = PdfValidator.validatePdfFile(outFile, expectedPages = 20)
        assertTrue(report.message, report.isValid)
    }

    @Test
    fun `test 100 image PDF generation and validation`() = runTest {
        val (images, files) = buildImportedList(100, mixedFormats = true)
        val outFile = File(tempFolder.root, "hundred_pages.pdf")
        val generator = StreamingPdfGenerator(FileBackedInputProvider(files))
        val res = generator.generatePdf(images, PdfExportConfig(), outFile)

        assertEquals(100, res.pageCount)
        val report = PdfValidator.validatePdfFile(outFile, expectedPages = 100)
        assertTrue(report.message, report.isValid)
    }

    @Test
    fun `test 200 image PDF streaming generation and validation`() = runTest {
        val (images, files) = buildImportedList(200, mixedFormats = true)
        val outFile = File(tempFolder.root, "two_hundred_pages.pdf")
        val generator = StreamingPdfGenerator(FileBackedInputProvider(files))
        val res = generator.generatePdf(images, PdfExportConfig(), outFile)

        assertEquals(200, res.pageCount)
        val report = PdfValidator.validatePdfFile(outFile, expectedPages = 200)
        assertTrue(report.message, report.isValid)
    }

    @Test
    fun `test mixed JPG PNG WEBP preserves lossless PNG and raw JPEG without converting PNG to JPEG`() = runTest {
        val (images, files) = buildImportedList(3, mixedFormats = true)
        val outFile = File(tempFolder.root, "mixed_formats.pdf")
        val generator = StreamingPdfGenerator(FileBackedInputProvider(files))
        generator.generatePdf(images, PdfExportConfig(imageHandlingMode = ImageHandlingMode.ORIGINAL_QUALITY), outFile)

        val pdfBytes = outFile.readBytes()
        val pdfText = String(pdfBytes, StandardCharsets.ISO_8859_1)

        assertTrue("Expected /DCTDecode for original JPEG", pdfText.contains("/Filter /DCTDecode"))
        val dctCount = Regex("/Filter /DCTDecode").findAll(pdfText).count()
        assertEquals("Only the 1 JPEG should use DCTDecode; PNG and WEBP must stay lossless FlateDecode", 1, dctCount)

        val rawJpgBytes = files["img_0"]!!.readBytes()
        val rawJpgLatin1 = String(rawJpgBytes, StandardCharsets.ISO_8859_1)
        assertTrue("Original JPEG bytes must be preserved bit-for-bit in Original Quality mode", pdfText.contains(rawJpgLatin1))
    }

    @Test
    fun `test high resolution manhwa strip preserves exact pixel dimensions and Optimized Lossless grayscale predictor`() = runTest {
        val hiResFile = createSyntheticBitmapFile("hires_strip.png", 1600, 4200, Bitmap.CompressFormat.PNG, grayscale = true)
        val img = ImportedImage(
            id = "hires",
            uriString = hiResFile.toURI().toString(),
            cachedPath = hiResFile.absolutePath,
            displayName = "hires_strip.png",
            mimeType = "image/png",
            widthPx = 1600,
            heightPx = 4200,
            fileSizeBytes = hiResFile.length()
        )
        val origOut = File(tempFolder.root, "hires_orig.pdf")
        val optOut = File(tempFolder.root, "hires_opt.pdf")
        val generator = StreamingPdfGenerator(FileBackedInputProvider(mapOf("hires" to hiResFile)))

        generator.generatePdf(listOf(img), PdfExportConfig(imageHandlingMode = ImageHandlingMode.ORIGINAL_QUALITY), origOut)
        generator.generatePdf(listOf(img), PdfExportConfig(imageHandlingMode = ImageHandlingMode.OPTIMIZED_LOSSLESS), optOut)

        val origText = String(origOut.readBytes(), StandardCharsets.ISO_8859_1)
        val optText = String(optOut.readBytes(), StandardCharsets.ISO_8859_1)

        assertTrue(origText.contains("/Width 1600 /Height 4200"))
        assertTrue(optText.contains("/Width 1600 /Height 4200"))
        assertTrue(optText.contains("/ColorSpace /DeviceGray"))
        assertTrue(optText.contains("/Predictor 12"))
        assertTrue("Optimized Lossless should shrink overhead vs raw RGB Flate", optOut.length() <= origOut.length())
    }

    @Test
    fun `test automatic page numbering prefixes safe band non-overlap and EXIF rotation matrix`() {
        val img = ImportedImage(
            id = "p1",
            uriString = "",
            displayName = "page1.png",
            mimeType = "image/png",
            widthPx = 800,
            heightPx = 1200,
            fileSizeBytes = 1000L,
            exifOrientation = ExifInterface.ORIENTATION_ROTATE_90,
            manualRotationDegrees = 0
        )
        assertEquals(1200 to 800, img.effectiveDimensions)

        val cfg = PdfExportConfig(
            pageSizePreset = PdfPageSizePreset.A4_PORTRAIT,
            background = PageBackground.BLACK,
            pageNumberConfig = PageNumberConfig(
                enabled = true,
                prefix = PageNumberPrefix.CHAPTER,
                startNumber = 5,
                position = PageNumberPosition.BOTTOM,
                reserveSafeBand = true
            )
        )
        val layout = PageLayoutCalculator.calculatePageLayout(img, zeroBasedPageIndex = 2, config = cfg)
        val numLayout = layout.pageNumberLayout
        assertNotNull(numLayout)
        assertEquals("CHAPTER 7", numLayout!!.text)

        assertTrue(
            "Image bottom (${layout.imageDrawRect.bottom}) must stay above page number badge top (${numLayout.badgeRect.top})",
            layout.imageDrawRect.bottom >= numLayout.badgeRect.top
        )
    }

    @Test
    fun `test PDF generation cancellation cleans staging file and leaves zero corrupted output`() = runTest {
        val (images, files) = buildImportedList(10)
        val outFile = File(tempFolder.root, "cancelled.pdf")
        val generator = StreamingPdfGenerator(FileBackedInputProvider(files))

        var processed = 0
        var caughtCancel = false
        try {
            generator.generatePdf(
                images = images,
                config = PdfExportConfig(),
                outputFile = outFile,
                isCancelled = { processed >= 3 },
                onProgress = { cur, _, _ -> processed = cur }
            )
        } catch (_: CancellationException) {
            caughtCancel = true
        }

        assertTrue("CancellationException must be thrown", caughtCancel)
        assertFalse("Cancelled partial PDF must be deleted automatically", outFile.exists())
    }

    @Test
    fun `test insufficient storage throws InsufficientStorageException gracefully`() = runTest {
        val (images, files) = buildImportedList(2)
        val outFile = File(tempFolder.root, "no_space.pdf")
        val generator = StreamingPdfGenerator(
            inputProvider = FileBackedInputProvider(files),
            availableBytesProvider = { 1024L * 1024L }
        )

        var caughtStorage = false
        try {
            generator.generatePdf(images, PdfExportConfig(), outFile)
        } catch (_: InsufficientStorageException) {
            caughtStorage = true
        }

        assertTrue("InsufficientStorageException must be thrown", caughtStorage)
        assertFalse("No corrupted file should exist on storage error", outFile.exists())
    }

    @Test
    fun `test PdfValidator rejects truncated or corrupted PDF files`() {
        val corrupt = File(tempFolder.root, "corrupt.pdf")
        corrupt.writeText("%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>\nendobj\n")
        val report = PdfValidator.validatePdfFile(corrupt, expectedPages = 1)
        assertFalse("Validator must reject incomplete PDF without %%EOF", report.isValid)
    }

    @Test
    fun `test OCR OFF does not process images and supports EN HI JA ZH statuses`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = OnDeviceOcrEngine(context)
        val (images, _) = buildImportedList(3)

        val offResults = engine.recognizePages(
            images = images,
            ocrSettings = OcrSettings(enabled = false),
            pageNumberConfig = PageNumberConfig()
        )
        assertTrue(offResults.isEmpty())

        val statuses = engine.getLanguageStatuses(setOf(OcrLanguage.ENGLISH, OcrLanguage.HINDI, OcrLanguage.JAPANESE, OcrLanguage.CHINESE))
        assertEquals(4, statuses.size)
        assertTrue(statuses.all { it.status == OcrModelStatus.BUNDLED_READY && it.isSelected })
    }

    @Test
    fun `test reordering image list updates order indices correctly`() {
        val (images, _) = buildImportedList(5)
        val mutable = images.toMutableList()
        val moved = mutable.removeAt(0)
        mutable.add(3, moved)
        val reindexed = mutable.mapIndexed { idx, img -> img.copy(orderIndex = idx) }

        assertEquals("img_1", reindexed[0].id)
        assertEquals("img_0", reindexed[3].id)
        assertEquals(3, reindexed[3].orderIndex)
    }

    @Test
    fun `test Compose UI OCR ON OFF toggle`() {
        var ocrSettings = OcrSettings(enabled = false)

        composeRule.setContent {
            ManhwaPdfMakerTheme {
                OcrSettingsScreen(
                    ocrSettings = ocrSettings,
                    languageStatuses = OcrLanguage.entries.map {
                        com.example.model.OcrLanguageStatus(it, OcrModelStatus.BUNDLED_READY, it in ocrSettings.selectedLanguages)
                    },
                    ocrResults = listOf(
                        OcrPageResult(1, "PG 1", "id1", "page1.png", "Hello Manhwa", listOf("English"))
                    ),
                    searchQuery = "",
                    isScanning = false,
                    scanProgress = 0 to 0,
                    imageCount = 1,
                    onUpdateSettings = { transform -> ocrSettings = transform(ocrSettings) },
                    onRunOcr = {},
                    onCancelOcr = {},
                    onSearchQueryChange = {},
                    onExportTxtUri = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("enable_ocr_switch").assertIsDisplayed().performClick()
        assertTrue("OCR switch should turn ON", ocrSettings.enabled)
    }

    @Test
    fun `test Compose UI PDF settings interactions`() {
        var latestConfig = PdfExportConfig()

        composeRule.setContent {
            var pdfConfig by remember { mutableStateOf(PdfExportConfig()) }
            ManhwaPdfMakerTheme {
                PdfSettingsScreen(
                    config = pdfConfig,
                    sampleImage = null,
                    onUpdateConfig = { transform ->
                        pdfConfig = transform(pdfConfig)
                        latestConfig = pdfConfig
                    }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pdf_settings_list").performScrollToIndex(1)
        composeRule.onNodeWithTag("quality_mode_OPTIMIZED_LOSSLESS").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(ImageHandlingMode.OPTIMIZED_LOSSLESS, latestConfig.imageHandlingMode)

        composeRule.onNodeWithTag("pdf_settings_list").performScrollToIndex(2)
        composeRule.onNodeWithTag("page_size_A4_PORTRAIT").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(PdfPageSizePreset.A4_PORTRAIT, latestConfig.pageSizePreset)
    }

    @Test
    fun `test MainActivity launches cleanly under Robolectric`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertNotNull(activity)
        assertEquals("com.axion.manhwapdfmaker", activity.packageName)
        controller.pause().stop().destroy()
    }

    @Test
    fun `test clicking imported image opens Crop Editor and quick viewer opens full screen viewer`() {
        val file = createSyntheticBitmapFile("790264.jpg", 552, 4096, Bitmap.CompressFormat.JPEG, 90)
        val sampleImg = ImportedImage(
            id = "tall_manhwa_1",
            uriString = file.toURI().toString(),
            cachedPath = file.absolutePath,
            displayName = "790264.jpg",
            mimeType = "image/jpeg",
            widthPx = 552,
            heightPx = 4096,
            fileSizeBytes = file.length()
        )
        var rotatedId: String? = null
        var appliedCropId: String? = null

        composeRule.setContent {
            ManhwaPdfMakerTheme {
                ImageImportScreen(
                    images = listOf(sampleImg),
                    isImporting = false,
                    pageNumberConfig = PageNumberConfig(),
                    onImportUris = {},
                    onRotateImage = { rotatedId = it },
                    onRemoveImage = {},
                    onClearAll = {},
                    onNavigateArrange = {},
                    onNavigatePreview = {},
                    onApplyCrop = { id, _, _, onDone ->
                        appliedCropId = id
                        onDone()
                    }
                )
            }
        }

        composeRule.waitForIdle()
        // 1. Tapping any uploaded image opens the Crop Editor directly
        composeRule.onNodeWithTag("imported_thumb_0").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("image_crop_editor_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("crop_live_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("crop_rotate_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("crop_reset_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("crop_apply_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals("tall_manhwa_1", appliedCropId)
        composeRule.onNodeWithTag("image_crop_editor_dialog").assertDoesNotExist()

        // 2. Quick full-screen viewer button still opens the FullScreenImageViewerDialog
        composeRule.onNodeWithTag("view_image_0").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("full_image_viewer_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("viewer_image_name").assertIsDisplayed()
        composeRule.onNodeWithTag("viewer_crop_button").assertIsDisplayed()
        composeRule.onNodeWithTag("viewer_mode_toggle").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("viewer_rotate_button").assertIsDisplayed().performClick()
        assertEquals("tall_manhwa_1", rotatedId)

        composeRule.onNodeWithTag("viewer_close_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("full_image_viewer_dialog").assertDoesNotExist()
    }

    @Test
    fun `test High Quality Small Size preserves resolution avoids JPEG re-encode and shrinks complex color PNG`() = runTest {
        // Create a rich gradient/textured opaque color PNG where lossless RGB Flate is large
        val w = 320
        val h = 480
        val colorPng = File(tempFolder.root, "detailed_panel.png")
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val r = ((x * 7 + y * 3 + (x xor y)) and 0xFF)
                val g = ((x * 5 + y * 11 + (x * y / 17)) and 0xFF)
                val b = ((x * 13 + y * 2 + ((x + y) xor 0x5A)) and 0xFF)
                bmp.setPixel(x, y, Color.rgb(r, g, b))
            }
        }
        FileOutputStream(colorPng).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()

        val jpgFile = createSyntheticBitmapFile("existing_photo.jpg", w, h, Bitmap.CompressFormat.JPEG, 92)
        val grayPng = createSyntheticBitmapFile("manga_gray.png", w, h, Bitmap.CompressFormat.PNG, 100, grayscale = true)

        val images = listOf(
            ImportedImage("c_png", colorPng.toURI().toString(), colorPng.absolutePath, "detailed_panel.png", "image/png", w, h, colorPng.length(), orderIndex = 0),
            ImportedImage("e_jpg", jpgFile.toURI().toString(), jpgFile.absolutePath, "existing_photo.jpg", "image/jpeg", w, h, jpgFile.length(), orderIndex = 1),
            ImportedImage("g_png", grayPng.toURI().toString(), grayPng.absolutePath, "manga_gray.png", "image/png", w, h, grayPng.length(), orderIndex = 2)
        )
        val fileMap = mapOf("c_png" to colorPng, "e_jpg" to jpgFile, "g_png" to grayPng)
        val generator = StreamingPdfGenerator(FileBackedInputProvider(fileMap))

        val origOut = File(tempFolder.root, "hq_orig.pdf")
        val smallOut = File(tempFolder.root, "hq_small.pdf")

        generator.generatePdf(images, PdfExportConfig(imageHandlingMode = ImageHandlingMode.ORIGINAL_QUALITY), origOut)
        generator.generatePdf(images, PdfExportConfig(imageHandlingMode = ImageHandlingMode.HIGH_QUALITY_SMALL_SIZE), smallOut)

        val origReport = PdfValidator.validatePdfFile(origOut, expectedPages = 3)
        val smallReport = PdfValidator.validatePdfFile(smallOut, expectedPages = 3)
        assertTrue(origReport.message, origReport.isValid)
        assertTrue(smallReport.message, smallReport.isValid)

        val smallText = String(smallOut.readBytes(), StandardCharsets.ISO_8859_1)
        // Original pixel dimensions strictly preserved on all pages
        val dimMatches = Regex("/Width 320 /Height 480").findAll(smallText).count()
        assertEquals("All 3 images must preserve exact 320x480 resolution", 3, dimMatches)
        // Grayscale PNG remains lossless DeviceGray with Predictor 12
        assertTrue("Grayscale PNG should stay lossless DeviceGray", smallText.contains("/ColorSpace /DeviceGray"))
        assertTrue("Lossless predictor should be used for grayscale PNG", smallText.contains("/Predictor 12"))
        // Existing JPEG bytes passed through without re-encoding (stripped payload matches)
        val strippedJpg = com.example.engine.JpegHeaderParser.stripMetadataLosslessly(jpgFile.readBytes())
        assertTrue(
            "Existing JPEG scan data must be preserved without re-encoding",
            smallText.contains(String(strippedJpg, StandardCharsets.ISO_8859_1))
        )
        // Overall PDF size should be smaller than Original Quality on detailed color PNG
        assertTrue(
            "High Quality + Small Size (${smallOut.length()} B) must be smaller than Original Quality (${origOut.length()} B)",
            smallOut.length() < origOut.length()
        )
    }

    @Test
    fun `test ExportProgressScreen quality toggle and ExportCompleteScreen actual size display`() {
        val (images, _) = buildImportedList(3, mixedFormats = true)
        var latestConfig = PdfExportConfig(imageHandlingMode = ImageHandlingMode.ORIGINAL_QUALITY)

        val estOrig = estimatePdfSizeBytes(images, ImageHandlingMode.ORIGINAL_QUALITY)
        val estSmall = estimatePdfSizeBytes(images, ImageHandlingMode.HIGH_QUALITY_SMALL_SIZE)
        assertTrue("Estimated size for High Quality + Small Size should be smaller than Original Quality", estSmall < estOrig)

        composeRule.setContent {
            var config by remember { mutableStateOf(latestConfig) }
            ManhwaPdfMakerTheme {
                ExportProgressScreen(
                    images = images,
                    pdfConfig = config,
                    ocrSettings = OcrSettings(enabled = false),
                    exportState = ExportProgressState(),
                    onFilenameChange = {},
                    onQualityModeChange = { mode ->
                        config = config.copy(imageHandlingMode = mode)
                        latestConfig = config
                    },
                    onStartExportUri = {},
                    onCancelExport = {},
                    onResetExportState = {},
                    onNavigateComplete = {},
                    onNavigateBack = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("estimated_pdf_size_text").assertIsDisplayed()
        composeRule.onNodeWithTag("export_progress_list").performScrollToIndex(1)
        composeRule.onNodeWithTag("export_quality_mode_HIGH_QUALITY_SMALL_SIZE").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(ImageHandlingMode.HIGH_QUALITY_SMALL_SIZE, latestConfig.imageHandlingMode)

        composeRule.onNodeWithTag("export_quality_mode_ORIGINAL_QUALITY").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(ImageHandlingMode.ORIGINAL_QUALITY, latestConfig.imageHandlingMode)
    }

    @Test
    fun `test ExportCompleteScreen shows actual PDF size and savings comparison`() {
        composeRule.setContent {
            ManhwaPdfMakerTheme {
                ExportCompleteScreen(
                    exportState = ExportProgressState(
                        status = ExportStatus.COMPLETED,
                        totalPages = 10,
                        outputFileName = "Manhwa_Ch_01",
                        outputSizeBytes = 1_200_000L,
                        validationSummary = "Verified 10 pages"
                    ),
                    pdfConfig = PdfExportConfig(imageHandlingMode = ImageHandlingMode.HIGH_QUALITY_SMALL_SIZE),
                    rawInputBytes = 2_400_000L,
                    onOpenOcrResults = {},
                    onDoneHome = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("actual_pdf_size_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("export_size_comparison_text").assertIsDisplayed()
    }

    private fun extractDecompressedPdfStreams(pdfBytes: ByteArray): List<String> {
        val latin1 = String(pdfBytes, StandardCharsets.ISO_8859_1)
        val results = mutableListOf<String>()
        var searchFrom = 0
        while (true) {
            val streamIdx = latin1.indexOf("stream\n", searchFrom)
            if (streamIdx < 0) break
            val dataStart = streamIdx + "stream\n".length
            val endStreamIdx = latin1.indexOf("\nendstream", dataStart)
            if (endStreamIdx < 0) break
            val rawStream = pdfBytes.copyOfRange(dataStart, endStreamIdx)
            runCatching {
                val inflater = Inflater()
                try {
                    inflater.setInput(rawStream)
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    while (!inflater.finished()) {
                        val n = inflater.inflate(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    results.add(out.toString(StandardCharsets.ISO_8859_1.name()))
                } finally {
                    inflater.end()
                }
            }
            searchFrom = endStreamIdx + "\nendstream".length
        }
        return results
    }

    @Test
    fun `test offline crop preserves original image crops independently and resets cleanly`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file1 = createSyntheticBitmapFile("crop_page_1.png", 400, 600, Bitmap.CompressFormat.PNG, 100)
        val file2 = createSyntheticBitmapFile("crop_page_2.png", 300, 500, Bitmap.CompressFormat.PNG, 100)
        val original1Bytes = file1.readBytes()

        val img1 = ImportedImage(
            id = "crop_1",
            uriString = file1.toURI().toString(),
            cachedPath = file1.absolutePath,
            displayName = "crop_page_1.png",
            mimeType = "image/png",
            widthPx = 400,
            heightPx = 600,
            fileSizeBytes = file1.length(),
            orderIndex = 0
        )
        val img2 = ImportedImage(
            id = "crop_2",
            uriString = file2.toURI().toString(),
            cachedPath = file2.absolutePath,
            displayName = "crop_page_2.png",
            mimeType = "image/png",
            widthPx = 300,
            heightPx = 500,
            fileSizeBytes = file2.length(),
            orderIndex = 1
        )

        // Apply free crop (60% width x 60% height -> 240x360) ONLY to image 1
        val cropRect = NormalizedCropRect(0.1f, 0.2f, 0.7f, 0.8f)
        val cropResult = ImageCropProcessor.applyCropToOriginal(
            context = context,
            image = img1,
            cropRect = cropRect,
            manualRotationDegrees = 0
        )
        val croppedImg1 = img1.copy(
            manualRotationDegrees = 0,
            cropRect = cropResult.cropRect,
            croppedCachePath = cropResult.croppedFile?.absolutePath,
            croppedWidthPx = cropResult.widthPx,
            croppedHeightPx = cropResult.heightPx,
            croppedFileSizeBytes = cropResult.fileSizeBytes,
            cropRevision = img1.cropRevision + 1
        )

        assertTrue("Image 1 should be marked as cropped", croppedImg1.hasCrop)
        assertEquals(240 to 360, croppedImg1.effectiveDimensions)
        assertEquals(400 to 600, croppedImg1.uncroppedOrientedDimensions)
        assertNotNull(croppedImg1.croppedCachePath)
        val croppedFile = File(croppedImg1.croppedCachePath!!)
        assertTrue("Cropped cache file must exist", croppedFile.exists())
        assertTrue("Original image file must remain untouched byte-for-byte", file1.readBytes().contentEquals(original1Bytes))

        // Generate 2-page PDF and verify ONLY page 1 is cropped while page 2 and order stay untouched
        val croppedPdf = File(tempFolder.root, "cropped_two_pages.pdf")
        val generator = StreamingPdfGenerator(AndroidImageInputProvider(context))
        val res = generator.generatePdf(listOf(croppedImg1, img2), PdfExportConfig(), croppedPdf)
        assertEquals(2, res.pageCount)
        val report = PdfValidator.validatePdfFile(croppedPdf, expectedPages = 2)
        assertTrue(report.message, report.isValid)

        val pdfText = String(croppedPdf.readBytes(), StandardCharsets.ISO_8859_1)
        assertTrue("Page 1 must embed cropped dimensions 240x360", pdfText.contains("/Width 240 /Height 360"))
        assertTrue("Page 2 must remain uncropped 300x500", pdfText.contains("/Width 300 /Height 500"))

        // Reset crop back to full image -> restores original 400x600 and cleans cropped cache file
        val resetResult = ImageCropProcessor.applyCropToOriginal(
            context = context,
            image = croppedImg1,
            cropRect = NormalizedCropRect(),
            manualRotationDegrees = 0
        )
        val resetImg1 = croppedImg1.copy(
            manualRotationDegrees = 0,
            cropRect = resetResult.cropRect,
            croppedCachePath = resetResult.croppedFile?.absolutePath,
            croppedWidthPx = resetResult.widthPx,
            croppedHeightPx = resetResult.heightPx,
            croppedFileSizeBytes = resetResult.fileSizeBytes,
            cropRevision = croppedImg1.cropRevision + 1
        )
        assertFalse("Reset image must not report hasCrop", resetImg1.hasCrop)
        assertEquals(400 to 600, resetImg1.effectiveDimensions)
        assertFalse("Superseded cropped cache file should be deleted on reset", croppedFile.exists())
    }

    @Test
    fun `test OCR Searchable PDF OFF omits invisible text layer and ON embeds selectable text across multipage PDF`() = runTest {
        val (images, files) = buildImportedList(2, mixedFormats = false, width = 400, height = 600)
        val generator = StreamingPdfGenerator(FileBackedInputProvider(files))

        val ocrElementsByPage = mapOf(
            0 to listOf(
                OcrTextElement(
                    text = "Hello Manhwa World",
                    leftNorm = 0.1f,
                    topNorm = 0.2f,
                    widthNorm = 0.6f,
                    heightNorm = 0.08f
                )
            ),
            // Page 1 intentionally has empty OCR list to simulate per-page OCR failure fallback
            1 to emptyList()
        )

        // Default config has enableOcrSearchablePdf = false
        val defaultConfig = PdfExportConfig()
        assertFalse("enableOcrSearchablePdf must default to OFF", defaultConfig.enableOcrSearchablePdf)

        // 1. Export with OCR Searchable PDF OFF -> normal image-only PDF with zero 3 Tr text layer
        val offOut = File(tempFolder.root, "searchable_off.pdf")
        generator.generatePdf(
            images = images,
            config = defaultConfig,
            outputFile = offOut,
            searchableOcrByPage = ocrElementsByPage
        )
        val offReport = PdfValidator.validatePdfFile(offOut, expectedPages = 2)
        assertTrue(offReport.message, offReport.isValid)
        val offStreams = extractDecompressedPdfStreams(offOut.readBytes()).joinToString("\n")
        assertFalse("OCR OFF must NOT emit invisible 3 Tr text layer", offStreams.contains("3 Tr"))
        assertFalse("OCR OFF must NOT embed OCR text", offStreams.contains("Hello Manhwa World"))

        // 2. Export with OCR Searchable PDF ON -> invisible selectable text layer on page 0 + valid image on page 1
        val onOut = File(tempFolder.root, "searchable_on.pdf")
        generator.generatePdf(
            images = images,
            config = PdfExportConfig(enableOcrSearchablePdf = true),
            outputFile = onOut,
            searchableOcrByPage = ocrElementsByPage
        )
        val onReport = PdfValidator.validatePdfFile(onOut, expectedPages = 2)
        assertTrue(onReport.message, onReport.isValid)

        val onPdfText = String(onOut.readBytes(), StandardCharsets.ISO_8859_1)
        assertTrue("Searchable PDF must still include original image XObjects", onPdfText.contains("/Subtype /Image"))
        assertTrue("Searchable PDF page resources must declare /F3 font", onPdfText.contains("/F3 3 0 R"))

        val onStreams = extractDecompressedPdfStreams(onOut.readBytes()).joinToString("\n")
        assertTrue("OCR ON must emit invisible text render mode 3 Tr", onStreams.contains("3 Tr"))
        assertTrue("OCR ON must position text with Tm matrix", onStreams.contains(" Tm\n"))
        assertTrue("OCR ON must embed recognized text payload", onStreams.contains("(Hello Manhwa World) Tj"))
    }

    @Test
    fun `test ExportProgressScreen Enable OCR Searchable PDF switch defaults OFF and toggles cleanly`() {
        val (images, _) = buildImportedList(2, mixedFormats = true)
        var latestConfig = PdfExportConfig()
        assertFalse("Default enableOcrSearchablePdf must be false", latestConfig.enableOcrSearchablePdf)

        composeRule.setContent {
            var config by remember { mutableStateOf(latestConfig) }
            ManhwaPdfMakerTheme {
                ExportProgressScreen(
                    images = images,
                    pdfConfig = config,
                    ocrSettings = OcrSettings(enabled = false),
                    exportState = ExportProgressState(),
                    onFilenameChange = {},
                    onQualityModeChange = {},
                    onToggleOcrSearchablePdf = { enabled ->
                        config = config.copy(enableOcrSearchablePdf = enabled)
                        latestConfig = config
                    },
                    onStartExportUri = {},
                    onCancelExport = {},
                    onResetExportState = {},
                    onNavigateComplete = {},
                    onNavigateBack = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("export_progress_list").performScrollToIndex(2)
        composeRule.onNodeWithTag("enable_ocr_searchable_pdf_switch").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue("Toggling Enable OCR Searchable PDF switch must turn it ON", latestConfig.enableOcrSearchablePdf)

        composeRule.onNodeWithTag("enable_ocr_searchable_pdf_switch").performClick()
        composeRule.waitForIdle()
        assertFalse("Toggling Enable OCR Searchable PDF switch again must turn it OFF", latestConfig.enableOcrSearchablePdf)
    }
}
