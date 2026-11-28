package com.stocksim.app.core.model

import java.math.BigDecimal

/**
 * 外汇标的（固定 7 个法币对）。
 *
 * [priceScale] / [pipSize] 由货币对决定且集中在 [FxInstruments] 里写死：
 * - pair 含 JPY → priceScale = 3、1 pip = 0.01
 * - 其余法币对 → priceScale = 5、1 pip = 0.0001
 *
 * [contractSize] 为每标准手的基础货币单位数，可配置常量，只在这里维护一次。
 */
data class FxInstrument(
    val pair: String,
    val displayName: String,
    val base: Currency,
    val quote: Currency,
    val priceScale: Int,
    val pipSize: BigDecimal,
    val spreadPips: Int,
    val contractSize: Long = FxInstruments.DEFAULT_CONTRACT_SIZE,
    val tradable: Boolean = true
) {
    /** 1 pip 在 raw 定点下的增量。 */
    val pipRaw: Long get() = BigDecimal.ONE.movePointRight(priceScale).multiply(pipSize)
        .setScale(0, java.math.RoundingMode.HALF_UP).toLong()

    val lotLabel: String get() = displayName
}

object FxInstruments {

    const val DEFAULT_CONTRACT_SIZE: Long = 100_000L

    private fun instrument(
        pair: String,
        displayName: String,
        base: Currency,
        quote: Currency,
        priceScale: Int,
        spreadPips: Int
    ): FxInstrument {
        val pipSize = if (priceScale == 3) BigDecimal("0.01") else BigDecimal("0.0001")
        return FxInstrument(
            pair = pair,
            displayName = displayName,
            base = base,
            quote = quote,
            priceScale = priceScale,
            pipSize = pipSize,
            spreadPips = spreadPips
        )
    }

    val EURUSD = instrument("EURUSD", "欧元/美元", Currency.EUR, Currency.USD, 5, 1)
    val GBPUSD = instrument("GBPUSD", "英镑/美元", Currency.GBP, Currency.USD, 5, 2)
    val AUDUSD = instrument("AUDUSD", "澳元/美元", Currency.AUD, Currency.USD, 5, 2)
    val USDJPY = instrument("USDJPY", "美元/日元", Currency.USD, Currency.JPY, 3, 1)
    val USDCHF = instrument("USDCHF", "美元/瑞郎", Currency.USD, Currency.CHF, 5, 2)
    val USDHKD = instrument("USDHKD", "美元/港币", Currency.USD, Currency.HKD, 5, 3)
    val USDCNY = instrument("USDCNY", "美元/人民币", Currency.USD, Currency.CNY, 5, 3)

    /** 固定 7 个 pair，顺序即 UI 展示顺序。 */
    val ALL: List<FxInstrument> = listOf(EURUSD, GBPUSD, AUDUSD, USDJPY, USDCHF, USDHKD, USDCNY)

    private val byPair: Map<String, FxInstrument> = ALL.associateBy { it.pair.uppercase() }

    fun fromPairOrNull(code: String): FxInstrument? = byPair[code.trim().uppercase()]

    fun fromSymbolOrNull(symbol: Symbol): FxInstrument? =
        if (symbol.market == Market.FX) fromPairOrNull(symbol.code) else null

    /** 非法代码不崩：返回 null，由上层发 ProviderResult.Failure。 */
    fun requirePair(code: String): FxInstrument? = fromPairOrNull(code)
}
