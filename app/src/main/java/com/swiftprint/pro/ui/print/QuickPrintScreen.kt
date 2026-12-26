package com.swiftprint.pro.ui.print

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swiftprint.pro.data.db.PresetEntity
import com.swiftprint.pro.data.db.SavedDraftEntity
import com.swiftprint.pro.domain.PrintOptions
import com.swiftprint.pro.ui.QuickPrintDraftState
import com.swiftprint.pro.ui.components.FormatUtils
import com.swiftprint.pro.ui.components.PresetChipRow
import com.swiftprint.pro.ui.components.ShimmerThumbnailPlaceholder
import com.swiftprint.pro.ui.theme.AmberWarning
import com.swiftprint.pro.ui.theme.CoralError
import com.swiftprint.pro.ui.theme.EmeraldSuccess
import com.swiftprint.pro.ui.theme.IndigoPrimary
import java.io.File

@Composable
fun QuickPrintScreen(
    draft: QuickPrintDraftState,
    presets: List<PresetEntity>,
    savedDrafts: List<SavedDraftEntity>,
    instantQueueEnabled: Boolean,
    onPickUris: (List<Uri>, Boolean) -> Unit,
    onLoadSavedDraft: (SavedDraftEntity) -> Unit,
    onDeleteSavedDraft: (SavedDraftEntity) -> Unit,
    onClearDraft: () -> Unit,
    onToggleExcludePage: (Int) -> Unit,
    onRotatePage: (Int) -> Unit,
    onSelectPreset: (PresetEntity) -> Unit,
    onSavePreset: (String) -> Unit,
    onUpdateOptions: ((PrintOptions) -> PrintOptions) -> Unit,
    onPrintOrQueue: () -> Unit,
    onSystemPrint: () -> Unit,
    onOpenIdCardTool: () -> Unit
) {
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var newPresetName by remember { mutableStateOf("") }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onPickUris(uris, false)
    }

    val glossyPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onPickUris(uris, true)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Quick Print", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        if (instantQueueEnabled) "1-Tap Instant Queue Mode Active" else "Select PDF/Images → Tap Preset → Print",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (instantQueueEnabled) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { glossyPhotoPicker.launch(arrayOf("image/*")) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Glossy")
                    }
                    OutlinedButton(
                        onClick = onOpenIdCardTool,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Badge, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ID 2-in-1")
                    }
                }
            }
        }

        // 5-Day Temporary Draft & Pre-Compressed Cache Vault
        if (savedDrafts.isNotEmpty()) {
            item {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.FolderSpecial,
                                contentDescription = null,
                                tint = IndigoPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("5-Day Saved Drafts (No Re-Compress)", style = MaterialTheme.typography.titleSmall)
                        }
                        Text(
                            "${savedDrafts.size} saved",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(savedDrafts, key = { it.id }) { itemDraft ->
                            val hasPreCompressed = !itemDraft.optimizedFilePath.isNullOrBlank() &&
                                File(itemDraft.optimizedFilePath).exists()
                            Card(
                                modifier = Modifier
                                    .width(210.dp)
                                    .clickable { onLoadSavedDraft(itemDraft) },
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = itemDraft.documentName,
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = { onDeleteSavedDraft(itemDraft) },
                                            modifier = Modifier.size(22.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = "Delete draft",
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${itemDraft.pageCount} pg • ${FormatUtils.formatBytes(itemDraft.originalSizeBytes)} • ${itemDraft.remainingDays()}d left",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = (if (itemDraft.wasPrinted) EmeraldSuccess else AmberWarning).copy(alpha = 0.14f)
                                        ) {
                                            Text(
                                                text = if (itemDraft.wasPrinted) "Printed" else "Draft",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (itemDraft.wasPrinted) EmeraldSuccess else AmberWarning,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        if (hasPreCompressed) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = IndigoPrimary.copy(alpha = 0.14f)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(
                                                        Icons.Default.Bolt,
                                                        contentDescription = null,
                                                        tint = IndigoPrimary,
                                                        modifier = Modifier.size(11.dp)
                                                    )
                                                    Spacer(Modifier.width(2.dp))
                                                    Text(
                                                        text = "Compressed",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = IndigoPrimary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // File Picker / Selected Documents Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                if (draft.documents.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                docPicker.launch(arrayOf("application/pdf", "image/*"))
                            }
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (draft.isIngesting) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(10.dp))
                            Text("Loading documents...", style = MaterialTheme.typography.bodyMedium)
                        } else {
                            Icon(
                                Icons.Default.FileOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text("Tap to Pick PDF(s) or Images", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Select 1 or multiple files for instant batch queuing",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    val primary = draft.primaryDocument!!
                    val totalSize = draft.documents.sumOf { it.fileSizeBytes }
                    val activePages = (primary.pageCount - draft.excludedPagesZeroBased.size).coerceAtLeast(1)
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (draft.documents.size == 1) primary.displayName
                                    else "${draft.documents.size} Files Selected (${primary.displayName} +${draft.documents.size - 1})",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$activePages/${primary.pageCount} pages selected • ${FormatUtils.formatBytes(totalSize)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row {
                                TextButton(onClick = { docPicker.launch(arrayOf("application/pdf", "image/*")) }) {
                                    Text("Change")
                                }
                                IconButton(onClick = onClearDraft) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear")
                                }
                            }
                        }

                        // Compression Savings Pill
                        val savings = draft.estimatedSavingsPercent()
                        if (savings > 0) {
                            Spacer(Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = EmeraldSuccess.copy(alpha = 0.14f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.Compress,
                                        contentDescription = null,
                                        tint = EmeraldSuccess,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Smart Optimizer: ${FormatUtils.formatBytes(totalSize)} → ~${FormatUtils.formatBytes(draft.estimatedOptimizedBytes())} (-$savings% faster Wi-Fi spool)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = EmeraldSuccess,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        // Pre-Print Page Thumbnail Picker (Tap to exclude blank pages / Rotate 90°)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Tap a page to exclude blank/unwanted pages, or rotate 90°",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))

                        if (draft.isLoadingThumbnails) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                repeat(4) {
                                    ShimmerThumbnailPlaceholder(
                                        modifier = Modifier
                                            .width(86.dp)
                                            .height(118.dp)
                                    )
                                }
                            }
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(draft.thumbnails, key = { it.pageIndex }) { thumb ->
                                    val isExcluded = thumb.pageIndex in draft.excludedPagesZeroBased
                                    val rotation = (draft.pageRotations[thumb.pageIndex] ?: 0).toFloat()
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(
                                            modifier = Modifier
                                                .width(86.dp)
                                                .height(118.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .border(
                                                    width = 2.dp,
                                                    color = if (isExcluded) CoralError else MaterialTheme.colorScheme.primary,
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                                .clickable { onToggleExcludePage(thumb.pageIndex) }
                                        ) {
                                            Image(
                                                bitmap = thumb.bitmap.asImageBitmap(),
                                                contentDescription = "Page ${thumb.pageIndex + 1}",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .alpha(if (isExcluded) 0.30f else 1f)
                                                    .rotate(rotation)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(4.dp)
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.White),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = if (isExcluded) Icons.Default.Close else Icons.Default.CheckCircle,
                                                    contentDescription = null,
                                                    tint = if (isExcluded) CoralError else EmeraldSuccess,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            Surface(
                                                modifier = Modifier
                                                    .align(Alignment.BottomStart)
                                                    .padding(4.dp),
                                                shape = RoundedCornerShape(6.dp),
                                                color = Color.Black.copy(alpha = 0.65f)
                                            ) {
                                                Text(
                                                    text = "P.${thumb.pageIndex + 1}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = Color.White,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { onRotatePage(thumb.pageIndex) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.RotateRight,
                                                contentDescription = "Rotate page",
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // One-Click Saved Presets Carousel
        item {
            Text("One-Click Saved Presets", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            PresetChipRow(
                presets = presets,
                selectedPresetId = draft.selectedPresetId,
                onSelectPreset = onSelectPreset,
                onAddPresetClick = { showSavePresetDialog = true }
            )
        }

        // Collapsible Quick Options Panel
        item {
            QuickOptionsPanel(
                options = draft.options,
                onUpdateOptions = onUpdateOptions
            )
        }

        // Primary CTA Row
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onPrintOrQueue,
                    enabled = draft.documents.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.Print, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (draft.documents.size > 1) {
                            "Add ${draft.documents.size} Files to Background Queue"
                        } else {
                            "Print / Add to Queue"
                        },
                        style = MaterialTheme.typography.titleSmall
                    )
                }
                if (draft.documents.size == 1) {
                    OutlinedButton(
                        onClick = onSystemPrint,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Use Android System Print Fallback")
                    }
                }
            }
        }
    }

    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            title = { Text("Save Quick Preset") },
            text = {
                OutlinedTextField(
                    value = newPresetName,
                    onValueChange = { newPresetName = it },
                    label = { Text("Preset Name (e.g. Invoice B&W Fast)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSavePreset(newPresetName)
                        newPresetName = ""
                        showSavePresetDialog = false
                    },
                    enabled = newPresetName.isNotBlank()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) { Text("Cancel") }
            }
        )
    }
}
