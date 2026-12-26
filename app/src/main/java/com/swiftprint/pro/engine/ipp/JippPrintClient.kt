package com.swiftprint.pro.engine.ipp

import android.graphics.Bitmap
import com.hp.jipp.encoding.IppInputStream
import com.hp.jipp.encoding.IppOutputStream
import com.hp.jipp.encoding.IppPacket
import com.hp.jipp.encoding.KeywordOrName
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
import com.swiftprint.pro.domain.PrintOptions
import com.swiftprint.pro.domain.PrintQualityMode
import com.swiftprint.pro.engine.recovery.PrintRecoveryStateMachine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

data class IppPrinterAttributesResult(
    val reachable: Boolean,
    val pingMs: Long = -1L,
    val makeAndModel: String? = null,
    val printerName: String? = null,
    val printerState: PrinterState? = null,
    val stateReasons: List<String> = emptyList(),
    val supportedFormats: List<String> = emptyList(),
    val supportsColor: Boolean = true,
    val supportsDuplex: Boolean = false,
    val pclmStripHeight: Int = 64,
    val faultType: FaultType = FaultType.NONE
) {
    val supportsPdf: Boolean
        get() = supportedFormats.any { it.equals("application/pdf", ignoreCase = true) }

    val supportsPclm: Boolean
        get() = supportedFormats.any { it.equals("application/PCLm", ignoreCase = true) }

    val supportsPwgRaster: Boolean
        get() = supportedFormats.any { it.equals("image/pwg-raster", ignoreCase = true) }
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

class JippPrintClient {

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val ippMediaType = "application/ipp".toMediaType()

    suspend fun getPrinterAttributes(printer: PrinterProfileEntity): IppPrinterAttributesResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            try {
                val ippUri = URI.create(printer.ippUriString())
                val requestPacket = IppPacket.getPrinterAttributes(
                    ippUri,
                    Types.printerMakeAndModel,
                    Types.printerName,
                    Types.printerState,
                    Types.printerStateReasons,
                    Types.documentFormatSupported,
                    Types.colorSupported,
                    Types.sidesSupported,
                    Types.pclmStripHeightPreferred
                )
                    .putOperationAttributes(Types.requestingUserName.of("SwiftPrintPro"))
                    .build()

                val response = executeIppPacket(printer.ippEndpointUrl(), requestPacket, payloadWriter = null)
                val ping = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                val state = response.getValue(Tag.printerAttributes, Types.printerState)
                val reasons = response.getValues(Tag.printerAttributes, Types.printerStateReasons)
                val formats = response.getValues(Tag.printerAttributes, Types.documentFormatSupported)
                val sides = response.getValues(Tag.printerAttributes, Types.sidesSupported)
                val model = response.getString(Tag.printerAttributes, Types.printerMakeAndModel)
                val name = response.getString(Tag.printerAttributes, Types.printerName)
                val color = response.getValue(Tag.printerAttributes, Types.colorSupported) ?: true
                val stripHeight = response.getValue(Tag.printerAttributes, Types.pclmStripHeightPreferred) ?: 64
                val fault = PrintRecoveryStateMachine.classifyIppReasons(reasons, state)

                IppPrinterAttributesResult(
                    reachable = true,
                    pingMs = ping,
                    makeAndModel = model,
                    printerName = name,
                    printerState = state,
                    stateReasons = reasons,
                    supportedFormats = formats,
                    supportsColor = color,
                    supportsDuplex = sides.any { it.startsWith("two-sided", ignoreCase = true) },
                    pclmStripHeight = stripHeight.coerceIn(16, 256),
                    faultType = fault
                )
            } catch (_: Exception) {
                IppPrinterAttributesResult(reachable = false, faultType = FaultType.PRINTER_OFFLINE)
            }
        }

    suspend fun printPdfFile(
        printer: PrinterProfileEntity,
        pdfFile: File,
        jobName: String,
        options: PrintOptions,
        onSpeedKbps: (Int) -> Unit = {}
    ): IppJobSubmitResult = withContext(Dispatchers.IO) {
        val ippUri = URI.create(printer.ippUriString())
        val packet = buildPrintJobPacket(
            ippUri = ippUri,
            jobName = jobName,
            mimeFormat = "application/pdf",
            options = options
        )
        val response = executeIppPacket(
            endpointUrl = printer.ippEndpointUrl(),
            packet = packet,
            payloadWriter = { sink ->
                var totalSent = 0L
                val startTime = System.currentTimeMillis()
                FileInputStream(pdfFile).use { fis ->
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
        )
        parseSubmitResponse(response)
    }

    /**
     * Streams a list of pre-rendered page bitmaps using JIPP-PDL (`PclmWriter` or `PwgWriter`),
     * avoiding printer-side PDF CPU choke on EcoTank / inkjet printers!
     */
    suspend fun printRasterBitmaps(
        printer: PrinterProfileEntity,
        bitmaps: List<Bitmap>,
        dpi: Int,
        usePclm: Boolean,
        stripHeight: Int,
        jobName: String,
        options: PrintOptions,
        onSpeedKbps: (Int) -> Unit = {}
    ): IppJobSubmitResult = withContext(Dispatchers.IO) {
        val ippUri = URI.create(printer.ippUriString())
        val mime = if (usePclm) "application/PCLm" else "image/pwg-raster"
        val packet = buildPrintJobPacket(
            ippUri = ippUri,
            jobName = jobName,
            mimeFormat = mime,
            options = options
        )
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

        val response = executeIppPacket(
            endpointUrl = printer.ippEndpointUrl(),
            packet = packet,
            payloadWriter = { sink ->
                val startTime = System.currentTimeMillis()
                val countingOut = CountingOutputStream(sink.outputStream()) { bytesWritten ->
                    val elapsedMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                    onSpeedKbps(((bytesWritten * 1000L) / (elapsedMs * 1024L)).toInt())
                }
                if (usePclm) {
                    val pclmSettings = PclmSettings(
                        output = outputSettings,
                        stripHeight = stripHeight.coerceIn(16, 256),
                        backSide = PclmRasterBackSide.normal
                    )
                    val writer = PclmWriter(countingOut, pclmSettings)
                    writer.write(renderableDoc)
                    writer.flush()
                } else {
                    val pwgSettings = PwgSettings(
                        output = outputSettings,
                        sheetBack = PwgRasterDocumentSheetBack.normal
                    )
                    val writer = PwgWriter(countingOut, pwgSettings)
                    writer.write(renderableDoc)
                    writer.flush()
                }
            }
        )
        parseSubmitResponse(response)
    }

    suspend fun getJobAttributes(printer: PrinterProfileEntity, ippJobId: Int): IppJobProgressResult =
        withContext(Dispatchers.IO) {
            if (ippJobId <= 0) return@withContext IppJobProgressResult(reachable = false)
            try {
                val ippUri = URI.create(printer.ippUriString())
                val packet = IppPacket.getJobAttributes(
                    ippUri,
                    ippJobId,
                    Types.jobState,
                    Types.jobImpressionsCompleted
                )
                    .putOperationAttributes(Types.requestingUserName.of("SwiftPrintPro"))
                    .build()
                val response = executeIppPacket(printer.ippEndpointUrl(), packet, payloadWriter = null)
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
                val ippUri = URI.create(printer.ippUriString())
                val packet = IppPacket.cancelJob(ippUri, ippJobId)
                    .putOperationAttributes(Types.requestingUserName.of("SwiftPrintPro"))
                    .build()
                val response = executeIppPacket(printer.ippEndpointUrl(), packet, payloadWriter = null)
                response.code in 0x0000..0x00FF
            } catch (_: Exception) {
                false
            }
        }

    private fun buildPrintJobPacket(
        ippUri: URI,
        jobName: String,
        mimeFormat: String,
        options: PrintOptions
    ): IppPacket {
        val quality = when (options.quality) {
            PrintQualityMode.DRAFT -> PrintQuality.draft
            PrintQualityMode.NORMAL -> PrintQuality.normal
            PrintQualityMode.HIGH -> PrintQuality.high
        }
        val isBorderless = options.imageFitMode == ImageFitMode.BORDERLESS_FILL
        val mediaCol = MediaCol(
            mediaSizeName = KeywordOrName(options.paperSize.ippMediaKeyword),
            mediaType = KeywordOrName(options.mediaType.ippMediaType),
            mediaTopMargin = if (isBorderless) 0 else null,
            mediaBottomMargin = if (isBorderless) 0 else null,
            mediaLeftMargin = if (isBorderless) 0 else null,
            mediaRightMargin = if (isBorderless) 0 else null
        )
        return IppPacket.printJob(ippUri)
            .putOperationAttributes(
                Types.requestingUserName.of("SwiftPrintPro"),
                Types.jobName.of(jobName.take(80)),
                Types.documentFormat.of(mimeFormat)
            )
            .putJobAttributes(
                Types.copies.of(1),
                Types.sides.of(options.duplexMode.ippValue),
                Types.printColorMode.of(options.colorMode.ippValue),
                Types.printQuality.of(quality),
                Types.media.of(options.paperSize.ippMediaKeyword),
                Types.mediaCol.of(mediaCol)
            )
            .build()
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

    private fun executeIppPacket(
        endpointUrl: String,
        packet: IppPacket,
        payloadWriter: ((BufferedSink) -> Unit)?
    ): IppPacket {
        val headerBytes = ByteArrayOutputStream().apply {
            IppOutputStream(this).write(packet)
        }.toByteArray()

        val body = object : RequestBody() {
            override fun contentType() = ippMediaType
            override fun writeTo(sink: BufferedSink) {
                sink.write(headerBytes)
                payloadWriter?.invoke(sink)
                sink.flush()
            }
        }

        val request = Request.Builder()
            .url(endpointUrl)
            .post(body)
            .header("Content-Type", "application/ipp")
            .header("Accept", "application/ipp")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("IPP HTTP error ${response.code}: ${response.message}")
            }
            val stream = response.body?.byteStream()
                ?: throw IOException("Empty IPP response body")
            return IppInputStream(stream).readPacket()
        }
    }

    private class CountingOutputStream(
        private val delegate: java.io.OutputStream,
        private val onBytesWritten: (Long) -> Unit
    ) : java.io.OutputStream() {
        private var total = 0L
        private var lastCallbackBytes = 0L

        override fun write(b: Int) {
            delegate.write(b)
            total += 1
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            total += len
            if (total - lastCallbackBytes >= 32 * 1024) {
                lastCallbackBytes = total
                onBytesWritten(total)
            }
        }

        override fun flush() {
            delegate.flush()
            onBytesWritten(total)
        }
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
