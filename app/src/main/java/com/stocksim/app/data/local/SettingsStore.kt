package com.stocksim.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.stocksim.app.core.model.AppSettings
import com.stocksim.app.core.model.FeeConfig
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.PriceColorMode
import com.stocksim.app.core.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.math.BigDecimal

private const val STORE_NAME = "stocksim_settings"

private val Context.settingsDataStore by preferencesDataStore(name = STORE_NAME)

/**
 * DataStore 持久化 [AppSettings]。金额存 minorUnits（Long），费率存 toPlainString（BigDecimal），
 * 枚举存 name —— 读取时任何损坏都回落到 [AppSettings] 的默认值，不会崩。
 */
class SettingsStore(context: Context) {

    private val appContext = context.applicationContext

    fun observe(): Flow<AppSettings> =
        appContext.settingsDataStore.data.map { prefs -> prefs.toAppSettings() }

    suspend fun current(): AppSettings = observe().first()

    suspend fun write(settings: AppSettings) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[Keys.INITIAL_CASH_CNY] = settings.initialCashCny.minorUnits
            prefs[Keys.INITIAL_CASH_USD] = settings.initialCashUsd.minorUnits
            prefs[Keys.PRICE_COLOR_MODE] = settings.priceColorMode.name
            prefs[Keys.THEME_MODE] = settings.themeMode.name
            prefs[Keys.REFRESH_INTERVAL] = settings.refreshIntervalSeconds
            prefs[Keys.AUTO_REFRESH] = settings.autoRefreshEnabled
            prefs[Keys.ASHARE_PRICE_LIMIT] = settings.asharePriceLimitEnabled
            prefs[Keys.ASHARE_LOT_SIZE] = settings.ashareLotSize
            prefs[Keys.HK_LOT_SIZE] = settings.hkDefaultLotSize
            val fees = settings.fees
            prefs[Keys.AHARE_COMMISSION_RATE] = fees.ashareCommissionRate.toPlainString()
            prefs[Keys.AHARE_MIN_COMMISSION] = fees.ashareMinCommission.minorUnits
            prefs[Keys.STAMP_DUTY_RATE] = fees.stampDutyRate.toPlainString()
            prefs[Keys.TRANSFER_FEE_RATE] = fees.transferFeeRate.toPlainString()
            prefs[Keys.US_COMMISSION_RATE] = fees.usCommissionRate.toPlainString()
            prefs[Keys.US_MIN_COMMISSION] = fees.usMinCommission.minorUnits
            prefs[Keys.HK_COMMISSION_RATE] = fees.hkCommissionRate.toPlainString()
            prefs[Keys.HK_MIN_COMMISSION] = fees.hkMinCommission.minorUnits
            prefs[Keys.HK_STAMP_DUTY_RATE] = fees.hkStampDutyRate.toPlainString()
        }
    }

    private object Keys {
        val INITIAL_CASH_CNY = longPreferencesKey("initial_cash_cny_minor")
        val INITIAL_CASH_USD = longPreferencesKey("initial_cash_usd_minor")
        val PRICE_COLOR_MODE = stringPreferencesKey("price_color_mode")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val REFRESH_INTERVAL = intPreferencesKey("refresh_interval_seconds")
        val AUTO_REFRESH = booleanPreferencesKey("auto_refresh_enabled")
        val ASHARE_PRICE_LIMIT = booleanPreferencesKey("ashare_price_limit_enabled")
        val ASHARE_LOT_SIZE = intPreferencesKey("ashare_lot_size")
        val HK_LOT_SIZE = intPreferencesKey("hk_lot_size")
        val AHARE_COMMISSION_RATE = stringPreferencesKey("fee_ashare_commission_rate")
        val AHARE_MIN_COMMISSION = longPreferencesKey("fee_ashare_min_commission_minor")
        val STAMP_DUTY_RATE = stringPreferencesKey("fee_stamp_duty_rate")
        val TRANSFER_FEE_RATE = stringPreferencesKey("fee_transfer_fee_rate")
        val US_COMMISSION_RATE = stringPreferencesKey("fee_us_commission_rate")
        val US_MIN_COMMISSION = longPreferencesKey("fee_us_min_commission_minor")
        val HK_COMMISSION_RATE = stringPreferencesKey("fee_hk_commission_rate")
        val HK_MIN_COMMISSION = longPreferencesKey("fee_hk_min_commission_minor")
        val HK_STAMP_DUTY_RATE = stringPreferencesKey("fee_hk_stamp_duty_rate")
    }

    private fun Preferences.toAppSettings(): AppSettings {
        val defaults = AppSettings()
        val defaultFees = defaults.fees
        return AppSettings(
            initialCashCny = Money(this[Keys.INITIAL_CASH_CNY] ?: defaults.initialCashCny.minorUnits),
            initialCashUsd = Money(this[Keys.INITIAL_CASH_USD] ?: defaults.initialCashUsd.minorUnits),
            themeMode = this[Keys.THEME_MODE]
                ?.let { raw -> runCatching { ThemeMode.valueOf(raw) }.getOrNull() }
                ?: defaults.themeMode,
            priceColorMode = this[Keys.PRICE_COLOR_MODE]
                ?.let { raw -> runCatching { PriceColorMode.valueOf(raw) }.getOrNull() }
                ?: defaults.priceColorMode,
            refreshIntervalSeconds = this[Keys.REFRESH_INTERVAL] ?: defaults.refreshIntervalSeconds,
            autoRefreshEnabled = this[Keys.AUTO_REFRESH] ?: defaults.autoRefreshEnabled,
            asharePriceLimitEnabled = this[Keys.ASHARE_PRICE_LIMIT]
                ?: defaults.asharePriceLimitEnabled,
            ashareLotSize = this[Keys.ASHARE_LOT_SIZE] ?: defaults.ashareLotSize,
            hkDefaultLotSize = this[Keys.HK_LOT_SIZE] ?: defaults.hkDefaultLotSize,
            fees = FeeConfig(
                ashareCommissionRate = this[Keys.AHARE_COMMISSION_RATE]
                    ?.toDecimalOrNull() ?: defaultFees.ashareCommissionRate,
                ashareMinCommission = Money(
                    this[Keys.AHARE_MIN_COMMISSION] ?: defaultFees.ashareMinCommission.minorUnits
                ),
                stampDutyRate = this[Keys.STAMP_DUTY_RATE]
                    ?.toDecimalOrNull() ?: defaultFees.stampDutyRate,
                transferFeeRate = this[Keys.TRANSFER_FEE_RATE]
                    ?.toDecimalOrNull() ?: defaultFees.transferFeeRate,
                usCommissionRate = this[Keys.US_COMMISSION_RATE]
                    ?.toDecimalOrNull() ?: defaultFees.usCommissionRate,
                usMinCommission = Money(
                    this[Keys.US_MIN_COMMISSION] ?: defaultFees.usMinCommission.minorUnits
                ),
                hkCommissionRate = this[Keys.HK_COMMISSION_RATE]
                    ?.toDecimalOrNull() ?: defaultFees.hkCommissionRate,
                hkMinCommission = Money(
                    this[Keys.HK_MIN_COMMISSION] ?: defaultFees.hkMinCommission.minorUnits
                ),
                hkStampDutyRate = this[Keys.HK_STAMP_DUTY_RATE]
                    ?.toDecimalOrNull() ?: defaultFees.hkStampDutyRate
            )
        )
    }

    private fun String.toDecimalOrNull(): BigDecimal? =
        toBigDecimalOrNull()?.takeIf { it.signum() >= 0 }
}
