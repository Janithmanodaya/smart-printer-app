package com.swiftprint.pro.ui.print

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.swiftprint.pro.data.db.PresetEntity
import com.swiftprint.pro.domain.ColorMode
import com.swiftprint.pro.domain.CompressionProfile
import com.swiftprint.pro.domain.DuplexMode
import com.swiftprint.pro.domain.ImageFitMode
import com.swiftprint.pro.domain.MediaType
import com.swiftprint.pro.domain.NupLayout
import com.swiftprint.pro.domain.PaperSize
import com.swiftprint.pro.domain.PrintOptions
import com.swiftprint.pro.domain.PrintQualityMode
import com.swiftprint.pro.domain.WatermarkType
import com.swiftprint.pro.ui.components.FormatUtils
import com.swiftprint.pro.ui.components.PresetMiniPreviewCard
import com.swiftprint.pro.ui.theme.CoralError

/**
 * Full One-Click Preset Editor:
 * - Rename ANY preset (built-in or custom)
 * - Customize every print setting (color, paper, glossy media, duplex, quality, speed, layout, copies, watermark)
 * - "Save Changes" updates the preset in place; "Save as New" creates a new custom preset with those settings
 * - Supports deleting unwanted presets cleanly
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PresetEditorDialog(
    editingPreset: PresetEntity?,
    currentQuickPrintOptions: PrintOptions,
    canDelete: Boolean,
    onSaveChanges: (PresetEntity) -> Unit,
    onSaveAsNew: (name: String, iconKey: String, options: PrintOptions) -> Unit,
    onDelete: (PresetEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val isEditingExisting = editingPreset != null
    var name by remember(editingPreset) {
        mutableStateOf(editingPreset?.name ?: "")
    }
    var iconKey by remember(editingPreset) {
        mutableStateOf(editingPreset?.iconKey ?: "bolt")
    }
    var options by remember(editingPreset) {
        mutableStateOf(editingPreset?.toPrintOptions() ?: currentQuickPrintOptions)
    }

    val iconChoices = listOf(
        "bolt" to "Fast",
        "description" to "Doc",
        "menu_book" to "Duplex",
        "photo" to "Photo",
        "tune" to "Custom"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (isEditingExisting) "Edit One-Click Preset" else "Create Custom Preset")
                if (isEditingExisting && canDelete) {
                    IconButton(onClick = { onDelete(editingPreset!!) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete preset", tint = CoralError)
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Live Mini Preview showing exactly how this preset's final print will look!
                PresetMiniPreviewCard(options = options)

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Preset Name") },
                    placeholder = { Text("e.g. Shop Invoice B&W, Glossy Photo") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Quick Sync button to pull active Quick Print settings into this preset
                if (isEditingExisting) {
                    OutlinedButton(
                        onClick = { options = currentQuickPrintOptions },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy Current Quick Print Settings")
                    }
                }

                // Icon Picker
                EditorLabel("Icon")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    iconChoices.forEach { (key, label) ->
                        FilterChip(
                            selected = iconKey == key,
                            onClick = { iconKey = key },
                            leadingIcon = {
                                Icon(
                                    imageVector = FormatUtils.presetIcon(key),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(label) }
                        )
                    }
                }

                HorizontalDivider()

                // Color Mode
                EditorLabel("Color Mode")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ColorMode.entries.forEach { mode ->
                        FilterChip(
                            selected = options.colorMode == mode,
                            onClick = { options = options.copy(colorMode = mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }

                // Paper Size
                EditorLabel("Paper Size")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PaperSize.entries.forEach { size ->
                        FilterChip(
                            selected = options.paperSize == size,
                            onClick = { options = options.copy(paperSize = size) },
                            label = { Text(size.label) }
                        )
                    }
                }

                // Paper / Media Type
                EditorLabel("Paper / Glossy Media Type")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MediaType.entries.forEach { media ->
                        FilterChip(
                            selected = options.mediaType == media,
                            onClick = {
                                options = if (media.isPhotoMedia) {
                                    options.copy(
                                        mediaType = media,
                                        colorMode = ColorMode.COLOR,
                                        quality = PrintQualityMode.HIGH
                                    )
                                } else {
                                    options.copy(mediaType = media)
                                }
                            },
                            label = { Text(media.label) }
                        )
                    }
                }

                // Duplex
                EditorLabel("2-Sided / Duplex")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DuplexMode.entries.forEach { mode ->
                        FilterChip(
                            selected = options.duplexMode == mode,
                            onClick = { options = options.copy(duplexMode = mode) },
                            label = { Text(mode.shortLabel) }
                        )
                    }
                }

                // Quality
                EditorLabel("Print Quality")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PrintQualityMode.entries.forEach { q ->
                        FilterChip(
                            selected = options.quality == q,
                            onClick = { options = options.copy(quality = q) },
                            label = { Text(q.label) }
                        )
                    }
                }

                // Compression
                EditorLabel("PDF Speed Optimizer")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompressionProfile.entries.forEach { comp ->
                        FilterChip(
                            selected = options.compression == comp,
                            onClick = { options = options.copy(compression = comp) },
                            label = { Text(comp.label) }
                        )
                    }
                }

                // N-up Layout
                EditorLabel("Pages Per Sheet (N-up)")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NupLayout.entries.forEach { nup ->
                        FilterChip(
                            selected = options.nupLayout == nup,
                            onClick = { options = options.copy(nupLayout = nup) },
                            label = { Text(nup.label) }
                        )
                    }
                }

                // Image Fit Mode
                EditorLabel("Photo / Image Fit")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ImageFitMode.entries.forEach { fit ->
                        FilterChip(
                            selected = options.imageFitMode == fit,
                            onClick = { options = options.copy(imageFitMode = fit) },
                            label = { Text(fit.label) }
                        )
                    }
                }

                // Copies stepper
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Default Copies", style = MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { options = options.copy(copies = (options.copies - 1).coerceAtLeast(1)) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Remove, contentDescription = "Less")
                        }
                        Text(
                            text = "${options.copies}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        IconButton(
                            onClick = { options = options.copy(copies = (options.copies + 1).coerceAtMost(99)) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "More")
                        }
                    }
                }

                // Vivid Glossy Boost
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Vivid Glossy Boost", style = MaterialTheme.typography.titleSmall)
                    Switch(
                        checked = options.photoVividBoost,
                        onCheckedChange = { options = options.copy(photoVividBoost = it) }
                    )
                }

                // Watermark
                EditorLabel("Watermark / Stamp")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WatermarkType.entries.forEach { wm ->
                        FilterChip(
                            selected = options.watermark == wm,
                            onClick = { options = options.copy(watermark = wm) },
                            label = { Text(wm.label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isEditingExisting) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (name.isNotBlank()) {
                                    onSaveAsNew(name.trim(), iconKey, options)
                                }
                            },
                            enabled = name.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save as New", maxLines = 1)
                        }
                        Button(
                            onClick = {
                                if (name.isNotBlank() && editingPreset != null) {
                                    onSaveChanges(
                                        editingPreset.copy(
                                            name = name.trim(),
                                            iconKey = iconKey,
                                            colorMode = options.colorMode.name,
                                            duplexMode = options.duplexMode.name,
                                            paperSize = options.paperSize.name,
                                            mediaType = options.mediaType.name,
                                            imageFitMode = options.imageFitMode.name,
                                            photoVividBoost = options.photoVividBoost,
                                            quality = options.quality.name,
                                            compression = options.compression.name,
                                            nupLayout = options.nupLayout.name,
                                            copies = options.copies.coerceIn(1, 99),
                                            collate = options.collate,
                                            watermark = options.watermark.name,
                                            isBuiltIn = false
                                        )
                                    )
                                }
                            },
                            enabled = name.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save Changes", maxLines = 1)
                        }
                    }
                } else {
                    Button(
                        onClick = {
                            if (name.isNotBlank()) {
                                onSaveAsNew(name.trim(), iconKey, options)
                            }
                        },
                        enabled = name.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save New Preset")
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text("Cancel")
                }
            }
        }
    )
}

@Composable
private fun EditorLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
