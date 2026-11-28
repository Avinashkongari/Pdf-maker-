package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.ExportProgressState
import com.example.model.ExportStatus
import com.example.model.ImageHandlingMode
import com.example.model.ImportedImage
import com.example.model.OcrSettings
import com.example.model.PdfExportConfig
import com.example.model.estimatePdfSizeBytes
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.formatFileSize
import com.example.ui.theme.CharcoalOutline
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.CharcoalSurfaceHigh
import com.example.ui.theme.ErrorContainerDark
import com.example.ui.theme.ErrorCoral
import com.example.ui.theme.TealTertiary
import com.example.ui.theme.VioletPrimary
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportProgressScreen(
    images: List<ImportedImage>,
    pdfConfig: PdfExportConfig,
    ocrSettings: OcrSettings,
    exportState: ExportProgressState,
    onFilenameChange: (String) -> Unit,
    onQualityModeChange: (ImageHandlingMode) -> Unit = {},
    onToggleOcrSearchablePdf: (Boolean) -> Unit = {},
    onStartExportUri: (Uri) -> Unit,
    onCancelExport: () -> Unit,
    onResetExportState: () -> Unit,
    onNavigateComplete: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(exportState.status) {
        if (exportState.status == ExportStatus.COMPLETED) {
            onNavigateComplete()
        }
    }

    val safCreatePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            onStartExportUri(uri)
        }
    }

    val isRunning = exportState.status == ExportStatus.RUNNING || exportState.status == ExportStatus.VALIDATING
    val rawInputBytes = remember(images) { images.sumOf { it.effectiveFileSizeBytes } }
    val estimatedPdfBytes = remember(images, pdfConfig.imageHandlingMode) {
        estimatePdfSizeBytes(images, pdfConfig.imageHandlingMode)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("export_progress_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = CharcoalSurface),
                border = BorderStroke(1.dp, CharcoalOutline)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionHeader(
                        title = "Export Single PDF",
                        subtitle = if (pdfConfig.imageHandlingMode == ImageHandlingMode.HIGH_QUALITY_SMALL_SIZE) {
                            "High-quality compact writer • SAF verified"
                        } else {
                            "Streaming lossless writer • SAF verified"
                        },
                        icon = Icons.Default.PictureAsPdf
                    )

                    OutlinedTextField(
                        value = pdfConfig.outputFileName,
                        onValueChange = { raw ->
                            val clean = raw.replace(Regex("[\\\\/:*?\"<>|]"), "")
                            onFilenameChange(clean)
                        },
                        label = { Text("PDF File Name") },
                        suffix = { Text(".pdf") },
                        enabled = !isRunning,
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("export_filename_input")
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusPill(text = "${images.size} Pages")
                        StatusPill(
                            text = pdfConfig.imageHandlingMode.title,
                            containerColor = CharcoalSurfaceHigh,
                            contentColor = if (pdfConfig.imageHandlingMode == ImageHandlingMode.HIGH_QUALITY_SMALL_SIZE) {
                                TealTertiary
                            } else {
                                VioletPrimary
                            }
                        )
                        StatusPill(
                            text = if (pdfConfig.enableOcrSearchablePdf) {
                                "Searchable OCR ON"
                            } else if (ocrSettings.enabled) {
                                "Text OCR ON"
                            } else {
                                "OCR OFF"
                            },
                            containerColor = CharcoalSurfaceHigh,
                            contentColor = if (pdfConfig.enableOcrSearchablePdf) {
                                TealTertiary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    Text(
                        text = "Raw Input: ${formatFileSize(rawInputBytes)} • Page Size: ${pdfConfig.pageSizePreset.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (images.isNotEmpty()) {
                        Text(
                            text = "Estimated PDF Size: ~${formatFileSize(estimatedPdfBytes)}",
                            style = MaterialTheme.typography.labelLarge,
                            color = TealTertiary,
                            modifier = Modifier.testTag("estimated_pdf_size_text")
                        )
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = CharcoalSurface),
                border = BorderStroke(1.dp, CharcoalOutline)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SectionHeader(
                        title = "Export Quality",
                        subtitle = "Original resolution preserved • Zero filters",
                        icon = Icons.Default.HighQuality
                    )

                    ImageHandlingMode.entries.forEach { mode ->
                        val selected = pdfConfig.imageHandlingMode == mode
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) VioletPrimary.copy(alpha = 0.14f) else CharcoalSurfaceHigh
                            ),
                            border = BorderStroke(
                                1.dp,
                                if (selected) VioletPrimary else CharcoalOutline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = !isRunning) { onQualityModeChange(mode) }
                                .testTag("export_quality_mode_${mode.name}")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                RadioButton(
                                    selected = selected,
                                    enabled = !isRunning,
                                    onClick = { onQualityModeChange(mode) }
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = if (mode == ImageHandlingMode.ORIGINAL_QUALITY) {
                                                "${mode.title} (Default)"
                                            } else {
                                                mode.title
                                            },
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        if (mode == ImageHandlingMode.HIGH_QUALITY_SMALL_SIZE) {
                                            StatusPill(
                                                text = "SMALLER PDF",
                                                containerColor = TealTertiary.copy(alpha = 0.16f),
                                                contentColor = TealTertiary
                                            )
                                        }
                                    }
                                    Text(
                                        text = mode.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = CharcoalSurface),
                border = BorderStroke(
                    1.dp,
                    if (pdfConfig.enableOcrSearchablePdf) TealTertiary else CharcoalOutline
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionHeader(
                            title = "Enable OCR Searchable PDF",
                            subtitle = if (pdfConfig.enableOcrSearchablePdf) {
                                "ON — Adds an invisible selectable text layer offline while keeping original images intact"
                            } else {
                                "OFF — Exports normal image-based PDF without an OCR text layer"
                            },
                            icon = Icons.Default.DocumentScanner,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = pdfConfig.enableOcrSearchablePdf,
                            enabled = !isRunning,
                            onCheckedChange = onToggleOcrSearchablePdf,
                            modifier = Modifier.testTag("enable_ocr_searchable_pdf_switch")
                        )
                    }
                    StatusPill(
                        text = if (pdfConfig.enableOcrSearchablePdf) {
                            "Offline ML Kit • Searchable & selectable text • Original image quality preserved"
                        } else {
                            "Default OFF • Fast normal PDF export"
                        },
                        containerColor = CharcoalSurfaceHigh,
                        contentColor = if (pdfConfig.enableOcrSearchablePdf) {
                            TealTertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }

        if (isRunning) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = CharcoalSurface),
                    border = BorderStroke(1.dp, VioletPrimary)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        val pct = (exportState.progressFraction * 100f).roundToInt().coerceIn(0, 100)
                        CircularProgressIndicator(
                            progress = { exportState.progressFraction },
                            modifier = Modifier.size(72.dp),
                            strokeWidth = 6.dp
                        )
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.headlineMedium,
                            color = VioletPrimary
                        )
                        Text(
                            text = exportState.phaseLabel,
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (exportState.totalPages > 0) {
                            Text(
                                text = "Processing page ${exportState.currentPage} of ${exportState.totalPages}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        LinearProgressIndicator(
                            progress = { exportState.progressFraction },
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedButton(
                            onClick = onCancelExport,
                            border = BorderStroke(1.dp, ErrorCoral.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cancel_export_button")
                        ) {
                            Icon(Icons.Default.Cancel, contentDescription = null, tint = ErrorCoral, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Cancel Export", color = ErrorCoral)
                        }
                    }
                }
            }
        } else if (exportState.status == ExportStatus.FAILED || exportState.status == ExportStatus.CANCELLED) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = ErrorContainerDark),
                    border = BorderStroke(1.dp, ErrorCoral)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = ErrorCoral)
                            Text(
                                text = if (exportState.status == ExportStatus.CANCELLED) "Export Cancelled" else "Export Failed",
                                style = MaterialTheme.typography.titleMedium,
                                color = ErrorCoral
                            )
                        }
                        Text(
                            text = exportState.errorMessage ?: "Unable to finish export.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onResetExportState()
                                    onNavigateBack()
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Back")
                            }
                            Button(
                                onClick = {
                                    onResetExportState()
                                    val fileName = "${pdfConfig.outputFileName.ifBlank { "Manhwa_PDF" }}.pdf"
                                    safCreatePdfLauncher.launch(fileName)
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Retry Export")
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = CharcoalSurfaceHigh),
                    border = BorderStroke(1.dp, CharcoalOutline)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Ready to Generate",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "You will pick the destination folder via Android Storage Access Framework. The PDF is verified page-by-page before reporting success.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                val fileName = "${pdfConfig.outputFileName.ifBlank { "Manhwa_PDF" }}.pdf"
                                safCreatePdfLauncher.launch(fileName)
                            },
                            enabled = images.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = VioletPrimary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("choose_saf_export_button")
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Choose Save Location & Export")
                        }
                    }
                }
            }
        }
    }
}
