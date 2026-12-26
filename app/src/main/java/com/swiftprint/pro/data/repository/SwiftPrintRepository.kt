package com.swiftprint.pro.data.repository

import com.swiftprint.pro.data.db.ErrorLogEntity
import com.swiftprint.pro.data.db.PresetEntity
import com.swiftprint.pro.data.db.PrintHistoryEntity
import com.swiftprint.pro.data.db.PrintJobEntity
import com.swiftprint.pro.data.db.PrinterProfileEntity
import com.swiftprint.pro.data.db.SavedDraftEntity
import com.swiftprint.pro.data.db.SwiftPrintDatabase
import java.io.File
import com.swiftprint.pro.data.prefs.BusinessPreferences
import com.swiftprint.pro.data.prefs.BusinessSettings
import com.swiftprint.pro.domain.ColorMode
import com.swiftprint.pro.domain.DashboardMetrics
import com.swiftprint.pro.domain.FaultType
import com.swiftprint.pro.domain.JobStatus
import com.swiftprint.pro.domain.PrintOptions
import com.swiftprint.pro.domain.PrinterLiveStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.util.Calendar

class SwiftPrintRepository(
    private val db: SwiftPrintDatabase,
    val preferences: BusinessPreferences
) {
    private val printerDao = db.printerDao()
    private val presetDao = db.presetDao()
    private val jobDao = db.printJobDao()
    private val historyDao = db.printHistoryDao()
    private val draftDao = db.savedDraftDao()
    private val errorLogDao = db.errorLogDao()

    private val _livePrinterStatuses = MutableStateFlow<Map<Long, PrinterLiveStatus>>(emptyMap())
    val livePrinterStatuses: StateFlow<Map<Long, PrinterLiveStatus>> = _livePrinterStatuses.asStateFlow()

    val printersFlow: Flow<List<PrinterProfileEntity>> = printerDao.observeAll()
    val presetsFlow: Flow<List<PresetEntity>> = presetDao.observeAll()
    val activeQueueFlow: Flow<List<PrintJobEntity>> = jobDao.observeActiveQueue()
    val recentJobsFlow: Flow<List<PrintJobEntity>> = jobDao.observeRecentJobs()
    val historyFlow: Flow<List<PrintHistoryEntity>> = historyDao.observeAll()
    val savedDraftsFlow: Flow<List<SavedDraftEntity>> = draftDao.observeAllDrafts()
    val errorLogsFlow: Flow<List<ErrorLogEntity>> = errorLogDao.observeAll()
    val errorCountFlow: Flow<Int> = errorLogDao.observeErrorCount()
    val settingsFlow: Flow<BusinessSettings> = preferences.settingsFlow

    suspend fun ensureDefaultsSeeded() {
        if (presetDao.count() == 0) {
            presetDao.insertAll(SwiftPrintDatabase.defaultPresets())
        }
    }

    fun updateLiveStatus(status: PrinterLiveStatus) {
        if (status.printerId <= 0L) return
        _livePrinterStatuses.value = _livePrinterStatuses.value + (status.printerId to status)
    }

    fun observeDashboardMetrics(): Flow<DashboardMetrics> {
        return combine(
            historyDao.observeAll(),
            jobDao.observeQueueDepth(),
            settingsFlow
        ) { allHistory, queueDepth, settings ->
            val todayStart = startOfTodayMillis()
            val monthStart = startOfMonthMillis()

            // Track ALL jobs that physically printed >= 1 page (including COMPLETED, System Print, and partial prints)
            val printedEntries = allHistory.filter { it.pagesPrinted > 0 }
            val todayEntries = printedEntries.filter { it.timestamp >= todayStart }
            val monthEntries = printedEntries.filter { it.timestamp >= monthStart }

            val todayPages = todayEntries.sumOf { it.pagesPrinted * it.copies.coerceAtLeast(1) }
            val monthPages = monthEntries.sumOf { it.pagesPrinted * it.copies.coerceAtLeast(1) }
            val monthColor = monthEntries.filter { it.isColor }.sumOf { it.pagesPrinted * it.copies.coerceAtLeast(1) }
            val monthBw = monthEntries.filter { !it.isColor }.sumOf { it.pagesPrinted * it.copies.coerceAtLeast(1) }
            val faultsRecovered = allHistory.sumOf { it.faultsRecovered }

            // Compute live cost & revenue using the user's current configured rates for immediate accuracy
            val todayCost = todayEntries.sumOf { e ->
                val sheets = e.pagesPrinted * e.copies.coerceAtLeast(1)
                sheets * (if (e.isColor) settings.colorCostPerPage else settings.bwCostPerPage)
            }
            val todayRev = todayEntries.sumOf { e ->
                val sheets = e.pagesPrinted * e.copies.coerceAtLeast(1)
                sheets * (if (e.isColor) settings.colorSellPricePerPage else settings.bwSellPricePerPage)
            }
            val monthCost = monthEntries.sumOf { e ->
                val sheets = e.pagesPrinted * e.copies.coerceAtLeast(1)
                sheets * (if (e.isColor) settings.colorCostPerPage else settings.bwCostPerPage)
            }
            val monthRev = monthEntries.sumOf { e ->
                val sheets = e.pagesPrinted * e.copies.coerceAtLeast(1)
                sheets * (if (e.isColor) settings.colorSellPricePerPage else settings.bwSellPricePerPage)
            }

            DashboardMetrics(
                todayPages = todayPages,
                monthPages = monthPages,
                monthColorPages = monthColor,
                monthBwPages = monthBw,
                queueDepth = queueDepth,
                faultsRecovered = faultsRecovered,
                todayCost = todayCost,
                todayRevenue = todayRev,
                monthCost = monthCost,
                monthRevenue = monthRev,
                currencySymbol = settings.currencySymbol
            )
        }
    }

    // ---- Printers ----

    suspend fun getAllPrinters(): List<PrinterProfileEntity> = printerDao.getAll()
    suspend fun getPrinterById(id: Long): PrinterProfileEntity? = printerDao.getById(id)
    suspend fun getDefaultPrinter(): PrinterProfileEntity? =
        printerDao.getDefaultPrinter() ?: printerDao.getAll().firstOrNull()

    suspend fun getBackupPrinter(): PrinterProfileEntity? = printerDao.getBackupPrinter()

    suspend fun savePrinter(printer: PrinterProfileEntity): Long {
        val existing = printerDao.getByIp(printer.ipAddress)
        val hasAny = printerDao.getAll().isNotEmpty()
        val toSave = if (existing != null && printer.id == 0L) {
            printer.copy(id = existing.id, isDefault = existing.isDefault || printer.isDefault)
        } else {
            printer.copy(isDefault = printer.isDefault || !hasAny)
        }
        if (toSave.isDefault) {
            printerDao.clearDefaultFlag()
        }
        if (toSave.isBackup) {
            printerDao.clearBackupFlag()
        }
        return printerDao.insert(toSave)
    }

    suspend fun setDefaultPrinter(id: Long) {
        printerDao.clearDefaultFlag()
        printerDao.setDefaultById(id)
    }

    suspend fun setBackupPrinter(id: Long) {
        printerDao.clearBackupFlag()
        printerDao.setBackupById(id)
    }

    suspend fun deletePrinter(printer: PrinterProfileEntity) {
        printerDao.delete(printer)
        if (printer.isDefault) {
            printerDao.getAll().firstOrNull()?.let { setDefaultPrinter(it.id) }
        }
    }

    // ---- Presets ----

    suspend fun savePreset(preset: PresetEntity): Long = presetDao.insert(preset)
    suspend fun deletePreset(preset: PresetEntity) = presetDao.delete(preset)

    // ---- Queue & Jobs ----

    suspend fun enqueueJob(
        documentName: String,
        sourceUri: String,
        cachedFilePath: String,
        sourceContentHash: String = "",
        mimeType: String,
        printer: PrinterProfileEntity,
        presetName: String,
        options: PrintOptions,
        totalPages: Int,
        originalSizeBytes: Long,
        selectedPagesCsv: String = "",
        rotatedPagesCsv: String = ""
    ): Long {
        val job = PrintJobEntity(
            documentName = documentName,
            sourceUri = sourceUri,
            cachedFilePath = cachedFilePath,
            sourceContentHash = sourceContentHash,
            mimeType = mimeType,
            printerId = printer.id,
            printerName = printer.name,
            presetName = presetName,
            status = JobStatus.QUEUED.name,
            totalPages = totalPages.coerceAtLeast(1),
            selectedPagesCsv = selectedPagesCsv,
            rotatedPagesCsv = rotatedPagesCsv,
            originalSizeBytes = originalSizeBytes,
            copies = options.copies.coerceIn(1, 99),
            colorMode = options.colorMode.name,
            duplexMode = options.duplexMode.name,
            paperSize = options.paperSize.name,
            mediaType = options.mediaType.name,
            imageFitMode = options.imageFitMode.name,
            photoVividBoost = options.photoVividBoost,
            quality = options.quality.name,
            compression = options.compression.name,
            nupLayout = options.nupLayout.name,
            collate = options.collate,
            watermark = options.watermark.name,
            pageRangeMode = options.pageRangeMode.name,
            customPageRange = options.customPageRange,
            priorityOrder = System.currentTimeMillis()
        )
        return jobDao.insert(job)
    }

    suspend fun getJobById(id: Long): PrintJobEntity? = jobDao.getById(id)
    suspend fun getNextQueuedJob(): PrintJobEntity? = jobDao.getNextQueuedJob()
    suspend fun getInterruptedJobs(): List<PrintJobEntity> = jobDao.getInterruptedOrPausedJobs()
    suspend fun updateJob(job: PrintJobEntity) = jobDao.update(job)

    suspend fun updateJobStatus(
        jobId: Long,
        status: JobStatus,
        faultType: FaultType = FaultType.NONE,
        faultMessage: String = ""
    ) {
        jobDao.updateStatusAndFault(jobId, status.name, faultType.name, faultMessage)
    }

    suspend fun savePageCheckpoint(jobId: Long, confirmedPage: Int, progressPercent: Int, speedKbps: Int) {
        jobDao.updateProgressCheckpoint(jobId, confirmedPage, progressPercent.coerceIn(0, 100), speedKbps)
    }

    suspend fun saveOptimizationResult(jobId: Long, optimizedPath: String, optimizedBytes: Long, totalPages: Int) {
        jobDao.updateOptimizationResult(jobId, optimizedPath, optimizedBytes, totalPages)
    }

    suspend fun bumpJobToNext(jobId: Long) {
        val minPriority = jobDao.getMinQueuedPriority() ?: System.currentTimeMillis()
        jobDao.updatePriority(jobId, minPriority - 1000L)
    }

    suspend fun swapJobPriorities(jobA: PrintJobEntity, jobB: PrintJobEntity) {
        val prioA = jobA.priorityOrder
        val prioB = jobB.priorityOrder
        if (prioA == prioB) {
            jobDao.updatePriority(jobA.id, prioB - 1L)
            jobDao.updatePriority(jobB.id, prioA + 1L)
        } else {
            jobDao.updatePriority(jobA.id, prioB)
            jobDao.updatePriority(jobB.id, prioA)
        }
    }

    suspend fun rerouteQueuedToBackup(): Boolean {
        val backup = printerDao.getBackupPrinter() ?: return false
        jobDao.rerouteQueuedJobsToPrinter(backup.id, backup.name)
        return true
    }

    suspend fun cancelJob(jobId: Long) {
        jobDao.updateStatusAndFault(jobId, JobStatus.CANCELLED.name, FaultType.NONE.name, "Cancelled by user")
    }

    suspend fun pauseJob(jobId: Long) {
        jobDao.updateStatusAndFault(jobId, JobStatus.PAUSED_USER.name, FaultType.NONE.name, "Paused by user")
    }

    suspend fun resumeJob(jobId: Long, decrementPageByOne: Boolean = false) {
        val job = jobDao.getById(jobId) ?: return
        val adjustedPage = if (decrementPageByOne) {
            (job.lastConfirmedPage - 1).coerceAtLeast(0)
        } else {
            job.lastConfirmedPage
        }
        jobDao.update(
            job.copy(
                status = JobStatus.QUEUED.name,
                faultType = FaultType.NONE.name,
                faultMessage = "",
                lastConfirmedPage = adjustedPage
            )
        )
    }

    suspend fun clearFinishedJobs() = jobDao.clearFinishedJobs()

    // ---- History ----

    suspend fun recordJobHistory(job: PrintJobEntity, finalStatus: JobStatus) {
        val settings = settingsFlow.first()
        val isColor = ColorMode.fromName(job.colorMode) == ColorMode.COLOR
        val effectivePages = if (finalStatus == JobStatus.COMPLETED) {
            job.totalPages
        } else {
            job.lastConfirmedPage
        }.coerceAtLeast(0)
        val totalSheets = effectivePages * job.copies
        val unitCost = if (isColor) settings.colorCostPerPage else settings.bwCostPerPage
        val unitRevenue = if (isColor) settings.colorSellPricePerPage else settings.bwSellPricePerPage
        val durationSec = if (job.startedAt > 0L) {
            ((System.currentTimeMillis() - job.startedAt) / 1000L).coerceAtLeast(1L)
        } else {
            1L
        }
        historyDao.insert(
            PrintHistoryEntity(
                jobId = job.id,
                documentName = job.documentName,
                sourceUri = job.sourceUri,
                cachedFilePath = job.cachedFilePath,
                printerName = job.printerName,
                presetName = job.presetName,
                pagesPrinted = effectivePages,
                copies = job.copies,
                isColor = isColor,
                status = finalStatus.name,
                estimatedCost = totalSheets * unitCost,
                estimatedRevenue = totalSheets * unitRevenue,
                currencySymbol = settings.currencySymbol,
                originalSizeBytes = job.originalSizeBytes,
                optimizedSizeBytes = if (job.optimizedSizeBytes > 0L) job.optimizedSizeBytes else job.originalSizeBytes,
                durationSeconds = durationSec,
                faultsRecovered = job.faultsRecovered,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    suspend fun recordSystemPrintHistory(
        documentName: String,
        sourceUri: String,
        cachedFilePath: String,
        printerName: String,
        presetName: String,
        pagesPrinted: Int,
        copies: Int,
        isColor: Boolean,
        fileSizeBytes: Long
    ) {
        val settings = settingsFlow.first()
        val safePages = pagesPrinted.coerceAtLeast(1)
        val safeCopies = copies.coerceIn(1, 99)
        val totalSheets = safePages * safeCopies
        val unitCost = if (isColor) settings.colorCostPerPage else settings.bwCostPerPage
        val unitRev = if (isColor) settings.colorSellPricePerPage else settings.bwSellPricePerPage
        historyDao.insert(
            PrintHistoryEntity(
                jobId = 0L,
                documentName = documentName,
                sourceUri = sourceUri,
                cachedFilePath = cachedFilePath,
                printerName = printerName,
                presetName = presetName,
                pagesPrinted = safePages,
                copies = safeCopies,
                isColor = isColor,
                status = JobStatus.COMPLETED.name,
                estimatedCost = totalSheets * unitCost,
                estimatedRevenue = totalSheets * unitRev,
                currencySymbol = settings.currencySymbol,
                originalSizeBytes = fileSizeBytes,
                optimizedSizeBytes = fileSizeBytes,
                durationSeconds = 2L,
                faultsRecovered = 0,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    suspend fun getAllHistory(): List<PrintHistoryEntity> = historyDao.getAll()
    suspend fun clearHistory() = historyDao.clearAll()

    // ---- 5-Day Temporary Draft & Pre-Compressed Cache Vault ----

    suspend fun saveOrRefreshDraft(
        documentName: String,
        sourceUri: String,
        cachedFilePath: String,
        sourceContentHash: String,
        mimeType: String,
        isImageSource: Boolean,
        pageCount: Int,
        originalSizeBytes: Long
    ): SavedDraftEntity {
        val now = System.currentTimeMillis()
        val existing = if (sourceContentHash.isNotBlank()) {
            draftDao.findByContentHash(sourceContentHash, now)
        } else null

        return if (existing != null) {
            val updated = existing.copy(
                documentName = documentName,
                cachedFilePath = if (File(existing.cachedFilePath).exists()) existing.cachedFilePath else cachedFilePath,
                expiresAt = now + SavedDraftEntity.FIVE_DAYS_MILLIS
            )
            draftDao.update(updated)
            updated
        } else {
            val draft = SavedDraftEntity(
                documentName = documentName,
                sourceUri = sourceUri,
                cachedFilePath = cachedFilePath,
                sourceContentHash = sourceContentHash,
                mimeType = mimeType,
                isImageSource = isImageSource,
                pageCount = pageCount,
                originalSizeBytes = originalSizeBytes,
                createdAt = now,
                expiresAt = now + SavedDraftEntity.FIVE_DAYS_MILLIS
            )
            val id = draftDao.insert(draft)
            draft.copy(id = id)
        }
    }

    suspend fun findReusableOptimizedDraft(sourceContentHash: String, optimizationKey: String): SavedDraftEntity? {
        if (sourceContentHash.isBlank() || optimizationKey.isBlank()) return null
        val draft = draftDao.findReusableOptimizedDraft(sourceContentHash, optimizationKey, System.currentTimeMillis())
            ?: return null
        val optPath = draft.optimizedFilePath ?: return null
        return if (File(optPath).exists() && File(optPath).length() > 0L) draft else null
    }

    suspend fun cacheOptimizedFileInDraft(
        sourceContentHash: String,
        optimizationKey: String,
        optimizedFilePath: String,
        optimizedSizeBytes: Long,
        outputPageCount: Int
    ) {
        if (sourceContentHash.isBlank()) return
        val now = System.currentTimeMillis()
        val existing = draftDao.findByContentHash(sourceContentHash, now) ?: return
        draftDao.update(
            existing.copy(
                optimizedFilePath = optimizedFilePath,
                optimizationKey = optimizationKey,
                optimizedSizeBytes = optimizedSizeBytes,
                pageCount = outputPageCount.coerceAtLeast(1),
                expiresAt = now + SavedDraftEntity.FIVE_DAYS_MILLIS
            )
        )
    }

    suspend fun markDraftPrinted(sourceContentHash: String) {
        if (sourceContentHash.isBlank()) return
        val now = System.currentTimeMillis()
        val existing = draftDao.findByContentHash(sourceContentHash, now) ?: return
        draftDao.update(
            existing.copy(
                wasPrinted = true,
                lastPrintedAt = now,
                expiresAt = now + SavedDraftEntity.FIVE_DAYS_MILLIS
            )
        )
    }

    suspend fun deleteDraft(draft: SavedDraftEntity) {
        draftDao.delete(draft)
        runCatching { File(draft.cachedFilePath).delete() }
        draft.optimizedFilePath?.let { runCatching { File(it).delete() } }
    }

    suspend fun purgeExpiredDrafts() {
        val now = System.currentTimeMillis()
        val expired = draftDao.getExpiredDrafts(now)
        expired.forEach { d ->
            runCatching { File(d.cachedFilePath).delete() }
            d.optimizedFilePath?.let { runCatching { File(it).delete() } }
        }
        if (expired.isNotEmpty()) {
            draftDao.deleteExpired(now)
        }
    }

    // ---- Diagnostic & Error Log Recorder ----

    suspend fun logEvent(
        severity: String,
        category: String,
        title: String,
        details: String,
        printerName: String = "",
        documentName: String = ""
    ) {
        runCatching {
            errorLogDao.insert(
                ErrorLogEntity(
                    timestamp = System.currentTimeMillis(),
                    severity = severity,
                    category = category,
                    title = title,
                    details = details,
                    printerName = printerName,
                    documentName = documentName
                )
            )
            errorLogDao.trimToLatest500()
        }
    }

    suspend fun clearErrorLogs() = errorLogDao.clearAll()

    private fun startOfTodayMillis(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun startOfMonthMillis(): Long = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
