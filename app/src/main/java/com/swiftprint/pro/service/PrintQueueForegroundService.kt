package com.swiftprint.pro.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.hp.jipp.model.JobState
import com.swiftprint.pro.MainActivity
import com.swiftprint.pro.R
import com.swiftprint.pro.SwiftPrintApp
import com.swiftprint.pro.data.db.PrintJobEntity
import com.swiftprint.pro.data.db.PrinterProfileEntity
import com.swiftprint.pro.domain.ColorMode
import com.swiftprint.pro.domain.DuplexMode
import com.swiftprint.pro.domain.FaultType
import com.swiftprint.pro.domain.JobStatus
import com.swiftprint.pro.domain.PaperSize
import com.swiftprint.pro.domain.PrintProtocol
import com.swiftprint.pro.engine.discovery.StaticIpValidator
import com.swiftprint.pro.engine.recovery.PrintRecoveryStateMachine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class PrintQueueForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var workerJob: Job? = null
    private var paperRecoveryPollerJob: Job? = null

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val isNetworkAvailable = AtomicBoolean(true)
    private val app: SwiftPrintApp get() = application as SwiftPrintApp

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        registerNetworkMonitor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundSafe(
            buildQueueNotification(
                title = "SwiftPrint Pro Queue",
                content = "Preparing background print engine...",
                progress = -1
            )
        )

        val action = intent?.action ?: ACTION_START_QUEUE
        val jobId = intent?.getLongExtra(EXTRA_JOB_ID, -1L) ?: -1L

        serviceScope.launch {
            when (action) {
                ACTION_PAUSE_QUEUE -> {
                    app.preferences.setQueueGloballyPaused(true)
                    updateQueueNotification("Print Queue Paused", "Tap to resume printing", -1)
                }
                ACTION_RESUME_QUEUE -> {
                    app.preferences.setQueueGloballyPaused(false)
                    ensureWorkerRunning()
                }
                ACTION_RESUME_JOB -> {
                    if (jobId > 0L) {
                        paperRecoveryPollerJob?.cancel()
                        app.repository.resumeJob(jobId, decrementPageByOne = false)
                        app.preferences.setQueueGloballyPaused(false)
                        ensureWorkerRunning()
                    }
                }
                ACTION_REPRINT_LAST_AND_RESUME -> {
                    if (jobId > 0L) {
                        paperRecoveryPollerJob?.cancel()
                        app.repository.resumeJob(jobId, decrementPageByOne = true)
                        app.preferences.setQueueGloballyPaused(false)
                        ensureWorkerRunning()
                    }
                }
                ACTION_CONTINUE_MANUAL_DUPLEX -> {
                    if (jobId > 0L) {
                        val existing = app.repository.getJobById(jobId)
                        if (existing != null && existing.statusEnum() == JobStatus.PAUSED_MANUAL_DUPLEX) {
                            app.repository.updateJob(
                                existing.copy(
                                    currentPass = 2,
                                    status = JobStatus.QUEUED.name,
                                    faultType = FaultType.NONE.name,
                                    faultMessage = ""
                                )
                            )
                            ensureWorkerRunning()
                        }
                    }
                }
                ACTION_CANCEL_JOB -> {
                    if (jobId > 0L) {
                        val job = app.repository.getJobById(jobId)
                        if (job != null) {
                            if (job.ippJobId > 0) {
                                app.repository.getPrinterById(job.printerId)?.let { printer ->
                                    app.ippClient.cancelJob(printer, job.ippJobId)
                                }
                            }
                            app.repository.cancelJob(jobId)
                            app.repository.recordJobHistory(job, JobStatus.CANCELLED)
                        }
                        ensureWorkerRunning()
                    }
                }
                ACTION_REROUTE_FAILOVER -> {
                    val rerouted = app.repository.rerouteQueuedToBackup()
                    if (rerouted) {
                        app.preferences.setQueueGloballyPaused(false)
                        ensureWorkerRunning()
                    }
                }
                else -> {
                    ensureWorkerRunning()
                }
            }
        }
        return START_STICKY
    }

    private fun ensureWorkerRunning() {
        if (workerJob?.isActive == true) return
        workerJob = serviceScope.launch {
            acquireLocks()
            try {
                processQueueLoop()
            } finally {
                releaseLocks()
            }
        }
    }

    private suspend fun processQueueLoop() {
        while (serviceScope.isActive) {
            val settings = app.repository.settingsFlow.first()
            if (settings.queueGloballyPaused) {
                updateQueueNotification("Print Queue Paused", "Waiting for user to resume queue", -1)
                delay(1500L)
                continue
            }

            val nextJob = app.repository.getNextQueuedJob()
            if (nextJob == null) {
                val stillPending = app.repository.getInterruptedJobs()
                if (stillPending.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return
                } else {
                    updateQueueNotification(
                        "SwiftPrint Pro — Action Needed",
                        "${stillPending.size} job(s) paused awaiting recovery",
                        -1
                    )
                    delay(3000L)
                    continue
                }
            }

            executePrintJob(nextJob)
        }
    }

    private suspend fun executePrintJob(initialJob: PrintJobEntity) {
        var job = initialJob
        val printer = app.repository.getPrinterById(job.printerId)
            ?: app.repository.getDefaultPrinter()

        if (printer == null) {
            app.repository.updateJobStatus(
                job.id,
                JobStatus.PAUSED_ERROR,
                FaultType.PRINTER_OFFLINE,
                "No printer configured. Add a Wi-Fi or Static IP printer."
            )
            fireAlertNotification(
                jobId = job.id,
                title = "No Printer Configured",
                body = "Add a printer in SwiftPrint Pro to print ${job.documentName}."
            )
            return
        }

        val sourceFile = File(job.cachedFilePath)
        if (!sourceFile.exists() || sourceFile.length() == 0L) {
            app.repository.updateJobStatus(
                job.id,
                JobStatus.FAILED,
                FaultType.UNKNOWN,
                "Cached document file missing. Please re-select file."
            )
            app.repository.recordJobHistory(job, JobStatus.FAILED)
            return
        }

        if (job.startedAt == 0L) {
            job = job.copy(startedAt = System.currentTimeMillis())
            app.repository.updateJob(job)
        }

        val settings = app.repository.settingsFlow.first()
        val options = job.toPrintOptions()

        // ---- STEP 1: OPTIMIZATION (WITH 5-DAY DRAFT CACHE HIT CHECK) ----
        val optCacheKey = buildOptimizationCacheKey(job, options)
        val cachedOptimizedDraft = if (job.sourceContentHash.isNotBlank()) {
            app.repository.findReusableOptimizedDraft(job.sourceContentHash, optCacheKey)
        } else null

        val workingFile: File = if (!job.optimizedFilePath.isNullOrBlank() && File(job.optimizedFilePath).exists()) {
            File(job.optimizedFilePath)
        } else if (cachedOptimizedDraft != null && !cachedOptimizedDraft.optimizedFilePath.isNullOrBlank()) {
            // Instant 5-day Draft Cache Hit! Zero repeat compression!
            val cachedOptFile = File(cachedOptimizedDraft.optimizedFilePath)
            app.repository.saveOptimizationResult(
                jobId = job.id,
                optimizedPath = cachedOptFile.absolutePath,
                optimizedBytes = cachedOptFile.length(),
                totalPages = cachedOptimizedDraft.pageCount.coerceAtLeast(1)
            )
            job = job.copy(
                optimizedFilePath = cachedOptFile.absolutePath,
                optimizedSizeBytes = cachedOptFile.length(),
                totalPages = cachedOptimizedDraft.pageCount.coerceAtLeast(1)
            )
            updateQueueNotification(
                "Instant Cache Hit: ${job.documentName}",
                "Reusing 5-day compressed draft (skipped re-compression)",
                25
            )
            cachedOptFile
        } else {
            app.repository.updateJobStatus(job.id, JobStatus.OPTIMIZING)
            updateQueueNotification("Optimizing ${job.documentName}", "Compressing & preparing pages...", 10)
            try {
                val selectedPages = job.selectedPagesCsv
                    .split(",")
                    .mapNotNull { it.trim().toIntOrNull() }
                val rotations = job.rotatedPagesCsv
                    .split(",")
                    .mapNotNull { token ->
                        val parts = token.split(":")
                        if (parts.size == 2) {
                            val idx = parts[0].toIntOrNull()
                            val deg = parts[1].toIntOrNull()
                            if (idx != null && deg != null) idx to deg else null
                        } else null
                    }.toMap()

                val optResult = app.pdfOptimizer.optimizePdf(
                    sourceFile = sourceFile,
                    options = options,
                    autoCompressThresholdMb = settings.autoCompressThresholdMb,
                    selectedPagesZeroBased = selectedPages,
                    rotationsByPage = rotations
                ) { pct ->
                    serviceScope.launch {
                        app.repository.savePageCheckpoint(job.id, job.lastConfirmedPage, (pct * 0.25f).toInt(), 0)
                        updateQueueNotification("Optimizing ${job.documentName}", "Smart PDF Optimizer $pct%", pct)
                    }
                }
                app.repository.saveOptimizationResult(
                    jobId = job.id,
                    optimizedPath = optResult.outputFile.absolutePath,
                    optimizedBytes = optResult.optimizedBytes,
                    totalPages = optResult.outputPageCount
                )
                if (job.sourceContentHash.isNotBlank()) {
                    app.repository.cacheOptimizedFileInDraft(
                        sourceContentHash = job.sourceContentHash,
                        optimizationKey = optCacheKey,
                        optimizedFilePath = optResult.outputFile.absolutePath,
                        optimizedSizeBytes = optResult.optimizedBytes,
                        outputPageCount = optResult.outputPageCount
                    )
                }
                job = job.copy(
                    optimizedFilePath = optResult.outputFile.absolutePath,
                    optimizedSizeBytes = optResult.optimizedBytes,
                    totalPages = optResult.outputPageCount
                )
                optResult.outputFile
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.repository.updateJobStatus(
                    job.id,
                    JobStatus.FAILED,
                    FaultType.UNKNOWN,
                    "PDF optimization failed: ${e.message}"
                )
                app.repository.recordJobHistory(job, JobStatus.FAILED)
                return
            }
        }

        // ---- STEP 2: CONNECT & PRE-FLIGHT HEALTH CHECK WITH BACKOFF ----
        val negotiatedIpp = connectWithReconnectBackoff(job, printer, settings.maxReconnectRetries)
            ?: return

        // Pre-flight hardware fault guard (Paper Empty / Jam / Cover Open / Ink Empty)
        val liveStatus = app.healthMonitor.pollPrinter(printer)
        if (liveStatus.faultType != FaultType.NONE && liveStatus.faultType != FaultType.PRINTER_OFFLINE) {
            handleRecoverableHardwareFault(job, printer, liveStatus.faultType)
            return
        }

        // ---- STEP 3: DETERMINE PAGE SEQUENCE (MANUAL DUPLEX OR CHECKPOINT RESUME) ----
        val totalOutputPages = app.documentCache.countPdfPagesSafe(workingFile).coerceAtLeast(1)
        val isManualDuplex = options.duplexMode == DuplexMode.SMART_MANUAL && totalOutputPages > 1
        val manualPlan = if (isManualDuplex) {
            PrintRecoveryStateMachine.buildManualDuplexPlan(totalOutputPages)
        } else {
            null
        }

        val targetPageSequence: List<Int> = when {
            isManualDuplex && job.currentPass == 1 -> {
                job = job.copy(totalPasses = 2)
                app.repository.updateJob(job)
                manualPlan!!.pass1OddZeroBased.drop(job.lastConfirmedPage.coerceAtLeast(0))
            }
            isManualDuplex && job.currentPass == 2 -> {
                val pass1Count = manualPlan!!.pass1OddZeroBased.size
                val doneInPass2 = (job.lastConfirmedPage - pass1Count).coerceAtLeast(0)
                manualPlan.pass2EvenReversedZeroBased.drop(doneInPass2)
            }
            else -> {
                val startIdx = job.lastConfirmedPage.coerceIn(0, totalOutputPages)
                (startIdx until totalOutputPages).toList()
            }
        }

        if (targetPageSequence.isEmpty()) {
            completeJobSuccess(job)
            return
        }

        // ---- STEP 4: PAGE-BY-PAGE STREAMING WITH CHECKPOINT PERSISTENCE ----
        app.repository.updateJobStatus(job.id, JobStatus.PRINTING)
        val protocol = printer.protocolEnum()
        // For Epson EcoTank & inkjets: only use native PDF if printer EXPLICITLY advertises application/pdf!
        // Otherwise use PWG-Raster (preferred on Epson L6460) -> PCLm -> JPEG automatic fallback!
        val useNativePdf = when (protocol) {
            PrintProtocol.IPP_NATIVE -> negotiatedIpp.supportsPdf || negotiatedIpp.supportedFormats.isEmpty()
            PrintProtocol.AUTO_NEGOTIATE -> negotiatedIpp.supportsPdf
            else -> false
        }
        val preferPwgRaster = negotiatedIpp.supportsPwgRaster || !negotiatedIpp.supportsPclm
        val usePclm = !preferPwgRaster
        val isGrayscale = options.colorMode == ColorMode.BLACK_AND_WHITE
        val paperSize = PaperSize.fromName(job.paperSize)
        val rasterDpi = when (options.quality) {
            com.swiftprint.pro.domain.PrintQualityMode.DRAFT -> 150
            com.swiftprint.pro.domain.PrintQualityMode.NORMAL -> 200
            com.swiftprint.pro.domain.PrintQualityMode.HIGH -> 300
        }

        val totalCopies = options.copies.coerceIn(1, 99)
        var confirmedCount = job.lastConfirmedPage

        for (copyIdx in 1..totalCopies) {
            // If using pipelined raster over IPP (PWG-Raster / PCLm / JPEG fallback)
            if (protocol != PrintProtocol.RAW_9100 && !useNativePdf) {
                val rasterChannel = app.pdfOptimizer.streamRasterPagesPipelined(
                    scope = serviceScope,
                    pdfFile = workingFile,
                    pageIndicesZeroBased = targetPageSequence,
                    paperSize = paperSize,
                    dpi = rasterDpi,
                    grayscale = isGrayscale
                )
                try {
                    for (rasterPage in rasterChannel) {
                        if (isJobCancelledOrPaused(job.id)) {
                            rasterPage.bitmap.recycle()
                            rasterChannel.cancel()
                            return
                        }
                        try {
                            val pageLabel = "${job.documentName}_P${rasterPage.pageIndex + 1}"
                            var submit = app.ippClient.printRasterBitmaps(
                                printer = printer,
                                bitmaps = listOf(rasterPage.bitmap),
                                dpi = rasterDpi,
                                usePclm = usePclm,
                                stripHeight = negotiatedIpp.pclmStripHeight,
                                jobName = pageLabel,
                                options = options,
                                tempDir = cacheDir
                            ) { speedKbps ->
                                serviceScope.launch {
                                    val pct = computeProgressPercent(confirmedCount, totalOutputPages)
                                    app.repository.savePageCheckpoint(job.id, confirmedCount, pct, speedKbps)
                                    updateQueueNotification(
                                        "Printing ${job.documentName}",
                                        "Page ${confirmedCount + 1}/$totalOutputPages • $speedKbps KB/s",
                                        pct
                                    )
                                }
                            }
                            // Automatic fallback to direct image/jpeg if printer rejects PWG-Raster/PCLm format!
                            if (!submit.success && (submit.statusCode == 0x040A || submit.statusCode == 0x0400)) {
                                val jpegTmp = File(cacheDir, "page_${System.currentTimeMillis()}.jpg")
                                try {
                                    java.io.FileOutputStream(jpegTmp).use { out ->
                                        rasterPage.bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out)
                                    }
                                    submit = app.ippClient.printJpegFile(
                                        printer = printer,
                                        jpegFile = jpegTmp,
                                        jobName = pageLabel,
                                        options = options
                                    )
                                } finally {
                                    jpegTmp.delete()
                                }
                            }
                            if (!submit.success) {
                                handleSubmitOrFaultError(job, printer, submit.faultType, "${submit.statusMessage} (0x${submit.statusCode.toString(16)})")
                                rasterChannel.cancel()
                                return
                            }
                            val confirmed = waitAndVerifyPagePrinted(job, printer, submit.ippJobId)
                            if (!confirmed) {
                                rasterChannel.cancel()
                                return
                            }
                            confirmedCount++
                            val pct = computeProgressPercent(confirmedCount, totalOutputPages)
                            app.repository.savePageCheckpoint(job.id, confirmedCount, pct, 0)
                            job = job.copy(lastConfirmedPage = confirmedCount, progressPercent = pct)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val fault = PrintRecoveryStateMachine.classifyNetworkException(e)
                            handleNetworkInterruption(job, printer, fault, e.message ?: "Connection dropped")
                            rasterChannel.cancel()
                            return
                        } finally {
                            rasterPage.bitmap.recycle()
                        }
                    }
                } finally {
                    rasterChannel.cancel()
                }
            } else {
                // Native PDF over IPP or High-Speed RAW Port 9100 — stream per-page checkpoint segments
                for (pageIndex in targetPageSequence) {
                    if (isJobCancelledOrPaused(job.id)) return

                    val singlePagePdf = app.pdfOptimizer.extractSubsetPdf(
                        sourcePdf = workingFile,
                        pageIndicesZeroBased = listOf(pageIndex),
                        paperSize = paperSize,
                        dpi = rasterDpi,
                        grayscale = isGrayscale
                    )
                    try {
                        val pctBefore = computeProgressPercent(confirmedCount, totalOutputPages)
                        updateQueueNotification(
                            "Printing ${job.documentName}",
                            "Page ${confirmedCount + 1} of $totalOutputPages (Copy $copyIdx/$totalCopies)",
                            pctBefore
                        )
                        if (protocol == PrintProtocol.RAW_9100) {
                            app.rawClient.streamFile(
                                ipAddress = printer.ipAddress,
                                port = if (printer.port == 631) 9100 else printer.port,
                                file = singlePagePdf
                            ) { _, _, speedKbps ->
                                serviceScope.launch {
                                    app.repository.savePageCheckpoint(job.id, confirmedCount, pctBefore, speedKbps)
                                }
                            }
                            // Verify SNMP post-page health for RAW 9100
                            val postTelemetry = app.snmpClient.queryPrinterTelemetry(printer.ipAddress)
                            if (postTelemetry.detectedFault != FaultType.NONE) {
                                handleRecoverableHardwareFault(job, printer, postTelemetry.detectedFault)
                                return
                            }
                        } else {
                            val submit = app.ippClient.printPdfFile(
                                printer = printer,
                                pdfFile = singlePagePdf,
                                jobName = "${job.documentName}_p${pageIndex + 1}",
                                options = options
                            ) { speedKbps ->
                                serviceScope.launch {
                                    app.repository.savePageCheckpoint(job.id, confirmedCount, pctBefore, speedKbps)
                                }
                            }
                            if (!submit.success) {
                                handleSubmitOrFaultError(job, printer, submit.faultType, submit.statusMessage)
                                return
                            }
                            val confirmed = waitAndVerifyPagePrinted(job, printer, submit.ippJobId)
                            if (!confirmed) return
                        }

                        confirmedCount++
                        val pctAfter = computeProgressPercent(confirmedCount, totalOutputPages)
                        app.repository.savePageCheckpoint(job.id, confirmedCount, pctAfter, 0)
                        job = job.copy(lastConfirmedPage = confirmedCount, progressPercent = pctAfter)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val fault = PrintRecoveryStateMachine.classifyNetworkException(e)
                        handleNetworkInterruption(job, printer, fault, e.message ?: "Transfer interrupted")
                        return
                    } finally {
                        singlePagePdf.delete()
                    }
                }
            }
        }

        // ---- STEP 5: MANUAL DUPLEX PASS 1 HANDOFF OR COMPLETION ----
        if (isManualDuplex && job.currentPass == 1 && manualPlan != null && manualPlan.pass2EvenReversedZeroBased.isNotEmpty()) {
            val extraNote = if (manualPlan.requiresBlankWarning) {
                "Odd total pages: remove the last single-sided sheet before flipping the stack."
            } else {
                "Flip the printed stack and reinsert into the tray to print Even pages in exact order."
            }
            app.repository.updateJob(
                job.copy(
                    status = JobStatus.PAUSED_MANUAL_DUPLEX.name,
                    faultType = FaultType.NONE.name,
                    faultMessage = extraNote,
                    lastConfirmedPage = confirmedCount
                )
            )
            fireAlertNotification(
                jobId = job.id,
                title = "Pass 1 Complete — Flip Paper Stack",
                body = "$extraNote Tap Continue Even Pages in SwiftPrint Pro."
            )
            return
        }

        completeJobSuccess(job.copy(lastConfirmedPage = totalOutputPages))
    }

    private suspend fun connectWithReconnectBackoff(
        job: PrintJobEntity,
        printer: PrinterProfileEntity,
        maxRetries: Int
    ): com.swiftprint.pro.engine.ipp.IppPrinterAttributesResult? {
        app.repository.updateJobStatus(job.id, JobStatus.CONNECTING)
        updateQueueNotification("Connecting to ${printer.name}", "${printer.ipAddress}:${printer.port}", 20)

        for (attempt in 0..maxRetries) {
            if (isJobCancelledOrPaused(job.id)) return null

            if (printer.protocolEnum() == PrintProtocol.RAW_9100) {
                val tcp = StaticIpValidator.probeTcp(
                    printer.ipAddress,
                    if (printer.port == 631) 9100 else printer.port
                )
                if (tcp.reachable) {
                    return com.swiftprint.pro.engine.ipp.IppPrinterAttributesResult(
                        reachable = true,
                        pingMs = tcp.pingMs,
                        supportedFormats = listOf("application/pdf")
                    )
                }
            } else {
                val attrs = app.ippClient.getPrinterAttributes(printer)
                if (attrs.reachable) {
                    if (attempt > 0) {
                        val updated = app.repository.getJobById(job.id)
                        if (updated != null) {
                            app.repository.updateJob(updated.copy(faultsRecovered = updated.faultsRecovered + 1))
                        }
                    }
                    return attrs
                }
            }

            if (attempt < maxRetries) {
                val waitMs = PrintRecoveryStateMachine.reconnectBackoffDelayMs(attempt)
                app.repository.updateJobStatus(
                    job.id,
                    JobStatus.RECONNECTING,
                    FaultType.WIFI_DROPPED,
                    "Printer unreachable — retry ${attempt + 1}/$maxRetries in ${waitMs / 1000}s..."
                )
                updateQueueNotification(
                    "Reconnecting to ${printer.name}",
                    "Attempt ${attempt + 1}/$maxRetries — Zero pages lost",
                    -1
                )
                delay(waitMs)
            }
        }

        val detailMsg = "Could not reach ${printer.name} (${printer.ipAddress}:${printer.port}). Check printer IPP/Wi-Fi, retry, or use System Print."
        app.repository.updateJobStatus(
            job.id,
            JobStatus.PAUSED_ERROR,
            FaultType.PRINTER_OFFLINE,
            detailMsg
        )
        fireAlertNotification(
            jobId = job.id,
            title = "Printer Offline — ${printer.name}",
            body = "Paused safely at Page ${job.lastConfirmedPage}/${job.totalPages}. Tap to resume or failover."
        )
        return null
    }

    private suspend fun waitAndVerifyPagePrinted(
        job: PrintJobEntity,
        printer: PrinterProfileEntity,
        ippJobId: Int
    ): Boolean {
        if (ippJobId <= 0) {
            // Printer accepted job without returning job-id; check SNMP quickly
            val snmp = app.snmpClient.queryPrinterTelemetry(printer.ipAddress)
            if (snmp.detectedFault != FaultType.NONE) {
                handleRecoverableHardwareFault(job, printer, snmp.detectedFault)
                return false
            }
            return true
        }

        // Poll IPP Get-Job-Attributes & SNMP until page completes or fault triggers (up to 90s per page)
        repeat(45) {
            if (isJobCancelledOrPaused(job.id)) {
                app.ippClient.cancelJob(printer, ippJobId)
                return false
            }
            val progress = app.ippClient.getJobAttributes(printer, ippJobId)
            val live = app.healthMonitor.pollPrinter(printer)

            if (live.faultType != FaultType.NONE && live.faultType != FaultType.PRINTER_OFFLINE) {
                handleRecoverableHardwareFault(job, printer, live.faultType)
                return false
            }

            if (progress.reachable) {
                when (progress.jobState) {
                    JobState.completed -> return true
                    JobState.aborted, JobState.canceled -> {
                        handleRecoverableHardwareFault(job, printer, FaultType.UNKNOWN)
                        return false
                    }
                    JobState.processingStopped -> {
                        val fault = if (live.faultType != FaultType.NONE) live.faultType else FaultType.PAPER_EMPTY
                        handleRecoverableHardwareFault(job, printer, fault)
                        return false
                    }
                    else -> {
                        if (progress.impressionsCompleted >= 1) return true
                    }
                }
            }
            delay(2000L)
        }
        return true
    }

    private suspend fun handleSubmitOrFaultError(
        job: PrintJobEntity,
        printer: PrinterProfileEntity,
        faultType: FaultType,
        detail: String
    ) {
        val resolved = if (faultType == FaultType.NONE) FaultType.UNKNOWN else faultType
        app.repository.updateJobStatus(
            job.id,
            JobStatus.PAUSED_ERROR,
            resolved,
            "Page ${job.lastConfirmedPage + 1}/${job.totalPages}: $detail"
        )
        fireAlertNotification(
            jobId = job.id,
            title = "${resolved.title} — ${job.documentName}",
            body = "Paused at Page ${job.lastConfirmedPage + 1} of ${job.totalPages}. ${resolved.recoveryHint}"
        )
    }

    private suspend fun handleRecoverableHardwareFault(
        job: PrintJobEntity,
        printer: PrinterProfileEntity,
        fault: FaultType
    ) {
        val msg = "${fault.title} on Page ${job.lastConfirmedPage + 1} of ${job.totalPages}. ${fault.recoveryHint}"
        app.repository.updateJobStatus(job.id, JobStatus.PAUSED_ERROR, fault, msg)
        fireAlertNotification(
            jobId = job.id,
            title = "${fault.title} (Page ${job.lastConfirmedPage + 1}/${job.totalPages})",
            body = fault.recoveryHint
        )

        if (fault == FaultType.PAPER_EMPTY) {
            startPaperOutRecoveryPoller(job.id, printer)
        }
    }

    private suspend fun handleNetworkInterruption(
        job: PrintJobEntity,
        printer: PrinterProfileEntity,
        fault: FaultType,
        detail: String
    ) {
        val settings = app.repository.settingsFlow.first()
        val nextRetry = job.retryCount + 1
        if (nextRetry <= settings.maxReconnectRetries) {
            val waitMs = PrintRecoveryStateMachine.reconnectBackoffDelayMs(nextRetry - 1)
            app.repository.updateJob(
                job.copy(
                    status = JobStatus.RECONNECTING.name,
                    faultType = fault.name,
                    faultMessage = "Wi-Fi dropped ($detail). Auto-retrying #$nextRetry in ${waitMs / 1000}s from Page ${job.lastConfirmedPage + 1}...",
                    retryCount = nextRetry
                )
            )
            delay(waitMs)
            app.repository.updateJob(
                job.copy(
                    status = JobStatus.QUEUED.name,
                    faultType = FaultType.NONE.name,
                    faultMessage = "",
                    retryCount = nextRetry,
                    faultsRecovered = job.faultsRecovered + 1
                )
            )
        } else {
            app.repository.updateJobStatus(
                job.id,
                JobStatus.PAUSED_ERROR,
                FaultType.WIFI_DROPPED,
                "Wi-Fi lost at Page ${job.lastConfirmedPage + 1}/${job.totalPages}. Tap Resume when back online."
            )
            fireAlertNotification(
                jobId = job.id,
                title = "Wi-Fi Interrupted — ${job.documentName}",
                body = "Saved checkpoint at Page ${job.lastConfirmedPage}/${job.totalPages}. Tap to resume cleanly."
            )
        }
    }

    private fun startPaperOutRecoveryPoller(jobId: Long, printer: PrinterProfileEntity) {
        paperRecoveryPollerJob?.cancel()
        paperRecoveryPollerJob = serviceScope.launch {
            repeat(200) { // Poll every 3s for up to 10 minutes
                delay(3000L)
                val current = app.repository.getJobById(jobId) ?: return@launch
                if (current.statusEnum() != JobStatus.PAUSED_ERROR || current.faultEnum() != FaultType.PAPER_EMPTY) {
                    return@launch
                }
                val live = app.healthMonitor.pollPrinter(printer)
                if (live.isOnline && live.faultType == FaultType.NONE) {
                    val settings = app.repository.settingsFlow.first()
                    if (settings.autoResumeAfterPaperLoaded) {
                        app.repository.updateJob(
                            current.copy(
                                status = JobStatus.QUEUED.name,
                                faultType = FaultType.NONE.name,
                                faultMessage = "",
                                faultsRecovered = current.faultsRecovered + 1
                            )
                        )
                        ensureWorkerRunning()
                    } else {
                        app.repository.updateJobStatus(
                            jobId,
                            JobStatus.PAUSED_ERROR,
                            FaultType.PAPER_EMPTY,
                            "Paper detected! Tap 'Resume from Page ${current.lastConfirmedPage + 1}' to continue."
                        )
                        fireAlertNotification(
                            jobId = jobId,
                            title = "Paper Loaded — Ready to Resume",
                            body = "Tap to resume ${current.documentName} from Page ${current.lastConfirmedPage + 1}."
                        )
                    }
                    return@launch
                }
            }
        }
    }

    private suspend fun completeJobSuccess(job: PrintJobEntity) {
        val finished = job.copy(
            status = JobStatus.COMPLETED.name,
            faultType = FaultType.NONE.name,
            faultMessage = "",
            progressPercent = 100,
            completedAt = System.currentTimeMillis()
        )
        app.repository.updateJob(finished)
        app.repository.recordJobHistory(finished, JobStatus.COMPLETED)
        if (job.sourceContentHash.isNotBlank()) {
            app.repository.markDraftPrinted(job.sourceContentHash)
        }
        app.repository.purgeExpiredDrafts()
        updateQueueNotification("Completed: ${job.documentName}", "${job.totalPages} page(s) printed", 100)
    }

    private fun buildOptimizationCacheKey(
        job: PrintJobEntity,
        options: com.swiftprint.pro.domain.PrintOptions
    ): String {
        return listOf(
            options.compression.name,
            options.colorMode.name,
            options.paperSize.name,
            options.mediaType.name,
            options.imageFitMode.name,
            options.photoVividBoost.toString(),
            options.nupLayout.name,
            options.watermark.name,
            options.pageRangeMode.name,
            options.customPageRange.trim(),
            job.selectedPagesCsv,
            job.rotatedPagesCsv
        ).joinToString("|")
    }

    private suspend fun isJobCancelledOrPaused(jobId: Long): Boolean {
        val current = app.repository.getJobById(jobId) ?: return true
        val status = current.statusEnum()
        val globallyPaused = app.repository.settingsFlow.first().queueGloballyPaused
        return globallyPaused || status == JobStatus.CANCELLED || status == JobStatus.PAUSED_USER
    }

    private fun computeProgressPercent(confirmedPages: Int, totalPages: Int): Int {
        if (totalPages <= 0) return 100
        return (25 + ((confirmedPages.toFloat() / totalPages.toFloat()) * 75f)).toInt().coerceIn(25, 99)
    }

    private fun registerNetworkMonitor() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                isNetworkAvailable.set(true)
            }

            override fun onLost(network: Network) {
                isNetworkAvailable.set(false)
            }
        }
        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        } catch (_: Exception) {
        }
    }

    private fun acquireLocks() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SwiftPrintPro::PrintQueueWakeLock")?.apply {
                setReferenceCounted(false)
                acquire(30 * 60 * 1000L)
            }
        } catch (_: Exception) {
        }
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm?.createWifiLock(mode, "SwiftPrintPro::PrintQueueWifiLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {
        }
    }

    private fun startForegroundSafe(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID_QUEUE,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIF_ID_QUEUE, notification)
        }
    }

    private fun updateQueueNotification(title: String, content: String, progress: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(NOTIF_ID_QUEUE, buildQueueNotification(title, content, progress))
    }

    private fun buildQueueNotification(title: String, content: String, progress: Int): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, SwiftPrintApp.CHANNEL_QUEUE)
            .setSmallIcon(R.drawable.ic_notification_print)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (progress in 0..100) {
            builder.setProgress(100, progress, false)
        }
        return builder.build()
    }

    private fun fireAlertNotification(jobId: Long, title: String, body: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val openIntent = PendingIntent.getActivity(
            this,
            jobId.toInt(),
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, SwiftPrintApp.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification_print)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        nm.notify(NOTIF_ID_ALERT_BASE + (jobId.toInt() % 500), notif)
    }

    override fun onDestroy() {
        super.onDestroy()
        networkCallback?.let { cb ->
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {
            }
        }
        releaseLocks()
        serviceScope.cancel()
    }

    companion object {
        private const val NOTIF_ID_QUEUE = 1001
        private const val NOTIF_ID_ALERT_BASE = 2000

        const val ACTION_START_QUEUE = "com.swiftprint.pro.action.START_QUEUE"
        const val ACTION_PAUSE_QUEUE = "com.swiftprint.pro.action.PAUSE_QUEUE"
        const val ACTION_RESUME_QUEUE = "com.swiftprint.pro.action.RESUME_QUEUE"
        const val ACTION_RESUME_JOB = "com.swiftprint.pro.action.RESUME_JOB"
        const val ACTION_REPRINT_LAST_AND_RESUME = "com.swiftprint.pro.action.REPRINT_LAST_AND_RESUME"
        const val ACTION_CONTINUE_MANUAL_DUPLEX = "com.swiftprint.pro.action.CONTINUE_MANUAL_DUPLEX"
        const val ACTION_CANCEL_JOB = "com.swiftprint.pro.action.CANCEL_JOB"
        const val ACTION_REROUTE_FAILOVER = "com.swiftprint.pro.action.REROUTE_FAILOVER"
        const val EXTRA_JOB_ID = "extra_job_id"

        fun sendCommand(context: Context, action: String, jobId: Long = -1L) {
            val intent = Intent(context, PrintQueueForegroundService::class.java).apply {
                this.action = action
                if (jobId > 0L) putExtra(EXTRA_JOB_ID, jobId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
