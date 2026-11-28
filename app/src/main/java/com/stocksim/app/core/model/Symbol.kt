package com.stocksim.app.core.model

/** Which upstream code shape is needed: realtime quotes vs. kline endpoints differ. */
enum class ProviderCodeTier { REALTIME, KLINE }

/**
 * A tradable instrument. [code] is the bare local code (600519 / AAPL / 00700).
 */
data class Symbol(val market: Market, val code: String) {

    /** Endpoint-specific code, e.g. "sh600519", "usAAPL", "usAAPL.OQ", "hk00700". */
    fun providerCode(tier: ProviderCodeTier): String = providerCodes(tier).first()

    /**
     * Candidate codes in priority order. US klines need an exchange suffix
     * (.OQ for Nasdaq, .N for NYSE); unknown tickers fall back .OQ then .N.
     */
    fun providerCodes(tier: ProviderCodeTier): List<String> = when (market) {
        Market.ASHARE -> listOf(asharePrefix(code) + code)
        Market.HK -> listOf("hk" + code.padStart(5, '0'))
        Market.FX -> listOf(code.lowercase())
        Market.US -> when (tier) {
            ProviderCodeTier.REALTIME -> listOf("us" + code.uppercase())
            ProviderCodeTier.KLINE -> {
                val ticker = code.uppercase()
                val preferred = US_KLINE_SUFFIX[ticker] ?: ".OQ"
                listOf("us$ticker$preferred", "us$ticker.N").distinct()
            }
        }
    }

    /** 外汇标的（仅 Market.FX 有值）；非法货币对返回 null，不崩。 */
    val fxInstrument: FxInstrument? get() = FxInstruments.fromSymbolOrNull(this)

    val baseCurrency: Currency? get() = fxInstrument?.base

    val quoteCurrency: Currency? get() = fxInstrument?.quote

    /** Stable UI identity, e.g. "ASHARE:600519". */
    val key: String get() = "${market.name.lowercase()}:$code"

    companion object {
        // Local mapping table for the most common US listings; unknown tickers try .OQ then .N.
        val US_KLINE_SUFFIX: Map<String, String> = mapOf(
            "AAPL" to ".OQ", "MSFT" to ".OQ", "NVDA" to ".OQ", "AMZN" to ".OQ",
            "GOOGL" to ".OQ", "GOOG" to ".OQ", "META" to ".OQ", "TSLA" to ".OQ",
            "AVGO" to ".OQ", "AMD" to ".OQ", "INTC" to ".OQ", "NFLX" to ".OQ",
            "COST" to ".OQ", "PEP" to ".OQ", "ADBE" to ".OQ", "CSCO" to ".OQ",
            "QCOM" to ".OQ", "TXN" to ".OQ", "AMAT" to ".OQ", "MU" to ".OQ",
            "JPM" to ".N", "V" to ".N", "MA" to ".N", "JNJ" to ".N", "WMT" to ".N",
            "XOM" to ".N", "PG" to ".N", "HD" to ".N", "BAC" to ".N", "KO" to ".N",
            "DIS" to ".N", "UNH" to ".N", "CVX" to ".N", "PFE" to ".N", "BRK.B" to ".N",
            "T" to ".N", "VZ" to ".N", "NKE" to ".N", "MCD" to ".N", "BA" to ".N"
        )

        fun asharePrefix(code: String): String = when {
            code.startsWith("6") || code.startsWith("9") -> "sh"
            code.startsWith("0") || code.startsWith("3") -> "sz"
            code.startsWith("4") || code.startsWith("8") -> "bj"
            else -> "sh"
        }

        /** Parses a bare/ordered provider code without market hints (best effort). */
        fun parseRealtimeCode(providerCode: String): Symbol? {
            val lower = providerCode.lowercase()
            return when {
                lower.startsWith("sh") || lower.startsWith("sz") || lower.startsWith("bj") ->
                    Symbol(Market.ASHARE, lower.drop(2))
                lower.startsWith("us") -> Symbol(Market.US, lower.drop(2).substringBefore('.').uppercase())
                lower.startsWith("hk") -> Symbol(Market.HK, lower.drop(2))
                else -> null
            }
        }
    }
}
