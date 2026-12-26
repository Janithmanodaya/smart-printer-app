package com.swiftprint.pro.ui.print

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.swiftprint.pro.data.db.PresetEntity
import com.swiftprint.pro.ui.components.PresetChipRow

/**
 * Lightweight Quick Queue Overlay triggered by Android ACTION_SEND / ACTION_SEND_MULTIPLE
 * from WhatsApp, Telegram, Gmail, Chrome, or File Manager — queues files cleanly without
 * ever disrupting a currently printing job.
 */
@Composable
fun ShareToQueueOverlay(
    fileCount: Int,
    presets: List<PresetEntity>,
    onConfirmQueue: (PresetEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedPreset by remember(presets) { mutableStateOf(presets.firstOrNull()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Quick Share to Print Queue") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "$fileCount file(s) ready to add to your background queue without interrupting any active print job.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Text("Choose One-Click Preset:", style = MaterialTheme.typography.labelLarge)
                PresetChipRow(
                    presets = presets,
                    selectedPresetId = selectedPreset?.id,
                    onSelectPreset = { selectedPreset = it }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { selectedPreset?.let(onConfirmQueue) },
                enabled = selectedPreset != null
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
