package com.stocksim.app.data.provider.tencent

import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.ProviderCodeTier
import com.stocksim.app.core.model.Symbol

/**
 * Tencent code shapes.
 *
 * Real contracts come from [Symbol.providerCodes]. Two extra cases are handled
 * here:
 *  - A股指数 (sh000001/sz399001/sz399006) cannot be expressed by the bare code
 *    because "000001" collides with 平安银行(sz000001). The repository therefore
 *    keeps index symbols with a provider-prefixed code ("sh000001") so their
 *    identity is unique; those codes are passed through verbatim.
 *  - 美股指数 (DJI/IXIC/INX) are plain US symbols, so the normal "usDJI" shape
 *    from [Symbol.providerCodes] already works.
 */
private val ASHARE_INDEX_CODE = Regex("^(sh|sz|bj)\\d{6}$")

/** True for a Symbol that already carries a Tencent provider prefix. */
fun Symbol.isPrefixedAshareIndex(): Boolean =
    market == Market.ASHARE && ASHARE_INDEX_CODE.matches(code.trim().lowercase())

/** Realtime batch-request code, e.g. sh600519 / usAAPL / hk00700 / sh000001. */
fun Symbol.tencentRealtimeCode(): String {
    val trimmed = code.trim()
    return if (isPrefixedAshareIndex()) trimmed.lowercase() else providerCode(ProviderCodeTier.REALTIME)
}

/** Kline codes in priority order; US needs the exchange suffix (.OQ / .N). */
fun Symbol.tencentKlineCodes(): List<String> {
    val trimmed = code.trim()
    return if (isPrefixedAshareIndex()) {
        listOf(trimmed.lowercase())
    } else {
        providerCodes(ProviderCodeTier.KLINE)
    }
}

/** Maps a smartbox search hint (`sh~600519~...`) to a Symbol; null = unsupported. */
fun symbolFromProviderHint(prefix: String, rawCode: String): Symbol? {
    val code = rawCode.trim()
    if (code.isEmpty()) return null
    return when (prefix.trim().lowercase()) {
        "sh", "sz", "bj" -> Symbol(Market.ASHARE, code)
        "us" -> Symbol(Market.US, code.substringBefore('.').uppercase())
        "hk" -> Symbol(Market.HK, code.padStart(5, '0'))
        else -> null
    }
}
