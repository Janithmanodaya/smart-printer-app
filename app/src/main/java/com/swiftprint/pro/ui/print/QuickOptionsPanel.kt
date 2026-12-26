package com.swiftprint.pro.ui.print

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickOptionsPanel(
    options: PrintOptions,
    onUpdateOptions: ((PrintOptions) -> PrintOptions) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(true) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("Quick Print Options", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${options.colorMode.label} • ${options.duplexMode.shortLabel} • ${options.paperSize.label} • ${options.copies}x",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = "Toggle options"
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    HorizontalDivider()
                    Spacer(Modifier.height(10.dp))

                    // Color Mode
                    OptionSectionLabel("Color Mode")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ColorMode.entries.forEach { mode ->
                            FilterChip(
                                selected = options.colorMode == mode,
                                onClick = { onUpdateOptions { it.copy(colorMode = mode) } },
                                label = { Text(mode.label) }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Duplex Mode
                    OptionSectionLabel("2-Sided / Duplex")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DuplexMode.entries.forEach { mode ->
                            FilterChip(
                                selected = options.duplexMode == mode,
                                onClick = { onUpdateOptions { it.copy(duplexMode = mode) } },
                                label = { Text(mode.shortLabel) }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Paper Size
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

                    Spacer(Modifier.height(8.dp))

                    // Paper / Media Type (Plain, Glossy Photo, Semi-Gloss, Matte, Cardstock)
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

                    Spacer(Modifier.height(8.dp))

                    // Photo / Image Layout Mode
                    OptionSectionLabel("Image / Photo Print Layout")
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Vivid Glossy Photo Boost", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Enhances color richness & contrast for glossy photo paper",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = options.photoVividBoost,
                            onCheckedChange = { checked -> onUpdateOptions { it.copy(photoVividBoost = checked) } }
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    // Quality & Layout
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

                    Spacer(Modifier.height(8.dp))

                    // Smart PDF Optimization
                    OptionSectionLabel("Smart PDF Optimizer")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompressionProfile.entries.forEach { profile ->
                            FilterChip(
                                selected = options.compression == profile,
                                onClick = { onUpdateOptions { it.copy(compression = profile) } },
                                label = { Text(profile.label) }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // N-up Layout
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

                    Spacer(Modifier.height(8.dp))

                    // Copies & Collate
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Copies", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.width(8.dp))
                            IconButton(
                                onClick = { onUpdateOptions { it.copy(copies = (it.copies - 1).coerceAtLeast(1)) } },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = "Decrease copies")
                            }
                            Text(
                                text = "${options.copies}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            IconButton(
                                onClick = { onUpdateOptions { it.copy(copies = (it.copies + 1).coerceAtMost(99)) } },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Increase copies")
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Collate", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.width(6.dp))
                            Switch(
                                checked = options.collate,
                                onCheckedChange = { checked -> onUpdateOptions { it.copy(collate = checked) } }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Page Range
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

                    Spacer(Modifier.height(8.dp))

                    // Watermark / Footer Stamp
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
