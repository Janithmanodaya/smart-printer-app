package com.swiftprint.pro.ui.history

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swiftprint.pro.data.db.ErrorLogEntity
import com.swiftprint.pro.data.db.PrintHistoryEntity
import com.swiftprint.pro.data.db.PrinterProfileEntity
import com.swiftprint.pro.data.prefs.BusinessSettings
import com.swiftprint.pro.domain.PrinterLiveStatus
import com.swiftprint.pro.ui.components.FormatUtils
import com.swiftprint.pro.ui.components.SegmentedPillTabs
import com.swiftprint.pro.ui.components.formatRateField
import com.swiftprint.pro.ui.components.sanitizeDecimalInput
import com.swiftprint.pro.ui.theme.AmberWarning
import com.swiftprint.pro.ui.theme.CoralError
import com.swiftprint.pro.ui.theme.EmeraldSuccess
import com.swiftprint.pro.ui.theme.IndigoPrimary
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryAndSettingsScreen(
    history: List<PrintHistoryEntity>,
    printers: List<PrinterProfileEntity>,
    errorLogs: List<ErrorLogEntity>,
    liveStatuses: Map<Long, PrinterLiveStatus>,
    settings: BusinessSettings,
    onReprintHistory: (PrintHistoryEntity) -> Unit,
    onOpenAddPrinter: () -> Unit,
    onRefreshAllPrinters: () -> Unit,
    onSetDefaultPrinter: (Long) -> Unit,
    onSetBackupPrinter: (Long) -> Unit,
    onTestPrinter: (PrinterProfileEntity) -> Unit,
    onSendTestPage: (PrinterProfileEntity) -> Unit,
    onDeletePrinter: (PrinterProfileEntity) -> Unit,
    onClearErrorLogs: () -> Unit,
    onUpdatePricing: (String, Double, Double, Double, Double) -> Unit,
    onUpdateAutomation: (
        autoCompressThresholdMb: Float?,
        autoResumeAfterPaperLoaded: Boolean?,
        autoFailoverEnabled: Boolean?,
        instantQueueOnPresetTap: Boolean?,
        maxReconnectRetries: Int?,
        darkThemeMode: String?
    ) -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var colorFilter by remember { mutableStateOf("ALL") } // ALL, COLOR, BW
    val errCount = remember(errorLogs) { errorLogs.count { it.severity == "ERROR" } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp)) {
            Text("History & Settings", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(10.dp))
            SegmentedPillTabs(
                tabs = listOf(
                    "History",
                    "Printers",
                    if (errCount > 0) "Errors ($errCount)" else "Errors",
                    "Settings"
                ),
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                alertIndices = if (errCount > 0) setOf(2) else emptySet()
            )
        }

        when (selectedTab) {
            0 -> AuditLogTab(
                history = history,
                searchQuery = searchQuery,
                colorFilter = colorFilter,
                onSearchChange = { searchQuery = it },
                onColorFilterChange = { colorFilter = it },
                onExportCsv = { CsvExporter.exportHistoryAndShare(context, history) },
                onReprint = onReprintHistory
            )
            1 -> PrintersManagerTab(
                printers = printers,
                liveStatuses = liveStatuses,
                onOpenAddPrinter = onOpenAddPrinter,
                onRefreshAll = onRefreshAllPrinters,
                onSetDefault = onSetDefaultPrinter,
                onSetBackup = onSetBackupPrinter,
                onTest = onTestPrinter,
                onSendTestPage = onSendTestPage,
                onDelete = onDeletePrinter
            )
            2 -> ErrorLogTab(
                logs = errorLogs,
                onExportLogs = { CsvExporter.exportErrorLogsAndShare(context, errorLogs) },
                onClearLogs = onClearErrorLogs
            )
            3 -> BusinessSettingsTab(
                settings = settings,
                onUpdatePricing = onUpdatePricing,
                onUpdateAutomation = onUpdateAutomation
            )
        }
    }
}

@Composable
private fun AuditLogTab(
    history: List<PrintHistoryEntity>,
    searchQuery: String,
    colorFilter: String,
    onSearchChange: (String) -> Unit,
    onColorFilterChange: (String) -> Unit,
    onExportCsv: () -> Unit,
    onReprint: (PrintHistoryEntity) -> Unit
) {
    val filtered = remember(history, searchQuery, colorFilter) {
        history.filter { entry ->
            val matchesQuery = searchQuery.isBlank() ||
                entry.documentName.contains(searchQuery, ignoreCase = true) ||
                entry.printerName.contains(searchQuery, ignoreCase = true) ||
                entry.presetName.contains(searchQuery, ignoreCase = true)
            val matchesColor = when (colorFilter) {
                "COLOR" -> entry.isColor
                "BW" -> !entry.isColor
                else -> true
            }
            matchesQuery && matchesColor
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder = { Text("Search file, printer, or preset...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ALL" to "All", "COLOR" to "Color", "BW" to "B&W").forEach { (key, label) ->
                        FilterChip(
                            selected = colorFilter == key,
                            onClick = { onColorFilterChange(key) },
                            label = { Text(label) }
                        )
                    }
                }
                OutlinedButton(onClick = onExportCsv, enabled = history.isNotEmpty()) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("CSV")
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Text(
                        text = "No print history recorded yet. Completed jobs appear here with cost, revenue, and 1-tap reprint.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }
        }

        items(filtered, key = { it.id }) { entry ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.documentName,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${FormatUtils.formatTimestamp(entry.timestamp)} • ${entry.printerName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${entry.pagesPrinted} pg × ${entry.copies} • ${if (entry.isColor) "Color" else "B&W"} • ${entry.status} • ${FormatUtils.formatMoney(entry.estimatedCost, entry.currencySymbol)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (entry.status == "COMPLETED") EmeraldSuccess else CoralError
                        )
                    }
                    IconButton(onClick = { onReprint(entry) }) {
                        Icon(
                            Icons.Default.Replay,
                            contentDescription = "1-Tap Reprint",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrintersManagerTab(
    printers: List<PrinterProfileEntity>,
    liveStatuses: Map<Long, PrinterLiveStatus>,
    onOpenAddPrinter: () -> Unit,
    onRefreshAll: () -> Unit,
    onSetDefault: (Long) -> Unit,
    onSetBackup: (Long) -> Unit,
    onTest: (PrinterProfileEntity) -> Unit,
    onSendTestPage: (PrinterProfileEntity) -> Unit,
    onDelete: (PrinterProfileEntity) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onOpenAddPrinter,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Connect Printer")
                }
                OutlinedButton(
                    onClick = onRefreshAll,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Check All")
                }
            }
        }

        items(printers, key = { it.id }) { printer ->
            val live = liveStatuses[printer.id]
            val isOnline = live?.isOnline == true
            val pingMs = live?.pingMs ?: -1L
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(if (isOnline) EmeraldSuccess else CoralError)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(printer.name, style = MaterialTheme.typography.titleSmall)
                                if (printer.isDefault) {
                                    Spacer(Modifier.width(6.dp))
                                    Surface(shape = RoundedCornerShape(6.dp), color = IndigoPrimary.copy(alpha = 0.14f)) {
                                        Text(
                                            "ACTIVE",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                if (printer.isBackup) {
                                    Spacer(Modifier.width(6.dp))
                                    Surface(shape = RoundedCornerShape(6.dp), color = AmberWarning.copy(alpha = 0.16f)) {
                                        Text(
                                            "BACKUP",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = AmberWarning,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                            val statusText = when {
                                isOnline && pingMs > 0 -> "Online • $pingMs ms"
                                isOnline -> "Online"
                                else -> "Offline"
                            }
                            Text(
                                "${printer.ipAddress}:${printer.port} • $statusText",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isOnline) EmeraldSuccess else CoralError
                            )
                        }
                        IconButton(onClick = { onTest(printer) }) {
                            Icon(Icons.Default.NetworkPing, contentDescription = "Test ping")
                        }
                        IconButton(onClick = { onDelete(printer) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = CoralError)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!printer.isDefault) {
                            Button(onClick = { onSetDefault(printer.id) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Use Printer", maxLines = 1)
                            }
                        } else {
                            OutlinedButton(onClick = { onSendTestPage(printer) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Test Page", maxLines = 1)
                            }
                        }
                        if (!printer.isBackup) {
                            OutlinedButton(onClick = { onSetBackup(printer.id) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Set Backup", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorLogTab(
    logs: List<ErrorLogEntity>,
    onExportLogs: () -> Unit,
    onClearLogs: () -> Unit
) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf("ALL") } // ALL, ERROR, WARN, INFO
    val filtered = remember(logs, filter) {
        if (filter == "ALL") logs else logs.filter { it.severity == filter }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("ALL" to "All", "ERROR" to "Errors", "WARN" to "Warnings", "INFO" to "Info").forEach { (k, label) ->
                    FilterChip(
                        selected = filter == k,
                        onClick = { filter = k },
                        label = { Text(label) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val text = filtered.take(50).joinToString("\n\n") { e ->
                            "[${FormatUtils.formatTimestamp(e.timestamp)}] [${e.severity}/${e.category}] ${e.title}\n${e.details}"
                        }
                        cm?.setPrimaryClip(ClipData.newPlainText("SwiftPrint Error Log", text))
                        Toast.makeText(context, "Copied ${filtered.take(50).size} log entries", Toast.LENGTH_SHORT).show()
                    },
                    enabled = filtered.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onExportLogs,
                    enabled = logs.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Export", maxLines = 1)
                }
                IconButton(onClick = onClearLogs, enabled = logs.isNotEmpty()) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = "Clear logs", tint = CoralError)
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.BugReport,
                            contentDescription = null,
                            tint = EmeraldSuccess,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("No Errors Recorded", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Every IPP status code, printer probe, PDF issue, and Wi-Fi recovery event is logged here automatically.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        items(filtered, key = { it.id }) { entry ->
            val accent = when (entry.severity) {
                "ERROR" -> CoralError
                "WARN" -> AmberWarning
                else -> IndigoPrimary
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = RoundedCornerShape(6.dp), color = accent.copy(alpha = 0.16f)) {
                                Text(
                                    text = "${entry.severity} • ${entry.category}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = FormatUtils.formatTimestamp(entry.timestamp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(entry.title, style = MaterialTheme.typography.titleSmall)
                    if (entry.printerName.isNotBlank() || entry.documentName.isNotBlank()) {
                        Text(
                            text = listOfNotNull(
                                entry.printerName.takeIf { it.isNotBlank() }?.let { "Printer: $it" },
                                entry.documentName.takeIf { it.isNotBlank() }?.let { "File: $it" }
                            ).joinToString(" • "),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = entry.details,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BusinessSettingsTab(
    settings: BusinessSettings,
    onUpdatePricing: (String, Double, Double, Double, Double) -> Unit,
    onUpdateAutomation: (Float?, Boolean?, Boolean?, Boolean?, Int?, String?) -> Unit
) {
    val context = LocalContext.current
    val pm = remember { context.getSystemService(Context.POWER_SERVICE) as? PowerManager }
    var isUnrestrictedBattery by remember {
        mutableStateOf(pm?.isIgnoringBatteryOptimizations(context.packageName) == true)
    }

    var currency by remember(settings.currencySymbol) { mutableStateOf(settings.currencySymbol) }
    var bwCost by remember(settings.bwCostPerPage) { mutableStateOf(formatRateField(settings.bwCostPerPage)) }
    var colorCost by remember(settings.colorCostPerPage) { mutableStateOf(formatRateField(settings.colorCostPerPage)) }
    var bwSell by remember(settings.bwSellPricePerPage) { mutableStateOf(formatRateField(settings.bwSellPricePerPage)) }
    var colorSell by remember(settings.colorSellPricePerPage) { mutableStateOf(formatRateField(settings.colorSellPricePerPage)) }
    var pricingError by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Background Working Mode (Unrestricted Battery / Foreground Keep-Alive)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isUnrestrictedBattery) Icons.Default.CheckCircle else Icons.Default.BatteryChargingFull,
                            contentDescription = null,
                            tint = if (isUnrestrictedBattery) EmeraldSuccess else AmberWarning
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Background Working Mode", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (isUnrestrictedBattery) {
                                    "Unrestricted — SwiftPrint stays active when screen locks or switching apps"
                                } else {
                                    "Recommended: Disable Android battery optimization so print queue & 5-day draft service never pause in background"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (!isUnrestrictedBattery) {
                        Button(
                            onClick = {
                                runCatching {
                                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                    isUnrestrictedBattery = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Allow Unrestricted Background Printing")
                        }
                    }
                }
            }
        }

        // Business Cost & Revenue Pricing
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Cost & Shop Revenue Rates", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = currency,
                        onValueChange = { currency = it.take(6) },
                        label = { Text("Currency (e.g. LKR, $, EUR)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = bwCost,
                            onValueChange = { bwCost = sanitizeDecimalInput(it); pricingError = null },
                            label = { Text("B&W Cost / pg") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = colorCost,
                            onValueChange = { colorCost = sanitizeDecimalInput(it); pricingError = null },
                            label = { Text("Color Cost / pg") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = bwSell,
                            onValueChange = { bwSell = sanitizeDecimalInput(it); pricingError = null },
                            label = { Text("B&W Price / pg") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = colorSell,
                            onValueChange = { colorSell = sanitizeDecimalInput(it); pricingError = null },
                            label = { Text("Color Price / pg") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    val bwP = ((bwSell.toDoubleOrNull() ?: 0.0) - (bwCost.toDoubleOrNull() ?: 0.0)).coerceAtLeast(0.0)
                    val colP = ((colorSell.toDoubleOrNull() ?: 0.0) - (colorCost.toDoubleOrNull() ?: 0.0)).coerceAtLeast(0.0)
                    val sym = currency.trim().ifEmpty { "LKR" }
                    Text(
                        text = "Profit/Page → B&W: $sym ${formatRateField(bwP)} • Color: $sym ${formatRateField(colP)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = EmeraldSuccess,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (pricingError != null) {
                        Text(pricingError!!, style = MaterialTheme.typography.labelMedium, color = CoralError)
                    }
                    Button(
                        onClick = {
                            val bC = bwCost.toDoubleOrNull()
                            val cC = colorCost.toDoubleOrNull()
                            val bS = bwSell.toDoubleOrNull()
                            val cS = colorSell.toDoubleOrNull()
                            if (bC == null || cC == null || bS == null || cS == null) {
                                pricingError = "Enter valid numbers in all 4 cost/price fields."
                            } else {
                                onUpdatePricing(sym, bC, cC, bS, cS)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save Business Pricing")
                    }
                }
            }
        }

        // Smart Automation, Recovery & 5-Day Drafts
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Smart Recovery & Optimization", style = MaterialTheme.typography.titleSmall)

                    Text(
                        "Auto-Compress PDF Threshold: ${String.format(Locale.US, "%.1f", settings.autoCompressThresholdMb)} MB",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = settings.autoCompressThresholdMb,
                        onValueChange = { onUpdateAutomation(it, null, null, null, null, null) },
                        valueRange = 0.5f..15f
                    )

                    SettingToggleRow(
                        title = "Instant Queue on Preset Tap",
                        subtitle = "Tapping any preset chip immediately queues your selected PDF",
                        checked = settings.instantQueueOnPresetTap,
                        onCheckedChange = { onUpdateAutomation(null, null, null, it, null, null) }
                    )

                    SettingToggleRow(
                        title = "Auto-Resume After Paper Loaded",
                        subtitle = "Automatically resume from exact checkpoint once paper tray is refilled",
                        checked = settings.autoResumeAfterPaperLoaded,
                        onCheckedChange = { onUpdateAutomation(null, it, null, null, null, null) }
                    )

                    SettingToggleRow(
                        title = "Smart Multi-Printer Failover",
                        subtitle = "Offer 1-tap routing to Backup Printer if Primary is offline or jammed",
                        checked = settings.autoFailoverEnabled,
                        onCheckedChange = { onUpdateAutomation(null, null, it, null, null, null) }
                    )

                    Text("App Theme", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("SYSTEM" to "System", "LIGHT" to "Light", "DARK" to "Dark").forEach { (mode, label) ->
                            FilterChip(
                                selected = settings.darkThemeMode == mode,
                                onClick = { onUpdateAutomation(null, null, null, null, null, mode) },
                                label = { Text(label) }
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = IndigoPrimary.copy(alpha = 0.10f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "5-Day Draft Vault Active: Every loaded or printed PDF is cached locally for 5 days along with its compressed output so repeat prints skip re-compression automatically.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
