package com.swiftprint.pro.ui.print

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.swiftprint.pro.data.db.PresetEntity
import com.swiftprint.pro.domain.PrintOptions
import com.swiftprint.pro.ui.components.PresetChipRow

/**
 * Lightweight Quick Queue Overlay triggered by Android ACTION_SEND / ACTION_SEND_MULTIPLE.
 * Defaults automatically to the user's Last-Used Settings / Preset so they can tap "Add to Queue"
 * immediately without having to re-select a preset, or switch presets in 1 tap.
 */
@Composable
fun ShareToQueueOverlay(
    fileCount: Int,
    presets: List<PresetEntity>,
    lastUsedPresetId: Long?,
    lastUsedPresetName: String,
    lastUsedOptions: PrintOptions,
    onConfirmQueue: (presetId: Long?, presetName: String, options: PrintOptions) -> Unit,
    onDismiss: () -> Unit
) {
    var activePresetId by remember(lastUsedPresetId) { mutableStateOf(lastUsedPresetId) }
    var activePresetName by remember(lastUsedPresetName) { mutableStateOf(lastUsedPresetName) }
    var activeOptions by remember(lastUsedOptions) { mutableStateOf(lastUsedOptions) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Quick Share to Print Queue") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "$fileCount file(s) ready to queue cleanly in the background.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "Active Settings: $activePresetName",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${activeOptions.colorMode.label} • ${activeOptions.paperSize.label} • ${activeOptions.mediaType.label} • ${activeOptions.copies}x",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text("Or switch preset (optional):", style = MaterialTheme.typography.labelLarge)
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
