package com.swiftprint.pro.ui.print

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swiftprint.pro.data.db.PresetEntity
import com.swiftprint.pro.data.db.PrinterProfileEntity
import com.swiftprint.pro.data.db.SavedDraftEntity
import com.swiftprint.pro.data.prefs.BusinessSettings
import com.swiftprint.pro.domain.PrintOptions
import com.swiftprint.pro.domain.PrinterLiveStatus
import com.swiftprint.pro.ui.QuickPrintDraftState
import com.swiftprint.pro.ui.components.FormatUtils
import com.swiftprint.pro.ui.components.LiveFinalPrintPreviewCard
import com.swiftprint.pro.ui.components.PresetChipRow
import com.swiftprint.pro.ui.components.ShimmerThumbnailPlaceholder
import com.swiftprint.pro.ui.components.TintedIconBadge
import com.swiftprint.pro.ui.theme.AmberWarning
import com.swiftprint.pro.ui.theme.CoralError
import com.swiftprint.pro.ui.theme.EmeraldSuccess
import com.swiftprint.pro.ui.theme.IndigoPrimary
import java.io.File

@Composable
fun QuickPrintScreen(
    printers: List<PrinterProfileEntity>,
    liveStatuses: Map<Long, PrinterLiveStatus>,
    draft: QuickPrintDraftState,
    presets: List<PresetEntity>,
    savedDrafts: List<SavedDraftEntity>,
    businessSettings: BusinessSettings,
    instantQueueEnabled: Boolean,
    onSelectDefaultPrinter: (Long) -> Unit,
    onOpenPrinterManager: () -> Unit,
    onPickUris: (List<Uri>, Boolean) -> Unit,
    onLoadSavedDraft: (SavedDraftEntity) -> Unit,
    onDeleteSavedDraft: (SavedDraftEntity) -> Unit,
    onClearDraft: () -> Unit,
    onToggleExcludePage: (Int) -> Unit,
    onRotatePage: (Int) -> Unit,
    onSelectPreset: (PresetEntity) -> Unit,
    onUpdatePreset: (PresetEntity) -> Unit,
    onSaveNewPreset: (name: String, iconKey: String, options: PrintOptions) -> Unit,
    onDeletePreset: (PresetEntity) -> Unit,
    onUpdateOptions: ((PrintOptions) -> PrintOptions) -> Unit,
    onPrintOrQueue: () -> Unit,
    onSystemPrint: () -> Unit,
    onOpenIdCardTool: () -> Unit
) {
    var showPresetEditor by remember { mutableStateOf(false) }
    var editingPreset by remember { mutableStateOf<PresetEntity?>(null) }
    var printerDropdownExpanded by remember { mutableStateOf(false) }

    val activePrinter = printers.firstOrNull { it.isDefault } ?: printers.firstOrNull()
    val liveStatus = activePrinter?.let { liveStatuses[it.id] }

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Clean Header + Active Printer Selector Pill
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Quick Print", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            if (instantQueueEnabled) "1-Tap Instant Queue Active"
                            else "Pick file → Choose preset → Print",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (instantQueueEnabled) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box {
                        val isOnline = liveStatus?.isOnline == true
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 2.dp,
                            modifier = Modifier.clickable {
                                if (printers.isNotEmpty()) printerDropdownExpanded = true else onOpenPrinterManager()
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(if (isOnline) EmeraldSuccess else CoralError)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = activePrinter?.name?.take(14) ?: "Add Printer",
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (printers.isNotEmpty()) {
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        DropdownMenu(
                            expanded = printerDropdownExpanded,
                            onDismissRequest = { printerDropdownExpanded = false }
                        ) {
                            printers.forEach { p ->
                                val pOnline = liveStatuses[p.id]?.isOnline == true
                                val pPing = liveStatuses[p.id]?.pingMs ?: -1L
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(9.dp)
                                                    .clip(CircleShape)
                                                    .background(if (pOnline) EmeraldSuccess else CoralError)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Column {
                                                Text(p.name, fontWeight = if (p.isDefault) FontWeight.Bold else FontWeight.Normal)
                                                val stateTxt = if (pOnline && pPing > 0) "Online • $pPing ms" else if (pOnline) "Online" else "Offline"
                                                Text("${p.ipAddress} • $stateTxt", style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    },
                                    onClick = {
                                        printerDropdownExpanded = false
                                        onSelectDefaultPrinter(p.id)
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Connect Another Printer", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                    }
                                },
                                onClick = {
                                    printerDropdownExpanded = false
                                    onOpenPrinterManager()
                                }
                            )
                        }
                    }
                }
            }

            // 2. Ergonomic 3-Tile Source Picker (PDF | Glossy Photo | ID 2-in-1)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SourceActionCard(
                        icon = Icons.Default.PictureAsPdf,
                        title = if (draft.documents.isEmpty()) "Pick PDF" else "Change PDF",
                        subtitle = "Batch OK",
                        accent = IndigoPrimary,
                        onClick = { docPicker.launch(arrayOf("application/pdf", "image/*")) },
                        modifier = Modifier.weight(1f)
                    )
                    SourceActionCard(
                        icon = Icons.Default.PhotoCamera,
                        title = "Glossy Photo",
                        subtitle = "Borderless HQ",
                        accent = EmeraldSuccess,
                        onClick = { glossyPhotoPicker.launch(arrayOf("image/*")) },
                        modifier = Modifier.weight(1f)
                    )
                    SourceActionCard(
                        icon = Icons.Default.Badge,
                        title = "ID 2-in-1",
                        subtitle = "Front + Back",
                        accent = AmberWarning,
                        onClick = onOpenIdCardTool,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 3. Selected Document Studio Card (shown cleanly when loading or file loaded)
            if (draft.isIngesting || draft.documents.isNotEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                    ) {
                        if (draft.isIngesting) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                                Spacer(Modifier.width(12.dp))
                                Text("Preparing document & saving 5-day draft...", style = MaterialTheme.typography.bodyMedium)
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
                                            else "${draft.documents.size} Files (${primary.displayName} +${draft.documents.size - 1})",
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "$activePages of ${primary.pageCount} page(s) selected • ${FormatUtils.formatBytes(totalSize)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = onClearDraft, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = "Remove file", modifier = Modifier.size(18.dp))
                                    }
                                }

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
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "Smart Optimizer: ${FormatUtils.formatBytes(totalSize)} → ~${FormatUtils.formatBytes(draft.estimatedOptimizedBytes())} (-$savings% faster)",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = EmeraldSuccess,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "Tap any page to skip blank pages • Rotate icon turns 90°",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(8.dp))

                                if (draft.isLoadingThumbnails) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        repeat(4) {
                                            ShimmerThumbnailPlaceholder(
                                                modifier = Modifier
                                                    .width(82.dp)
                                                    .height(112.dp)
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
                                                        .width(82.dp)
                                                        .height(112.dp)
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
                                                            .alpha(if (isExcluded) 0.28f else 1f)
                                                            .rotate(rotation)
                                                    )
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .padding(4.dp)
                                                            .size(18.dp)
                                                            .clip(CircleShape)
                                                            .background(Color.White),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            imageVector = if (isExcluded) Icons.Default.Close else Icons.Default.CheckCircle,
                                                            contentDescription = null,
                                                            tint = if (isExcluded) CoralError else EmeraldSuccess,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                    Surface(
                                                        modifier = Modifier
                                                            .align(Alignment.BottomStart)
                                                            .padding(4.dp),
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = Color.Black.copy(alpha = 0.7f)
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
                                                    modifier = Modifier.size(26.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.RotateRight,
                                                        contentDescription = "Rotate page",
                                                        modifier = Modifier.size(15.dp)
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

            // 4. One-Click Saved Presets (Tap to apply, pencil icon to rename/edit or save as new!)
            item {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("One-Click Presets", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Tap pencil to edit or save new",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    PresetChipRow(
                        presets = presets,
                        selectedPresetId = draft.selectedPresetId,
                        onSelectPreset = onSelectPreset,
                        onEditPreset = { preset ->
                            editingPreset = preset
                            showPresetEditor = true
                        },
                        onAddPresetClick = {
                            editingPreset = null
                            showPresetEditor = true
                        }
                    )
                }
            }

            // 5. LIVE WYSIWYG FINAL PRINT PREVIEW (Updates instantaneously on Preset tap & every setting!)
            item {
                LiveFinalPrintPreviewCard(
                    options = draft.options,
                    presetName = draft.selectedPresetName,
                    thumbnails = draft.thumbnails,
                    excludedPages = draft.excludedPagesZeroBased,
                    pageRotations = draft.pageRotations,
                    totalDocPages = draft.primaryDocument?.pageCount ?: 1,
                    businessSettings = businessSettings
                )
            }

            // 6. Organized Print Settings Card (Always-visible B&W/Color + Copies + 3-Tab Advanced Drawer)
            item {
                QuickOptionsPanel(
                    options = draft.options,
                    onUpdateOptions = onUpdateOptions
                )
            }

            // 6. 5-Day Temporary Draft & Pre-Compressed Vault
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
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("5-Day Saved Drafts", style = MaterialTheme.typography.titleSmall)
                            }
                            Text(
                                "Instant reuse • No re-compress",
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
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable { onLoadSavedDraft(itemDraft) },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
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
                                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Icon(
                                                            Icons.Default.Bolt,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(11.dp)
                                                        )
                                                        Spacer(Modifier.width(2.dp))
                                                        Text(
                                                            text = "Cached",
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = MaterialTheme.colorScheme.primary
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
        }

        // Sticky Bottom Print Action Dock (ALWAYS reachable in 1 tap!)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shadowElevation = 8.dp
        ) {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onPrintOrQueue,
                        enabled = draft.documents.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        val label = when {
                            draft.documents.isEmpty() -> "Pick a File to Print"
                            draft.documents.size > 1 -> "Queue ${draft.documents.size} Files (${draft.options.copies}x)"
                            else -> {
                                val pages = ((draft.primaryDocument?.pageCount ?: 1) - draft.excludedPagesZeroBased.size).coerceAtLeast(1)
                                "Print $pages pg (${draft.options.copies}x • ${draft.options.colorMode.label})"
                            }
                        }
                        Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (draft.documents.size == 1) {
                        OutlinedButton(
                            onClick = onSystemPrint,
                            modifier = Modifier.height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text("System", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }

    if (showPresetEditor) {
        PresetEditorDialog(
            editingPreset = editingPreset,
            currentQuickPrintOptions = draft.options,
            canDelete = presets.size > 1,
            onSaveChanges = { updated ->
                onUpdatePreset(updated)
                showPresetEditor = false
                editingPreset = null
            },
            onSaveAsNew = { presetName, iconKey, opts ->
                onSaveNewPreset(presetName, iconKey, opts)
                showPresetEditor = false
                editingPreset = null
            },
            onDelete = { toDelete ->
                onDeletePreset(toDelete)
                showPresetEditor = false
                editingPreset = null
            },
            onDismiss = {
                showPresetEditor = false
                editingPreset = null
            }
        )
    }
}

@Composable
private fun SourceActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 13.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            TintedIconBadge(icon = icon, accent = accent, size = 40.dp, iconSize = 20.dp, cornerRadius = 12.dp)
            Spacer(Modifier.height(8.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}
