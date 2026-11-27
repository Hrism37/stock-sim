package com.stocksim.app.data.provider

import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import java.math.BigDecimal

/**
 * 网络失败时的兜底：行情直接用本地缓存合成 [ProviderResult.Stale]，
 * 其余请求（K线/分时/搜索/汇率）本身不具备“旧数据也够用”的语义，直接委托主源。
 *
 * [cachedQuotes] 由仓库注入（读 Room quote_cache），本类不碰数据库，方便单测。
 */
class FallbackQuoteProvider(
    private val primary: QuoteProvider,
    private val cachedQuotes: suspend (List<Symbol>) -> Map<Symbol, Quote>,
    private val now: () -> Long = System::currentTimeMillis
) : QuoteProvider {

    override val id: String = "fallback(${primary.id})"

    override suspend fun quotes(symbols: List<Symbol>): ProviderResult<List<Quote>> {
        if (symbols.isEmpty()) return ProviderResult.Empty("没有需要查询的标的")
        val result = primary.quotes(symbols)
        if (result is ProviderResult.Success) return result

        val cached = cachedQuotes(symbols)
        if (cached.isEmpty()) return result

        val newest = cached.values.maxOf { it.fetchedAt }
        val age = (now() - newest).coerceAtLeast(0L)
        val reason = when (result) {
            is ProviderResult.Failure -> result.reason
            is ProviderResult.Stale -> result.reason
            is ProviderResult.Empty -> result.reason
            is ProviderResult.Success -> ""
        }
        return ProviderResult.Stale(
            data = symbols.mapNotNull { cached[it] },
            ageMillis = age,
            reason = reason
        )
    }

    override suspend fun kline(
        symbol: Symbol,
        period: KlinePeriod,
        count: Int
    ): ProviderResult<List<Candle>> = primary.kline(symbol, period, count)

    override suspend fun intraday(symbol: Symbol): ProviderResult<List<MinutePoint>> =
        primary.intraday(symbol)

    override suspend fun search(keyword: String): ProviderResult<List<Symbol>> =
        primary.search(keyword)

    override suspend fun fxRate(target: Currency): ProviderResult<BigDecimal> =
        primary.fxRate(target)
}
