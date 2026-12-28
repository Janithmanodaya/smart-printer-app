package com.swiftprint.pro.ui.dashboard

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Description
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.swiftprint.pro.data.db.PrintJobEntity
import com.swiftprint.pro.data.db.PrinterProfileEntity
import com.swiftprint.pro.domain.DashboardMetrics
import com.swiftprint.pro.domain.JobStatus
import com.swiftprint.pro.domain.PrinterLiveStatus
import com.swiftprint.pro.ui.components.FormatUtils
import com.swiftprint.pro.ui.components.InkLevelBars
import com.swiftprint.pro.ui.components.LivePrintingPageThumbnail
import com.swiftprint.pro.ui.components.LiveStatusPill
import com.swiftprint.pro.ui.components.PremiumCard
import com.swiftprint.pro.ui.components.PulsingFaultStatusPill
import com.swiftprint.pro.ui.components.TintedIconBadge
import com.swiftprint.pro.ui.theme.AmberWarning
import com.swiftprint.pro.ui.theme.CoralError
import com.swiftprint.pro.ui.theme.EmeraldSuccess
import com.swiftprint.pro.ui.theme.IndigoPrimary
import com.swiftprint.pro.ui.theme.VioletAccent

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
    val activeJob = activeQueue.firstOrNull {
        it.statusEnum().isActive ||
            it.statusEnum() == JobStatus.PAUSED_ERROR ||
            it.statusEnum() == JobStatus.PAUSED_MANUAL_DUPLEX
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Branded Modern Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(Brush.linearGradient(listOf(IndigoPrimary, VioletAccent))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Print,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "SwiftPrint Pro",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "High-Speed Business Print Suite",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onOpenPrinterManager() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = "Add Printer",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Printers",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        // Interrupted Queue Recovery Card
        if (interruptedCount > 0) {
            item {
                PremiumCard(
                    containerColor = AmberWarning.copy(alpha = 0.12f),
                    borderColor = AmberWarning.copy(alpha = 0.45f),
                    contentPadding = 14.dp
                ) {
                    PulsingFaultStatusPill(
                        label = "$interruptedCount INTERRUPTED JOB(S) SAVED",
                        isCritical = false
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Resume Interrupted Queue", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Exact page checkpoint saved before exit. Continue without reprinting completed pages.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onResumeInterrupted,
                            colors = ButtonDefaults.buttonColors(containerColor = AmberWarning, contentColor = Color.Black),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Resume Now")
                        }
                        OutlinedButton(onClick = onDismissInterrupted, shape = RoundedCornerShape(12.dp)) {
                            Text("Later")
                        }
                    }
                }
            }
        }

        // Flagship Live Printer Status Hero Card + CMYK Ink Gauges + 1-Tap Switcher
        item {
            LivePrinterHeroCard(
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

        // Active Printing Job Live Banner (with live page thumbnail!)
        if (activeJob != null) {
            item {
                val previewPath = activeJob.optimizedFilePath?.takeIf { it.isNotBlank() } ?: activeJob.cachedFilePath
                val isPrintingNow = activeJob.statusEnum() == JobStatus.PRINTING
                PremiumCard(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                    contentPadding = 14.dp,
                    onClick = onOpenQueueTab
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LivePrintingPageThumbnail(
                            pdfFilePath = previewPath,
                            currentPageZeroBased = activeJob.lastConfirmedPage.coerceIn(0, (activeJob.totalPages - 1).coerceAtLeast(0)),
                            totalPages = activeJob.totalPages,
                            isActivelyPrinting = isPrintingNow,
                            width = 52.dp,
                            height = 72.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            LiveStatusPill(
                                label = activeJob.statusEnum().label.uppercase(),
                                dotColor = if (isPrintingNow) EmeraldSuccess else AmberWarning
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = activeJob.documentName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Page ${(activeJob.lastConfirmedPage + 1).coerceAtMost(activeJob.totalPages)} of ${activeJob.totalPages} • ${activeJob.progressPercent}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { activeJob.progressPercent / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(50)),
                                strokeCap = StrokeCap.Round
                            )
                        }
                    }
                }
            }
        }

        // Bento Quick Actions Row
        item {
            Text("Quick Actions", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickActionTile(
                    icon = Icons.Default.PictureAsPdf,
                    title = "Print PDF",
                    subtitle = "1-Tap Studio",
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
                    title = "Print Queue",
                    subtitle = "${metrics.queueDepth} active",
                    accent = AmberWarning,
                    onClick = onBatchQueueClick,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Business Analytics KPI Row
        item {
            Text("Business Analytics", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KpiMetricCard(
                    icon = Icons.Default.Description,
                    title = "Today's Pages",
                    value = "${metrics.todayPages}",
                    caption = "Month total: ${metrics.monthPages}",
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                KpiMetricCard(
                    icon = Icons.Default.Layers,
                    title = "Queue Depth",
                    value = "${metrics.queueDepth}",
                    caption = "Recovered: ${metrics.faultsRecovered}",
                    accent = EmeraldSuccess,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))

            val totalMonth = (metrics.monthColorPages + metrics.monthBwPages).coerceAtLeast(1)
            val colorPct = ((metrics.monthColorPages * 100) / totalMonth).coerceIn(0, 100)
            val bwPct = 100 - colorPct

            PremiumCard(contentPadding = 14.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Color vs. B&W Split", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (metrics.monthPages == 0) "No prints yet" else "$colorPct% Color • $bwPct% B&W",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { if (metrics.monthPages == 0) 0f else colorPct / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(9.dp)
                        .clip(RoundedCornerShape(50)),
                    color = MaterialTheme.colorScheme.primary,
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
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "B&W: ${metrics.monthBwPages} pgs",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Flagship Cost & Shop Revenue Estimator Card
        item {
            val todayProfit = (metrics.todayRevenue - metrics.todayCost).coerceAtLeast(0.0)
            val monthProfit = (metrics.monthRevenue - metrics.monthCost).coerceAtLeast(0.0)
            PremiumCard(contentPadding = 16.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TintedIconBadge(
                            icon = Icons.Default.TrendingUp,
                            accent = EmeraldSuccess,
                            size = 34.dp,
                            iconSize = 18.dp,
                            cornerRadius = 10.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Cost & Shop Revenue", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Live margin tracker (${metrics.currencySymbol})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onEditPricingClick() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "Edit printing rates",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Edit Rates",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FinanceStatBox(
                        period = "TODAY",
                        revenue = FormatUtils.formatMoney(metrics.todayRevenue, metrics.currencySymbol),
                        cost = FormatUtils.formatMoney(metrics.todayCost, metrics.currencySymbol),
                        net = FormatUtils.formatMoney(todayProfit, metrics.currencySymbol),
                        modifier = Modifier.weight(1f)
                    )
                    FinanceStatBox(
                        period = "THIS MONTH",
                        revenue = FormatUtils.formatMoney(metrics.monthRevenue, metrics.currencySymbol),
                        cost = FormatUtils.formatMoney(metrics.monthCost, metrics.currencySymbol),
                        net = FormatUtils.formatMoney(monthProfit, metrics.currencySymbol),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun FinanceStatBox(
    period: String,
    revenue: String,
    cost: String,
    net: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(period, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(revenue, style = MaterialTheme.typography.titleLarge, color = EmeraldSuccess)
            Spacer(Modifier.height(4.dp))
            Text("Cost: $cost", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "Net: $net",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun LivePrinterHeroCard(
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
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        if (activePrinter == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                TintedIconBadge(
                    icon = Icons.Default.Print,
                    accent = MaterialTheme.colorScheme.primary,
                    size = 56.dp,
                    iconSize = 28.dp,
                    cornerRadius = 16.dp
                )
                Spacer(Modifier.height(12.dp))
                Text("Connect Your First Printer", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Auto-scan Wi-Fi or add a Static IP for Epson EcoTank, Canon PIXMA, HP, or Brother.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))
                Button(onClick = onAddPrinter, shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Discover or Add Printer")
                }
            }
        } else {
            val isOnline = liveStatus?.isOnline == true
            val dotColor = if (isOnline) EmeraldSuccess else CoralError
            val accentBrush = if (isOnline) {
                Brush.horizontalGradient(listOf(IndigoPrimary, EmeraldSuccess))
            } else {
                Brush.horizontalGradient(listOf(CoralError, AmberWarning))
            }

            Column {
                // Sleek 3dp status accent gradient bar at the top edge
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .background(accentBrush)
                )

                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { if (allPrinters.isNotEmpty()) switcherExpanded = true }
                                    .padding(vertical = 2.dp)
                            ) {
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
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val statusText = when {
                                        isOnline && (liveStatus?.pingMs ?: -1L) > 0L -> "${liveStatus?.stateLabel} • ${liveStatus?.pingMs} ms"
                                        isOnline -> liveStatus?.stateLabel ?: "Online"
                                        else -> "Offline"
                                    }
                                    LiveStatusPill(label = statusText, dotColor = dotColor)
                                    Text(
                                        text = "${activePrinter.ipAddress}:${activePrinter.port}",
                                        style = MaterialTheme.typography.labelMedium,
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
                                                    val st = if (pOnline && pPing > 0) "Online • $pPing ms" else if (pOnline) "Online" else "Offline"
                                                    Text("${p.ipAddress} • $st", style = MaterialTheme.typography.labelMedium)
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

                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f)
                        ) {
                            IconButton(onClick = onRefresh, enabled = !isPolling, modifier = Modifier.size(40.dp)) {
                                if (isPolling) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Default.Refresh, contentDescription = "Refresh printers", modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    InkLevelBars(supplies = liveStatus?.inkLevels ?: emptyList())

                    // Seamless 1-Tap Saved Printers Switcher Strip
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
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                border = if (!selected) BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)) else null
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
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
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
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
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = "Add printer",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = "Add Printer",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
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
                                text = "Hardware Lifetime Counter: ${liveStatus.totalHardwarePages} pages",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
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
    PremiumCard(
        modifier = modifier,
        cornerRadius = 18.dp,
        contentPadding = 13.dp,
        onClick = onClick
    ) {
        TintedIconBadge(icon = icon, accent = accent, size = 38.dp, iconSize = 20.dp, cornerRadius = 11.dp)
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

@Composable
private fun KpiMetricCard(
    icon: ImageVector,
    title: String,
    value: String,
    caption: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    PremiumCard(
        modifier = modifier,
        cornerRadius = 18.dp,
        contentPadding = 14.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(icon, contentDescription = null, tint = accent.copy(alpha = 0.75f), modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(value, style = MaterialTheme.typography.headlineMedium, color = accent)
        Spacer(Modifier.height(2.dp))
        Text(caption, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
