package com.swiftprint.pro.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swiftprint.pro.data.db.PresetEntity
import com.swiftprint.pro.data.db.PrintJobEntity
import com.swiftprint.pro.domain.FaultType
import com.swiftprint.pro.domain.InkSupply
import com.swiftprint.pro.domain.JobStatus
import com.swiftprint.pro.ui.theme.AmberWarning
import com.swiftprint.pro.ui.theme.CoralError
import com.swiftprint.pro.ui.theme.EmeraldSuccess
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {
    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f MB", mb)
    }

    fun formatMoney(amount: Double, currency: String): String {
        return "$currency ${String.format(Locale.US, "%,.0f", amount)}"
    }

    fun formatTimestamp(millis: Long): String {
        val sdf = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault())
        return sdf.format(Date(millis))
    }

    fun presetIcon(iconKey: String): ImageVector = when (iconKey) {
        "bolt" -> Icons.Default.Bolt
        "description" -> Icons.Default.Description
        "menu_book" -> Icons.Default.AutoStories
        "photo" -> Icons.Default.Photo
        else -> Icons.Default.Tune
    }
}

@Composable
fun InkLevelBars(
    supplies: List<InkSupply>,
    modifier: Modifier = Modifier
) {
    val displaySupplies = supplies.ifEmpty {
        listOf(
            InkSupply("Cyan", 0xFF06B6D4, -1, false),
            InkSupply("Magenta", 0xFFEC4899, -1, false),
            InkSupply("Yellow", 0xFFEAB308, -1, false),
            InkSupply("Black", 0xFF1E293B, -1, false)
        )
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            displaySupplies.take(4).forEach { ink ->
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color(ink.colorHex))
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = ink.name.take(1).uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = if (ink.levelPercent >= 0) "${ink.levelPercent}%" else "--",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (ink.isLow) CoralError else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (ink.isLow) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { if (ink.levelPercent >= 0) ink.levelPercent / 100f else 0f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = if (ink.isLow) CoralError else Color(ink.colorHex),
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        strokeCap = StrokeCap.Round
                    )
                }
            }
        }
        val lowInks = displaySupplies.filter { it.isLow && it.levelPercent >= 0 }
        if (lowInks.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = AmberWarning,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Low ink: ${lowInks.joinToString { "${it.name} (${it.levelPercent}%)" }}",
                    style = MaterialTheme.typography.labelMedium,
                    color = AmberWarning,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
fun PresetChipRow(
    presets: List<PresetEntity>,
    selectedPresetId: Long?,
    onSelectPreset: (PresetEntity) -> Unit,
    onEditPreset: ((PresetEntity) -> Unit)? = null,
    onAddPresetClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(presets, key = { it.id }) { preset ->
            val selected = preset.id == selectedPresetId
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onSelectPreset(preset) },
                shape = RoundedCornerShape(16.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surface
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                ),
                tonalElevation = if (selected) 3.dp else 0.dp
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = if (onEditPreset != null) 8.dp else 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = FormatUtils.presetIcon(preset.iconKey),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val opts = preset.toPrintOptions()
                        val mediaShort = if (opts.mediaType.isPhotoMedia) opts.mediaType.label else opts.paperSize.label
                        Text(
                            text = "${opts.colorMode.label} • $mediaShort • ${opts.copies}x",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.82f) else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    if (onEditPreset != null) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.18f)
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .clickable { onEditPreset(preset) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit preset ${preset.name}",
                                modifier = Modifier.size(14.dp),
                                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
        if (onAddPresetClick != null) {
            item(key = "add_preset") {
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onAddPresetClick() },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "New Preset",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "New Preset",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RecoveryAlertBanner(
    job: PrintJobEntity,
    hasBackupPrinter: Boolean,
    onResumeFromCheckpoint: (Long) -> Unit,
    onReprintPageAndContinue: (Long) -> Unit,
    onContinueManualDuplex: (Long) -> Unit,
    onFailoverToBackup: () -> Unit,
    onCancelJob: ((Long) -> Unit)? = null,
    onSystemPrintFallback: ((PrintJobEntity) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val status = job.statusEnum()
    val fault = job.faultEnum()
    val isManualDuplex = status == JobStatus.PAUSED_MANUAL_DUPLEX
    val isReconnecting = status == JobStatus.RECONNECTING
    val accent = when {
        isManualDuplex -> EmeraldSuccess
        isReconnecting || fault == FaultType.PAPER_EMPTY -> AmberWarning
        else -> CoralError
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.12f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PulsingFaultStatusPill(
                    label = when {
                        isManualDuplex -> "PASS 1 DONE — FLIP PAPER"
                        isReconnecting -> "RECONNECTING WI-FI"
                        else -> fault.title.ifBlank { "ACTION REQUIRED" }.uppercase()
                    },
                    isCritical = !isManualDuplex && !isReconnecting
                )
                Text(
                    text = "Page ${job.lastConfirmedPage}/${job.totalPages}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isManualDuplex) {
                    ManualDuplexFlipIllustration(size = 72.dp)
                    Spacer(Modifier.width(12.dp))
                } else {
                    val previewPath = job.optimizedFilePath?.takeIf { it.isNotBlank() } ?: job.cachedFilePath
                    LivePrintingPageThumbnail(
                        pdfFilePath = previewPath,
                        currentPageZeroBased = job.lastConfirmedPage.coerceIn(0, (job.totalPages - 1).coerceAtLeast(0)),
                        totalPages = job.totalPages,
                        isActivelyPrinting = false,
                        width = 56.dp,
                        height = 78.dp
                    )
                    Spacer(Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = job.documentName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = job.faultMessage.ifBlank { fault.recoveryHint },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            if (isManualDuplex) {
                Button(
                    onClick = { onContinueManualDuplex(job.id) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldSuccess)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Continue Even Pages (Pass 2)")
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onResumeFromCheckpoint(job.id) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Resume P.${(job.lastConfirmedPage + 1).coerceAtMost(job.totalPages)}", maxLines = 1)
                    }
                    if (job.lastConfirmedPage > 0) {
                        OutlinedButton(
                            onClick = { onReprintPageAndContinue(job.id) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Reprint P.${job.lastConfirmedPage}", maxLines = 1)
                        }
                    }
                }
                if (hasBackupPrinter && (fault == FaultType.PRINTER_OFFLINE || fault == FaultType.PAPER_JAM)) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onFailoverToBackup,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Failover Queued Jobs to Backup Printer")
                    }
                }
                if (onSystemPrintFallback != null || onCancelJob != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onSystemPrintFallback != null) {
                            OutlinedButton(
                                onClick = { onSystemPrintFallback(job) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("System Print", maxLines = 1)
                            }
                        }
                        if (onCancelJob != null) {
                            OutlinedButton(
                                onClick = { onCancelJob(job.id) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralError)
                            ) {
                                Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Cancel Job", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}
