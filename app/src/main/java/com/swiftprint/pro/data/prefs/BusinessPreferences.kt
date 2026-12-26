package com.swiftprint.pro.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.swiftprint.pro.domain.ColorMode
import com.swiftprint.pro.domain.CompressionProfile
import com.swiftprint.pro.domain.DuplexMode
import com.swiftprint.pro.domain.ImageFitMode
import com.swiftprint.pro.domain.MediaType
import com.swiftprint.pro.domain.NupLayout
import com.swiftprint.pro.domain.PageRangeMode
import com.swiftprint.pro.domain.PaperSize
import com.swiftprint.pro.domain.PrintOptions
import com.swiftprint.pro.domain.PrintQualityMode
import com.swiftprint.pro.domain.WatermarkType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "swiftprint_business_prefs")

data class LastUsedPrintState(
    val options: PrintOptions = PrintOptions(),
    val presetId: Long? = null,
    val presetName: String = "Last Used"
)

data class BusinessSettings(
    val bwCostPerPage: Double = 5.0,
    val colorCostPerPage: Double = 15.0,
    val bwSellPricePerPage: Double = 15.0,
    val colorSellPricePerPage: Double = 40.0,
    val currencySymbol: String = "LKR",
    val autoCompressThresholdMb: Float = 2.0f,
    val autoResumeAfterPaperLoaded: Boolean = false,
    val autoFailoverEnabled: Boolean = true,
    val instantQueueOnPresetTap: Boolean = false,
    val maxReconnectRetries: Int = 5,
    val darkThemeMode: String = "SYSTEM",
    val queueGloballyPaused: Boolean = false
)

class BusinessPreferences(private val context: Context) {

    private object Keys {
        val BW_COST = doublePreferencesKey("bw_cost_per_page")
        val COLOR_COST = doublePreferencesKey("color_cost_per_page")
        val BW_PRICE = doublePreferencesKey("bw_sell_price_per_page")
        val COLOR_PRICE = doublePreferencesKey("color_sell_price_per_page")
        val CURRENCY = stringPreferencesKey("currency_symbol")
        val COMPRESS_THRESHOLD_MB = floatPreferencesKey("auto_compress_threshold_mb")
        val AUTO_RESUME_PAPER = booleanPreferencesKey("auto_resume_paper")
        val AUTO_FAILOVER = booleanPreferencesKey("auto_failover")
        val INSTANT_QUEUE = booleanPreferencesKey("instant_queue_on_preset")
        val MAX_RETRIES = intPreferencesKey("max_reconnect_retries")
        val DARK_THEME = stringPreferencesKey("dark_theme_mode")
        val QUEUE_PAUSED = booleanPreferencesKey("queue_globally_paused")

        // Last-Used Print Settings & Preset Persistence
        val LAST_PRESET_ID = longPreferencesKey("last_preset_id")
        val LAST_PRESET_NAME = stringPreferencesKey("last_preset_name")
        val LAST_COLOR_MODE = stringPreferencesKey("last_color_mode")
        val LAST_DUPLEX_MODE = stringPreferencesKey("last_duplex_mode")
        val LAST_PAPER_SIZE = stringPreferencesKey("last_paper_size")
        val LAST_MEDIA_TYPE = stringPreferencesKey("last_media_type")
        val LAST_IMAGE_FIT = stringPreferencesKey("last_image_fit")
        val LAST_VIVID_BOOST = booleanPreferencesKey("last_vivid_boost")
        val LAST_QUALITY = stringPreferencesKey("last_quality")
        val LAST_COMPRESSION = stringPreferencesKey("last_compression")
        val LAST_NUP = stringPreferencesKey("last_nup")
        val LAST_COPIES = intPreferencesKey("last_copies")
        val LAST_COLLATE = booleanPreferencesKey("last_collate")
        val LAST_PAGE_RANGE_MODE = stringPreferencesKey("last_page_range_mode")
        val LAST_CUSTOM_RANGE = stringPreferencesKey("last_custom_range")
        val LAST_WATERMARK = stringPreferencesKey("last_watermark")
    }

    val lastUsedPrintStateFlow: Flow<LastUsedPrintState> = context.dataStore.data.map { prefs ->
        val rawPresetId = prefs[Keys.LAST_PRESET_ID] ?: -1L
        LastUsedPrintState(
            options = PrintOptions(
                colorMode = prefs[Keys.LAST_COLOR_MODE]?.let { ColorMode.fromName(it) } ?: ColorMode.BLACK_AND_WHITE,
                duplexMode = prefs[Keys.LAST_DUPLEX_MODE]?.let { DuplexMode.fromName(it) } ?: DuplexMode.SINGLE_SIDED,
                paperSize = prefs[Keys.LAST_PAPER_SIZE]?.let { PaperSize.fromName(it) } ?: PaperSize.A4,
                mediaType = prefs[Keys.LAST_MEDIA_TYPE]?.let { MediaType.fromName(it) } ?: MediaType.PLAIN_PAPER,
                imageFitMode = prefs[Keys.LAST_IMAGE_FIT]?.let { ImageFitMode.fromName(it) } ?: ImageFitMode.FIT_WITH_MARGINS,
                photoVividBoost = prefs[Keys.LAST_VIVID_BOOST] ?: false,
                quality = prefs[Keys.LAST_QUALITY]?.let { PrintQualityMode.fromName(it) } ?: PrintQualityMode.NORMAL,
                compression = prefs[Keys.LAST_COMPRESSION]?.let { CompressionProfile.fromName(it) } ?: CompressionProfile.AUTO_COMPRESS,
                nupLayout = prefs[Keys.LAST_NUP]?.let { NupLayout.fromName(it) } ?: NupLayout.ONE_UP,
                copies = (prefs[Keys.LAST_COPIES] ?: 1).coerceIn(1, 99),
                collate = prefs[Keys.LAST_COLLATE] ?: true,
                pageRangeMode = prefs[Keys.LAST_PAGE_RANGE_MODE]?.let { PageRangeMode.fromName(it) } ?: PageRangeMode.ALL,
                customPageRange = prefs[Keys.LAST_CUSTOM_RANGE] ?: "",
                watermark = prefs[Keys.LAST_WATERMARK]?.let { WatermarkType.fromName(it) } ?: WatermarkType.NONE
            ),
            presetId = if (rawPresetId > 0L) rawPresetId else null,
            presetName = prefs[Keys.LAST_PRESET_NAME] ?: "Last Used"
        )
    }

    suspend fun saveLastUsedPrintState(
        options: PrintOptions,
        presetId: Long?,
        presetName: String
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_PRESET_ID] = presetId ?: -1L
            prefs[Keys.LAST_PRESET_NAME] = presetName.ifBlank { "Last Used" }
            prefs[Keys.LAST_COLOR_MODE] = options.colorMode.name
            prefs[Keys.LAST_DUPLEX_MODE] = options.duplexMode.name
            prefs[Keys.LAST_PAPER_SIZE] = options.paperSize.name
            prefs[Keys.LAST_MEDIA_TYPE] = options.mediaType.name
            prefs[Keys.LAST_IMAGE_FIT] = options.imageFitMode.name
            prefs[Keys.LAST_VIVID_BOOST] = options.photoVividBoost
            prefs[Keys.LAST_QUALITY] = options.quality.name
            prefs[Keys.LAST_COMPRESSION] = options.compression.name
            prefs[Keys.LAST_NUP] = options.nupLayout.name
            prefs[Keys.LAST_COPIES] = options.copies.coerceIn(1, 99)
            prefs[Keys.LAST_COLLATE] = options.collate
            prefs[Keys.LAST_PAGE_RANGE_MODE] = options.pageRangeMode.name
            prefs[Keys.LAST_CUSTOM_RANGE] = options.customPageRange
            prefs[Keys.LAST_WATERMARK] = options.watermark.name
        }
    }

    val settingsFlow: Flow<BusinessSettings> = context.dataStore.data.map { prefs ->
        BusinessSettings(
            bwCostPerPage = prefs[Keys.BW_COST] ?: 5.0,
            colorCostPerPage = prefs[Keys.COLOR_COST] ?: 15.0,
            bwSellPricePerPage = prefs[Keys.BW_PRICE] ?: 15.0,
            colorSellPricePerPage = prefs[Keys.COLOR_PRICE] ?: 40.0,
            currencySymbol = prefs[Keys.CURRENCY] ?: "LKR",
            autoCompressThresholdMb = prefs[Keys.COMPRESS_THRESHOLD_MB] ?: 2.0f,
            autoResumeAfterPaperLoaded = prefs[Keys.AUTO_RESUME_PAPER] ?: false,
            autoFailoverEnabled = prefs[Keys.AUTO_FAILOVER] ?: true,
            instantQueueOnPresetTap = prefs[Keys.INSTANT_QUEUE] ?: false,
            maxReconnectRetries = prefs[Keys.MAX_RETRIES] ?: 5,
            darkThemeMode = prefs[Keys.DARK_THEME] ?: "SYSTEM",
            queueGloballyPaused = prefs[Keys.QUEUE_PAUSED] ?: false
        )
    }

    suspend fun updatePricing(
        currencySymbol: String,
        bwCost: Double,
        colorCost: Double,
        bwSell: Double,
        colorSell: Double
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.CURRENCY] = currencySymbol.trim().ifEmpty { "LKR" }
            prefs[Keys.BW_COST] = bwCost.coerceAtLeast(0.0)
            prefs[Keys.COLOR_COST] = colorCost.coerceAtLeast(0.0)
            prefs[Keys.BW_PRICE] = bwSell.coerceAtLeast(0.0)
            prefs[Keys.COLOR_PRICE] = colorSell.coerceAtLeast(0.0)
        }
    }

    suspend fun updateAutomation(
        autoCompressThresholdMb: Float? = null,
        autoResumeAfterPaperLoaded: Boolean? = null,
        autoFailoverEnabled: Boolean? = null,
        instantQueueOnPresetTap: Boolean? = null,
        maxReconnectRetries: Int? = null,
        darkThemeMode: String? = null
    ) {
        context.dataStore.edit { prefs ->
            autoCompressThresholdMb?.let { prefs[Keys.COMPRESS_THRESHOLD_MB] = it.coerceIn(0.2f, 50f) }
            autoResumeAfterPaperLoaded?.let { prefs[Keys.AUTO_RESUME_PAPER] = it }
            autoFailoverEnabled?.let { prefs[Keys.AUTO_FAILOVER] = it }
            instantQueueOnPresetTap?.let { prefs[Keys.INSTANT_QUEUE] = it }
            maxReconnectRetries?.let { prefs[Keys.MAX_RETRIES] = it.coerceIn(1, 20) }
            darkThemeMode?.let { prefs[Keys.DARK_THEME] = it }
        }
    }

    suspend fun setQueueGloballyPaused(paused: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.QUEUE_PAUSED] = paused
        }
    }
}
