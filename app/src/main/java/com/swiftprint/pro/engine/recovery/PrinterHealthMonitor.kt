package com.swiftprint.pro.engine.recovery

import com.hp.jipp.model.PrinterState
import com.swiftprint.pro.data.db.PrinterProfileEntity
import com.swiftprint.pro.data.repository.SwiftPrintRepository
import com.swiftprint.pro.domain.FaultType
import com.swiftprint.pro.domain.PrinterLiveStatus
import com.swiftprint.pro.engine.discovery.StaticIpValidator
import com.swiftprint.pro.engine.ipp.JippPrintClient
import com.swiftprint.pro.engine.snmp.SnmpPrinterClient
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class PrinterHealthMonitor(
    private val repository: SwiftPrintRepository,
    private val ippClient: JippPrintClient,
    private val snmpClient: SnmpPrinterClient
) {
    suspend fun pollPrinter(printer: PrinterProfileEntity): PrinterLiveStatus = coroutineScope {
        val ippDeferred = async { ippClient.getPrinterAttributes(printer) }
        val snmpDeferred = async { snmpClient.queryPrinterTelemetry(printer.ipAddress) }
        val tcpDeferred = async { StaticIpValidator.probeBestPrinterPort(printer.ipAddress, printer.port) }

        val ipp = ippDeferred.await()
        val snmp = snmpDeferred.await()
        val tcp = tcpDeferred.await()

        val online = ipp.reachable || snmp.reachable || tcp.reachable
        val ping = when {
            ipp.pingMs > 0L -> ipp.pingMs
            tcp.pingMs > 0L -> tcp.pingMs
            else -> -1L
        }

        val combinedFault = when {
            !online -> FaultType.PRINTER_OFFLINE
            snmp.detectedFault != FaultType.NONE -> snmp.detectedFault
            ipp.faultType != FaultType.NONE -> ipp.faultType
            else -> FaultType.NONE
        }

        val stateLabel = when {
            !online -> "Offline"
            combinedFault != FaultType.NONE -> combinedFault.title
            ipp.printerState == PrinterState.processing || snmp.printerStatusCode == 4 -> "Printing"
            ipp.printerState == PrinterState.idle || snmp.printerStatusCode == 3 -> "Ready"
            else -> "Online"
        }

        val status = PrinterLiveStatus(
            printerId = printer.id,
            isOnline = online,
            pingMs = ping,
            stateLabel = stateLabel,
            stateReasons = ipp.stateReasons,
            inkLevels = snmp.inkSupplies,
            totalHardwarePages = snmp.hardwarePageCount,
            faultType = combinedFault,
            lastCheckedAt = System.currentTimeMillis()
        )
        repository.updateLiveStatus(status)
        status
    }
}
