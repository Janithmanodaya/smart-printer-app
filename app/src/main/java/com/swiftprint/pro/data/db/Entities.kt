package com.swiftprint.pro.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.swiftprint.pro.domain.ColorMode
import com.swiftprint.pro.domain.CompressionProfile
import com.swiftprint.pro.domain.DuplexMode
import com.swiftprint.pro.domain.FaultType
import com.swiftprint.pro.domain.ImageFitMode
import com.swiftprint.pro.domain.JobStatus
import com.swiftprint.pro.domain.MediaType
import com.swiftprint.pro.domain.NupLayout
import com.swiftprint.pro.domain.PageRangeMode
import com.swiftprint.pro.domain.PaperSize
import com.swiftprint.pro.domain.PrintOptions
import com.swiftprint.pro.domain.PrintProtocol
import com.swiftprint.pro.domain.PrintQualityMode
import com.swiftprint.pro.domain.WatermarkType

@Entity(tableName = "printer_profiles")
data class PrinterProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val model: String = "Network Printer",
    val ipAddress: String,
    val port: Int = 631,
    val ippPath: String = "/ipp/print",
    val protocol: String = PrintProtocol.AUTO_NEGOTIATE.name,
    val isDefault: Boolean = false,
    val isBackup: Boolean = false,
    val supportsColor: Boolean = true,
    val supportsDuplex: Boolean = false,
    val supportedFormatsCsv: String = "application/pdf,image/pwg-raster,application/PCLm",
    val createdAt: Long = System.currentTimeMillis()
) {
    fun protocolEnum(): PrintProtocol = PrintProtocol.fromName(protocol)

    fun ippEndpointUrl(): String {
        val cleanPath = if (ippPath.startsWith("/")) ippPath else "/$ippPath"
        val scheme = if (port == 443) "https" else "http"
        return "$scheme://$ipAddress:$port$cleanPath"
    }

    fun ippUriString(): String {
        val cleanPath = if (ippPath.startsWith("/")) ippPath else "/$ippPath"
        val scheme = if (port == 443) "ipps" else "ipp"
        return "$scheme://$ipAddress:$port$cleanPath"
    }
}

@Entity(tableName = "print_presets")
data class PresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val iconKey: String = "bolt",
    val colorMode: String = ColorMode.BLACK_AND_WHITE.name,
    val duplexMode: String = DuplexMode.SINGLE_SIDED.name,
    val paperSize: String = PaperSize.A4.name,
    val mediaType: String = MediaType.PLAIN_PAPER.name,
    val imageFitMode: String = ImageFitMode.FIT_WITH_MARGINS.name,
    val photoVividBoost: Boolean = false,
    val quality: String = PrintQualityMode.NORMAL.name,
    val compression: String = CompressionProfile.AUTO_COMPRESS.name,
    val nupLayout: String = NupLayout.ONE_UP.name,
    val copies: Int = 1,
    val collate: Boolean = true,
    val watermark: String = WatermarkType.NONE.name,
    val isBuiltIn: Boolean = false,
    val sortOrder: Int = 0
) {
    fun toPrintOptions(): PrintOptions = PrintOptions(
        colorMode = ColorMode.fromName(colorMode),
        duplexMode = DuplexMode.fromName(duplexMode),
        paperSize = PaperSize.fromName(paperSize),
        mediaType = MediaType.fromName(mediaType),
        imageFitMode = ImageFitMode.fromName(imageFitMode),
        photoVividBoost = photoVividBoost,
        quality = PrintQualityMode.fromName(quality),
        compression = CompressionProfile.fromName(compression),
        nupLayout = NupLayout.fromName(nupLayout),
        copies = copies.coerceIn(1, 99),
        collate = collate,
        watermark = WatermarkType.fromName(watermark)
    )
}

@Entity(tableName = "print_jobs")
data class PrintJobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val documentName: String,
    val sourceUri: String,
    val cachedFilePath: String,
    val sourceContentHash: String = "",
    val optimizedFilePath: String? = null,
    val mimeType: String = "application/pdf",
    val printerId: Long,
    val printerName: String,
    val presetName: String = "Custom",
    val status: String = JobStatus.QUEUED.name,
    val faultType: String = FaultType.NONE.name,
    val faultMessage: String = "",
    val totalPages: Int = 1,
    val selectedPagesCsv: String = "",
    val rotatedPagesCsv: String = "",
    val lastConfirmedPage: Int = 0,
    val currentPass: Int = 1,
    val totalPasses: Int = 1,
    val progressPercent: Int = 0,
    val transferSpeedKbps: Int = 0,
    val originalSizeBytes: Long = 0L,
    val optimizedSizeBytes: Long = 0L,
    val copies: Int = 1,
    val colorMode: String = ColorMode.BLACK_AND_WHITE.name,
    val duplexMode: String = DuplexMode.SINGLE_SIDED.name,
    val paperSize: String = PaperSize.A4.name,
    val mediaType: String = MediaType.PLAIN_PAPER.name,
    val imageFitMode: String = ImageFitMode.FIT_WITH_MARGINS.name,
    val photoVividBoost: Boolean = false,
    val quality: String = PrintQualityMode.NORMAL.name,
    val compression: String = CompressionProfile.AUTO_COMPRESS.name,
    val nupLayout: String = NupLayout.ONE_UP.name,
    val collate: Boolean = true,
    val watermark: String = WatermarkType.NONE.name,
    val pageRangeMode: String = PageRangeMode.ALL.name,
    val customPageRange: String = "",
    val ippJobId: Int = -1,
    val priorityOrder: Long = System.currentTimeMillis(),
    val retryCount: Int = 0,
    val faultsRecovered: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val startedAt: Long = 0L,
    val completedAt: Long = 0L
) {
    fun statusEnum(): JobStatus = JobStatus.fromName(status)
    fun faultEnum(): FaultType = FaultType.fromName(faultType)
    fun toPrintOptions(): PrintOptions = PrintOptions(
        colorMode = ColorMode.fromName(colorMode),
        duplexMode = DuplexMode.fromName(duplexMode),
        paperSize = PaperSize.fromName(paperSize),
        mediaType = MediaType.fromName(mediaType),
        imageFitMode = ImageFitMode.fromName(imageFitMode),
        photoVividBoost = photoVividBoost,
        quality = PrintQualityMode.fromName(quality),
        compression = CompressionProfile.fromName(compression),
        nupLayout = NupLayout.fromName(nupLayout),
        copies = copies.coerceIn(1, 99),
        collate = collate,
        pageRangeMode = PageRangeMode.fromName(pageRangeMode),
        customPageRange = customPageRange,
        watermark = WatermarkType.fromName(watermark)
    )
}

@Entity(tableName = "print_history")
data class PrintHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val jobId: Long,
    val documentName: String,
    val sourceUri: String,
    val cachedFilePath: String,
    val printerName: String,
    val presetName: String,
    val pagesPrinted: Int,
    val copies: Int,
    val isColor: Boolean,
    val status: String,
    val estimatedCost: Double,
    val estimatedRevenue: Double,
    val currencySymbol: String,
    val originalSizeBytes: Long,
    val optimizedSizeBytes: Long,
    val durationSeconds: Long,
    val faultsRecovered: Int,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * 5-Day Temporary Draft & Pre-Compressed Cache Vault.
 * Saves every PDF/image loaded into SwiftPrint (whether printed or not yet printed)
 * for 5 days along with its pre-compressed optimized PDF so repeat prints skip
 * redundant PDF rendering/compression completely!
 */
@Entity(tableName = "saved_drafts")
data class SavedDraftEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val documentName: String,
    val sourceUri: String,
    val cachedFilePath: String,
    val sourceContentHash: String,
    val optimizedFilePath: String? = null,
    val optimizationKey: String = "",
    val mimeType: String = "application/pdf",
    val isImageSource: Boolean = false,
    val pageCount: Int = 1,
    val originalSizeBytes: Long = 0L,
    val optimizedSizeBytes: Long = 0L,
    val wasPrinted: Boolean = false,
    val lastPrintedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val expiresAt: Long = System.currentTimeMillis() + FIVE_DAYS_MILLIS
) {
    fun remainingDays(nowMillis: Long = System.currentTimeMillis()): Int {
        val remMs = (expiresAt - nowMillis).coerceAtLeast(0L)
        return ((remMs + ONE_DAY_MILLIS - 1L) / ONE_DAY_MILLIS).toInt().coerceIn(0, 5)
    }

    companion object {
        const val ONE_DAY_MILLIS = 24L * 60L * 60L * 1000L
        const val FIVE_DAYS_MILLIS = 5L * ONE_DAY_MILLIS
    }
}

@Entity(tableName = "error_logs")
data class ErrorLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestamp: Long = System.currentTimeMillis(),
    val severity: String = "ERROR", // ERROR, WARN, INFO
    val category: String = "IPP",   // IPP, QUEUE, PDF, SNMP, NETWORK, SYSTEM
    val title: String,
    val details: String,
    val printerName: String = "",
    val documentName: String = ""
)
