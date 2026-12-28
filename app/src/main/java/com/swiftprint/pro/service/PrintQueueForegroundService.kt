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
                title = "SwiftPrint Pro Background Queue",
                summary = "Preparing print engine...",
                details = "Background print service active with WakeLock & WifiLock protection.",
                progress = -1
            )
        )

        val action = intent?.action ?: ACTION_START_QUEUE
        val jobId = intent?.getLongExtra(EXTRA_JOB_ID, -1L) ?: -1L

        serviceScope.launch {
            when (action) {
                ACTION_PAUSE_QUEUE -> {
                    app.preferences.setQueueGloballyPaused(true)
                    updateQueueNotification(
                        title = "Print Queue Paused",
                        summary = "Tap Resume to continue background printing",
                        details = "Background print queue is paused by user.\nAll page checkpoints are safely saved.",
                        progress = -1,
                        isPaused = true
                    )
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
                updateQueueNotification(
                    title = "Print Queue Paused",
                    summary = "Waiting for user to resume queue",
                    details = "Queue is paused. Tap Resume in notification or app to continue printing.",
                    progress = -1,
                    isPaused = true
                )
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
                    val first = stillPending.first()
                    updateQueueNotification(
                        title = "Action Needed: ${first.documentName}",
                        summary = "${stillPending.size} job(s) paused at checkpoint",
                        details = "Paused at Page ${first.lastConfirmedPage}/${first.totalPages} on ${first.printerName}.\nReason: ${first.faultMessage.ifBlank { first.faultEnum().title }}",
                        progress = first.progressPercent,
                        activeJobId = first.id,
                        isPaused = true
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

        val activeQueueCount = app.repository.activeQueueFlow.first().size
        val waitingOthers = (activeQueueCount - 1).coerceAtLeast(0)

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
                title = "Instant Cache Hit: ${job.documentName}",
                summary = "${printer.name} • Skipping re-compression (5-day draft)",
                details = buildDetailedProgressBody(
                    job = job,
                    printer = printer,
                    stageText = "Reusing 5-day pre-compressed draft (0s optimize)",
                    currentPage = job.lastConfirmedPage + 1,
                    totalPages = job.totalPages,
                    copyIndex = 1,
                    speedKbps = 0,
                    waitingOthers = waitingOthers
                ),
                progress = 25,
                activeJobId = job.id,
                queueCount = activeQueueCount
            )
            cachedOptFile
        } else {
            app.repository.updateJobStatus(job.id, JobStatus.OPTIMIZING)
            updateQueueNotification(
                title = "Optimizing: ${job.documentName}",
                summary = "${printer.name} • Compressing ${job.totalPages} page(s)...",
                details = buildDetailedProgressBody(
                    job = job,
                    printer = printer,
                    stageText = "Smart PDF Optimizer (${options.compression.label})",
                    currentPage = 1,
                    totalPages = job.totalPages,
                    copyIndex = 1,
                    speedKbps = 0,
                    waitingOthers = waitingOthers
                ),
                progress = 10,
                activeJobId = job.id,
                queueCount = activeQueueCount
            )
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
                        updateQueueNotification(
                            title = "Optimizing: ${job.documentName} ($pct%)",
                            summary = "${printer.name} • ${options.compression.label} • ${options.colorMode.label}",
                            details = buildDetailedProgressBody(
                                job = job,
                                printer = printer,
                                stageText = "Compressing PDF ($pct%)",
                                currentPage = 1,
                                totalPages = job.totalPages,
                                copyIndex = 1,
                                speedKbps = 0,
                                waitingOthers = waitingOthers
                            ),
                            progress = (pct * 0.25f).toInt(),
                            activeJobId = job.id,
                            queueCount = activeQueueCount
                        )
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
                app.repository.logEvent(
                    severity = "ERROR",
                    category = "PDF",
                    title = "PDF Optimization Failed",
                    details = "${e.javaClass.simpleName}: ${e.message}",
                    printerName = printer.name,
                    documentName = job.documentName
                )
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

        // ---- STEP 4: HIGH-SPEED CONTINUOUS MULTI-PAGE STREAMING (ZERO STOP-AND-START PAUSES!) ----
        app.repository.updateJobStatus(job.id, JobStatus.PRINTING)
        val protocol = printer.protocolEnum()
        val useNativePdf = when (protocol) {
            PrintProtocol.IPP_NATIVE -> negotiatedIpp.supportsPdf || negotiatedIpp.supportedFormats.isEmpty()
            PrintProtocol.AUTO_NEGOTIATE -> negotiatedIpp.supportsPdf
            else -> false
        }
        val preferPwgRaster = negotiatedIpp.supportsPwgRaster || !negotiatedIpp.supportsPclm
        val usePclm = !preferPwgRaster
        val isGrayscale = options.colorMode == ColorMode.BLACK_AND_WHITE
        val paperSize = PaperSize.fromName(job.paperSize)
        val rasterDpi = negotiatedIpp.bestPwgDpiForQuality(options.quality)
        val totalCopies = options.copies.coerceIn(1, 99)

        // Continuous chunk size: 20 pages per single IPP job (always even for Auto-Duplex!).
        // A 10-page duplex PDF goes as ONE continuous job at 100% printer hardware speed (zero 3-5s gaps!).
        val chunkPageSize = 20

        app.repository.logEvent(
            severity = "INFO",
            category = "QUEUE",
            title = "Starting Continuous High-Speed Stream (${printer.name})",
            details = "Endpoint=${negotiatedIpp.resolvedEndpoint?.httpUrl() ?: "${printer.ipAddress}:${printer.port}"} | Pages=${targetPageSequence.size} | Mode=${if (useNativePdf) "PDF" else if (usePclm) "PCLm" else "PWG-Raster"} @ ${rasterDpi}dpi | SheetBack=${negotiatedIpp.pwgSheetBack} | Duplex=${options.duplexMode.label}",
            printerName = printer.name,
            documentName = job.documentName
        )

        // Build full continuous page sequence across copies (collated or uncollated)
        val fullCopyExpandedPages: List<Int> = if (totalCopies <= 1) {
            targetPageSequence
        } else if (options.collate) {
            buildList { repeat(totalCopies) { addAll(targetPageSequence) } }
        } else {
            buildList {
                for (p in targetPageSequence) {
                    repeat(totalCopies) { add(p) }
                }
            }
        }
        val totalPrintImpressions = (job.lastConfirmedPage + fullCopyExpandedPages.size).coerceAtLeast(totalOutputPages)
        var confirmedCount = job.lastConfirmedPage

        val continuousChunks = fullCopyExpandedPages.chunked(chunkPageSize)
        for ((chunkIdx, chunkPages) in continuousChunks.withIndex()) {
            if (isJobCancelledOrPaused(job.id)) return

            try {
                val baseConfirmedForChunk = confirmedCount
                val startPageDisplay = (baseConfirmedForChunk + 1).coerceAtMost(totalPrintImpressions)
                val endPageDisplay = (baseConfirmedForChunk + chunkPages.size).coerceAtMost(totalPrintImpressions)
                val chunkLabel = if (continuousChunks.size == 1) {
                    job.documentName
                } else {
                    "${job.documentName}_C${chunkIdx + 1}"
                }

                if (protocol == PrintProtocol.RAW_9100) {
                    val rawFile = if (chunkIdx == 0 && continuousChunks.size == 1 && job.lastConfirmedPage == 0 && totalCopies == 1 && !isManualDuplex) {
                        workingFile
                    } else {
                        app.pdfOptimizer.extractSubsetPdf(
                            sourcePdf = workingFile,
                            pageIndicesZeroBased = chunkPages,
                            paperSize = paperSize,
                            dpi = rasterDpi,
                            grayscale = isGrayscale
                        )
                    }
                    try {
                        app.rawClient.streamFile(
                            ipAddress = printer.ipAddress,
                            port = if (printer.port == 631) 9100 else printer.port,
                            file = rawFile
                        ) { sent, total, speedKbps ->
                            val pct = computeProgressPercent(
                                baseConfirmedForChunk + ((sent.toFloat() / total.coerceAtLeast(1L)) * chunkPages.size).toInt(),
                                totalPrintImpressions
                            )
                            serviceScope.launch {
                                app.repository.savePageCheckpoint(job.id, baseConfirmedForChunk, pct, speedKbps)
                            }
                        }
                        val postTelemetry = app.snmpClient.queryPrinterTelemetry(printer.ipAddress)
                        if (postTelemetry.detectedFault != FaultType.NONE) {
                            handleRecoverableHardwareFault(job, printer, postTelemetry.detectedFault)
                            return
                        }
                    } finally {
                        if (rawFile != workingFile) rawFile.delete()
                    }
                } else if (useNativePdf) {
                    if (!waitUntilPrinterAcceptingJobs(job, printer)) return
                    val pdfToSend = if (chunkIdx == 0 && continuousChunks.size == 1 && job.lastConfirmedPage == 0 && totalCopies == 1 && !isManualDuplex) {
                        workingFile
                    } else {
                        app.pdfOptimizer.extractSubsetPdf(
                            sourcePdf = workingFile,
                            pageIndicesZeroBased = chunkPages,
                            paperSize = paperSize,
                            dpi = rasterDpi,
                            grayscale = isGrayscale
                        )
                    }
                    try {
                        val submit = submitWithBusyRetry(job, printer) {
                            app.ippClient.printPdfFile(
                                printer = printer,
                                pdfFile = pdfToSend,
                                jobName = chunkLabel,
                                options = options
                            ) { speedKbps ->
                                serviceScope.launch {
                                    val pct = computeProgressPercent(baseConfirmedForChunk, totalPrintImpressions)
                                    app.repository.savePageCheckpoint(job.id, baseConfirmedForChunk, pct, speedKbps)
                                    updateQueueNotification(
                                        title = "Printing P.$startPageDisplay-$endPageDisplay/$totalPrintImpressions: ${job.documentName}",
                                        summary = "${printer.name} • Continuous PDF • $speedKbps KB/s",
                                        details = buildDetailedProgressBody(
                                            job = job,
                                            printer = printer,
                                            stageText = "Continuous IPP PDF (${chunkPages.size} pages)",
                                            currentPage = startPageDisplay,
                                            totalPages = totalPrintImpressions,
                                            copyIndex = 1,
                                            speedKbps = speedKbps,
                                            waitingOthers = waitingOthers
                                        ),
                                        progress = pct,
                                        activeJobId = job.id,
                                        queueCount = activeQueueCount
                                    )
                                }
                            }
                        } ?: return
                        if (!submit.success) {
                            handleSubmitOrFaultError(job, printer, submit.faultType, "${submit.statusMessage} (0x${submit.statusCode.toString(16)})")
                            return
                        }
                        val tracked = waitAndTrackContinuousJob(
                            job = job,
                            printer = printer,
                            ippJobId = submit.ippJobId,
                            baseConfirmed = baseConfirmedForChunk,
                            chunkPageCount = chunkPages.size,
                            totalImpressions = totalPrintImpressions,
                            waitingOthers = waitingOthers,
                            activeQueueCount = activeQueueCount
                        )
                        if (!tracked) return
                    } finally {
                        if (pdfToSend != workingFile) pdfToSend.delete()
                    }
                } else {
                    // CONTINUOUS PWG-RASTER / PCLm SINGLE IPP JOB (Full Epson L6460 engine speed!)
                    if (!waitUntilPrinterAcceptingJobs(job, printer)) return

                    val submit = submitWithBusyRetry(job, printer) {
                        app.ippClient.printContinuousPdfAsRaster(
                            printer = printer,
                            pdfFile = workingFile,
                            pageIndicesZeroBased = chunkPages,
                            paperSize = paperSize,
                            dpi = rasterDpi,
                            usePclm = usePclm,
                            stripHeight = negotiatedIpp.pclmStripHeight,
                            pwgSheetBack = negotiatedIpp.pwgSheetBack,
                            jobName = chunkLabel,
                            options = options,
                            tempDir = cacheDir,
                            onEncodeProgress = { encoded, totalInChunk ->
                                serviceScope.launch {
                                    val encodePct = (20 + (encoded * 15 / totalInChunk.coerceAtLeast(1))).coerceIn(20, 35)
                                    updateQueueNotification(
                                        title = "Spooling ${chunkPages.size} Pages: ${job.documentName}",
                                        summary = "${printer.name} • Prepared $encoded/$totalInChunk pages (${rasterDpi} DPI)",
                                        details = buildDetailedProgressBody(
                                            job = job,
                                            printer = printer,
                                            stageText = "Preparing continuous ${if (usePclm) "PCLm" else "PWG-Raster"} ($encoded/$totalInChunk)",
                                            currentPage = startPageDisplay,
                                            totalPages = totalPrintImpressions,
                                            copyIndex = 1,
                                            speedKbps = 0,
                                            waitingOthers = waitingOthers
                                        ),
                                        progress = encodePct,
                                        activeJobId = job.id,
                                        queueCount = activeQueueCount
                                    )
                                }
                            },
                            onSpeedKbps = { speedKbps ->
                                serviceScope.launch {
                                    val pct = computeProgressPercent(baseConfirmedForChunk, totalPrintImpressions)
                                    app.repository.savePageCheckpoint(job.id, baseConfirmedForChunk, pct, speedKbps)
                                    updateQueueNotification(
                                        title = "Streaming ${chunkPages.size} Pages: ${job.documentName}",
                                        summary = "${printer.name} • Continuous • $speedKbps KB/s • ${options.duplexMode.shortLabel}",
                                        details = buildDetailedProgressBody(
                                            job = job,
                                            printer = printer,
                                            stageText = "Continuous ${if (usePclm) "PCLm" else "PWG-Raster"} ($rasterDpi DPI)",
                                            currentPage = startPageDisplay,
                                            totalPages = totalPrintImpressions,
                                            copyIndex = 1,
                                            speedKbps = speedKbps,
                                            waitingOthers = waitingOthers
                                        ),
                                        progress = pct,
                                        activeJobId = job.id,
                                        queueCount = activeQueueCount
                                    )
                                }
                            }
                        )
                    } ?: return

                    if (!submit.success) {
                        // Format fallback: if printer rejected PWG-Raster/PCLm format, stream per-page JPEG cleanly
                        if (submit.statusCode in 0x0400..0x04FF) {
                            app.repository.logEvent(
                                severity = "WARN",
                                category = "IPP",
                                title = "Continuous Raster Rejected — Fallback to JPEG",
                                details = "Returned 0x${submit.statusCode.toString(16)} (${submit.statusMessage}). Falling back to per-page image/jpeg.",
                                printerName = printer.name,
                                documentName = job.documentName
                            )
                            val jpegOk = streamChunkAsJpegFallback(
                                job = job,
                                printer = printer,
                                workingFile = workingFile,
                                chunkPages = chunkPages,
                                paperSize = paperSize,
                                dpi = rasterDpi,
                                grayscale = isGrayscale,
                                options = options,
                                baseConfirmed = baseConfirmedForChunk,
                                totalImpressions = totalPrintImpressions
                            )
                            if (!jpegOk) return
                        } else {
                            handleSubmitOrFaultError(job, printer, submit.faultType, "${submit.statusMessage} (0x${submit.statusCode.toString(16)})")
                            return
                        }
                    } else {
                        val tracked = waitAndTrackContinuousJob(
                            job = job,
                            printer = printer,
                            ippJobId = submit.ippJobId,
                            baseConfirmed = baseConfirmedForChunk,
                            chunkPageCount = chunkPages.size,
                            totalImpressions = totalPrintImpressions,
                            waitingOthers = waitingOthers,
                            activeQueueCount = activeQueueCount
                        )
                        if (!tracked) return
                    }
                }

                confirmedCount = (baseConfirmedForChunk + chunkPages.size).coerceAtMost(totalPrintImpressions)
                val pctAfter = computeProgressPercent(confirmedCount, totalPrintImpressions)
                app.repository.savePageCheckpoint(job.id, confirmedCount, pctAfter, 0)
                job = job.copy(lastConfirmedPage = confirmedCount, progressPercent = pctAfter)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val fault = PrintRecoveryStateMachine.classifyNetworkException(e)
                handleNetworkInterruption(job, printer, fault, e.message ?: "Transfer interrupted")
                return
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
                title = "Pass 1 Done — Flip Paper Stack (${job.documentName})",
                body = "$extraNote\nPrinter: ${printer.name} (${printer.ipAddress})\nCompleted: Odd pages (${manualPlan.pass1OddZeroBased.size} sheets).",
                isManualDuplex = true,
                lastConfirmedPage = confirmedCount,
                totalPages = totalOutputPages
            )
            return
        }

        completeJobSuccess(job.copy(lastConfirmedPage = totalOutputPages), printer)
    }

    private suspend fun connectWithReconnectBackoff(
        job: PrintJobEntity,
        printer: PrinterProfileEntity,
        maxRetries: Int
    ): com.swiftprint.pro.engine.ipp.IppPrinterAttributesResult? {
        app.repository.updateJobStatus(job.id, JobStatus.CONNECTING)
        updateQueueNotification(
            title = "Connecting: ${printer.name}",
            summary = "${printer.ipAddress}:${printer.port} • ${job.documentName}",
            details = "Document: ${job.documentName} (${job.totalPages} pg)\nPrinter: ${printer.name} (${printer.ipAddress}:${printer.port})\nProbing IPP capabilities & paper/ink health...",
            progress = 20,
            activeJobId = job.id
        )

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
                    title = "Reconnecting: ${printer.name}",
                    summary = "Attempt ${attempt + 1}/$maxRetries • Zero pages lost",
                    details = "Document: ${job.documentName}\nSaved Checkpoint: Page ${job.lastConfirmedPage}/${job.totalPages}\nRetrying ${printer.ipAddress}:${printer.port} in ${waitMs / 1000}s...",
                    progress = job.progressPercent,
                    activeJobId = job.id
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
            body = "Document: ${job.documentName}\nPrinter: ${printer.name} (${printer.ipAddress}:${printer.port})\nSaved Checkpoint: Page ${job.lastConfirmedPage}/${job.totalPages} (already-printed pages will NOT reprint).\nCheck printer power/Wi-Fi, then tap Resume.",
            lastConfirmedPage = job.lastConfirmedPage,
            totalPages = job.totalPages
        )
        return null
    }

    /**
     * Waits cleanly for single-slot inkjet printers (e.g. Epson EcoTank L6460) to finish
     * ejecting/finalizing the previous page so the next Print-Job never gets 0x0507 server-error-busy!
     */
    private suspend fun waitUntilPrinterAcceptingJobs(
        job: PrintJobEntity,
        printer: PrinterProfileEntity
    ): Boolean {
        repeat(45) {
            if (isJobCancelledOrPaused(job.id)) return false
            val attrs = app.ippClient.getPrinterAttributes(printer)
            if (attrs.reachable) {
                if (attrs.faultType != FaultType.NONE && attrs.faultType != FaultType.PRINTER_OFFLINE) {
                    handleRecoverableHardwareFault(job, printer, attrs.faultType)
                    return false
                }
                if (attrs.printerState == com.hp.jipp.model.PrinterState.idle || attrs.printerState == null) {
                    return true
                }
            }
            delay(1200L)
        }
        return true
    }

    /**
     * Automatically retries Print-Job whenever the printer replies 0x0507 (server-error-busy) or
     * 0x0506 (not-accepting-jobs), waiting until the printer is idle instead of faulting the job!
     */
    private suspend fun submitWithBusyRetry(
        job: PrintJobEntity,
        printer: PrinterProfileEntity,
        submitCall: suspend () -> com.swiftprint.pro.engine.ipp.IppJobSubmitResult
    ): com.swiftprint.pro.engine.ipp.IppJobSubmitResult? {
        var lastResult: com.swiftprint.pro.engine.ipp.IppJobSubmitResult? = null
        repeat(30) { attempt ->
            if (isJobCancelledOrPaused(job.id)) return null
            val res = submitCall()
            lastResult = res
            if (res.success) return res
            if (res.statusCode != 0x0507 && res.statusCode != 0x0506) {
                return res
            }
            if (attempt == 0) {
                app.repository.logEvent(
                    severity = "INFO",
                    category = "IPP",
                    title = "Printer Busy — Waiting Automatically",
                    details = "${printer.name} returned 0x${res.statusCode.toString(16)} (${res.statusMessage}). Waiting for previous page to finish before sending next page...",
                    printerName = printer.name,
                    documentName = job.documentName
                )
            }
            // Check for hardware faults (paper out / jam / cover open) while waiting
            val live = app.healthMonitor.pollPrinter(printer)
            if (live.faultType != FaultType.NONE && live.faultType != FaultType.PRINTER_OFFLINE && live.faultType != FaultType.PRINTER_BUSY) {
                handleRecoverableHardwareFault(job, printer, live.faultType)
                return null
            }
            delay(1500L)
        }
        return lastResult
    }

    /**
     * Tracks a continuous multi-page IPP job in real time using `job-impressions-completed` so
     * Epson L6460 prints all pages non-stop at 100% engine speed WHILE still updating the live
     * page checkpoint, Queue page preview, and Notification after every physical page!
     */
    private suspend fun waitAndTrackContinuousJob(
        job: PrintJobEntity,
        printer: PrinterProfileEntity,
        ippJobId: Int,
        baseConfirmed: Int,
        chunkPageCount: Int,
        totalImpressions: Int,
        waitingOthers: Int,
        activeQueueCount: Int
    ): Boolean {
        if (ippJobId <= 0) {
            delay(1000L)
            return waitUntilPrinterAcceptingJobs(job, printer)
        }

        // Allow up to ~35s per page for multi-page duplex jobs
        val maxPolls = (chunkPageCount * 24).coerceIn(60, 600)
        var lastLoggedConfirmed = baseConfirmed

        repeat(maxPolls) {
            if (isJobCancelledOrPaused(job.id)) {
                app.ippClient.cancelJob(printer, ippJobId)
                return false
            }
            val progress = app.ippClient.getJobAttributes(printer, ippJobId)
            val live = app.healthMonitor.pollPrinter(printer)

            if (progress.reachable && progress.impressionsCompleted > 0) {
                val updatedConfirmed = (baseConfirmed + progress.impressionsCompleted)
                    .coerceAtMost(baseConfirmed + chunkPageCount)
                if (updatedConfirmed > lastLoggedConfirmed) {
                    lastLoggedConfirmed = updatedConfirmed
                    val pct = computeProgressPercent(updatedConfirmed, totalImpressions)
                    app.repository.savePageCheckpoint(job.id, updatedConfirmed, pct, 0)
                    val nextLivePage = (updatedConfirmed + 1).coerceAtMost(totalImpressions)
                    updateQueueNotification(
                        title = "Printing P.$nextLivePage/$totalImpressions: ${job.documentName}",
                        summary = "${printer.name} • $pct% • Continuous ${job.toPrintOptions().duplexMode.shortLabel}",
                        details = buildDetailedProgressBody(
                            job = job,
                            printer = printer,
                            stageText = "Printer Active — $updatedConfirmed/$totalImpressions pages finished",
                            currentPage = nextLivePage,
                            totalPages = totalImpressions,
                            copyIndex = 1,
                            speedKbps = 0,
                            waitingOthers = waitingOthers
                        ),
                        progress = pct,
                        activeJobId = job.id,
                        queueCount = activeQueueCount
                    )
                }
            }

            if (live.faultType != FaultType.NONE && live.faultType != FaultType.PRINTER_OFFLINE && live.faultType != FaultType.PRINTER_BUSY) {
                handleRecoverableHardwareFault(job.copy(lastConfirmedPage = lastLoggedConfirmed), printer, live.faultType)
                return false
            }

            if (progress.reachable) {
                when (progress.jobState) {
                    JobState.completed -> {
                        delay(300L)
                        return true
                    }
                    JobState.aborted, JobState.canceled -> {
                        handleRecoverableHardwareFault(job.copy(lastConfirmedPage = lastLoggedConfirmed), printer, FaultType.UNKNOWN)
                        return false
                    }
                    JobState.processingStopped -> {
                        val fault = if (live.faultType != FaultType.NONE) live.faultType else FaultType.PAPER_EMPTY
                        handleRecoverableHardwareFault(job.copy(lastConfirmedPage = lastLoggedConfirmed), printer, fault)
                        return false
                    }
                    else -> {
                        // Still actively printing continuously!
                    }
                }
            }
            delay(1200L)
        }
        return true
    }

    private suspend fun streamChunkAsJpegFallback(
        job: PrintJobEntity,
        printer: PrinterProfileEntity,
        workingFile: File,
        chunkPages: List<Int>,
        paperSize: PaperSize,
        dpi: Int,
        grayscale: Boolean,
        options: com.swiftprint.pro.domain.PrintOptions,
        baseConfirmed: Int,
        totalImpressions: Int
    ): Boolean {
        var done = baseConfirmed
        val channel = app.pdfOptimizer.streamRasterPagesPipelined(
            scope = serviceScope,
            pdfFile = workingFile,
            pageIndicesZeroBased = chunkPages,
            paperSize = paperSize,
            dpi = dpi,
            grayscale = grayscale
        )
        try {
            for (rasterPage in channel) {
                if (isJobCancelledOrPaused(job.id)) {
                    rasterPage.bitmap.recycle()
                    return false
                }
                val jpegTmp = File(cacheDir, "fb_${System.currentTimeMillis()}.jpg")
                try {
                    java.io.FileOutputStream(jpegTmp).use { out ->
                        rasterPage.bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
                    }
                    if (!waitUntilPrinterAcceptingJobs(job, printer)) return false
                    val submit = submitWithBusyRetry(job, printer) {
                        app.ippClient.printJpegFile(
                            printer = printer,
                            jpegFile = jpegTmp,
                            jobName = "${job.documentName}_P${rasterPage.pageIndex + 1}",
                            options = options
                        )
                    } ?: return false
                    if (!submit.success) {
                        handleSubmitOrFaultError(job, printer, submit.faultType, "${submit.statusMessage} (0x${submit.statusCode.toString(16)})")
                        return false
                    }
                    if (!waitAndVerifyPagePrinted(job, printer, submit.ippJobId)) return false
                    done++
                    app.repository.savePageCheckpoint(job.id, done, computeProgressPercent(done, totalImpressions), 0)
                } finally {
                    rasterPage.bitmap.recycle()
                    jpegTmp.delete()
                }
            }
            return true
        } finally {
            channel.cancel()
        }
    }

    private suspend fun waitAndVerifyPagePrinted(
        job: PrintJobEntity,
        printer: PrinterProfileEntity,
        ippJobId: Int
    ): Boolean {
        if (ippJobId <= 0) {
            // Printer accepted job without returning job-id; wait until printer returns to idle
            delay(1000L)
            return waitUntilPrinterAcceptingJobs(job, printer)
        }

        // Poll IPP Get-Job-Attributes until jobState == completed (or hardware fault!)
        // Do NOT return early on impressionsCompleted >= 1 while jobState is still processing,
        // because Epson L6460 rejects the next Print-Job with 0x0507 until jobState == completed!
        repeat(60) {
            if (isJobCancelledOrPaused(job.id)) {
                app.ippClient.cancelJob(printer, ippJobId)
                return false
            }
            val progress = app.ippClient.getJobAttributes(printer, ippJobId)
            val live = app.healthMonitor.pollPrinter(printer)

            if (live.faultType != FaultType.NONE && live.faultType != FaultType.PRINTER_OFFLINE && live.faultType != FaultType.PRINTER_BUSY) {
                handleRecoverableHardwareFault(job, printer, live.faultType)
                return false
            }

            if (progress.reachable) {
                when (progress.jobState) {
                    JobState.completed -> {
                        // Brief settle pause so Epson's single-job IPP slot clears completely
                        delay(500L)
                        return true
                    }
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
                        // Still pending/processing — keep waiting smoothly
                    }
                }
            }
            delay(1500L)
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
        app.repository.logEvent(
            severity = "ERROR",
            category = "QUEUE",
            title = "Print Submit Fault: ${resolved.title}",
            details = "Page ${job.lastConfirmedPage + 1}/${job.totalPages} on ${printer.name} (${printer.ipAddress}:${printer.port}): $detail",
            printerName = printer.name,
            documentName = job.documentName
        )
        app.repository.updateJobStatus(
            job.id,
            JobStatus.PAUSED_ERROR,
            resolved,
            "Page ${job.lastConfirmedPage + 1}/${job.totalPages}: $detail"
        )
        fireAlertNotification(
            jobId = job.id,
            title = "${resolved.title} — ${job.documentName}",
            body = "Printer: ${printer.name} (${printer.ipAddress})\nPaused at Page ${job.lastConfirmedPage + 1} of ${job.totalPages}.\nDetail: $detail\n${resolved.recoveryHint}",
            lastConfirmedPage = job.lastConfirmedPage,
            totalPages = job.totalPages
        )
    }

    private suspend fun handleRecoverableHardwareFault(
        job: PrintJobEntity,
        printer: PrinterProfileEntity,
        fault: FaultType
    ) {
        val msg = "${fault.title} on Page ${job.lastConfirmedPage + 1} of ${job.totalPages}. ${fault.recoveryHint}"
        app.repository.logEvent(
            severity = "WARN",
            category = "QUEUE",
            title = "Hardware Fault: ${fault.title}",
            details = "$msg (Printer: ${printer.name} @ ${printer.ipAddress})",
            printerName = printer.name,
            documentName = job.documentName
        )
        app.repository.updateJobStatus(job.id, JobStatus.PAUSED_ERROR, fault, msg)
        fireAlertNotification(
            jobId = job.id,
            title = "${fault.title} (P.${job.lastConfirmedPage + 1}/${job.totalPages})",
            body = "Document: ${job.documentName}\nPrinter: ${printer.name} (${printer.ipAddress})\nCheckpoint Saved: ${job.lastConfirmedPage}/${job.totalPages} completed.\n${fault.recoveryHint}",
            lastConfirmedPage = job.lastConfirmedPage,
            totalPages = job.totalPages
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
        app.repository.logEvent(
            severity = "ERROR",
            category = "NETWORK",
            title = "Print Transfer Interrupted",
            details = "Page ${job.lastConfirmedPage + 1}/${job.totalPages} on ${printer.name} (${printer.ipAddress}:${printer.port}) — $detail",
            printerName = printer.name,
            documentName = job.documentName
        )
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
                body = "Printer: ${printer.name} (${printer.ipAddress})\nSaved Checkpoint: Page ${job.lastConfirmedPage}/${job.totalPages}.\nTap Resume once Wi-Fi reconnects — completed pages will NOT be reprinted.",
                lastConfirmedPage = job.lastConfirmedPage,
                totalPages = job.totalPages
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
                            body = "Printer: ${printer.name} is Ready!\nDocument: ${current.documentName}\nTap Resume P.${current.lastConfirmedPage + 1} to continue cleanly.",
                            lastConfirmedPage = current.lastConfirmedPage,
                            totalPages = current.totalPages
                        )
                    }
                    return@launch
                }
            }
        }
    }

    private suspend fun completeJobSuccess(job: PrintJobEntity, printer: PrinterProfileEntity? = null) {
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

        val settings = app.repository.settingsFlow.first()
        val opts = finished.toPrintOptions()
        val isColor = opts.colorMode == ColorMode.COLOR
        val totalSheets = finished.totalPages * finished.copies.coerceAtLeast(1)
        val unitCost = if (isColor) settings.colorCostPerPage else settings.bwCostPerPage
        val estCost = totalSheets * unitCost
        val durationSec = if (finished.startedAt > 0L) {
            ((System.currentTimeMillis() - finished.startedAt) / 1000L).coerceAtLeast(1L)
        } else 1L
        val printerLabel = printer?.name ?: finished.printerName

        fireCompletionReceiptNotification(
            job = finished,
            printerLabel = printerLabel,
            durationSec = durationSec,
            costFormatted = "${settings.currencySymbol} ${String.format(java.util.Locale.US, "%,.0f", estCost)}"
        )
    }

    private fun buildDetailedProgressBody(
        job: PrintJobEntity,
        printer: PrinterProfileEntity,
        stageText: String,
        currentPage: Int,
        totalPages: Int,
        copyIndex: Int,
        speedKbps: Int,
        waitingOthers: Int
    ): String {
        val opts = job.toPrintOptions()
        val speedPart = if (speedKbps > 0) " • $speedKbps KB/s" else ""
        val sizePart = if (job.optimizedSizeBytes > 0L && job.optimizedSizeBytes < job.originalSizeBytes) {
            val savedPct = (((job.originalSizeBytes - job.optimizedSizeBytes).toDouble() / job.originalSizeBytes.coerceAtLeast(1L)) * 100.0).toInt()
            "\nOptimizer: ${formatKbMb(job.originalSizeBytes)} → ${formatKbMb(job.optimizedSizeBytes)} (-$savedPct%)"
        } else ""
        val queuePart = if (waitingOthers > 0) "\nQueue: $waitingOthers more job(s) waiting" else ""
        return "Printer: ${printer.name} (${printer.ipAddress})\n" +
            "Progress: Page $currentPage of $totalPages • Copy $copyIndex/${job.copies}$speedPart\n" +
            "Mode: ${opts.colorMode.label} • ${opts.paperSize.label} • ${opts.mediaType.label} • ${opts.duplexMode.shortLabel}\n" +
            "Stage: $stageText$sizePart$queuePart"
    }

    private fun formatKbMb(bytes: Long): String {
        val kb = bytes / 1024.0
        return if (kb < 1024.0) "${kb.toInt()} KB"
        else String.format(java.util.Locale.US, "%.2f MB", kb / 1024.0)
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

    private fun updateQueueNotification(
        title: String,
        summary: String,
        details: String = summary,
        progress: Int = -1,
        activeJobId: Long = -1L,
        queueCount: Int = 0,
        isPaused: Boolean = false
    ) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(
            NOTIF_ID_QUEUE,
            buildQueueNotification(title, summary, details, progress, activeJobId, queueCount, isPaused)
        )
    }

    private fun buildServiceActionPendingIntent(action: String, jobId: Long, requestCode: Int): PendingIntent {
        val intent = Intent(this, PrintQueueForegroundService::class.java).apply {
            this.action = action
            if (jobId > 0L) putExtra(EXTRA_JOB_ID, jobId)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    private fun buildQueueNotification(
        title: String,
        summary: String,
        details: String = summary,
        progress: Int = -1,
        activeJobId: Long = -1L,
        queueCount: Int = 0,
        isPaused: Boolean = false
    ): Notification {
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
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (queueCount > 0) {
            builder.setSubText("Queue: $queueCount")
        }
        if (progress in 0..100) {
            builder.setProgress(100, progress, false)
        }

        // Interactive Lock-Screen / Notification Shade Controls
        if (isPaused) {
            builder.addAction(
                R.drawable.ic_notification_print,
                "Resume Queue",
                buildServiceActionPendingIntent(ACTION_RESUME_QUEUE, -1L, 9001)
            )
        } else {
            builder.addAction(
                R.drawable.ic_notification_print,
                "Pause Queue",
                buildServiceActionPendingIntent(ACTION_PAUSE_QUEUE, -1L, 9002)
            )
        }
        if (activeJobId > 0L) {
            builder.addAction(
                R.drawable.ic_notification_print,
                "Cancel Job",
                buildServiceActionPendingIntent(ACTION_CANCEL_JOB, activeJobId, 9003 + (activeJobId.toInt() % 100))
            )
        }
        return builder.build()
    }

    private fun fireAlertNotification(
        jobId: Long,
        title: String,
        body: String,
        isManualDuplex: Boolean = false,
        lastConfirmedPage: Int = 0,
        totalPages: Int = 1
    ) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val openIntent = PendingIntent.getActivity(
            this,
            jobId.toInt(),
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, SwiftPrintApp.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification_print)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull() ?: body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openIntent)

        if (jobId > 0L) {
            val baseReq = 10000 + (jobId.toInt() % 500) * 4
            if (isManualDuplex) {
                builder.addAction(
                    R.drawable.ic_notification_print,
                    "Continue Even Pages",
                    buildServiceActionPendingIntent(ACTION_CONTINUE_MANUAL_DUPLEX, jobId, baseReq)
                )
            } else {
                val nextP = (lastConfirmedPage + 1).coerceAtMost(totalPages.coerceAtLeast(1))
                builder.addAction(
                    R.drawable.ic_notification_print,
                    "Resume P.$nextP",
                    buildServiceActionPendingIntent(ACTION_RESUME_JOB, jobId, baseReq + 1)
                )
                if (lastConfirmedPage > 0) {
                    builder.addAction(
                        R.drawable.ic_notification_print,
                        "Reprint P.$lastConfirmedPage",
                        buildServiceActionPendingIntent(ACTION_REPRINT_LAST_AND_RESUME, jobId, baseReq + 2)
                    )
                }
            }
            builder.addAction(
                R.drawable.ic_notification_print,
                "Cancel",
                buildServiceActionPendingIntent(ACTION_CANCEL_JOB, jobId, baseReq + 3)
            )
        }
        nm.notify(NOTIF_ID_ALERT_BASE + (jobId.toInt() % 500), builder.build())
    }

    private fun fireCompletionReceiptNotification(
        job: PrintJobEntity,
        printerLabel: String,
        durationSec: Long,
        costFormatted: String
    ) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val openIntent = PendingIntent.getActivity(
            this,
            (job.id + 5000).toInt(),
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val opts = job.toPrintOptions()
        val summaryLine = "${job.totalPages} pg × ${job.copies} • ${opts.colorMode.label} • $costFormatted • ${durationSec}s"
        val receiptBody = "Printer: $printerLabel\n" +
            "Printed: ${job.totalPages} page(s) × ${job.copies} copy (${opts.colorMode.label}, ${opts.paperSize.label}, ${opts.mediaType.label})\n" +
            "Preset: ${job.presetName} • Finished in ${durationSec}s\n" +
            "Est. Cost: $costFormatted • Cached in 5-Day Draft Vault"

        val notif = NotificationCompat.Builder(this, SwiftPrintApp.CHANNEL_COMPLETED)
            .setSmallIcon(R.drawable.ic_notification_print)
            .setContentTitle("Print Complete: ${job.documentName}")
            .setContentText(summaryLine)
            .setStyle(NotificationCompat.BigTextStyle().bigText(receiptBody))
            .setSubText("SwiftPrint Pro")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        nm.notify(NOTIF_ID_COMPLETED_BASE + (job.id.toInt() % 500), notif)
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
        private const val NOTIF_ID_COMPLETED_BASE = 3000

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
