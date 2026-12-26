package com.swiftprint.pro.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.swiftprint.pro.SwiftPrintApp
import com.swiftprint.pro.data.db.ErrorLogEntity
import com.swiftprint.pro.data.db.PresetEntity
import com.swiftprint.pro.data.db.PrintHistoryEntity
import com.swiftprint.pro.data.db.PrintJobEntity
import com.swiftprint.pro.data.db.PrinterProfileEntity
import com.swiftprint.pro.data.db.SavedDraftEntity
import com.swiftprint.pro.data.prefs.BusinessSettings
import com.swiftprint.pro.domain.ColorMode
import com.swiftprint.pro.domain.CompressionProfile
import com.swiftprint.pro.domain.DashboardMetrics
import com.swiftprint.pro.domain.DiscoveredPrinter
import com.swiftprint.pro.domain.ImageFitMode
import com.swiftprint.pro.domain.MediaType
import com.swiftprint.pro.domain.PaperSize
import com.swiftprint.pro.domain.PrintOptions
import com.swiftprint.pro.domain.PrintProtocol
import com.swiftprint.pro.domain.PrintQualityMode
import com.swiftprint.pro.domain.PrinterLiveStatus
import com.swiftprint.pro.engine.discovery.StaticIpValidator
import com.swiftprint.pro.engine.pdf.CachedDocumentInfo
import com.swiftprint.pro.engine.pdf.PageThumbnail
import com.swiftprint.pro.engine.raw.SystemPrintFallbackHelper
import com.swiftprint.pro.service.PrintQueueForegroundService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class QuickPrintDraftState(
    val documents: List<CachedDocumentInfo> = emptyList(),
    val thumbnails: List<PageThumbnail> = emptyList(),
    val isLoadingThumbnails: Boolean = false,
    val excludedPagesZeroBased: Set<Int> = emptySet(),
    val pageRotations: Map<Int, Int> = emptyMap(),
    val options: PrintOptions = PrintOptions(),
    val selectedPresetId: Long? = null,
    val selectedPresetName: String = "Custom",
    val isIngesting: Boolean = false
) {
    val primaryDocument: CachedDocumentInfo? get() = documents.firstOrNull()

    fun estimatedOptimizedBytes(): Long {
        val totalOriginal = documents.sumOf { it.fileSizeBytes }
        if (totalOriginal <= 0L) return 0L
        val ratio = when (options.compression) {
            CompressionProfile.TURBO_150 -> if (options.colorMode == ColorMode.BLACK_AND_WHITE) 0.14 else 0.22
            CompressionProfile.BALANCED_200 -> if (options.colorMode == ColorMode.BLACK_AND_WHITE) 0.24 else 0.34
            CompressionProfile.AUTO_COMPRESS -> if (options.colorMode == ColorMode.BLACK_AND_WHITE) 0.20 else 0.30
            CompressionProfile.HIGH_300 -> if (options.colorMode == ColorMode.BLACK_AND_WHITE) 0.45 else 0.60
            CompressionProfile.ORIGINAL -> 1.0
        }
        return (totalOriginal * ratio).toLong().coerceAtLeast(1024L)
    }

    fun estimatedSavingsPercent(): Int {
        val orig = documents.sumOf { it.fileSizeBytes }
        if (orig <= 0L || options.compression == CompressionProfile.ORIGINAL) return 0
        val opt = estimatedOptimizedBytes()
        return (((orig - opt).toDouble() / orig.toDouble()) * 100.0).toInt().coerceIn(0, 95)
    }
}

class SwiftPrintViewModel(application: Application) : AndroidViewModel(application) {

    private val app: SwiftPrintApp = application as SwiftPrintApp
    private val repo = app.repository

    val printers: StateFlow<List<PrinterProfileEntity>> = repo.printersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val presets: StateFlow<List<PresetEntity>> = repo.presetsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeQueue: StateFlow<List<PrintJobEntity>> = repo.activeQueueFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val history: StateFlow<List<PrintHistoryEntity>> = repo.historyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedDrafts: StateFlow<List<SavedDraftEntity>> = repo.savedDraftsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val errorLogs: StateFlow<List<ErrorLogEntity>> = repo.errorLogsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val errorCount: StateFlow<Int> = repo.errorCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val settings: StateFlow<BusinessSettings> = repo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BusinessSettings())

    val dashboardMetrics: StateFlow<DashboardMetrics> = repo.observeDashboardMetrics()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardMetrics())

    val livePrinterStatuses: StateFlow<Map<Long, PrinterLiveStatus>> = repo.livePrinterStatuses

    private val _draft = MutableStateFlow(QuickPrintDraftState())
    val draft: StateFlow<QuickPrintDraftState> = _draft.asStateFlow()

    private val _discoveredPrinters = MutableStateFlow<List<DiscoveredPrinter>>(emptyList())
    val discoveredPrinters: StateFlow<List<DiscoveredPrinter>> = _discoveredPrinters.asStateFlow()

    private val _isScanningPrinters = MutableStateFlow(false)
    val isScanningPrinters: StateFlow<Boolean> = _isScanningPrinters.asStateFlow()

    private val _interruptedCount = MutableStateFlow(0)
    val interruptedCount: StateFlow<Int> = _interruptedCount.asStateFlow()

    private val _sharedUrisPending = MutableStateFlow<List<Uri>>(emptyList())
    val sharedUrisPending: StateFlow<List<Uri>> = _sharedUrisPending.asStateFlow()

    private val _sharedPreviewThumbs = MutableStateFlow<List<PageThumbnail>>(emptyList())
    val sharedPreviewThumbs: StateFlow<List<PageThumbnail>> = _sharedPreviewThumbs.asStateFlow()

    private val _sharedPreviewLoading = MutableStateFlow(false)
    val sharedPreviewLoading: StateFlow<Boolean> = _sharedPreviewLoading.asStateFlow()

    private val _sharedDocTitle = MutableStateFlow("")
    val sharedDocTitle: StateFlow<String> = _sharedDocTitle.asStateFlow()

    private val _sharedPageCount = MutableStateFlow(1)
    val sharedPageCount: StateFlow<Int> = _sharedPageCount.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _isPollingPrinter = MutableStateFlow(false)
    val isPollingPrinter: StateFlow<Boolean> = _isPollingPrinter.asStateFlow()

    private var discoveryJob: Job? = null

    init {
        viewModelScope.launch {
            repo.ensureDefaultsSeeded()
            // Restore the user's exact last-used print settings & preset automatically on startup!
            val lastState = app.preferences.lastUsedPrintStateFlow.first()
            _draft.update {
                it.copy(
                    options = lastState.options,
                    selectedPresetId = lastState.presetId,
                    selectedPresetName = lastState.presetName
                )
            }
            checkInterruptedJobsOnLaunch()
            refreshAllPrintersStatus()
        }
        // Gentle 60s background telemetry refresh for ALL saved printers (safe IPP 631/443 + SNMP only)
        viewModelScope.launch {
            while (true) {
                delay(60_000L)
                val all = repo.getAllPrinters().filter { it.protocolEnum() != PrintProtocol.RAW_9100 }
                if (all.isNotEmpty()) {
                    app.healthMonitor.pollAllPrinters(all)
                }
            }
        }
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    private fun postToast(msg: String) {
        _toastMessage.value = msg
    }

    private suspend fun checkInterruptedJobsOnLaunch() {
        val interrupted = repo.getInterruptedJobs()
        _interruptedCount.value = interrupted.size
    }

    fun resumeInterruptedQueue() {
        viewModelScope.launch {
            val interrupted = repo.getInterruptedJobs()
            interrupted.forEach { job ->
                repo.resumeJob(job.id, decrementPageByOne = false)
            }
            app.preferences.setQueueGloballyPaused(false)
            _interruptedCount.value = 0
            PrintQueueForegroundService.sendCommand(app, PrintQueueForegroundService.ACTION_START_QUEUE)
            postToast("Resuming ${interrupted.size} interrupted job(s) from saved checkpoint")
        }
    }

    fun dismissInterruptedBanner() {
        _interruptedCount.value = 0
    }

    // ---- Printer Discovery & Management ----

    fun refreshAllPrintersStatus() {
        viewModelScope.launch {
            val all = repo.getAllPrinters()
            if (all.isEmpty()) return@launch
            _isPollingPrinter.value = true
            try {
                app.healthMonitor.pollAllPrinters(all)
            } finally {
                _isPollingPrinter.value = false
            }
        }
    }

    fun refreshDefaultPrinterStatus() {
        refreshAllPrintersStatus()
    }

    fun testPrinterConnection(printer: PrinterProfileEntity) {
        viewModelScope.launch {
            _isPollingPrinter.value = true
            try {
                val status = app.healthMonitor.pollPrinter(printer)
                postToast(
                    if (status.isOnline) "${printer.name} Online (${status.pingMs} ms)"
                    else "${printer.name} unreachable at ${printer.ipAddress}"
                )
            } finally {
                _isPollingPrinter.value = false
            }
        }
    }

    fun startPrinterDiscovery() {
        discoveryJob?.cancel()
        _discoveredPrinters.value = emptyList()
        _isScanningPrinters.value = true
        discoveryJob = viewModelScope.launch {
            app.nsdDiscovery.discoverPrinters().collect { list ->
                _discoveredPrinters.value = list
            }
        }
    }

    fun stopPrinterDiscovery() {
        discoveryJob?.cancel()
        discoveryJob = null
        _isScanningPrinters.value = false
    }

    fun addDiscoveredPrinter(discovered: DiscoveredPrinter) {
        viewModelScope.launch {
            val tempProfile = PrinterProfileEntity(
                name = discovered.name,
                model = discovered.name,
                ipAddress = discovered.hostAddress,
                port = discovered.port,
                ippPath = discovered.ippPath,
                protocol = discovered.protocol.name
            )
            val attrs = app.ippClient.getPrinterAttributes(tempProfile)
            val enriched = tempProfile.copy(
                model = attrs.makeAndModel ?: discovered.name,
                supportsColor = attrs.supportsColor,
                supportsDuplex = attrs.supportsDuplex,
                supportedFormatsCsv = attrs.supportedFormats.joinToString(",")
                    .ifBlank { tempProfile.supportedFormatsCsv }
            )
            val savedId = repo.savePrinter(enriched)
            repo.getPrinterById(savedId)?.let { app.healthMonitor.pollPrinter(it) }
            postToast("Added printer: ${enriched.name}")
        }
    }

    fun addStaticIpPrinter(
        name: String,
        ipAddress: String,
        port: Int,
        ippPath: String,
        protocol: PrintProtocol,
        onResult: (Boolean, String) -> Unit
    ) {
        if (!StaticIpValidator.isValidHostOrIp(ipAddress)) {
            onResult(false, "Invalid IP address or hostname")
            return
        }
        viewModelScope.launch {
            val probe = if (protocol == PrintProtocol.RAW_9100) {
                StaticIpValidator.probeTcp(ipAddress.trim(), if (port > 0) port else 9100)
            } else {
                StaticIpValidator.probeSafeIppPort(ipAddress.trim(), port)
            }
            val effectivePort = when {
                protocol == PrintProtocol.RAW_9100 -> if (port > 0) port else 9100
                probe.reachable -> probe.openPort
                port in 9100..9109 -> 631
                port > 0 -> port
                else -> 631
            }
            val profile = PrinterProfileEntity(
                name = name.trim().ifBlank { "Printer ($ipAddress)" },
                model = "Static IP Printer",
                ipAddress = ipAddress.trim(),
                port = effectivePort,
                ippPath = ippPath.trim().ifBlank { "/ipp/print" },
                protocol = protocol.name
            )
            val attrs = if (protocol != PrintProtocol.RAW_9100) {
                app.ippClient.getPrinterAttributes(profile)
            } else null

            val resolvedPort = attrs?.resolvedEndpoint?.port ?: effectivePort
            val resolvedPath = attrs?.resolvedEndpoint?.path ?: profile.ippPath
            val finalProfile = profile.copy(
                port = resolvedPort,
                ippPath = resolvedPath,
                model = attrs?.makeAndModel ?: profile.model,
                supportsColor = attrs?.supportsColor ?: true,
                supportsDuplex = attrs?.supportsDuplex ?: false,
                supportedFormatsCsv = attrs?.supportedFormats?.joinToString(",")
                    ?.ifBlank { profile.supportedFormatsCsv } ?: profile.supportedFormatsCsv
            )
            val savedId = repo.savePrinter(finalProfile)
            repo.getPrinterById(savedId)?.let { app.healthMonitor.pollPrinter(it) }
            val msg = if (attrs?.reachable == true) {
                "Connected via IPP (${attrs.pingMs} ms) — ${attrs.makeAndModel ?: finalProfile.name}"
            } else if (probe.reachable) {
                "Printer reachable (${probe.pingMs} ms) — saved"
            } else {
                "Saved printer (currently offline — will auto-connect when powered on)"
            }
            onResult(true, msg)
            postToast(msg)
        }
    }

    fun setDefaultPrinter(id: Long) {
        viewModelScope.launch {
            repo.setDefaultPrinter(id)
            val chosen = repo.getPrinterById(id)
            if (chosen != null) {
                postToast("Switched active printer to ${chosen.name}")
                app.healthMonitor.pollPrinter(chosen)
            }
        }
    }

    fun setBackupPrinter(id: Long) {
        viewModelScope.launch {
            repo.setBackupPrinter(id)
            postToast("Backup failover printer updated")
        }
    }

    fun deletePrinter(printer: PrinterProfileEntity) {
        viewModelScope.launch {
            repo.deletePrinter(printer)
            postToast("Removed ${printer.name}")
        }
    }

    fun sendTestPrintPage(printer: PrinterProfileEntity) {
        viewModelScope.launch {
            try {
                val outFile = app.documentCache.createWorkingFile("test_page")
                val pdfDoc = android.graphics.pdf.PdfDocument()
                try {
                    val info = android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create()
                    val page = pdfDoc.startPage(info)
                    val c = page.canvas
                    c.drawColor(android.graphics.Color.WHITE)
                    val titlePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.rgb(79, 70, 229)
                        textSize = 26f
                        isFakeBoldText = true
                    }
                    val bodyPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.rgb(15, 23, 42)
                        textSize = 14f
                    }
                    c.drawText("SwiftPrint Pro — Test Print Page", 48f, 90f, titlePaint)
                    c.drawText("Printer: ${printer.name}", 48f, 140f, bodyPaint)
                    c.drawText("Address: ${printer.ipAddress}:${printer.port}${printer.ippPath}", 48f, 165f, bodyPaint)
                    c.drawText("Protocol: ${printer.protocolEnum().label}", 48f, 190f, bodyPaint)
                    c.drawText("Status: Connection Verified!", 48f, 225f, bodyPaint)
                    pdfDoc.finishPage(page)
                    java.io.FileOutputStream(outFile).use { pdfDoc.writeTo(it) }
                } finally {
                    pdfDoc.close()
                }
                repo.enqueueJob(
                    documentName = "SwiftPrint_Test_Page.pdf",
                    sourceUri = outFile.toURI().toString(),
                    cachedFilePath = outFile.absolutePath,
                    sourceContentHash = app.documentCache.computeFileSha256(outFile),
                    mimeType = "application/pdf",
                    printer = printer,
                    presetName = "Test Print",
                    options = PrintOptions(
                        colorMode = ColorMode.COLOR,
                        quality = PrintQualityMode.NORMAL,
                        compression = CompressionProfile.ORIGINAL
                    ),
                    totalPages = 1,
                    originalSizeBytes = outFile.length()
                )
                app.preferences.setQueueGloballyPaused(false)
                PrintQueueForegroundService.sendCommand(app, PrintQueueForegroundService.ACTION_START_QUEUE)
                postToast("Sending 1-page Test Print to ${printer.name}")
            } catch (e: Exception) {
                repo.logEvent(
                    severity = "ERROR",
                    category = "PDF",
                    title = "Test Page Generation Failed",
                    details = "${e.javaClass.simpleName}: ${e.message}",
                    printerName = printer.name
                )
                postToast("Test print failed: ${e.message}")
            }
        }
    }

    fun clearErrorLogs() {
        viewModelScope.launch {
            repo.clearErrorLogs()
            postToast("Error logs cleared")
        }
    }

    // ---- Quick Print, Glossy Photo & 5-Day Draft Vault ----

    fun ingestDocuments(uris: List<Uri>, glossyPhotoMode: Boolean = false) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _draft.update { it.copy(isIngesting = true) }
            try {
                if (glossyPhotoMode) {
                    _draft.update { state ->
                        state.copy(
                            options = state.options.copy(
                                colorMode = ColorMode.COLOR,
                                mediaType = MediaType.PHOTO_GLOSSY,
                                imageFitMode = ImageFitMode.BORDERLESS_FILL,
                                photoVividBoost = true,
                                quality = PrintQualityMode.HIGH,
                                compression = CompressionProfile.ORIGINAL
                            ),
                            selectedPresetId = null,
                            selectedPresetName = "Glossy Photo"
                        )
                    }
                }
                val activeOpts = _draft.value.options
                val cachedList = uris.mapNotNull { uri ->
                    runCatching {
                        val doc = app.documentCache.ingestUri(
                            uri = uri,
                            targetPaper = activeOpts.paperSize,
                            imageFitMode = activeOpts.imageFitMode,
                            vividBoost = activeOpts.photoVividBoost
                        )
                        // Automatically persist in 5-Day Temporary Draft Vault!
                        repo.saveOrRefreshDraft(
                            documentName = doc.displayName,
                            sourceUri = doc.sourceUri,
                            cachedFilePath = doc.cachedFile.absolutePath,
                            sourceContentHash = doc.contentHash,
                            mimeType = doc.mimeType,
                            isImageSource = doc.isImageSource,
                            pageCount = doc.pageCount,
                            originalSizeBytes = doc.fileSizeBytes
                        )
                        doc
                    }.getOrNull()
                }
                if (cachedList.isEmpty()) {
                    postToast("Could not read selected document(s)")
                    _draft.update { it.copy(isIngesting = false) }
                    return@launch
                }
                _draft.value.thumbnails.forEach { it.bitmap.recycle() }
                _draft.update {
                    it.copy(
                        documents = cachedList,
                        thumbnails = emptyList(),
                        isLoadingThumbnails = true,
                        excludedPagesZeroBased = emptySet(),
                        pageRotations = emptyMap(),
                        isIngesting = false
                    )
                }
                val firstFile = cachedList.first().cachedFile
                val thumbs = app.pdfOptimizer.generateThumbnails(firstFile)
                _draft.update { it.copy(thumbnails = thumbs, isLoadingThumbnails = false) }
                if (glossyPhotoMode) {
                    postToast("Photo ready in Glossy High-Quality Borderless mode (saved in 5-day drafts)")
                } else {
                    postToast("Saved to 5-day Draft Vault — repeat prints skip re-compression")
                }
            } catch (e: Exception) {
                _draft.update { it.copy(isIngesting = false, isLoadingThumbnails = false) }
                postToast("Import error: ${e.message}")
            }
        }
    }

    fun loadSavedDraft(savedDraft: SavedDraftEntity) {
        viewModelScope.launch {
            val file = File(savedDraft.cachedFilePath)
            if (!file.exists()) {
                repo.deleteDraft(savedDraft)
                postToast("Draft file expired or missing")
                return@launch
            }
            val doc = CachedDocumentInfo(
                displayName = savedDraft.documentName,
                sourceUri = savedDraft.sourceUri,
                cachedFile = file,
                contentHash = savedDraft.sourceContentHash,
                mimeType = savedDraft.mimeType,
                isImageSource = savedDraft.isImageSource,
                pageCount = savedDraft.pageCount.coerceAtLeast(1),
                fileSizeBytes = savedDraft.originalSizeBytes.coerceAtLeast(file.length())
            )
            _draft.value.thumbnails.forEach { it.bitmap.recycle() }
            _draft.update {
                it.copy(
                    documents = listOf(doc),
                    thumbnails = emptyList(),
                    isLoadingThumbnails = true,
                    excludedPagesZeroBased = emptySet(),
                    pageRotations = emptyMap()
                )
            }
            val thumbs = app.pdfOptimizer.generateThumbnails(file)
            _draft.update { it.copy(thumbnails = thumbs, isLoadingThumbnails = false) }
            val cacheNote = if (!savedDraft.optimizedFilePath.isNullOrBlank() && File(savedDraft.optimizedFilePath).exists()) {
                "Loaded pre-compressed draft — instant print!"
            } else {
                "Loaded draft (${savedDraft.remainingDays()}d left)"
            }
            postToast(cacheNote)
        }
    }

    fun deleteSavedDraft(savedDraft: SavedDraftEntity) {
        viewModelScope.launch {
            repo.deleteDraft(savedDraft)
            postToast("Removed draft: ${savedDraft.documentName}")
        }
    }

    fun clearDraftDocuments() {
        _draft.value.thumbnails.forEach { it.bitmap.recycle() }
        _draft.update {
            it.copy(
                documents = emptyList(),
                thumbnails = emptyList(),
                excludedPagesZeroBased = emptySet(),
                pageRotations = emptyMap()
            )
        }
    }

    fun toggleExcludePage(pageIndex: Int) {
        _draft.update { state ->
            val current = state.excludedPagesZeroBased
            val next = if (pageIndex in current) current - pageIndex else current + pageIndex
            // Prevent excluding ALL pages
            val total = state.primaryDocument?.pageCount ?: 1
            if (next.size >= total) state else state.copy(excludedPagesZeroBased = next)
        }
    }

    fun rotatePage90(pageIndex: Int) {
        _draft.update { state ->
            val currentDeg = state.pageRotations[pageIndex] ?: 0
            val nextDeg = (currentDeg + 90) % 360
            state.copy(pageRotations = state.pageRotations + (pageIndex to nextDeg))
        }
    }

    private fun persistLastUsedDraftState() {
        val current = _draft.value
        viewModelScope.launch {
            app.preferences.saveLastUsedPrintState(
                options = current.options,
                presetId = current.selectedPresetId,
                presetName = current.selectedPresetName
            )
        }
    }

    fun updateOptions(transform: (PrintOptions) -> PrintOptions) {
        _draft.update {
            it.copy(
                options = transform(it.options),
                selectedPresetId = null,
                selectedPresetName = "Last Used"
            )
        }
        persistLastUsedDraftState()
    }

    fun applyPreset(preset: PresetEntity, allowInstantQueue: Boolean = true) {
        _draft.update {
            it.copy(
                options = preset.toPrintOptions(),
                selectedPresetId = preset.id,
                selectedPresetName = preset.name
            )
        }
        persistLastUsedDraftState()
        if (allowInstantQueue && settings.value.instantQueueOnPresetTap && _draft.value.documents.isNotEmpty()) {
            enqueueCurrentDraft()
        }
    }

    fun savePresetAsNew(name: String, iconKey: String = "tune", options: PrintOptions = _draft.value.options) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val id = repo.savePreset(
                PresetEntity(
                    name = name.trim(),
                    iconKey = iconKey,
                    colorMode = options.colorMode.name,
                    duplexMode = options.duplexMode.name,
                    paperSize = options.paperSize.name,
                    mediaType = options.mediaType.name,
                    imageFitMode = options.imageFitMode.name,
                    photoVividBoost = options.photoVividBoost,
                    quality = options.quality.name,
                    compression = options.compression.name,
                    nupLayout = options.nupLayout.name,
                    copies = options.copies.coerceIn(1, 99),
                    collate = options.collate,
                    watermark = options.watermark.name,
                    isBuiltIn = false,
                    sortOrder = presets.value.size
                )
            )
            _draft.update {
                it.copy(
                    options = options,
                    selectedPresetId = id,
                    selectedPresetName = name.trim()
                )
            }
            persistLastUsedDraftState()
            postToast("Saved new preset: ${name.trim()}")
        }
    }

    fun updateExistingPreset(updated: PresetEntity) {
        viewModelScope.launch {
            repo.savePreset(updated)
            _draft.update {
                it.copy(
                    options = updated.toPrintOptions(),
                    selectedPresetId = updated.id,
                    selectedPresetName = updated.name
                )
            }
            persistLastUsedDraftState()
            postToast("Updated preset: ${updated.name}")
        }
    }

    fun deletePreset(preset: PresetEntity) {
        viewModelScope.launch {
            repo.deletePreset(preset)
            if (_draft.value.selectedPresetId == preset.id) {
                _draft.update { it.copy(selectedPresetId = null, selectedPresetName = "Custom") }
            }
            postToast("Deleted preset: ${preset.name}")
        }
    }

    fun enqueueCurrentDraft(onEnqueued: () -> Unit = {}) {
        val current = _draft.value
        if (current.documents.isEmpty()) {
            postToast("Pick a PDF or image first")
            return
        }
        viewModelScope.launch {
            val printer = repo.getDefaultPrinter()
            if (printer == null) {
                postToast("Add a printer first in Printers / Settings")
                return@launch
            }
            current.documents.forEachIndexed { docIdx, doc ->
                val selectedPagesCsv = if (docIdx == 0 && current.excludedPagesZeroBased.isNotEmpty()) {
                    (0 until doc.pageCount)
                        .filter { it !in current.excludedPagesZeroBased }
                        .joinToString(",")
                } else ""

                val rotatedCsv = if (docIdx == 0 && current.pageRotations.isNotEmpty()) {
                    current.pageRotations.entries
                        .filter { it.value % 360 != 0 }
                        .joinToString(",") { "${it.key}:${it.value}" }
                } else ""

                repo.enqueueJob(
                    documentName = doc.displayName,
                    sourceUri = doc.sourceUri,
                    cachedFilePath = doc.cachedFile.absolutePath,
                    sourceContentHash = doc.contentHash,
                    mimeType = doc.mimeType,
                    printer = printer,
                    presetName = current.selectedPresetName,
                    options = current.options,
                    totalPages = doc.pageCount,
                    originalSizeBytes = doc.fileSizeBytes,
                    selectedPagesCsv = selectedPagesCsv,
                    rotatedPagesCsv = rotatedCsv
                )
            }
            app.preferences.saveLastUsedPrintState(
                options = current.options,
                presetId = current.selectedPresetId,
                presetName = current.selectedPresetName
            )
            app.preferences.setQueueGloballyPaused(false)
            PrintQueueForegroundService.sendCommand(app, PrintQueueForegroundService.ACTION_START_QUEUE)
            postToast("Added ${current.documents.size} job(s) to background queue")
            clearDraftDocuments()
            onEnqueued()
        }
    }

    fun launchSystemPrintForDraft(context: android.content.Context) {
        val current = _draft.value
        val doc = current.primaryDocument
        if (doc == null) {
            postToast("Select a PDF first")
            return
        }
        val activePages = (doc.pageCount - current.excludedPagesZeroBased.size).coerceAtLeast(1)
        val isColor = current.options.colorMode == ColorMode.COLOR
        val copies = current.options.copies.coerceIn(1, 99)
        val presetName = current.selectedPresetName
        SystemPrintFallbackHelper.launchSystemPrint(context, doc.cachedFile, doc.displayName) {
            viewModelScope.launch {
                val printerName = repo.getDefaultPrinter()?.name ?: "Android System Print"
                repo.recordSystemPrintHistory(
                    documentName = doc.displayName,
                    sourceUri = doc.sourceUri,
                    cachedFilePath = doc.cachedFile.absolutePath,
                    printerName = printerName,
                    presetName = presetName,
                    pagesPrinted = activePages,
                    copies = copies,
                    isColor = isColor,
                    fileSizeBytes = doc.fileSizeBytes
                )
                if (doc.contentHash.isNotBlank()) {
                    repo.markDraftPrinted(doc.contentHash)
                }
                postToast("Recorded $activePages pg × $copies to Business Analytics")
            }
        }
    }

    fun launchSystemPrintForJob(context: android.content.Context, job: PrintJobEntity) {
        val file = job.optimizedFilePath?.let { File(it) }?.takeIf { it.exists() }
            ?: File(job.cachedFilePath)
        if (!file.exists()) {
            postToast("Cached file not found for system print")
            return
        }
        SystemPrintFallbackHelper.launchSystemPrint(context, file, job.documentName) {
            viewModelScope.launch {
                val completedJob = job.copy(
                    status = com.swiftprint.pro.domain.JobStatus.COMPLETED.name,
                    lastConfirmedPage = job.totalPages,
                    progressPercent = 100,
                    completedAt = System.currentTimeMillis()
                )
                repo.updateJob(completedJob)
                repo.recordJobHistory(completedJob, com.swiftprint.pro.domain.JobStatus.COMPLETED)
                if (job.sourceContentHash.isNotBlank()) {
                    repo.markDraftPrinted(job.sourceContentHash)
                }
                postToast("Printed via System Print & tracked ${job.totalPages} pg")
            }
        }
    }

    // ---- ID Card 2-in-1 Tool ----

    fun createAndQueueIdCard(
        frontUri: Uri,
        backUri: Uri?,
        grayscale: Boolean,
        drawGuides: Boolean,
        onComplete: () -> Unit
    ) {
        viewModelScope.launch {
            val printer = repo.getDefaultPrinter()
            if (printer == null) {
                postToast("Add a printer first")
                return@launch
            }
            try {
                val doc = app.idCardComposer.composeIdCardPdf(frontUri, backUri, grayscale, drawGuides)
                val opts = PrintOptions(
                    colorMode = if (grayscale) ColorMode.BLACK_AND_WHITE else ColorMode.COLOR,
                    compression = CompressionProfile.HIGH_300
                )
                repo.enqueueJob(
                    documentName = doc.displayName,
                    sourceUri = doc.sourceUri,
                    cachedFilePath = doc.cachedFile.absolutePath,
                    mimeType = doc.mimeType,
                    printer = printer,
                    presetName = "ID Card 2-in-1",
                    options = opts,
                    totalPages = 1,
                    originalSizeBytes = doc.fileSizeBytes
                )
                app.preferences.setQueueGloballyPaused(false)
                PrintQueueForegroundService.sendCommand(app, PrintQueueForegroundService.ACTION_START_QUEUE)
                postToast("ID Card 2-in-1 queued for printing!")
                onComplete()
            } catch (e: Exception) {
                postToast("ID compose failed: ${e.message}")
            }
        }
    }

    // ---- Share-to-Queue Overlay (with Live Scrollable Multi-Page Preview!) ----

    fun setIncomingSharedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _sharedUrisPending.value = uris
        viewModelScope.launch {
            _sharedPreviewLoading.value = true
            _sharedPreviewThumbs.value.forEach { it.bitmap.recycle() }
            _sharedPreviewThumbs.value = emptyList()
            try {
                val firstDoc = app.documentCache.ingestUri(uris.first(), _draft.value.options.paperSize)
                _sharedDocTitle.value = firstDoc.displayName
                _sharedPageCount.value = firstDoc.pageCount.coerceAtLeast(1)
                val thumbs = app.pdfOptimizer.generateThumbnails(firstDoc.cachedFile, maxThumbWidth = 240, maxCount = 60)
                _sharedPreviewThumbs.value = thumbs
            } catch (_: Exception) {
                _sharedDocTitle.value = "${uris.size} Shared File(s)"
                _sharedPageCount.value = 1
            } finally {
                _sharedPreviewLoading.value = false
            }
        }
    }

    fun dismissShareOverlay() {
        _sharedUrisPending.value = emptyList()
        _sharedPreviewThumbs.value.forEach { it.bitmap.recycle() }
        _sharedPreviewThumbs.value = emptyList()
        _sharedDocTitle.value = ""
    }

    fun enqueueSharedWithOptions(presetId: Long?, presetName: String, options: PrintOptions) {
        val uris = _sharedUrisPending.value
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val printer = repo.getDefaultPrinter()
            if (printer == null) {
                postToast("Add a printer first before queuing shared files")
                return@launch
            }
            app.preferences.saveLastUsedPrintState(options, presetId, presetName)
            _draft.update {
                it.copy(
                    options = options,
                    selectedPresetId = presetId,
                    selectedPresetName = presetName
                )
            }
            var added = 0
            uris.forEach { uri ->
                runCatching {
                    val doc = app.documentCache.ingestUri(
                        uri = uri,
                        targetPaper = options.paperSize,
                        imageFitMode = options.imageFitMode,
                        vividBoost = options.photoVividBoost
                    )
                    repo.saveOrRefreshDraft(
                        documentName = doc.displayName,
                        sourceUri = doc.sourceUri,
                        cachedFilePath = doc.cachedFile.absolutePath,
                        sourceContentHash = doc.contentHash,
                        mimeType = doc.mimeType,
                        isImageSource = doc.isImageSource,
                        pageCount = doc.pageCount,
                        originalSizeBytes = doc.fileSizeBytes
                    )
                    repo.enqueueJob(
                        documentName = doc.displayName,
                        sourceUri = doc.sourceUri,
                        cachedFilePath = doc.cachedFile.absolutePath,
                        sourceContentHash = doc.contentHash,
                        mimeType = doc.mimeType,
                        printer = printer,
                        presetName = presetName,
                        options = options,
                        totalPages = doc.pageCount,
                        originalSizeBytes = doc.fileSizeBytes
                    )
                    added++
                }
            }
            _sharedUrisPending.value = emptyList()
            if (added > 0) {
                app.preferences.setQueueGloballyPaused(false)
                PrintQueueForegroundService.sendCommand(app, PrintQueueForegroundService.ACTION_START_QUEUE)
                postToast("Queued $added shared file(s) with '$presetName'")
            }
        }
    }

    fun enqueueSharedWithPreset(preset: PresetEntity) {
        enqueueSharedWithOptions(preset.id, preset.name, preset.toPrintOptions())
    }

    // ---- Queue Controls ----

    fun toggleGlobalQueuePause() {
        val currentlyPaused = settings.value.queueGloballyPaused
        val action = if (currentlyPaused) {
            PrintQueueForegroundService.ACTION_RESUME_QUEUE
        } else {
            PrintQueueForegroundService.ACTION_PAUSE_QUEUE
        }
        PrintQueueForegroundService.sendCommand(app, action)
    }

    fun resumeJob(jobId: Long) {
        PrintQueueForegroundService.sendCommand(app, PrintQueueForegroundService.ACTION_RESUME_JOB, jobId)
    }

    fun reprintLastPageAndResume(jobId: Long) {
        PrintQueueForegroundService.sendCommand(
            app,
            PrintQueueForegroundService.ACTION_REPRINT_LAST_AND_RESUME,
            jobId
        )
    }

    fun continueManualDuplex(jobId: Long) {
        PrintQueueForegroundService.sendCommand(
            app,
            PrintQueueForegroundService.ACTION_CONTINUE_MANUAL_DUPLEX,
            jobId
        )
    }

    fun pauseJob(jobId: Long) {
        viewModelScope.launch { repo.pauseJob(jobId) }
    }

    fun cancelJob(jobId: Long) {
        PrintQueueForegroundService.sendCommand(app, PrintQueueForegroundService.ACTION_CANCEL_JOB, jobId)
    }

    fun bumpJobToNext(jobId: Long) {
        viewModelScope.launch {
            repo.bumpJobToNext(jobId)
            postToast("Moved job to next in queue")
        }
    }

    fun swapJobOrder(jobA: PrintJobEntity, jobB: PrintJobEntity) {
        viewModelScope.launch { repo.swapJobPriorities(jobA, jobB) }
    }

    fun failoverQueuedToBackup() {
        PrintQueueForegroundService.sendCommand(app, PrintQueueForegroundService.ACTION_REROUTE_FAILOVER)
        postToast("Rerouted queued jobs to backup printer")
    }

    fun clearFinishedJobs() {
        viewModelScope.launch { repo.clearFinishedJobs() }
    }

    // ---- History & Settings ----

    fun reprintFromHistory(entry: PrintHistoryEntity) {
        viewModelScope.launch {
            val printer = repo.getDefaultPrinter()
            if (printer == null) {
                postToast("No default printer configured")
                return@launch
            }
            val cachedFile = File(entry.cachedFilePath)
            if (!cachedFile.exists()) {
                postToast("Original cached file no longer available")
                return@launch
            }
            val opts = PrintOptions(
                colorMode = if (entry.isColor) ColorMode.COLOR else ColorMode.BLACK_AND_WHITE,
                copies = entry.copies.coerceIn(1, 99)
            )
            repo.enqueueJob(
                documentName = entry.documentName,
                sourceUri = entry.sourceUri,
                cachedFilePath = cachedFile.absolutePath,
                mimeType = "application/pdf",
                printer = printer,
                presetName = entry.presetName,
                options = opts,
                totalPages = entry.pagesPrinted.coerceAtLeast(1),
                originalSizeBytes = cachedFile.length()
            )
            app.preferences.setQueueGloballyPaused(false)
            PrintQueueForegroundService.sendCommand(app, PrintQueueForegroundService.ACTION_START_QUEUE)
            postToast("Re-queued '${entry.documentName}'")
        }
    }

    fun updatePricing(currency: String, bwCost: Double, colorCost: Double, bwSell: Double, colorSell: Double) {
        viewModelScope.launch {
            app.preferences.updatePricing(currency, bwCost, colorCost, bwSell, colorSell)
            postToast("Business pricing saved")
        }
    }

    fun updateAutomation(
        autoCompressThresholdMb: Float? = null,
        autoResumeAfterPaperLoaded: Boolean? = null,
        autoFailoverEnabled: Boolean? = null,
        instantQueueOnPresetTap: Boolean? = null,
        maxReconnectRetries: Int? = null,
        darkThemeMode: String? = null
    ) {
        viewModelScope.launch {
            app.preferences.updateAutomation(
                autoCompressThresholdMb = autoCompressThresholdMb,
                autoResumeAfterPaperLoaded = autoResumeAfterPaperLoaded,
                autoFailoverEnabled = autoFailoverEnabled,
                instantQueueOnPresetTap = instantQueueOnPresetTap,
                maxReconnectRetries = maxReconnectRetries,
                darkThemeMode = darkThemeMode
            )
        }
    }
}
