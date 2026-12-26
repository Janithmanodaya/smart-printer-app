package com.swiftprint.pro

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.swiftprint.pro.data.db.SwiftPrintDatabase
import com.swiftprint.pro.data.prefs.BusinessPreferences
import com.swiftprint.pro.data.repository.SwiftPrintRepository
import com.swiftprint.pro.engine.discovery.NsdPrinterDiscovery
import com.swiftprint.pro.engine.ipp.JippPrintClient
import com.swiftprint.pro.engine.pdf.IdCardComposer
import com.swiftprint.pro.engine.pdf.PdfDocumentCache
import com.swiftprint.pro.engine.pdf.PdfOptimizerEngine
import com.swiftprint.pro.engine.raw.RawPort9100Client
import com.swiftprint.pro.engine.recovery.PrinterHealthMonitor
import com.swiftprint.pro.engine.snmp.SnmpPrinterClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SwiftPrintApp : Application() {

    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: SwiftPrintDatabase
        private set
    lateinit var preferences: BusinessPreferences
        private set
    lateinit var repository: SwiftPrintRepository
        private set
    lateinit var documentCache: PdfDocumentCache
        private set
    lateinit var pdfOptimizer: PdfOptimizerEngine
        private set
    lateinit var idCardComposer: IdCardComposer
        private set
    lateinit var nsdDiscovery: NsdPrinterDiscovery
        private set
    lateinit var snmpClient: SnmpPrinterClient
        private set
    lateinit var ippClient: JippPrintClient
        private set
    lateinit var rawClient: RawPort9100Client
        private set
    lateinit var healthMonitor: PrinterHealthMonitor
        private set

    override fun onCreate() {
        super.onCreate()
        database = SwiftPrintDatabase.getInstance(this)
        preferences = BusinessPreferences(this)
        repository = SwiftPrintRepository(database, preferences)
        documentCache = PdfDocumentCache(this)
        pdfOptimizer = PdfOptimizerEngine(documentCache)
        idCardComposer = IdCardComposer(this, documentCache)
        nsdDiscovery = NsdPrinterDiscovery(this)
        snmpClient = SnmpPrinterClient()
        ippClient = JippPrintClient { severity, title, details, printerName ->
            applicationScope.launch {
                repository.logEvent(
                    severity = severity,
                    category = "IPP",
                    title = title,
                    details = details,
                    printerName = printerName
                )
            }
        }
        rawClient = RawPort9100Client()
        healthMonitor = PrinterHealthMonitor(repository, ippClient, snmpClient)

        createNotificationChannels()

        applicationScope.launch {
            repository.ensureDefaultsSeeded()
            repository.purgeExpiredDrafts()
            // Auto-heal ANY printer saved on Port 9100 (even if v1 saved it as RAW_9100) to safe IPP Port 631!
            repository.getAllPrinters().forEach { printer ->
                if (printer.port in 9100..9109) {
                    val healed = printer.copy(
                        port = 631,
                        ippPath = "/ipp/print",
                        protocol = com.swiftprint.pro.domain.PrintProtocol.AUTO_NEGOTIATE.name
                    )
                    repository.savePrinter(healed)
                    repository.logEvent(
                        severity = "INFO",
                        category = "SYSTEM",
                        title = "Auto-Repaired Port 9100 Printer",
                        details = "Migrated ${printer.name} (${printer.ipAddress}) from Port ${printer.port} (${printer.protocol}) to safe IPP Port 631 (AUTO_NEGOTIATE).",
                        printerName = printer.name
                    )
                }
            }
        }
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val queueChannel = NotificationChannel(
            CHANNEL_QUEUE,
            getString(R.string.channel_queue_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.channel_queue_desc)
            setShowBadge(false)
        }

        val alertsChannel = NotificationChannel(
            CHANNEL_ALERTS,
            getString(R.string.channel_alerts_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = getString(R.string.channel_alerts_desc)
            enableVibration(true)
        }

        val completedChannel = NotificationChannel(
            CHANNEL_COMPLETED,
            getString(R.string.channel_completed_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = getString(R.string.channel_completed_desc)
            setShowBadge(true)
        }

        manager.createNotificationChannel(queueChannel)
        manager.createNotificationChannel(alertsChannel)
        manager.createNotificationChannel(completedChannel)
    }

    companion object {
        const val CHANNEL_QUEUE = "swiftprint_queue_channel"
        const val CHANNEL_ALERTS = "swiftprint_alerts_channel"
        const val CHANNEL_COMPLETED = "swiftprint_completed_channel"
    }
}
