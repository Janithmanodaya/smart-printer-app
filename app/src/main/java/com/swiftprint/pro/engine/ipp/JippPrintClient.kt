package com.swiftprint.pro.engine.ipp

import android.annotation.SuppressLint
import android.graphics.Bitmap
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

/**
 * Production IPP/IPPS client engineered for Epson EcoTank, Canon PIXMA, HP, and Brother Wi-Fi printers:
 * 1. STRICT PORT-9100 FIREWALL: Never sends HTTP/IPP packets to ports 9100..9109 (prevents printing raw HTTP headers!).
 * 2. Exact Content-Length on every request (NEVER uses Transfer-Encoding: chunked, which Epson printers reject!).
 * 3. Forces HTTP/1.1 + trusts LAN self-signed IPPS/HTTPS printer certificates.
 * 4. Auto-discovers working IPP endpoint across http:631, https:631, https:443, /ipp/print, /Epson_IPP_Printer.
 * 5. Parses live CMYK ink levels directly from IPP marker-* attributes in addition to SNMP.
 * 6. Supports native PDF, PWG-Raster, PCLm, and direct JPEG fallback with automatic minimal-attribute retry.
 */
class JippPrintClient {

    private val httpClient: OkHttpClient = buildLanSafeOkHttpClient()
    private val ippMediaType = "application/ipp".toMediaType()
    private val resolvedEndpointCache = ConcurrentHashMap<String, ResolvedIppEndpoint>()

    // Standard RFC 5100.9 / PWG IPP Marker Attributes (supported natively by Epson L6460 / EcoTank!)
    private val markerNamesType = NameType.Set("marker-names")
    private val markerLevelsType = IntType.Set("marker-levels")
    private val markerHighLevelsType = IntType.Set("marker-high-levels")
    private val markerColorsType = NameType.Set("marker-colors")
    private val markerColorsStrType = StringType.Set(Tag.nameWithoutLanguage, "marker-colors")

    suspend fun getPrinterAttributes(printer: PrinterProfileEntity): IppPrinterAttributesResult =
        withContext(Dispatchers.IO) {
            val candidates = buildSafeEndpointCandidates(printer)
            var lastError = "No IPP endpoint responded"

            for (endpoint in candidates) {
                // SAFETY CHECK: Never send HTTP/IPP to RAW datastream ports 9100..9109!
                if (endpoint.port in 9100..9109) continue

                val start = System.currentTimeMillis()
                try {
                    val response = queryAttributesOnce(endpoint, minimal = false)
                        ?: queryAttributesOnce(endpoint, minimal = true)
                    if (response != null) {
                        resolvedEndpointCache[printer.ipAddress] = endpoint
                        val ping = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                        val state = response.getValue(Tag.printerAttributes, Types.printerState)
                        val reasons = response.getValues(Tag.printerAttributes, Types.printerStateReasons)
                        val formats = response.getValues(Tag.printerAttributes, Types.documentFormatSupported)
                        val sides = response.getValues(Tag.printerAttributes, Types.sidesSupported)
                        val model = response.getString(Tag.printerAttributes, Types.printerMakeAndModel)
                        val name = response.getString(Tag.printerAttributes, Types.printerName)
                        val color = response.getValue(Tag.printerAttributes, Types.colorSupported) ?: true
                        val stripHeight = response.getValue(Tag.printerAttributes, Types.pclmStripHeightPreferred) ?: 64
                        val inkSupplies = parseIppInkSupplies(response)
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
                            inkSupplies = inkSupplies,
                            supportsColor = color,
                            supportsDuplex = sides.any { it.startsWith("two-sided", ignoreCase = true) },
                            pclmStripHeight = stripHeight.coerceIn(16, 256),
                            faultType = fault
                        )
                    }
                } catch (e: Exception) {
                    lastError = "${endpoint.httpUrl()}: ${e.message ?: e.javaClass.simpleName}"
                }
            }

            IppPrinterAttributesResult(
                reachable = false,
                faultType = FaultType.PRINTER_OFFLINE,
                errorDetail = lastError
            )
        }

    private fun queryAttributesOnce(endpoint: ResolvedIppEndpoint, minimal: Boolean): IppPacket? {
        val ippUri = endpoint.ippUri()
        val packet = if (minimal) {
            IppPacket.getPrinterAttributes(ippUri)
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
            endpoint = endpoint,
            payloadFile = jpegFile,
            mimeFormat = "image/jpeg",
            jobName = sanitizeAsciiJobName(jobName),
            options = options,
            onSpeedKbps = onSpeedKbps
        )
    }

    /**
     * Encodes bitmaps into PWG-Raster (`image/pwg-raster`) or PCLm (`application/PCLm`) into a
     * temporary file first so the IPP HTTP POST sends an EXACT `Content-Length` header
     * (mandatory for Epson EcoTank L6460 / Canon / Brother firmware!).
     */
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
        endpoint: ResolvedIppEndpoint,
        payloadFile: File,
        mimeFormat: String,
        jobName: String,
        options: PrintOptions,
        onSpeedKbps: (Int) -> Unit
    ): IppJobSubmitResult {
        // Attempt 1: Full job attributes (media, glossy media-col, quality, color, sides)
        val fullPacket = buildPrintJobPacket(
            ippUri = endpoint.ippUri(),
            jobName = jobName,
            mimeFormat = mimeFormat,
            options = options,
            minimalAttributes = false
        )
        val fullResponse = executeIppPacketWithExactLength(
            endpointUrl = endpoint.httpUrl(),
            packet = fullPacket,
            payloadFile = payloadFile,
            onSpeedKbps = onSpeedKbps
        )
        val fullResult = parseSubmitResponse(fullResponse)
        if (fullResult.success) return fullResult

        // Attempt 2: If printer rejected an optional attribute (e.g. media-col/glossy/borderless/sides),
        // retry immediately with minimal universal RFC 8011 attributes!
        if (fullResult.statusCode == 0x040B || fullResult.statusCode == 0x0400 || fullResult.statusCode == 0x040E) {
            val minimalPacket = buildPrintJobPacket(
                ippUri = endpoint.ippUri(),
                jobName = jobName,
                mimeFormat = mimeFormat,
                options = options,
                minimalAttributes = true
            )
            val retryResponse = executeIppPacketWithExactLength(
                endpointUrl = endpoint.httpUrl(),
                packet = minimalPacket,
                payloadFile = payloadFile,
                onSpeedKbps = onSpeedKbps
            )
            return parseSubmitResponse(retryResponse)
        }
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
                val response = executeIppPacketWithExactLength(endpoint.httpUrl(), packet, payloadFile = null)
                val state = response.getValue(Tag.jobAttributes, Types.jobState)
                val completed = response.getValue(Tag.jobAttributes, Types.jobImpressionsCompleted) ?: 0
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
                val response = executeIppPacketWithExactLength(endpoint.httpUrl(), packet, payloadFile = null)
                response.code in 0x0000..0x00FF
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
        // Epson EcoTank L6460 / L-series & Mopria / AirPrint common endpoints:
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
            return builder.putJobAttributes(
                Types.copies.of(1),
                Types.printColorMode.of(options.colorMode.ippValue)
            ).build()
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

    private fun parseSubmitResponse(response: IppPacket): IppJobSubmitResult {
        val ok = response.code in 0x0000..0x00FF
        val jobId = response.getValue(Tag.jobAttributes, Types.jobId) ?: -1
        val msg = response.getString(Tag.operationAttributes, Types.statusMessage)
            ?: response.status.name
        val fault = if (ok) FaultType.NONE else PrintRecoveryStateMachine.classifyIppStatus(response.code)
        return IppJobSubmitResult(
            success = ok,
            ippJobId = jobId,
            statusCode = response.code,
            statusMessage = msg,
            faultType = fault
        )
    }

    /**
     * Executes an IPP POST with an EXACT `Content-Length` header (NO Transfer-Encoding: chunked!)
     * and HTTP/1.1 protocol — critical for Epson EcoTank, Canon PIXMA, HP, and Brother printers.
     */
    private fun executeIppPacketWithExactLength(
        endpointUrl: String,
        packet: IppPacket,
        payloadFile: File?,
        onSpeedKbps: (Int) -> Unit = {}
    ): IppPacket {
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
            val stream = response.body?.byteStream()
                ?: throw IOException("Empty IPP response body")
            return IppInputStream(stream).readPacket()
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
