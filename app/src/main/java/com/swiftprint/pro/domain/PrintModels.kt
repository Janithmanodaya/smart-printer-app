package com.swiftprint.pro.domain

enum class ColorMode(val label: String, val ippValue: String) {
    COLOR("Color", "color"),
    BLACK_AND_WHITE("Black & White", "monochrome");

    companion object {
        fun fromName(name: String): ColorMode =
            entries.firstOrNull { it.name == name } ?: COLOR
    }
}

enum class DuplexMode(val label: String, val shortLabel: String, val ippValue: String) {
    SINGLE_SIDED("Single-Sided", "1-Sided", "one-sided"),
    AUTO_LONG_EDGE("Auto 2-Sided (Long Edge)", "2-Sided Long", "two-sided-long-edge"),
    AUTO_SHORT_EDGE("Auto 2-Sided (Short Edge)", "2-Sided Short", "two-sided-short-edge"),
    SMART_MANUAL("Smart Manual 2-Sided", "Manual Duplex", "one-sided");

    companion object {
        fun fromName(name: String): DuplexMode =
            entries.firstOrNull { it.name == name } ?: SINGLE_SIDED
    }
}

enum class PaperSize(
    val label: String,
    val widthPt: Int,
    val heightPt: Int,
    val ippMediaKeyword: String
) {
    A4("A4", 595, 842, "iso_a4_210x297mm"),
    LETTER("Letter", 612, 792, "na_letter_8.5x11in"),
    LEGAL("Legal", 612, 1008, "na_legal_8.5x14in"),
    A5("A5", 420, 595, "iso_a5_148x210mm"),
    PHOTO_4X6("4x6 Photo", 288, 432, "na_index-4x6_4x6in");

    companion object {
        fun fromName(name: String): PaperSize =
            entries.firstOrNull { it.name == name } ?: A4
    }
}

enum class PrintQualityMode(val label: String, val ippQualityCode: Int) {
    DRAFT("Draft (Fast)", 3),
    NORMAL("Normal", 4),
    HIGH("High", 5);

    companion object {
        fun fromName(name: String): PrintQualityMode =
            entries.firstOrNull { it.name == name } ?: NORMAL
    }
}

enum class CompressionProfile(
    val label: String,
    val dpi: Int,
    val jpegQuality: Int
) {
    AUTO_COMPRESS("Auto Compress", 180, 75),
    TURBO_150("Turbo 150 DPI", 150, 65),
    BALANCED_200("Balanced 200 DPI", 200, 78),
    HIGH_300("High 300 DPI", 300, 90),
    ORIGINAL("Original", 300, 100);

    companion object {
        fun fromName(name: String): CompressionProfile =
            entries.firstOrNull { it.name == name } ?: AUTO_COMPRESS
    }
}

enum class NupLayout(val label: String, val pagesPerSheet: Int) {
    ONE_UP("1-up", 1),
    TWO_UP("2-in-1", 2),
    FOUR_UP("4-in-1", 4);

    companion object {
        fun fromName(name: String): NupLayout =
            entries.firstOrNull { it.name == name } ?: ONE_UP
    }
}

enum class PageRangeMode(val label: String) {
    ALL("All Pages"),
    ODD_ONLY("Odd Only"),
    EVEN_ONLY("Even Only"),
    CUSTOM("Custom");

    companion object {
        fun fromName(name: String): PageRangeMode =
            entries.firstOrNull { it.name == name } ?: ALL
    }
}

enum class PrintProtocol(val label: String) {
    AUTO_NEGOTIATE("Auto (IPP / Raster)"),
    IPP_NATIVE("IPP Direct"),
    RAW_9100("High-Speed RAW 9100"),
    SYSTEM_FALLBACK("Android System Print");

    companion object {
        fun fromName(name: String): PrintProtocol =
            entries.firstOrNull { it.name == name } ?: AUTO_NEGOTIATE
    }
}

enum class WatermarkType(val label: String, val stampText: String?) {
    NONE("None", null),
    CONFIDENTIAL("CONFIDENTIAL", "CONFIDENTIAL"),
    COPY("COPY", "COPY"),
    PAID("PAID", "PAID"),
    FOOTER_STAMP("Date + Page X/Y", null);

    companion object {
        fun fromName(name: String): WatermarkType =
            entries.firstOrNull { it.name == name } ?: NONE
    }
}

enum class MediaType(val label: String, val ippMediaType: String, val isPhotoMedia: Boolean) {
    PLAIN_PAPER("Plain Paper", "stationery", false),
    PHOTO_GLOSSY("Photo Glossy", "photographic-glossy", true),
    PHOTO_SEMI_GLOSS("Semi-Gloss / Satin", "photographic-semi-gloss", true),
    PHOTO_MATTE("Photo Matte", "photographic-matte", true),
    HEAVYWEIGHT_CARD("Cardstock / Heavy", "stationery-heavyweight", false);

    companion object {
        fun fromName(name: String): MediaType =
            entries.firstOrNull { it.name == name } ?: PLAIN_PAPER
    }
}

enum class ImageFitMode(val label: String) {
    FIT_WITH_MARGINS("Fit Page"),
    BORDERLESS_FILL("Borderless Fill"),
    TRUE_PHOTO_4X6("4x6 Photo"),
    PASSPORT_GRID("Passport 6-up");

    companion object {
        fun fromName(name: String): ImageFitMode =
            entries.firstOrNull { it.name == name } ?: FIT_WITH_MARGINS
    }
}

enum class JobStatus(val label: String) {
    QUEUED("Queued"),
    OPTIMIZING("Optimizing"),
    CONNECTING("Connecting"),
    PRINTING("Printing"),
    RECONNECTING("Reconnecting"),
    PAUSED_ERROR("Paused — Fault"),
    PAUSED_MANUAL_DUPLEX("Flip Paper Stack"),
    PAUSED_USER("Paused"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled");

    val isActive: Boolean
        get() = this == OPTIMIZING || this == CONNECTING || this == PRINTING || this == RECONNECTING

    val isPendingOrRunning: Boolean
        get() = this == QUEUED || isActive || this == PAUSED_ERROR || this == PAUSED_MANUAL_DUPLEX || this == PAUSED_USER

    companion object {
        fun fromName(name: String): JobStatus =
            entries.firstOrNull { it.name == name } ?: QUEUED
    }
}

enum class FaultType(val title: String, val recoveryHint: String) {
    NONE("", ""),
    PAPER_EMPTY(
        "Paper Tray Empty",
        "Load paper into the tray. SwiftPrint will detect paper ready or tap Resume below."
    ),
    PAPER_JAM(
        "Paper Jam Detected",
        "Open the printer cover, gently remove jammed paper, close the cover, then choose Reprint Page or Resume."
    ),
    COVER_OPEN(
        "Printer Cover Open",
        "Firmly close the printer scanner/ink cover and tap Resume to continue."
    ),
    INK_EMPTY(
        "Ink / Toner Depleted",
        "Refill the empty EcoTank / replace cartridge, then tap Resume to continue without losing your page."
    ),
    WIFI_DROPPED(
        "Wi-Fi Connection Interrupted",
        "Reconnecting automatically with smart backoff. Already-printed pages will NOT be reprinted."
    ),
    PRINTER_OFFLINE(
        "Printer Unreachable",
        "Check printer power and Wi-Fi connection, or failover queued jobs to your backup printer."
    ),
    PRINTER_BUSY(
        "Printer Busy",
        "Waiting for another print job to clear on the printer."
    ),
    UNKNOWN(
        "Printer Attention Required",
        "Check the printer panel for alerts, then tap Resume from exact checkpoint."
    );

    companion object {
        fun fromName(name: String): FaultType =
            entries.firstOrNull { it.name == name } ?: NONE
    }
}

data class PrintOptions(
    val colorMode: ColorMode = ColorMode.BLACK_AND_WHITE,
    val duplexMode: DuplexMode = DuplexMode.SINGLE_SIDED,
    val paperSize: PaperSize = PaperSize.A4,
    val mediaType: MediaType = MediaType.PLAIN_PAPER,
    val imageFitMode: ImageFitMode = ImageFitMode.FIT_WITH_MARGINS,
    val photoVividBoost: Boolean = false,
    val quality: PrintQualityMode = PrintQualityMode.NORMAL,
    val compression: CompressionProfile = CompressionProfile.AUTO_COMPRESS,
    val nupLayout: NupLayout = NupLayout.ONE_UP,
    val copies: Int = 1,
    val collate: Boolean = true,
    val pageRangeMode: PageRangeMode = PageRangeMode.ALL,
    val customPageRange: String = "",
    val watermark: WatermarkType = WatermarkType.NONE
)

data class InkSupply(
    val name: String,
    val colorHex: Long,
    val levelPercent: Int,
    val isLow: Boolean = levelPercent in 0..15
)

data class PrinterLiveStatus(
    val printerId: Long = -1L,
    val isOnline: Boolean = false,
    val pingMs: Long = -1L,
    val stateLabel: String = "Offline",
    val stateReasons: List<String> = emptyList(),
    val inkLevels: List<InkSupply> = emptyList(),
    val totalHardwarePages: Int? = null,
    val faultType: FaultType = FaultType.NONE,
    val lastCheckedAt: Long = 0L
)

data class DiscoveredPrinter(
    val name: String,
    val hostAddress: String,
    val port: Int,
    val serviceType: String,
    val ippPath: String = "/ipp/print",
    val protocol: PrintProtocol = PrintProtocol.AUTO_NEGOTIATE
)

data class DashboardMetrics(
    val todayPages: Int = 0,
    val monthPages: Int = 0,
    val monthColorPages: Int = 0,
    val monthBwPages: Int = 0,
    val queueDepth: Int = 0,
    val faultsRecovered: Int = 0,
    val todayCost: Double = 0.0,
    val todayRevenue: Double = 0.0,
    val monthCost: Double = 0.0,
    val monthRevenue: Double = 0.0,
    val currencySymbol: String = "LKR"
)
