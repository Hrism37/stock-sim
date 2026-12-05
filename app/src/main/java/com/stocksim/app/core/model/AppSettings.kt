package com.stocksim.app.core.model

import java.math.BigDecimal

/**
 * Fee configuration. ⚠️ default rates are configurable placeholders that must be
 * checked against the exchange/broker schedule; they are read from
 * SettingsRepository and never hard-coded in business branches.
 */
data class FeeConfig(
    val ashareCommissionRate: BigDecimal = BigDecimal("0.00025"),
    val ashareMinCommission: Money = Money(500), // ¥5.00
    val stampDutyRate: BigDecimal = BigDecimal("0.0005"), // sell side only
    val transferFeeRate: BigDecimal = BigDecimal("0.00001"),
    val usCommissionRate: BigDecimal = BigDecimal("0"),
    val usMinCommission: Money = Money.ZERO,
    val hkCommissionRate: BigDecimal = BigDecimal("0.00025"),
    val hkMinCommission: Money = Money(5_000), // HK$50 placeholder
    val hkStampDutyRate: BigDecimal = BigDecimal("0.001"),
    /** 外汇每标准手固定佣金（点差已含在 ask/bid 里，默认 0）。 */
    val fxCommissionPerLot: Money = Money.ZERO
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val initialCashCny: Money = Money(10_000_000), // ¥100,000.00
    val initialCashUsd: Money = Money(1_000_000), // $10,000.00
    val priceColorMode: PriceColorMode = PriceColorMode.AUTO_BY_MARKET,
    val refreshIntervalSeconds: Int = 5,
    val autoRefreshEnabled: Boolean = true,
    val asharePriceLimitEnabled: Boolean = true,
    val ashareLotSize: Int = 100,
    val hkDefaultLotSize: Int = 100,
    val fees: FeeConfig = FeeConfig()
)
