package com.stocksim.app.core.model

import java.math.BigDecimal

/**
 * 一份汇率快照：都以 1 单位外币可兑换多少人民币表示，便于直接折算市值。
 *
 * [cny] 里缺某个币种（或数值非法）时，该币种敞口不做 1:1 折算，总资产渲染 "—"。
 */
data class FxRates(
    val cny: Map<Currency, BigDecimal>,
    val providerId: String,
    val fetchedAt: Long
) {
    fun rateFor(currency: Currency): BigDecimal? = when (currency) {
        Currency.CNY -> BigDecimal.ONE
        else -> cny[currency]?.takeIf { it.signum() > 0 }
    }

    val usdCny: BigDecimal? get() = rateFor(Currency.USD)
    val audCny: BigDecimal? get() = rateFor(Currency.AUD)
    val jpyCny: BigDecimal? get() = rateFor(Currency.JPY)
    val gbpCny: BigDecimal? get() = rateFor(Currency.GBP)
    val eurCny: BigDecimal? get() = rateFor(Currency.EUR)
    val chfCny: BigDecimal? get() = rateFor(Currency.CHF)
    val hkdCny: BigDecimal? get() = rateFor(Currency.HKD)

    fun rateText(currency: Currency): String {
        val rate = rateFor(currency) ?: return "—"
        return "1 ${currency.code} = ${rate.stripTrailingZeros().toPlainString()} CNY"
    }

    companion object {
        /** 可兑换的外币（顺序即 UI 展示顺序）。 */
        val FX_CURRENCIES: List<Currency> = listOf(
            Currency.USD, Currency.EUR, Currency.JPY, Currency.GBP,
            Currency.HKD, Currency.CHF, Currency.AUD
        )
    }
}

/** 一笔模拟外汇兑换：T+0、无杠杆、无手续费。 */
data class FxTrade(
    val id: Long,
    val at: Long,
    val currency: Currency,
    val buy: Boolean,
    val foreignAmount: Money,
    val cnyAmount: Money,
    val rate: BigDecimal
)
