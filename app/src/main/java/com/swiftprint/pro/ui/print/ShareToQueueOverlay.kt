package com.swiftprint.pro.ui.print

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swiftprint.pro.data.db.PresetEntity
import com.swiftprint.pro.data.prefs.BusinessSettings
import com.swiftprint.pro.domain.ColorMode
import com.swiftprint.pro.domain.PrintOptions
import com.swiftprint.pro.engine.pdf.PageThumbnail
import com.swiftprint.pro.ui.components.FormatUtils
import com.swiftprint.pro.ui.components.PresetChipRow
import com.swiftprint.pro.ui.components.ScrollableLiveSheetStrip
import com.swiftprint.pro.ui.components.ShimmerThumbnailPlaceholder
import com.swiftprint.pro.ui.theme.EmeraldSuccess
import kotlin.math.ceil

/**
 * Lightweight Quick Queue Overlay triggered by Android ACTION_SEND / ACTION_SEND_MULTIPLE:
 * - Defaults automatically to the user's Last-Used Settings / Preset
 * - Displays a LIVE, horizontally scrollable multi-page print preview of the shared PDF/image
 *   that updates instantaneously whenever you tap a Preset (B&W, Color, Duplex, Glossy, N-up, Watermark)!
 */
@Composable
fun ShareToQueueOverlay(
    fileCount: Int,
    documentTitle: String,
    totalDocPages: Int,
    previewThumbs: List<PageThumbnail>,
    isLoadingPreview: Boolean,
    presets: List<PresetEntity>,
    lastUsedPresetId: Long?,
    lastUsedPresetName: String,
    lastUsedOptions: PrintOptions,
    businessSettings: BusinessSettings,
    onConfirmQueue: (presetId: Long?, presetName: String, options: PrintOptions) -> Unit,
    onDismiss: () -> Unit
) {
    var activePresetId by remember(lastUsedPresetId) { mutableStateOf(lastUsedPresetId) }
    var activePresetName by remember(lastUsedPresetName) { mutableStateOf(lastUsedPresetName) }
    var activeOptions by remember(lastUsedOptions) { mutableStateOf(lastUsedOptions) }

    val nup = activeOptions.nupLayout.pagesPerSheet
    val totalSheets = remember(totalDocPages, nup) {
        ceil(totalDocPages.coerceAtLeast(1).toDouble() / nup.toDouble()).toInt().coerceAtLeast(1)
    }
    val listState = rememberLazyListState()
    val visibleSheet by remember(totalSheets) {
        derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceIn(1, totalSheets) }
    }
    val isColor = activeOptions.colorMode == ColorMode.COLOR
    val estCost = totalSheets * activeOptions.copies.coerceAtLeast(1) *
        (if (isColor) businessSettings.colorCostPerPage else businessSettings.bwCostPerPage)

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Quick Share to Print Queue") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (fileCount == 1 && documentTitle.isNotBlank()) documentTitle
                        else "$fileCount file(s) ready to print",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = EmeraldSuccess.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = FormatUtils.formatMoney(estCost, businessSettings.currencySymbol),
                            style = MaterialTheme.typography.labelMedium,
                            color = EmeraldSuccess,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }

                // Live Scrollable Multi-Page Final Print Preview right inside Quick Share!
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                )
                            )
                        )
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoadingPreview) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ShimmerThumbnailPlaceholder(modifier = Modifier.width(108.dp).height(150.dp))
                            ShimmerThumbnailPlaceholder(modifier = Modifier.width(108.dp).height(150.dp))
                        }
                    } else {
                        ScrollableLiveSheetStrip(
                            options = activeOptions,
                            activeThumbs = previewThumbs,
                            pageRotations = emptyMap(),
                            totalSheets = totalSheets,
                            listState = listState,
                            sheetHeight = 158.dp
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (totalSheets > 1) "Swipe preview • Sheet $visibleSheet of $totalSheets"
                        else "Live Preview • $totalSheets sheet",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${activeOptions.colorMode.label} • ${activeOptions.duplexMode.shortLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Active Settings Summary Banner
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "Preset: $activePresetName",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${activeOptions.colorMode.label} • ${activeOptions.paperSize.label} • ${activeOptions.mediaType.label} • ${activeOptions.nupLayout.label} • ${activeOptions.copies}x",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text("Switch Preset (Preview updates live):", style = MaterialTheme.typography.labelLarge)
                PresetChipRow(
                    presets = presets,
                    selectedPresetId = activePresetId,
                    onSelectPreset = { preset ->
                        activePresetId = preset.id
                        activePresetName = preset.name
                        activeOptions = preset.toPrintOptions()
                    }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmQueue(activePresetId, activePresetName, activeOptions) }
            ) {
                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add to Queue")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
