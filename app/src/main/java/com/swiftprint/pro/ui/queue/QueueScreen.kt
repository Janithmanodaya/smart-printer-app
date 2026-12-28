package com.swiftprint.pro.ui.queue

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swiftprint.pro.data.db.PrintJobEntity
import com.swiftprint.pro.domain.JobStatus
import com.swiftprint.pro.ui.components.ActivePrintingPaperFeedAnimation
import com.swiftprint.pro.ui.components.FormatUtils
import com.swiftprint.pro.ui.components.LivePrintingPageThumbnail
import com.swiftprint.pro.ui.components.LiveStatusPill
import com.swiftprint.pro.ui.components.OptimizationProgressRing
import com.swiftprint.pro.ui.components.RecoveryAlertBanner
import com.swiftprint.pro.ui.components.TintedIconBadge
import com.swiftprint.pro.ui.theme.AmberWarning
import com.swiftprint.pro.ui.theme.CoralError
import com.swiftprint.pro.ui.theme.EmeraldSuccess
import com.swiftprint.pro.ui.theme.IndigoPrimary

@Composable
fun QueueScreen(
    queue: List<PrintJobEntity>,
    isGloballyPaused: Boolean,
    hasBackupPrinter: Boolean,
    onToggleGlobalPause: () -> Unit,
    onResumeJob: (Long) -> Unit,
    onReprintLastPageAndResume: (Long) -> Unit,
    onContinueManualDuplex: (Long) -> Unit,
    onPauseJob: (Long) -> Unit,
    onCancelJob: (Long) -> Unit,
    onBumpToNext: (Long) -> Unit,
    onSwapJobs: (PrintJobEntity, PrintJobEntity) -> Unit,
    onFailoverToBackup: () -> Unit,
    onClearFinished: () -> Unit,
    onSystemPrintJob: (PrintJobEntity) -> Unit
) {
    val activeJobs = queue.filter { it.statusEnum().isActive }
    val attentionJobs = queue.filter {
        it.statusEnum() == JobStatus.PAUSED_ERROR || it.statusEnum() == JobStatus.PAUSED_MANUAL_DUPLEX
    }
    val waitingJobs = queue.filter {
        it.statusEnum() == JobStatus.QUEUED || it.statusEnum() == JobStatus.PAUSED_USER || it.statusEnum() == JobStatus.FAILED
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + Controls
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Print Queue", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "${queue.size} active/pending • True Background Engine",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onClearFinished) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = "Clear finished jobs")
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onToggleGlobalPause,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isGloballyPaused) EmeraldSuccess else AmberWarning,
                        contentColor = if (isGloballyPaused) Color.White else Color.Black
                    )
                ) {
                    Icon(
                        imageVector = if (isGloballyPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (isGloballyPaused) "Resume Queue" else "Pause Queue")
                }
                if (hasBackupPrinter && queue.isNotEmpty()) {
                    OutlinedButton(onClick = onFailoverToBackup) {
                        Text("Failover")
                    }
                }
            }
        }

        // Empty State
        if (queue.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        TintedIconBadge(
                            icon = Icons.Default.Queue,
                            accent = MaterialTheme.colorScheme.primary,
                            size = 60.dp,
                            iconSize = 30.dp,
                            cornerRadius = 18.dp
                        )
                        Spacer(Modifier.height(14.dp))
                        Text("Print Queue is Clear", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Add PDFs or glossy photos from Quick Print or Share directly from WhatsApp/Gmail — SwiftPrint prints continuously in the background.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Recovery & Manual Duplex Banners
        itemsIndexed(attentionJobs, key = { _, j -> "att_${j.id}" }) { _, job ->
            RecoveryAlertBanner(
                job = job,
                hasBackupPrinter = hasBackupPrinter,
                onResumeFromCheckpoint = onResumeJob,
                onReprintPageAndContinue = onReprintLastPageAndResume,
                onContinueManualDuplex = onContinueManualDuplex,
                onFailoverToBackup = onFailoverToBackup,
                onCancelJob = onCancelJob,
                onSystemPrintFallback = onSystemPrintJob
            )
        }

        // Active Printing / Optimizing Cards
        itemsIndexed(activeJobs, key = { _, j -> "act_${j.id}" }) { _, job ->
            ActivePrintingJobCard(
                job = job,
                onPause = { onPauseJob(job.id) },
                onCancel = { onCancelJob(job.id) }
            )
        }

        // Waiting Queue with Priority Reordering
        if (waitingJobs.isNotEmpty()) {
            item {
                Text("Waiting in Queue (${waitingJobs.size})", style = MaterialTheme.typography.titleMedium)
            }
            itemsIndexed(waitingJobs, key = { _, j -> "wait_${j.id}" }) { index, job ->
                WaitingJobCard(
                    job = job,
                    position = index + 1,
                    canMoveUp = index > 0,
                    canMoveDown = index < waitingJobs.lastIndex,
                    onMoveUp = { onSwapJobs(waitingJobs[index], waitingJobs[index - 1]) },
                    onMoveDown = { onSwapJobs(waitingJobs[index], waitingJobs[index + 1]) },
                    onBumpToNext = { onBumpToNext(job.id) },
                    onTogglePause = {
                        if (job.statusEnum() == JobStatus.PAUSED_USER || job.statusEnum() == JobStatus.FAILED) {
                            onResumeJob(job.id)
                        } else {
                            onPauseJob(job.id)
                        }
                    },
                    onCancel = { onCancelJob(job.id) }
                )
            }
        }
    }
}

@Composable
private fun ActivePrintingJobCard(
    job: PrintJobEntity,
    onPause: () -> Unit,
    onCancel: () -> Unit
) {
    val status = job.statusEnum()
    val previewFilePath = job.optimizedFilePath?.takeIf { it.isNotBlank() } ?: job.cachedFilePath
    val activePageIndex = job.lastConfirmedPage.coerceIn(0, (job.totalPages - 1).coerceAtLeast(0))
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.5.dp)
                    .background(Brush.horizontalGradient(listOf(IndigoPrimary, EmeraldSuccess)))
            )
            Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (status == JobStatus.OPTIMIZING) {
                    OptimizationProgressRing(progressPercent = job.progressPercent, size = 66.dp)
                } else {
                    LivePrintingPageThumbnail(
                        pdfFilePath = previewFilePath,
                        currentPageZeroBased = activePageIndex,
                        totalPages = job.totalPages,
                        isActivelyPrinting = status == JobStatus.PRINTING,
                        width = 66.dp,
                        height = 92.dp
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    LiveStatusPill(
                        label = if (status == JobStatus.PRINTING) {
                            "PRINTING PAGE ${activePageIndex + 1} OF ${job.totalPages}"
                        } else {
                            status.label.uppercase()
                        },
                        dotColor = if (status == JobStatus.PRINTING) EmeraldSuccess else IndigoPrimary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = job.documentName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${job.printerName} • ${job.presetName}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Checkpoint: Page ${job.lastConfirmedPage} / ${job.totalPages}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                val speedText = if (job.transferSpeedKbps > 0) "${job.transferSpeedKbps} KB/s" else "${job.progressPercent}%"
                Text(
                    text = speedText,
                    style = MaterialTheme.typography.labelLarge,
                    color = EmeraldSuccess
                )
            }

            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { job.progressPercent.coerceIn(0, 100) / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                strokeCap = StrokeCap.Round
            )

            if (job.optimizedSizeBytes > 0L && job.optimizedSizeBytes < job.originalSizeBytes) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Optimized: ${FormatUtils.formatBytes(job.originalSizeBytes)} → ${FormatUtils.formatBytes(job.optimizedSizeBytes)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = EmeraldSuccess
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPause, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pause")
                }
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralError)
                ) {
                    Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Cancel")
                }
            }
            }
        }
    }
}

@Composable
private fun WaitingJobCard(
    job: PrintJobEntity,
    position: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onBumpToNext: () -> Unit,
    onTogglePause: () -> Unit,
    onCancel: () -> Unit
) {
    val status = job.statusEnum()
    val isPausedOrFailed = status == JobStatus.PAUSED_USER || status == JobStatus.FAILED

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "#$position",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = job.documentName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${job.totalPages} pg • ${job.copies}x • ${job.presetName} • ${status.label}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (status == JobStatus.FAILED) CoralError else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onTogglePause, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = if (isPausedOrFailed) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = if (isPausedOrFailed) "Resume" else "Pause",
                        tint = if (isPausedOrFailed) EmeraldSuccess else AmberWarning
                    )
                }
                IconButton(onClick = onCancel, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Cancel, contentDescription = "Cancel", tint = CoralError)
                }
            }
            if (canMoveUp || canMoveDown) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    if (canMoveUp) {
                        IconButton(onClick = onBumpToNext, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.VerticalAlignTop, contentDescription = "Bump to Next", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = onMoveUp, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = "Move Up", modifier = Modifier.size(18.dp))
                        }
                    }
                    if (canMoveDown) {
                        IconButton(onClick = onMoveDown, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.ArrowDownward, contentDescription = "Move Down", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}
