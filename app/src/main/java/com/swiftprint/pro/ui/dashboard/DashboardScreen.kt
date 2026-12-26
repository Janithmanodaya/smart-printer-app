package com.swiftprint.pro.ui.dashboard

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swiftprint.pro.data.db.PrintJobEntity
import com.swiftprint.pro.data.db.PrinterProfileEntity
import com.swiftprint.pro.domain.DashboardMetrics
import com.swiftprint.pro.domain.FaultType
import com.swiftprint.pro.domain.JobStatus
import com.swiftprint.pro.domain.PrinterLiveStatus
import com.swiftprint.pro.ui.components.ActivePrintingPaperFeedAnimation
import com.swiftprint.pro.ui.components.FormatUtils
import com.swiftprint.pro.ui.components.InkLevelBars
import com.swiftprint.pro.ui.components.LivePrintingPageThumbnail
import com.swiftprint.pro.ui.components.PulsingFaultStatusPill
import com.swiftprint.pro.ui.theme.AmberWarning
import com.swiftprint.pro.ui.theme.CoralError
import com.swiftprint.pro.ui.theme.EmeraldSuccess
import com.swiftprint.pro.ui.theme.IndigoPrimary

@Composable
fun DashboardScreen(
    printers: List<PrinterProfileEntity>,
    liveStatuses: Map<Long, PrinterLiveStatus>,
    isPollingPrinter: Boolean,
    metrics: DashboardMetrics,
    activeQueue: List<PrintJobEntity>,
    interruptedCount: Int,
    onSelectDefaultPrinter: (Long) -> Unit,
    onRefreshPrinter: () -> Unit,
    onOpenPrinterManager: () -> Unit,
    onQuickPrintPdf: () -> Unit,
    onOpenIdCardTool: () -> Unit,
    onBatchQueueClick: () -> Unit,
    onOpenQueueTab: () -> Unit,
    onEditPricingClick: () -> Unit,
    onResumeInterrupted: () -> Unit,
    onDismissInterrupted: () -> Unit
) {
    val activePrinter = printers.firstOrNull { it.isDefault } ?: printers.firstOrNull()
    val liveStatus = activePrinter?.let { liveStatuses[it.id] }
    val activeJob = activeQueue.firstOrNull { it.statusEnum().isActive || it.statusEnum() == JobStatus.PAUSED_ERROR || it.statusEnum() == JobStatus.PAUSED_MANUAL_DUPLEX }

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
                    Text(
                        text = "SwiftPrint Pro",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "High-Speed Business Print Command",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.clickable { onOpenPrinterManager() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = "Add Printer",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Printers",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Interrupted Queue Recovery Card (after phone reboot / force-close)
        if (interruptedCount > 0) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = AmberWarning.copy(alpha = 0.14f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        PulsingFaultStatusPill(
                            label = "$interruptedCount INTERRUPTED JOB(S) SAVED",
                            isCritical = false
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Resume Interrupted Queue",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "SwiftPrint saved your exact page checkpoint before exit. Continue without reprinting completed pages.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onResumeInterrupted,
                                colors = ButtonDefaults.buttonColors(containerColor = AmberWarning, contentColor = Color.Black)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Resume Now")
                            }
                            OutlinedButton(onClick = onDismissInterrupted) {
                                Text("Later")
                            }
                        }
                    }
                }
            }
        }

        // Live Printer Status Card + Ink Levels
        item {
            LivePrinterStatusCard(
                activePrinter = activePrinter,
                allPrinters = printers,
                liveStatuses = liveStatuses,
                liveStatus = liveStatus,
                isPolling = isPollingPrinter,
                onSelectPrinter = onSelectDefaultPrinter,
                onRefresh = onRefreshPrinter,
                onAddPrinter = onOpenPrinterManager
            )
        }

        // Active Job Banner
        if (activeJob != null) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenQueueTab() },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val previewPath = activeJob.optimizedFilePath?.takeIf { it.isNotBlank() } ?: activeJob.cachedFilePath
                        LivePrintingPageThumbnail(
                            pdfFilePath = previewPath,
                            currentPageZeroBased = activeJob.lastConfirmedPage.coerceIn(0, (activeJob.totalPages - 1).coerceAtLeast(0)),
                            totalPages = activeJob.totalPages,
                            isActivelyPrinting = activeJob.statusEnum() == JobStatus.PRINTING,
                            width = 52.dp,
                            height = 72.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${activeJob.statusEnum().label}: ${activeJob.documentName}",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Printing Page ${(activeJob.lastConfirmedPage + 1).coerceAtMost(activeJob.totalPages)} of ${activeJob.totalPages} • ${activeJob.progressPercent}%",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { activeJob.progressPercent / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                strokeCap = StrokeCap.Round
                            )
                        }
                    }
                }
            }
        }

        // Quick Actions Row
        item {
            Text(
                text = "Quick Actions",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickActionTile(
                    icon = Icons.Default.PictureAsPdf,
                    title = "Print PDF",
                    subtitle = "1-Tap Preset",
                    accent = IndigoPrimary,
                    onClick = onQuickPrintPdf,
                    modifier = Modifier.weight(1f)
                )
                QuickActionTile(
                    icon = Icons.Default.Badge,
                    title = "ID 2-in-1",
                    subtitle = "NIC Front+Back",
                    accent = EmeraldSuccess,
                    onClick = onOpenIdCardTool,
                    modifier = Modifier.weight(1f)
                )
                QuickActionTile(
                    icon = Icons.Default.Layers,
                    title = "Batch Queue",
                    subtitle = "${metrics.queueDepth} in queue",
                    accent = AmberWarning,
                    onClick = onBatchQueueClick,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Business Analytics KPIs
        item {
            Text(
                text = "Business Analytics",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KpiMetricCard(
                    title = "Today's Pages",
                    value = "${metrics.todayPages}",
                    caption = "Month: ${metrics.monthPages}",
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                KpiMetricCard(
                    title = "Queue Depth",
                    value = "${metrics.queueDepth}",
                    caption = "Auto-Recovered: ${metrics.faultsRecovered}",
                    accent = EmeraldSuccess,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))

            // Color vs B&W Breakdown Card
            val totalMonth = (metrics.monthColorPages + metrics.monthBwPages).coerceAtLeast(1)
            val colorPct = ((metrics.monthColorPages * 100) / totalMonth).coerceIn(0, 100)
            val bwPct = 100 - colorPct

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Color vs. B&W Breakdown (Month)", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (metrics.monthPages == 0) "No prints yet" else "$colorPct% Color • $bwPct% B&W",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { if (metrics.monthPages == 0) 0f else colorPct / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = IndigoPrimary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        strokeCap = StrokeCap.Round
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Color: ${metrics.monthColorPages} pgs",
                            style = MaterialTheme.typography.labelMedium,
                            color = IndigoPrimary
                        )
                        Text(
                            "B&W: ${metrics.monthBwPages} pgs",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Cost & Revenue Estimator Card
        item {
            val todayProfit = (metrics.todayRevenue - metrics.todayCost).coerceAtLeast(0.0)
            val monthProfit = (metrics.monthRevenue - metrics.monthCost).coerceAtLeast(0.0)
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.TrendingUp,
                                contentDescription = null,
                                tint = EmeraldSuccess,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Cost & Shop Revenue",
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.clickable { onEditPricingClick() }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.Edit,
                                    contentDescription = "Edit printing rates",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Edit Rates",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("TODAY", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = FormatUtils.formatMoney(metrics.todayRevenue, metrics.currencySymbol),
                                style = MaterialTheme.typography.titleLarge,
                                color = EmeraldSuccess
                            )
                            Text(
                                text = "Cost: ${FormatUtils.formatMoney(metrics.todayCost, metrics.currencySymbol)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Net: ${FormatUtils.formatMoney(todayProfit, metrics.currencySymbol)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = IndigoPrimary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("THIS MONTH", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = FormatUtils.formatMoney(metrics.monthRevenue, metrics.currencySymbol),
                                style = MaterialTheme.typography.titleLarge,
                                color = EmeraldSuccess
                            )
                            Text(
                                text = "Cost: ${FormatUtils.formatMoney(metrics.monthCost, metrics.currencySymbol)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Net: ${FormatUtils.formatMoney(monthProfit, metrics.currencySymbol)}",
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

@Composable
private fun LivePrinterStatusCard(
    activePrinter: PrinterProfileEntity?,
    allPrinters: List<PrinterProfileEntity>,
    liveStatuses: Map<Long, PrinterLiveStatus>,
    liveStatus: PrinterLiveStatus?,
    isPolling: Boolean,
    onSelectPrinter: (Long) -> Unit,
    onRefresh: () -> Unit,
    onAddPrinter: () -> Unit
) {
    var switcherExpanded by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        if (activePrinter == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    Icons.Default.Print,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(40.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text("No Wi-Fi Printer Connected", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Scan your Wi-Fi network or enter a Static IP for Epson EcoTank, Canon, HP, or Brother.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = onAddPrinter) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Discover or Add Printer")
                }
            }
        } else {
            val isOnline = liveStatus?.isOnline == true
            val hasFault = liveStatus != null && liveStatus.faultType != FaultType.NONE && isOnline
            val dotColor = if (isOnline) EmeraldSuccess else CoralError

            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { if (allPrinters.size > 1) switcherExpanded = true }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = activePrinter.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (allPrinters.size > 1) {
                                        Icon(Icons.Default.ArrowDropDown, contentDescription = "Switch printer")
                                    }
                                }
                                val pingLabel = if (isOnline && (liveStatus?.pingMs ?: -1) > 0) {
                                    "${liveStatus?.stateLabel} • ${liveStatus?.pingMs} ms"
                                } else {
                                    liveStatus?.stateLabel ?: "Tap refresh to probe"
                                }
                                Text(
                                    text = "${activePrinter.ipAddress}:${activePrinter.port} • $pingLabel",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = switcherExpanded,
                            onDismissRequest = { switcherExpanded = false }
                        ) {
                            allPrinters.forEach { p ->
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
                                        switcherExpanded = false
                                        onSelectPrinter(p.id)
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
                                    switcherExpanded = false
                                    onAddPrinter()
                                }
                            )
                        }
                    }

                    IconButton(onClick = onRefresh, enabled = !isPolling) {
                        if (isPolling) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh printer status")
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                InkLevelBars(supplies = liveStatus?.inkLevels ?: emptyList())

                // Seamless 1-Tap Multi-Printer Switcher Strip (with Live Green / Red Online Dots!)
                Spacer(Modifier.height(14.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(allPrinters, key = { it.id }) { p ->
                        val pOnline = liveStatuses[p.id]?.isOnline == true
                        val selected = p.id == activePrinter.id
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { onSelectPrinter(p.id) },
                            shape = RoundedCornerShape(50),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (pOnline) EmeraldSuccess else CoralError)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = p.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    item(key = "add_another_printer") {
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { onAddPrinter() },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.Add,
                                    contentDescription = "Add printer",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = "Add Printer",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                if (liveStatus?.totalHardwarePages != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Printer Hardware Counter: ${liveStatus.totalHardwarePages} lifetime pages",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun KpiMetricCard(
    title: String,
    value: String,
    caption: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.headlineMedium, color = accent)
            Spacer(Modifier.height(2.dp))
            Text(caption, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
