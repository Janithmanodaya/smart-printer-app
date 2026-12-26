package com.swiftprint.pro.ui.history

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.swiftprint.pro.domain.DiscoveredPrinter
import com.swiftprint.pro.domain.PrintProtocol
import com.swiftprint.pro.ui.components.DiscoveryRadarAnimation
import com.swiftprint.pro.ui.theme.CoralError
import com.swiftprint.pro.ui.theme.EmeraldSuccess

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrinterManagerDialog(
    savedPrinterIps: Set<String>,
    discoveredPrinters: List<DiscoveredPrinter>,
    isScanning: Boolean,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onAddDiscovered: (DiscoveredPrinter) -> Unit,
    onAddStaticIp: (
        name: String,
        ip: String,
        port: Int,
        ippPath: String,
        protocol: PrintProtocol,
        onResult: (Boolean, String) -> Unit
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var ip by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf("631") }
    var ippPath by remember { mutableStateOf("/ipp/print") }
    var protocol by remember { mutableStateOf(PrintProtocol.AUTO_NEGOTIATE) }
    var statusFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    DisposableEffect(Unit) {
        onStartScan()
        onDispose { onStopScan() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Discover or Add Printer") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Wi-Fi mDNS Discovery Section with Radar Animation
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (isScanning) {
                            DiscoveryRadarAnimation(size = 86.dp)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Scanning Wi-Fi (_ipp._tcp, _ipps._tcp, Port 9100)...",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            OutlinedButton(onClick = onStartScan) {
                                Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Scan Wi-Fi Printers")
                            }
                        }

                        if (discoveredPrinters.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            discoveredPrinters.forEach { d ->
                                val alreadySaved = d.hostAddress in savedPrinterIps
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                        .clickable {
                                            onAddDiscovered(d)
                                            statusFeedback = true to "Connected & saved ${d.name} (${d.hostAddress})"
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.Print,
                                            contentDescription = null,
                                            tint = if (alreadySaved) EmeraldSuccess else MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(d.name, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                "${d.hostAddress}:${d.port}${d.ippPath}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (alreadySaved) {
                                            Icon(
                                                Icons.Default.CheckCircle,
                                                contentDescription = "Connected",
                                                tint = EmeraldSuccess
                                            )
                                        } else {
                                            Icon(Icons.Default.Add, contentDescription = "Add")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                Text("Direct Static IP (Corporate VLAN / EcoTank)", style = MaterialTheme.typography.titleSmall)

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Printer Name (e.g. Office Epson L3250)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = ip,
                        onValueChange = { ip = it },
                        label = { Text("IP Address") },
                        placeholder = { Text("192.168.1.50") },
                        singleLine = true,
                        modifier = Modifier.weight(2f)
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Port") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = ippPath,
                    onValueChange = { ippPath = it },
                    label = { Text("IPP Path") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        PrintProtocol.AUTO_NEGOTIATE,
                        PrintProtocol.IPP_NATIVE,
                        PrintProtocol.RAW_9100
                    ).forEach { p ->
                        FilterChip(
                            selected = protocol == p,
                            onClick = {
                                protocol = p
                                portText = if (p == PrintProtocol.RAW_9100) "9100" else "631"
                            },
                            label = { Text(p.label) }
                        )
                    }
                }

                statusFeedback?.let { (ok, msg) ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (ok) EmeraldSuccess else CoralError
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val port = portText.toIntOrNull() ?: if (protocol == PrintProtocol.RAW_9100) 9100 else 631
                    onAddStaticIp(name, ip, port, ippPath, protocol) { ok, msg ->
                        statusFeedback = ok to msg
                        if (ok) {
                            name = ""
                            ip = ""
                        }
                    }
                },
                enabled = ip.isNotBlank()
            ) {
                Text("Save Printer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}
