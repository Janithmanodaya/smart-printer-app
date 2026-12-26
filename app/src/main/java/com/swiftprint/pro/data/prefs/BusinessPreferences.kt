package com.swiftprint.pro.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "swiftprint_business_prefs")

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
