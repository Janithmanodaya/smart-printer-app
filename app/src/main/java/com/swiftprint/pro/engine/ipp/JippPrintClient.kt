package com.swiftprint.pro.engine.ipp

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.hp.jipp.encoding.IntType
import com.hp.jipp.encoding.IppInputStream
import com.hp.jipp.encoding.IppOutputStream
import com.hp.jipp.encoding.IppPacket
import com.hp.jipp.encoding.KeywordOrName
import com.hp.jipp.encoding.NameType
import com.hp.jipp.encoding.StringType
import com.hp.jipp.encoding.Tag
import com.hp.jipp.model.JobState
import com.hp.jipp.model.MediaCol
import com.hp.jipp.model.PclmRasterBackSide
import com.hp.jipp.model.PrintQuality
import com.hp.jipp.model.PrinterState
import com.hp.jipp.model.PwgRasterDocumentSheetBack
import com.hp.jipp.model.Sides
import com.hp.jipp.model.Types
import com.hp.jipp.pdl.ColorSpace
import com.hp.jipp.pdl.OutputSettings
import com.hp.jipp.pdl.RenderableDocument
import com.hp.jipp.pdl.RenderablePage
import com.hp.jipp.pdl.pclm.PclmSettings
import com.hp.jipp.pdl.pclm.PclmWriter
import com.hp.jipp.pdl.pwg.PwgSettings
import com.hp.jipp.pdl.pwg.PwgWriter
import com.swiftprint.pro.data.db.PrinterProfileEntity
import com.swiftprint.pro.domain.ColorMode
import com.swiftprint.pro.domain.DuplexMode
import com.swiftprint.pro.domain.FaultType
import com.swiftprint.pro.domain.ImageFitMode
import com.swiftprint.pro.domain.InkSupply
import com.swiftprint.pro.domain.MediaType
import com.swiftprint.pro.domain.PaperSize
import com.swiftprint.pro.domain.PrintOptions
import com.swiftprint.pro.domain.PrintQualityMode
import com.swiftprint.pro.engine.recovery.PrintRecoveryStateMachine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class ResolvedIppEndpoint(
    val scheme: String, // "http" or "https"
    val ipAddress: String,
    val port: Int,
    val path: String
) {
    fun httpUrl(): String {
        val clean = if (path.startsWith("/")) path else "/$path"
        return "$scheme://$ipAddress:$port$clean"
    }

    fun ippUri(): URI {
        val clean = if (path.startsWith("/")) path else "/$path"
        val ippScheme = if (scheme == "https") "ipps" else "ipp"
        return URI.create("$ippScheme://$ipAddress:$port$clean")
    }
}

data class IppPrinterAttributesResult(
    val reachable: Boolean,
    val pingMs: Long = -1L,
    val resolvedEndpoint: ResolvedIppEndpoint? = null,
    val makeAndModel: String? = null,
    val printerName: String? = null,
    val printerState: PrinterState? = null,
    val stateReasons: List<String> = emptyList(),
    val supportedFormats: List<String> = emptyList(),
    val supportedPwgResolutionsDpi: List<Int> = emptyList(),
    val pwgSheetBack: String = PwgRasterDocumentSheetBack.normal,
    val inkSupplies: List<InkSupply> = emptyList(),
    val supportsColor: Boolean = true,
    val supportsDuplex: Boolean = false,
    val pclmStripHeight: Int = 64,
    val faultType: FaultType = FaultType.NONE,
    val errorDetail: String = ""
) {
    val supportsPdf: Boolean
        get() = supportedFormats.any { it.equals("application/pdf", ignoreCase = true) }

    val supportsPclm: Boolean
        get() = supportedFormats.any { it.equals("application/PCLm", ignoreCase = true) }

    val supportsPwgRaster: Boolean
        get() = supportedFormats.any { it.equals("image/pwg-raster", ignoreCase = true) }

    val supportsJpeg: Boolean
        get() = supportedFormats.any { it.equals("image/jpeg", ignoreCase = true) }

    /**
     * Picks the EXACT PWG-Raster DPI supported by the printer (e.g. Epson L6460 requires 300 or 360 DPI,
     * rejecting 150 or 200 DPI!).
     */
    fun bestPwgDpiForQuality(quality: PrintQualityMode): Int {
        val sorted = supportedPwgResolutionsDpi.filter { it in 150..600 }.distinct().sorted()
        if (sorted.isEmpty()) return 300 // Universal safe IPP Everywhere baseline (never 150/200!)
        return when (quality) {
            PrintQualityMode.DRAFT -> sorted.first()
            PrintQualityMode.NORMAL -> sorted.firstOrNull { it in 300..360 } ?: sorted.first()
            PrintQualityMode.HIGH -> sorted.lastOrNull { it <= 600 } ?: sorted.last()
        }
    }
}

data class IppJobSubmitResult(
    val success: Boolean,
    val ippJobId: Int = -1,
    val statusCode: Int = -1,
    val statusMessage: String = "",
    val faultType: FaultType = FaultType.NONE
)

data class IppJobProgressResult(
    val reachable: Boolean,
    val jobState: JobState? = null,
    val impressionsCompleted: Int = 0
)

private data class RawIppResponse(
    val packet: IppPacket?,
    val statusCode: Int,
    val rawBytes: ByteArray,
    val parseWarning: String? = null
)

/**
 * Production IPP/IPPS client engineered for Epson EcoTank (L6460, L3250, L4260), Canon PIXMA, HP, and Brother:
 * 1. STRICT PORT-9100 FIREWALL: Never sends HTTP/IPP packets to ports 9100..9109.
 * 2. Exact Content-Length on every request (ZERO Transfer-Encoding: chunked!).
 * 3. Forces HTTP/1.1 + trusts local LAN self-signed IPPS certificates.
 * 4. Fault-tolerant IPP response parsing: if JIPP strict parser throws ParseError on Epson vendor tags,
 *    falls back cleanly to RFC 8011 raw binary header/attribute extraction instead of marking printer unreachable!
 * 5. Negotiates exact `pwg-raster-document-resolution-supported` (300/360 DPI on Epson L6460).
 * 6. Supports native PDF, PWG-Raster, PCLm, and direct JPEG with minimal-attribute fallback & full diagnostic logging.
 */
class JippPrintClient(
    private val onDiagnosticLog: ((severity: String, title: String, details: String, printerName: String) -> Unit)? = null
) {
    private val httpClient: OkHttpClient = buildLanSafeOkHttpClient()
    private val ippMediaType = "application/ipp".toMediaType()
    private val resolvedEndpointCache = ConcurrentHashMap<String, ResolvedIppEndpoint>()

    private val markerNamesType = NameType.Set("marker-names")
    private val markerLevelsType = IntType.Set("marker-levels")
    private val markerHighLevelsType = IntType.Set("marker-high-levels")
    private val markerColorsType = NameType.Set("marker-colors")
    private val markerColorsStrType = StringType.Set(Tag.nameWithoutLanguage, "marker-colors")

    suspend fun getPrinterAttributes(printer: PrinterProfileEntity): IppPrinterAttributesResult =
        withContext(Dispatchers.IO) {
            val candidates = buildSafeEndpointCandidates(printer)
            val attemptLogs = mutableListOf<String>()

            for (endpoint in candidates) {
                // HARD FIREWALL: Never send HTTP/IPP to RAW datastream ports 9100..9109!
                if (endpoint.port in 9100..9109) continue

                val start = System.currentTimeMillis()
                val rawResp = runCatching { queryAttributesOnce(endpoint, minimal = false) }
                    .getOrElse { firstErr ->
                        attemptLogs.add("${endpoint.httpUrl()} (full): ${firstErr.message}")
                        runCatching { queryAttributesOnce(endpoint, minimal = true) }
                            .getOrElse { minErr ->
                                attemptLogs.add("${endpoint.httpUrl()} (min): ${minErr.message}")
                                null
                            }
                    }

                if (rawResp != null) {
                    resolvedEndpointCache[printer.ipAddress] = endpoint
                    val ping = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                    val packet = rawResp.packet

                    if (rawResp.parseWarning != null) {
                        onDiagnosticLog?.invoke(
                            "WARN",
                            "IPP Tolerant Parse Used",
                            "Endpoint ${endpoint.httpUrl()} replied status 0x${rawResp.statusCode.toString(16)}; JIPP strict parser threw: ${rawResp.parseWarning}. Fallback binary parser succeeded.",
                            printer.name
                        )
                    }

                    val state = packet?.getValue(Tag.printerAttributes, Types.printerState)
                    val reasons = packet?.getValues(Tag.printerAttributes, Types.printerStateReasons) ?: emptyList()
                    val formats = packet?.getValues(Tag.printerAttributes, Types.documentFormatSupported)
                        ?.takeIf { it.isNotEmpty() }
                        ?: extractFormatsFromRawBytes(rawResp.rawBytes)
                    val pwgRes = packet?.getValues(Tag.printerAttributes, Types.pwgRasterDocumentResolutionSupported)
                        ?.map { it.x }
                        ?.filter { it in 150..1200 }
                        ?: emptyList()
                    val pwgSheetBack = packet?.getString(Tag.printerAttributes, Types.pwgRasterDocumentSheetBack)
                        ?.takeIf { it.isNotBlank() }
                        ?: PwgRasterDocumentSheetBack.normal
                    val sides = packet?.getValues(Tag.printerAttributes, Types.sidesSupported) ?: emptyList()
                    val model = packet?.getString(Tag.printerAttributes, Types.printerMakeAndModel)
                    val name = packet?.getString(Tag.printerAttributes, Types.printerName)
                    val color = packet?.getValue(Tag.printerAttributes, Types.colorSupported) ?: true
                    val stripHeight = packet?.getValue(Tag.printerAttributes, Types.pclmStripHeightPreferred) ?: 64
                    val inkSupplies = if (packet != null) parseIppInkSupplies(packet) else emptyList()
                    val fault = PrintRecoveryStateMachine.classifyIppReasons(reasons, state)

                    return@withContext IppPrinterAttributesResult(
                        reachable = true,
                        pingMs = ping,
                        resolvedEndpoint = endpoint,
                        makeAndModel = model,
                        printerName = name,
                        printerState = state,
                        stateReasons = reasons,
                        supportedFormats = formats,
                        supportedPwgResolutionsDpi = pwgRes,
                        pwgSheetBack = pwgSheetBack,
                        inkSupplies = inkSupplies,
                        supportsColor = color,
                        supportsDuplex = sides.any { it.startsWith("two-sided", ignoreCase = true) },
                        pclmStripHeight = stripHeight.coerceIn(16, 256),
                        faultType = fault
                    )
                }
            }

            val summary = attemptLogs.take(4).joinToString(" | ").ifBlank { "No IPP port responded" }
            onDiagnosticLog?.invoke(
                "ERROR",
                "IPP Probe Failed (${printer.ipAddress})",
                summary,
                printer.name
            )
            IppPrinterAttributesResult(
                reachable = false,
                faultType = FaultType.PRINTER_OFFLINE,
                errorDetail = summary
            )
        }

    private fun queryAttributesOnce(endpoint: ResolvedIppEndpoint, minimal: Boolean): RawIppResponse {
        val ippUri = endpoint.ippUri()
        val packet = if (minimal) {
            IppPacket.getPrinterAttributes(
                ippUri,
                Types.printerState,
                Types.documentFormatSupported,
                Types.pwgRasterDocumentResolutionSupported
            )
                .putOperationAttributes(Types.requestingUserName.of("SwiftPrint"))
                .build()
        } else {
            IppPacket.getPrinterAttributes(
                ippUri,
                Types.printerMakeAndModel,
                Types.printerName,
                Types.printerState,
                Types.printerStateReasons,
                Types.documentFormatSupported,
                Types.pwgRasterDocumentResolutionSupported,
                Types.pwgRasterDocumentSheetBack,
                Types.colorSupported,
                Types.sidesSupported,
                Types.pclmStripHeightPreferred,
                markerNamesType,
                markerLevelsType,
                markerHighLevelsType,
                markerColorsType
            )
                .putOperationAttributes(Types.requestingUserName.of("SwiftPrint"))
                .build()
        }
        return executeIppPacketWithExactLength(endpoint.httpUrl(), packet, payloadFile = null)
    }

    suspend fun printPdfFile(
        printer: PrinterProfileEntity,
        pdfFile: File,
        jobName: String,
        options: PrintOptions,
        onSpeedKbps: (Int) -> Unit = {}
    ): IppJobSubmitResult = withContext(Dispatchers.IO) {
        val endpoint = resolveEndpointForPrint(printer)
        submitFileWithAttributeFallback(
            printerName = printer.name,
            endpoint = endpoint,
            payloadFile = pdfFile,
            mimeFormat = "application/pdf",
            jobName = sanitizeAsciiJobName(jobName),
            options = options,
            onSpeedKbps = onSpeedKbps
        )
    }

    suspend fun printJpegFile(
        printer: PrinterProfileEntity,
        jpegFile: File,
        jobName: String,
        options: PrintOptions,
        onSpeedKbps: (Int) -> Unit = {}
    ): IppJobSubmitResult = withContext(Dispatchers.IO) {
        val endpoint = resolveEndpointForPrint(printer)
        submitFileWithAttributeFallback(
            printerName = printer.name,
            endpoint = endpoint,
            payloadFile = jpegFile,
            mimeFormat = "image/jpeg",
            jobName = sanitizeAsciiJobName(jobName),
            options = options,
            onSpeedKbps = onSpeedKbps
        )
    }

    /**
     * High-Speed Continuous Multi-Page Raster Print:
     * Encodes ALL pages in [pageIndicesZeroBased] into ONE continuous PWG-Raster or PCLm stream
     * using lazy 1-page-at-a-time rendering (constant ~30MB RAM even for 50+ pages!) and sends them
     * in ONE single IPP `Print-Job` with exact `Content-Length` — completely eliminating the 3-5s
     * stop-and-start delay between pages and enabling true continuous hardware duplex!
     */
    suspend fun printContinuousPdfAsRaster(
        printer: PrinterProfileEntity,
        pdfFile: File,
        pageIndicesZeroBased: List<Int>,
        paperSize: PaperSize,
        dpi: Int,
        usePclm: Boolean,
        stripHeight: Int,
        pwgSheetBack: String,
        jobName: String,
        options: PrintOptions,
        tempDir: File,
        onEncodeProgress: (encodedPages: Int, totalPages: Int) -> Unit = { _, _ -> },
        onSpeedKbps: (Int) -> Unit = {}
    ): IppJobSubmitResult = withContext(Dispatchers.IO) {
        val endpoint = resolveEndpointForPrint(printer)
        val mime = if (usePclm) "application/PCLm" else "image/pwg-raster"
        val isGrayscale = options.colorMode == ColorMode.BLACK_AND_WHITE
        val colorSpace = if (isGrayscale) ColorSpace.Grayscale else ColorSpace.Rgb
        val sidesStr = when (options.duplexMode) {
            DuplexMode.AUTO_LONG_EDGE -> Sides.twoSidedLongEdge
            DuplexMode.AUTO_SHORT_EDGE -> Sides.twoSidedShortEdge
            else -> Sides.oneSided
        }
        val qualityEnum = when (options.quality) {
            PrintQualityMode.DRAFT -> PrintQuality.draft
            PrintQualityMode.NORMAL -> PrintQuality.normal
            PrintQualityMode.HIGH -> PrintQuality.high
        }
        val outputSettings = OutputSettings(
            colorSpace = colorSpace,
            sides = sidesStr,
            quality = qualityEnum,
            copies = 1
        )

        val rasterFile = File(tempDir, "cont_raster_${System.currentTimeMillis()}.${if (usePclm) "pclm" else "pwg"}")
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var lazyDoc: LazyPdfRenderableDocument? = null

        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val totalPdfPages = renderer.pageCount
            val safeIndices = pageIndicesZeroBased.filter { it in 0 until totalPdfPages }
            if (safeIndices.isEmpty()) {
                return@withContext IppJobSubmitResult(
                    success = false,
                    statusMessage = "No valid pages to print"
                )
            }

            val targetW = ((paperSize.widthPt / 72f) * dpi).toInt().coerceIn(200, 3600)
            val targetH = ((paperSize.heightPt / 72f) * dpi).toInt().coerceIn(200, 4900)

            lazyDoc = LazyPdfRenderableDocument(
                renderer = renderer,
                pageIndices = safeIndices,
                dpi = dpi,
                widthPx = targetW,
                heightPx = targetH,
                grayscale = isGrayscale,
                onPageFinished = onEncodeProgress
            )

            FileOutputStream(rasterFile).buffered(64 * 1024).use { fos ->
                if (usePclm) {
                    val pclmSettings = PclmSettings(
                        output = outputSettings,
                        stripHeight = stripHeight.coerceIn(16, 256),
                        backSide = PclmRasterBackSide.normal
                    )
                    val writer = PclmWriter(fos, pclmSettings)
                    writer.write(lazyDoc)
                    writer.flush()
                } else {
                    val pwgSettings = PwgSettings(
                        output = outputSettings,
                        sheetBack = pwgSheetBack.ifBlank { PwgRasterDocumentSheetBack.normal }
                    )
                    val writer = PwgWriter(fos, pwgSettings)
                    writer.write(lazyDoc)
                    writer.flush()
                }
            }

            // Free PDF renderer & any page bitmap BEFORE network transfer so peak memory stays tiny
            lazyDoc.releaseAll()
            lazyDoc = null
            try { renderer.close() } catch (_: Exception) {}
            renderer = null
            try { pfd.close() } catch (_: Exception) {}
            pfd = null

            submitFileWithAttributeFallback(
                printerName = printer.name,
                endpoint = endpoint,
                payloadFile = rasterFile,
                mimeFormat = mime,
                jobName = sanitizeAsciiJobName(jobName),
                options = options,
                onSpeedKbps = onSpeedKbps
            )
        } finally {
            lazyDoc?.releaseAll()
            try { renderer?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
            rasterFile.delete()
        }
    }

    suspend fun printRasterBitmaps(
        printer: PrinterProfileEntity,
        bitmaps: List<Bitmap>,
        dpi: Int,
        usePclm: Boolean,
        stripHeight: Int,
        jobName: String,
        options: PrintOptions,
        tempDir: File,
        onSpeedKbps: (Int) -> Unit = {}
    ): IppJobSubmitResult = withContext(Dispatchers.IO) {
        val endpoint = resolveEndpointForPrint(printer)
        val mime = if (usePclm) "application/PCLm" else "image/pwg-raster"

        val colorSpace = if (options.colorMode == ColorMode.BLACK_AND_WHITE) {
            ColorSpace.Grayscale
        } else {
            ColorSpace.Rgb
        }
        val sidesStr = when (options.duplexMode) {
            DuplexMode.AUTO_LONG_EDGE -> Sides.twoSidedLongEdge
            DuplexMode.AUTO_SHORT_EDGE -> Sides.twoSidedShortEdge
            else -> Sides.oneSided
        }
        val qualityEnum = when (options.quality) {
            PrintQualityMode.DRAFT -> PrintQuality.draft
            PrintQualityMode.NORMAL -> PrintQuality.normal
            PrintQualityMode.HIGH -> PrintQuality.high
        }
        val outputSettings = OutputSettings(
            colorSpace = colorSpace,
            sides = sidesStr,
            quality = qualityEnum,
            copies = 1
        )
        val renderableDoc = BitmapRenderableDocument(dpi = dpi, bitmaps = bitmaps)
        val rasterFile = File(tempDir, "raster_${System.currentTimeMillis()}.${if (usePclm) "pclm" else "pwg"}")

        try {
            FileOutputStream(rasterFile).buffered(32 * 1024).use { fos ->
                if (usePclm) {
                    val pclmSettings = PclmSettings(
                        output = outputSettings,
                        stripHeight = stripHeight.coerceIn(16, 256),
                        backSide = PclmRasterBackSide.normal
                    )
                    val writer = PclmWriter(fos, pclmSettings)
                    writer.write(renderableDoc)
                    writer.flush()
                } else {
                    val pwgSettings = PwgSettings(
                        output = outputSettings,
                        sheetBack = PwgRasterDocumentSheetBack.normal
                    )
                    val writer = PwgWriter(fos, pwgSettings)
                    writer.write(renderableDoc)
                    writer.flush()
                }
            }

            submitFileWithAttributeFallback(
                printerName = printer.name,
                endpoint = endpoint,
                payloadFile = rasterFile,
                mimeFormat = mime,
                jobName = sanitizeAsciiJobName(jobName),
                options = options,
                onSpeedKbps = onSpeedKbps
            )
        } finally {
            rasterFile.delete()
        }
    }

    private fun submitFileWithAttributeFallback(
        printerName: String,
        endpoint: ResolvedIppEndpoint,
        payloadFile: File,
        mimeFormat: String,
        jobName: String,
        options: PrintOptions,
        onSpeedKbps: (Int) -> Unit
    ): IppJobSubmitResult {
        val fullPacket = buildPrintJobPacket(
            ippUri = endpoint.ippUri(),
            jobName = jobName,
            mimeFormat = mimeFormat,
            options = options,
            minimalAttributes = false
        )
        val fullRaw = executeIppPacketWithExactLength(
            endpointUrl = endpoint.httpUrl(),
            packet = fullPacket,
            payloadFile = payloadFile,
            onSpeedKbps = onSpeedKbps
        )
        val fullResult = parseSubmitResponse(fullRaw)
        if (fullResult.success) return fullResult

        // 0x0507 = server-error-busy / 0x0506 = not-accepting-jobs:
        // Printer is simply finishing the previous page — do NOT retry minimal attributes or log as format error;
        // let the service wait briefly for PrinterState.idle and retry cleanly!
        if (fullResult.statusCode == 0x0507 || fullResult.statusCode == 0x0506) {
            return fullResult
        }

        onDiagnosticLog?.invoke(
            "WARN",
            "Print-Job Retrying with Minimal Attributes",
            "Endpoint ${endpoint.httpUrl()} [$mimeFormat] returned 0x${fullResult.statusCode.toString(16)} (${fullResult.statusMessage}). Retrying minimal IPP job attributes.",
            printerName
        )

        if (fullResult.statusCode in 0x0400..0x04FF && fullResult.statusCode != 0x040A) {
            val minimalPacket = buildPrintJobPacket(
                ippUri = endpoint.ippUri(),
                jobName = jobName,
                mimeFormat = mimeFormat,
                options = options,
                minimalAttributes = true
            )
            val retryRaw = executeIppPacketWithExactLength(
                endpointUrl = endpoint.httpUrl(),
                packet = minimalPacket,
                payloadFile = payloadFile,
                onSpeedKbps = onSpeedKbps
            )
            val retryRes = parseSubmitResponse(retryRaw)
            if (!retryRes.success) {
                onDiagnosticLog?.invoke(
                    "ERROR",
                    "Print-Job Rejected ($mimeFormat)",
                    "Endpoint ${endpoint.httpUrl()} returned 0x${retryRes.statusCode.toString(16)} (${retryRes.statusMessage}) for ${payloadFile.length()} bytes.",
                    printerName
                )
            }
            return retryRes
        }
        onDiagnosticLog?.invoke(
            "ERROR",
            "Print-Job Rejected ($mimeFormat)",
            "Endpoint ${endpoint.httpUrl()} returned 0x${fullResult.statusCode.toString(16)} (${fullResult.statusMessage}).",
            printerName
        )
        return fullResult
    }

    suspend fun getJobAttributes(printer: PrinterProfileEntity, ippJobId: Int): IppJobProgressResult =
        withContext(Dispatchers.IO) {
            if (ippJobId <= 0) return@withContext IppJobProgressResult(reachable = false)
            try {
                val endpoint = resolveEndpointForPrint(printer)
                val packet = IppPacket.getJobAttributes(
                    endpoint.ippUri(),
                    ippJobId,
                    Types.jobState,
                    Types.jobImpressionsCompleted
                )
                    .putOperationAttributes(Types.requestingUserName.of("SwiftPrint"))
                    .build()
                val raw = executeIppPacketWithExactLength(endpoint.httpUrl(), packet, payloadFile = null)
                val response = raw.packet
                val state = response?.getValue(Tag.jobAttributes, Types.jobState)
                val completed = response?.getValue(Tag.jobAttributes, Types.jobImpressionsCompleted) ?: 0
                IppJobProgressResult(
                    reachable = true,
                    jobState = state,
                    impressionsCompleted = completed
                )
            } catch (_: Exception) {
                IppJobProgressResult(reachable = false)
            }
        }

    suspend fun cancelJob(printer: PrinterProfileEntity, ippJobId: Int): Boolean =
        withContext(Dispatchers.IO) {
            if (ippJobId <= 0) return@withContext false
            try {
                val endpoint = resolveEndpointForPrint(printer)
                val packet = IppPacket.cancelJob(endpoint.ippUri(), ippJobId)
                    .putOperationAttributes(Types.requestingUserName.of("SwiftPrint"))
                    .build()
                val raw = executeIppPacketWithExactLength(endpoint.httpUrl(), packet, payloadFile = null)
                raw.statusCode in 0x0000..0x00FF
            } catch (_: Exception) {
                false
            }
        }

    private fun resolveEndpointForPrint(printer: PrinterProfileEntity): ResolvedIppEndpoint {
        resolvedEndpointCache[printer.ipAddress]?.let { cached ->
            if (cached.port !in 9100..9109) return cached
        }
        val safePort = if (printer.port in 9100..9109 || printer.port <= 0) 631 else printer.port
        val scheme = if (safePort == 443) "https" else "http"
        val cleanPath = printer.ippPath.trim().let {
            if (it.isEmpty()) "/ipp/print" else if (it.startsWith("/")) it else "/$it"
        }
        return ResolvedIppEndpoint(scheme, printer.ipAddress.trim(), safePort, cleanPath)
    }

    private fun buildSafeEndpointCandidates(printer: PrinterProfileEntity): List<ResolvedIppEndpoint> {
        val ip = printer.ipAddress.trim()
        val list = ArrayList<ResolvedIppEndpoint>()
        resolvedEndpointCache[ip]?.let { list.add(it) }

        val configuredPort = if (printer.port in 9100..9109 || printer.port <= 0) 631 else printer.port
        val configuredPath = printer.ippPath.trim().let {
            if (it.isEmpty()) "/ipp/print" else if (it.startsWith("/")) it else "/$it"
        }

        val primaryScheme = if (configuredPort == 443) "https" else "http"
        list.add(ResolvedIppEndpoint(primaryScheme, ip, configuredPort, configuredPath))
        list.add(ResolvedIppEndpoint("http", ip, 631, "/ipp/print"))
        list.add(ResolvedIppEndpoint("https", ip, 631, "/ipp/print"))
        list.add(ResolvedIppEndpoint("https", ip, 443, "/ipp/print"))
        list.add(ResolvedIppEndpoint("http", ip, 631, "/Epson_IPP_Printer"))
        list.add(ResolvedIppEndpoint("http", ip, 631, "/ipp/printer"))
        list.add(ResolvedIppEndpoint("http", ip, 80, "/ipp/print"))
        return list.distinct()
    }

    private fun buildPrintJobPacket(
        ippUri: URI,
        jobName: String,
        mimeFormat: String,
        options: PrintOptions,
        minimalAttributes: Boolean
    ): IppPacket {
        val builder = IppPacket.printJob(ippUri)
            .putOperationAttributes(
                Types.requestingUserName.of("SwiftPrint"),
                Types.jobName.of(jobName),
                Types.documentFormat.of(mimeFormat)
            )
        if (minimalAttributes) {
            return builder.build()
        }

        val quality = when (options.quality) {
            PrintQualityMode.DRAFT -> PrintQuality.draft
            PrintQualityMode.NORMAL -> PrintQuality.normal
            PrintQualityMode.HIGH -> PrintQuality.high
        }
        val isPhotoOrBorderless = options.mediaType != MediaType.PLAIN_PAPER ||
            options.imageFitMode == ImageFitMode.BORDERLESS_FILL

        if (isPhotoOrBorderless) {
            val isBorderless = options.imageFitMode == ImageFitMode.BORDERLESS_FILL
            val mediaCol = MediaCol(
                mediaSizeName = KeywordOrName(options.paperSize.ippMediaKeyword),
                mediaType = KeywordOrName(options.mediaType.ippMediaType),
                mediaTopMargin = if (isBorderless) 0 else null,
                mediaBottomMargin = if (isBorderless) 0 else null,
                mediaLeftMargin = if (isBorderless) 0 else null,
                mediaRightMargin = if (isBorderless) 0 else null
            )
            builder.putJobAttributes(
                Types.copies.of(1),
                Types.sides.of(options.duplexMode.ippValue),
                Types.printColorMode.of(options.colorMode.ippValue),
                Types.printQuality.of(quality),
                Types.mediaCol.of(mediaCol)
            )
        } else {
            builder.putJobAttributes(
                Types.copies.of(1),
                Types.sides.of(options.duplexMode.ippValue),
                Types.printColorMode.of(options.colorMode.ippValue),
                Types.printQuality.of(quality),
                Types.media.of(options.paperSize.ippMediaKeyword)
            )
        }
        return builder.build()
    }

    private fun parseIppInkSupplies(response: IppPacket): List<InkSupply> {
        val names = response.getStrings(Tag.printerAttributes, markerNamesType)
        val levels = response.getValues(Tag.printerAttributes, markerLevelsType)
        val highLevels = response.getValues(Tag.printerAttributes, markerHighLevelsType)
        val colors = response.getStrings(Tag.printerAttributes, markerColorsType)
            .ifEmpty { response.getStrings(Tag.printerAttributes, markerColorsStrType) }

        if (names.isEmpty() || levels.isEmpty()) return emptyList()
        val count = minOf(names.size, levels.size)
        val result = mutableListOf<InkSupply>()
        for (i in 0 until count) {
            val rawName = names[i].trim()
            val level = levels[i]
            val max = highLevels.getOrNull(i)?.takeIf { it > 0 } ?: 100
            val pct = when {
                level >= 0 -> ((level * 100) / max).coerceIn(0, 100)
                else -> -1
            }
            if (pct >= 0) {
                val colorHex = parseColorHex(colors.getOrNull(i), rawName)
                result.add(
                    InkSupply(
                        name = simplifyInkName(rawName),
                        colorHex = colorHex,
                        levelPercent = pct,
                        isLow = pct <= 15
                    )
                )
            }
        }
        return result
    }

    private fun extractFormatsFromRawBytes(bytes: ByteArray): List<String> {
        val text = String(bytes, Charsets.ISO_8859_1)
        val known = listOf("application/pdf", "image/pwg-raster", "application/PCLm", "image/jpeg", "image/urf")
        return known.filter { text.contains(it, ignoreCase = true) }
    }

    private fun simplifyInkName(raw: String): String {
        val lower = raw.lowercase()
        return when {
            lower.contains("cyan") -> "Cyan"
            lower.contains("magenta") -> "Magenta"
            lower.contains("yellow") -> "Yellow"
            lower.contains("black") || lower.contains("bk") -> "Black"
            else -> raw.take(12)
        }
    }

    private fun parseColorHex(ippColor: String?, name: String): Long {
        val cleaned = ippColor?.trim()?.removePrefix("#")
        if (cleaned != null && cleaned.length == 6) {
            val parsed = cleaned.toLongOrNull(16)
            if (parsed != null) return 0xFF000000L or parsed
        }
        val lower = name.lowercase()
        return when {
            lower.contains("cyan") -> 0xFF06B6D4
            lower.contains("magenta") -> 0xFFEC4899
            lower.contains("yellow") -> 0xFFEAB308
            lower.contains("black") || lower.contains("bk") -> 0xFF334155
            else -> 0xFF6366F1
        }
    }

    private fun sanitizeAsciiJobName(raw: String): String {
        val ascii = raw.replace(Regex("[^A-Za-z0-9._\\- ]"), "").trim()
        return if (ascii.length >= 2) ascii.take(64) else "SwiftPrint_Job_${System.currentTimeMillis() % 10000}"
    }

    private fun parseSubmitResponse(raw: RawIppResponse): IppJobSubmitResult {
        val ok = raw.statusCode in 0x0000..0x00FF
        val jobId = raw.packet?.getValue(Tag.jobAttributes, Types.jobId) ?: -1
        val msg = raw.packet?.getString(Tag.operationAttributes, Types.statusMessage)
            ?: raw.packet?.status?.name
            ?: if (ok) "successful-ok" else "IPP status 0x${raw.statusCode.toString(16)}"
        val fault = if (ok) FaultType.NONE else PrintRecoveryStateMachine.classifyIppStatus(raw.statusCode)
        return IppJobSubmitResult(
            success = ok,
            ippJobId = jobId,
            statusCode = raw.statusCode,
            statusMessage = msg,
            faultType = fault
        )
    }

    private fun executeIppPacketWithExactLength(
        endpointUrl: String,
        packet: IppPacket,
        payloadFile: File?,
        onSpeedKbps: (Int) -> Unit = {}
    ): RawIppResponse {
        val headerBytes = ByteArrayOutputStream().apply {
            IppOutputStream(this).write(packet)
        }.toByteArray()
        val payloadLen = payloadFile?.length() ?: 0L
        val totalExactLength = headerBytes.size.toLong() + payloadLen

        val body = object : RequestBody() {
            override fun contentType() = ippMediaType
            override fun contentLength(): Long = totalExactLength

            override fun writeTo(sink: BufferedSink) {
                sink.write(headerBytes)
                if (payloadFile != null && payloadFile.exists()) {
                    var totalSent = 0L
                    val startTime = System.currentTimeMillis()
                    FileInputStream(payloadFile).use { fis ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = fis.read(buffer)
                            if (read <= 0) break
                            sink.write(buffer, 0, read)
                            totalSent += read
                            val elapsedMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                            onSpeedKbps(((totalSent * 1000L) / (elapsedMs * 1024L)).toInt())
                        }
                    }
                }
                sink.flush()
            }
        }

        val request = Request.Builder()
            .url(endpointUrl)
            .post(body)
            .header("Content-Type", "application/ipp")
            .header("Accept", "application/ipp")
            .header("Connection", "close")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} ${response.message}")
            }
            val respBytes = response.body?.bytes()
                ?: throw IOException("Empty IPP response body")
            if (respBytes.size < 8) {
                throw IOException("Truncated IPP response (${respBytes.size} bytes)")
            }
            // RFC 8011 fixed IPP header: bytes 0..1 = version (major, minor), bytes 2..3 = status code
            val majorVer = respBytes[0].toInt() and 0xFF
            if (majorVer !in 1..2) {
                throw IOException("Non-IPP response (HTML or invalid header: 0x${majorVer.toString(16)})")
            }
            val statusCode = ((respBytes[2].toInt() and 0xFF) shl 8) or (respBytes[3].toInt() and 0xFF)

            return try {
                val parsed = IppInputStream(ByteArrayInputStream(respBytes)).readPacket()
                RawIppResponse(packet = parsed, statusCode = parsed.code, rawBytes = respBytes)
            } catch (e: Exception) {
                // Fault-tolerant fallback when Epson/vendor attributes trip JIPP's strict parser!
                RawIppResponse(
                    packet = null,
                    statusCode = statusCode,
                    rawBytes = respBytes,
                    parseWarning = e.message ?: e.javaClass.simpleName
                )
            }
        }
    }

    @SuppressLint("TrustAllX509TrustManager", "CustomX509TrustManager")
    private fun buildLanSafeOkHttpClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)

        try {
            val trustAll = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val sslContext = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
            }
            builder.sslSocketFactory(sslContext.socketFactory, trustAll)
            builder.hostnameVerifier { _, _ -> true }
        } catch (_: Exception) {
        }
        return builder.build()
    }
}

private class LazyPdfRenderableDocument(
    private val renderer: PdfRenderer,
    private val pageIndices: List<Int>,
    override val dpi: Int,
    private val widthPx: Int,
    private val heightPx: Int,
    private val grayscale: Boolean,
    private val onPageFinished: (encodedPages: Int, totalPages: Int) -> Unit
) : RenderableDocument() {
    private var completedCount = 0
    private val lazyPages: List<LazyPdfRenderablePage> = pageIndices.map { pageIdx ->
        LazyPdfRenderablePage(
            renderer = renderer,
            pageIndex = pageIdx,
            widthPx = widthPx,
            heightPx = heightPx,
            grayscale = grayscale,
            onDone = {
                completedCount++
                onPageFinished(completedCount, pageIndices.size)
            }
        )
    }

    override fun iterator(): Iterator<RenderablePage> = lazyPages.iterator()

    fun releaseAll() {
        lazyPages.forEach { it.release() }
    }
}

private class LazyPdfRenderablePage(
    private val renderer: PdfRenderer,
    private val pageIndex: Int,
    widthPx: Int,
    heightPx: Int,
    private val grayscale: Boolean,
    private val onDone: () -> Unit
) : RenderablePage(widthPx, heightPx) {

    private var cachedBitmap: Bitmap? = null
    private var renderedRows = 0
    private var notifiedDone = false

    private fun ensureBitmap(): Bitmap {
        cachedBitmap?.let { if (!it.isRecycled) return it }
        var page: PdfRenderer.Page? = null
        var raw: Bitmap? = null
        try {
            page = renderer.openPage(pageIndex)
            raw = Bitmap.createBitmap(widthPixels, heightPixels, Bitmap.Config.ARGB_8888)
            raw.eraseColor(Color.WHITE)

            val scale = minOf(
                widthPixels.toFloat() / page.width.coerceAtLeast(1).toFloat(),
                heightPixels.toFloat() / page.height.coerceAtLeast(1).toFloat()
            )
            val dx = (widthPixels - page.width * scale) / 2f
            val dy = (heightPixels - page.height * scale) / 2f
            val matrix = Matrix().apply {
                postScale(scale, scale)
                postTranslate(dx, dy)
            }
            page.render(raw, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

            val finalBmp = if (grayscale) {
                val gray = Bitmap.createBitmap(widthPixels, heightPixels, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(gray)
                val paint = Paint().apply {
                    val cm = ColorMatrix().apply { setSaturation(0f) }
                    colorFilter = ColorMatrixColorFilter(cm)
                }
                canvas.drawBitmap(raw, 0f, 0f, paint)
                raw.recycle()
                raw = null
                gray
            } else {
                val r = raw
                raw = null
                r
            }
            cachedBitmap = finalBmp
            return finalBmp
        } finally {
            raw?.recycle()
            try { page?.close() } catch (_: Exception) {}
        }
    }

    override fun render(
        yOffset: Int,
        swathHeight: Int,
        colorSpace: ColorSpace,
        byteArray: ByteArray
    ) {
        val safeHeight = minOf(swathHeight, heightPixels - yOffset).coerceAtLeast(0)
        if (safeHeight == 0) {
            byteArray.fill(WHITE_BYTE)
            return
        }
        val bitmap = ensureBitmap()
        val pixels = IntArray(widthPixels * safeHeight)
        bitmap.getPixels(pixels, 0, widthPixels, 0, yOffset, widthPixels, safeHeight)
        var outIdx = 0
        when (colorSpace) {
            ColorSpace.Grayscale -> {
                for (px in pixels) {
                    val r = (px shr 16) and 0xFF
                    val g = (px shr 8) and 0xFF
                    val b = px and 0xFF
                    val lum = (0.2126f * r + 0.7152f * g + 0.0722f * b).toInt().coerceIn(0, 255)
                    byteArray[outIdx++] = lum.toByte()
                }
            }
            ColorSpace.Rgb -> {
                for (px in pixels) {
                    byteArray[outIdx++] = ((px shr 16) and 0xFF).toByte()
                    byteArray[outIdx++] = ((px shr 8) and 0xFF).toByte()
                    byteArray[outIdx++] = (px and 0xFF).toByte()
                }
            }
            ColorSpace.Rgba -> {
                for (px in pixels) {
                    byteArray[outIdx++] = ((px shr 16) and 0xFF).toByte()
                    byteArray[outIdx++] = ((px shr 8) and 0xFF).toByte()
                    byteArray[outIdx++] = (px and 0xFF).toByte()
                    byteArray[outIdx++] = ((px ushr 24) and 0xFF).toByte()
                }
            }
        }
        renderedRows += safeHeight
        if (renderedRows >= heightPixels) {
            release()
            if (!notifiedDone) {
                notifiedDone = true
                onDone()
            }
        }
    }

    fun release() {
        cachedBitmap?.let { if (!it.isRecycled) it.recycle() }
        cachedBitmap = null
    }
}

private class BitmapRenderableDocument(
    override val dpi: Int,
    private val bitmaps: List<Bitmap>
) : RenderableDocument() {
    private val pages: List<RenderablePage> = bitmaps.map { BitmapRenderablePage(it) }
    override fun iterator(): Iterator<RenderablePage> = pages.iterator()
}

private class BitmapRenderablePage(
    private val bitmap: Bitmap
) : RenderablePage(bitmap.width, bitmap.height) {

    override fun render(
        yOffset: Int,
        swathHeight: Int,
        colorSpace: ColorSpace,
        byteArray: ByteArray
    ) {
        val safeHeight = minOf(swathHeight, bitmap.height - yOffset).coerceAtLeast(0)
        if (safeHeight == 0) {
            byteArray.fill(WHITE_BYTE)
            return
        }
        val pixels = IntArray(widthPixels * safeHeight)
        bitmap.getPixels(pixels, 0, widthPixels, 0, yOffset, widthPixels, safeHeight)
        var outIdx = 0
        when (colorSpace) {
            ColorSpace.Grayscale -> {
                for (px in pixels) {
                    val r = (px shr 16) and 0xFF
                    val g = (px shr 8) and 0xFF
                    val b = px and 0xFF
                    val lum = (0.2126f * r + 0.7152f * g + 0.0722f * b).toInt().coerceIn(0, 255)
                    byteArray[outIdx++] = lum.toByte()
                }
            }
            ColorSpace.Rgb -> {
                for (px in pixels) {
                    byteArray[outIdx++] = ((px shr 16) and 0xFF).toByte()
                    byteArray[outIdx++] = ((px shr 8) and 0xFF).toByte()
                    byteArray[outIdx++] = (px and 0xFF).toByte()
                }
            }
            ColorSpace.Rgba -> {
                for (px in pixels) {
                    byteArray[outIdx++] = ((px shr 16) and 0xFF).toByte()
                    byteArray[outIdx++] = ((px shr 8) and 0xFF).toByte()
                    byteArray[outIdx++] = (px and 0xFF).toByte()
                    byteArray[outIdx++] = ((px ushr 24) and 0xFF).toByte()
                }
            }
        }
    }
}
