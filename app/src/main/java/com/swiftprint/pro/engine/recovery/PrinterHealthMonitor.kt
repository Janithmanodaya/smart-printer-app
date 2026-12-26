package com.swiftprint.pro.engine.recovery

import com.hp.jipp.model.PrinterState
import com.swiftprint.pro.data.db.PrinterProfileEntity
import com.swiftprint.pro.data.repository.SwiftPrintRepository
import com.swiftprint.pro.domain.FaultType
import com.swiftprint.pro.domain.PrintProtocol
import com.swiftprint.pro.domain.PrinterLiveStatus
import com.swiftprint.pro.engine.discovery.StaticIpValidator
import com.swiftprint.pro.engine.ipp.JippPrintClient
import com.swiftprint.pro.engine.snmp.SnmpPrinterClient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

class PrinterHealthMonitor(
    private val repository: SwiftPrintRepository,
    private val ippClient: JippPrintClient,
    private val snmpClient: SnmpPrinterClient
) {
    suspend fun pollAllPrinters(printers: List<PrinterProfileEntity>): List<PrinterLiveStatus> = coroutineScope {
        printers.map { printer ->
            async { pollPrinter(printer) }
        }.awaitAll()
    }

    suspend fun pollPrinter(printer: PrinterProfileEntity): PrinterLiveStatus = coroutineScope {
        val isRawOnly = printer.protocolEnum() == PrintProtocol.RAW_9100

        // NEVER run IPP HTTP probe on port 9100! JippPrintClient also enforces this internally.
        val ippDeferred = async {
            if (isRawOnly) null else ippClient.getPrinterAttributes(printer)
        }
        val snmpDeferred = async { snmpClient.queryPrinterTelemetry(printer.ipAddress) }
        val tcpDeferred = async {
            if (isRawOnly) {
                StaticIpValidator.probeTcp(printer.ipAddress, if (printer.port > 0) printer.port else 9100)
            } else {
                StaticIpValidator.probeSafeIppPort(printer.ipAddress, printer.port)
            }
        }

        val ipp = ippDeferred.await()
        val snmp = snmpDeferred.await()
        val tcp = tcpDeferred.await()

        // Auto-repair saved printer port/path in DB if IPP discovered the exact working endpoint
        // (e.g. migrating an old port-9100 Epson L6460 entry to working port 631 / 443!)
        if (ipp != null && ipp.reachable && ipp.resolvedEndpoint != null) {
            val ep = ipp.resolvedEndpoint
            val formatsCsv = ipp.supportedFormats.joinToString(",")
            val needsUpdate = printer.port != ep.port ||
                printer.ippPath != ep.path ||
                (ipp.makeAndModel != null && printer.model == "Network Printer") ||
                (formatsCsv.isNotBlank() && printer.supportedFormatsCsv != formatsCsv)
            if (needsUpdate) {
                repository.savePrinter(
                    printer.copy(
                        port = ep.port,
                        ippPath = ep.path,
                        model = ipp.makeAndModel ?: printer.model,
                        supportsColor = ipp.supportsColor,
                        supportsDuplex = ipp.supportsDuplex,
                        supportedFormatsCsv = formatsCsv.ifBlank { printer.supportedFormatsCsv }
                    )
                )
            }
        }

        val online = (ipp?.reachable == true) || snmp.reachable || tcp.reachable
        val ping = when {
            (ipp?.pingMs ?: -1L) > 0L -> ipp!!.pingMs
            tcp.pingMs > 0L -> tcp.pingMs
            else -> -1L
        }

        // Only report hardware faults from reachable protocols — NEVER let a failed IPP probe
        // contradict an online SNMP/TCP printer with "Printer Unreachable • 23 ms"!
        val combinedFault = when {
            !online -> FaultType.PRINTER_OFFLINE
            snmp.detectedFault != FaultType.NONE -> snmp.detectedFault
            ipp?.reachable == true && ipp.faultType != FaultType.NONE -> ipp.faultType
            else -> FaultType.NONE
        }

        // Merge CMYK ink levels: prefer IPP marker-* supplies (works natively on Epson L6460!) then SNMP
        val mergedInkLevels = when {
            ipp != null && ipp.inkSupplies.isNotEmpty() -> ipp.inkSupplies
            snmp.inkSupplies.isNotEmpty() -> snmp.inkSupplies
            else -> emptyList()
        }

        val stateLabel = when {
            !online -> "Offline"
            combinedFault != FaultType.NONE -> combinedFault.title
            ipp?.printerState == PrinterState.processing || snmp.printerStatusCode == 4 -> "Printing"
            ipp?.printerState == PrinterState.idle || snmp.printerStatusCode == 3 -> "Ready"
            ipp?.reachable == true -> "Ready (IPP)"
            isRawOnly -> "Ready (RAW 9100)"
            else -> "Online (LAN)"
        }

        val status = PrinterLiveStatus(
            printerId = printer.id,
            isOnline = online,
            pingMs = ping,
            stateLabel = stateLabel,
            stateReasons = ipp?.stateReasons ?: emptyList(),
            inkLevels = mergedInkLevels,
            totalHardwarePages = snmp.hardwarePageCount,
            faultType = combinedFault,
            lastCheckedAt = System.currentTimeMillis()
        )
        repository.updateLiveStatus(status)
        status
    }
}
