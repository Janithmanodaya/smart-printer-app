package com.swiftprint.pro.ui.print

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.swiftprint.pro.domain.ColorMode
import com.swiftprint.pro.domain.CompressionProfile
import com.swiftprint.pro.domain.DuplexMode
import com.swiftprint.pro.domain.ImageFitMode
import com.swiftprint.pro.domain.MediaType
import com.swiftprint.pro.domain.NupLayout
import com.swiftprint.pro.domain.PageRangeMode
import com.swiftprint.pro.domain.PaperSize
import com.swiftprint.pro.domain.PrintOptions
import com.swiftprint.pro.domain.PrintQualityMode
import com.swiftprint.pro.domain.WatermarkType

/**
 * Ergonomic, organized Quick Print Settings Card:
 * - Always-visible Top Quick Strip: Instant B&W/Color toggle, Copies stepper, and Paper/Media badge.
 * - Clean 3-tab expandable drawer ("Paper & Ink", "Layout & Photo", "Speed & Stamp") with zero visual clutter.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickOptionsPanel(
    options: PrintOptions,
    onUpdateOptions: ((PrintOptions) -> PrintOptions) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    var activeTab by remember { mutableIntStateOf(0) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Instant 1-Tap Essential Controls (Always visible!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Color / B&W Segmented Toggle
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(modifier = Modifier.padding(3.dp)) {
                        listOf(
                            ColorMode.BLACK_AND_WHITE to "B&W",
                            ColorMode.COLOR to "Color"
                        ).forEach { (mode, label) ->
                            val selected = options.colorMode == mode
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                                    .clickable { onUpdateOptions { it.copy(colorMode = mode) } }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                // Inline Copies Stepper
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        IconButton(
                            onClick = { onUpdateOptions { it.copy(copies = (it.copies - 1).coerceAtLeast(1)) } },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Default.Remove, contentDescription = "Less copies", modifier = Modifier.size(16.dp))
                        }
                        Text(
                            text = "${options.copies}x",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                        IconButton(
                            onClick = { onUpdateOptions { it.copy(copies = (it.copies + 1).coerceAtMost(99)) } },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "More copies", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Compact Summary Row + Expand Trigger
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.Default.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = if (expanded) "Hide Advanced Print Options" else "Paper, Glossy, Duplex & Speed",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "${options.paperSize.label} • ${options.mediaType.label} • ${options.duplexMode.shortLabel} • ${options.compression.label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = "Expand options"
                )
            }

            // Categorized 3-Tab Options Drawer
            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    TabRow(
                        selectedTabIndex = activeTab,
                        containerColor = Color.Transparent
                    ) {
                        Tab(
                            selected = activeTab == 0,
                            onClick = { activeTab = 0 },
                            text = { Text("Paper & Ink", maxLines = 1) }
                        )
                        Tab(
                            selected = activeTab == 1,
                            onClick = { activeTab = 1 },
                            text = { Text("Layout & Photo", maxLines = 1) }
                        )
                        Tab(
                            selected = activeTab == 2,
                            onClick = { activeTab = 2 },
                            text = { Text("Speed & Stamp", maxLines = 1) }
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    when (activeTab) {
                        0 -> {
                            OptionSectionLabel("Paper Size")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PaperSize.entries.forEach { size ->
                                    FilterChip(
                                        selected = options.paperSize == size,
                                        onClick = { onUpdateOptions { it.copy(paperSize = size) } },
                                        label = { Text(size.label) }
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            OptionSectionLabel("Paper / Media Type (Glossy & Photo)")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MediaType.entries.forEach { media ->
                                    FilterChip(
                                        selected = options.mediaType == media,
                                        onClick = {
                                            onUpdateOptions {
                                                if (media.isPhotoMedia) {
                                                    it.copy(
                                                        mediaType = media,
                                                        colorMode = ColorMode.COLOR,
                                                        quality = PrintQualityMode.HIGH
                                                    )
                                                } else {
                                                    it.copy(mediaType = media)
                                                }
                                            }
                                        },
                                        label = { Text(media.label) }
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            OptionSectionLabel("2-Sided / Duplex Mode")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DuplexMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = options.duplexMode == mode,
                                        onClick = { onUpdateOptions { it.copy(duplexMode = mode) } },
                                        label = { Text(mode.shortLabel) }
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            OptionSectionLabel("Print Quality")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PrintQualityMode.entries.forEach { q ->
                                    FilterChip(
                                        selected = options.quality == q,
                                        onClick = { onUpdateOptions { it.copy(quality = q) } },
                                        label = { Text(q.label) }
                                    )
                                }
                            }
                        }

                        1 -> {
                            OptionSectionLabel("Pages Per Sheet (N-up)")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NupLayout.entries.forEach { layout ->
                                    FilterChip(
                                        selected = options.nupLayout == layout,
                                        onClick = { onUpdateOptions { it.copy(nupLayout = layout) } },
                                        label = { Text(layout.label) }
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            OptionSectionLabel("Page Range")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PageRangeMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = options.pageRangeMode == mode,
                                        onClick = { onUpdateOptions { it.copy(pageRangeMode = mode) } },
                                        label = { Text(mode.label) }
                                    )
                                }
                            }
                            if (options.pageRangeMode == PageRangeMode.CUSTOM) {
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = options.customPageRange,
                                    onValueChange = { text -> onUpdateOptions { it.copy(customPageRange = text) } },
                                    label = { Text("Custom pages (e.g. 1-3, 5, 8-10)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            Spacer(Modifier.height(10.dp))
                            OptionSectionLabel("Image / Glossy Photo Fit")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ImageFitMode.entries.forEach { fit ->
                                    FilterChip(
                                        selected = options.imageFitMode == fit,
                                        onClick = {
                                            onUpdateOptions {
                                                if (fit == ImageFitMode.TRUE_PHOTO_4X6) {
                                                    it.copy(imageFitMode = fit, paperSize = PaperSize.PHOTO_4X6)
                                                } else {
                                                    it.copy(imageFitMode = fit)
                                                }
                                            }
                                        },
                                        label = { Text(fit.label) }
                                    )
                                }
                            }

                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Vivid Glossy Photo Boost", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Richer color & contrast for glossy photo paper",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = options.photoVividBoost,
                                    onCheckedChange = { checked -> onUpdateOptions { it.copy(photoVividBoost = checked) } }
                                )
                            }
                        }

                        2 -> {
                            OptionSectionLabel("Smart PDF Speed Optimizer")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CompressionProfile.entries.forEach { profile ->
                                    FilterChip(
                                        selected = options.compression == profile,
                                        onClick = { onUpdateOptions { it.copy(compression = profile) } },
                                        label = { Text(profile.label) }
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            OptionSectionLabel("Watermark / Footer Stamp")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                WatermarkType.entries.forEach { wm ->
                                    FilterChip(
                                        selected = options.watermark == wm,
                                        onClick = { onUpdateOptions { it.copy(watermark = wm) } },
                                        label = { Text(wm.label) }
                                    )
                                }
                            }

                            Spacer(Modifier.height(8.dp))
                            HorizontalDivider()
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("Collate Multi-Copy Sets", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Print 1-2-3, 1-2-3 instead of 1-1, 2-2, 3-3",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = options.collate,
                                    onCheckedChange = { checked -> onUpdateOptions { it.copy(collate = checked) } }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 4.dp)
    )
}
