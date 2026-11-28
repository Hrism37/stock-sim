package com.stocksim.app.data.provider

import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FxInstruments
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.fx.FxRateParsing
import com.stocksim.app.data.provider.fx.YahooChartParsing
import com.stocksim.app.data.remote.HttpFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.math.BigDecimal

/**
 * 外汇行情源（第 6 轮定档 A 档：Yahoo chart v8 有分钟级）。
 *
 * 约束：
 * - 必须桌面 Chrome UA（移动 UA 实测连续 429），UA 由 [HttpFactory] 统一注入；
 * - Yahoo 批量接口 401，因此 7 个 pair 用「并发 + 起始间隔」，禁止 N 次串行等待；
 * - 换算汇率走 Frankfurter（ECB）为主，open.er-api / fawazahmed0 依次降级；
 * - 任何取数失败都返回 Failure / Empty，绝不产 0 或假数据。
 */
class FxQuoteProvider(
    private val now: () -> Long = System::currentTimeMillis
) : QuoteProvider {

    override val id: String = "fx"

    override suspend fun quotes(symbols: List<Symbol>): ProviderResult<List<Quote>> {
        val fxSymbols = symbols.filter { it.market == Market.FX }.distinct()
        if (fxSymbols.isEmpty()) return ProviderResult.Empty("没有外汇标的")
        val invalid = fxSymbols.filter { FxInstruments.fromSymbolOrNull(it) == null }
        val valid = fxSymbols - invalid.toSet()
        if (valid.isEmpty()) {
            return ProviderResult.Failure("不支持的货币对：${invalid.joinToString { it.code }}")
        }
        val quotes = withContext(Dispatchers.IO) {
            coroutineScope {
                valid.mapIndexed { index, symbol ->
                    async {
                        // 并发发起，但按序错开起始时间，避免 7 个请求同时触发 429。
                        delay(index * START_GAP_MILLIS)
                        fetchQuote(symbol)
                    }
                }.awaitAll()
            }
        }
        val ok = quotes.filterNotNull()
        if (ok.isEmpty()) {
            return ProviderResult.Failure("外汇行情获取失败（Yahoo 无响应）")
        }
        return ProviderResult.Success(ok, providerId = id, fetchedAt = now())
    }

    override suspend fun kline(symbol: Symbol, period: KlinePeriod, count: Int): ProviderResult<List<Candle>> {
        if (symbol.market != Market.FX) return ProviderResult.Failure("不是外汇标的")
        val instrument = FxInstruments.fromSymbolOrNull(symbol) ?: return ProviderResult.Failure("不支持的货币对")
        val range = when (period) {
            KlinePeriod.DAY -> if (count > 500) "5y" else "2y"
            KlinePeriod.WEEK -> "5y"
            KlinePeriod.MONTH -> "10y"
        }
        val url = "$YAHOO_BASE/${YahooChartParsing.yahooCode(symbol)}?interval=1d&range=$range"
        val text = runCatching { HttpFactory.getText(url) }.getOrNull()
            ?: return ProviderResult.Failure("外汇 K 线获取失败（${instrument.pair}）")
        val candles = YahooChartParsing.parseCandles(text, period)
        if (candles.isEmpty()) return ProviderResult.Failure("外汇 K 线为空（${instrument.pair}）")
        val limited = if (candles.size > count) candles.takeLast(count) else candles
        return ProviderResult.Success(limited, providerId = id, fetchedAt = now())
    }

    override suspend fun intraday(symbol: Symbol): ProviderResult<List<MinutePoint>> {
        if (symbol.market != Market.FX) return ProviderResult.Failure("不是外汇标的")
        val instrument = FxInstruments.fromSymbolOrNull(symbol) ?: return ProviderResult.Failure("不支持的货币对")
        val url = "$YAHOO_BASE/${YahooChartParsing.yahooCode(symbol)}?interval=1m&range=1d"
        val text = runCatching { HttpFactory.getText(url) }.getOrNull()
            ?: return ProviderResult.Failure("外汇分时获取失败（${instrument.pair}）")
        val points = YahooChartParsing.parseIntraday(text)
        if (points.isEmpty()) return ProviderResult.Empty("暂无分时数据")
        return ProviderResult.Success(points, providerId = id, fetchedAt = now())
    }

    /** 外汇搜索走本地固定 7 对表，不打网络接口。 */
    override suspend fun search(keyword: String): ProviderResult<List<Symbol>> {
        val query = keyword.trim().uppercase()
        if (query.isEmpty()) return ProviderResult.Empty("输入货币对或币种名称")
        val hits = FxInstruments.ALL.filter { instrument ->
            instrument.pair.contains(query) ||
                instrument.displayName.contains(keyword.trim()) ||
                instrument.base.code == query || instrument.quote.code == query
        }.map { Symbol(Market.FX, it.pair) }
        return if (hits.isEmpty()) ProviderResult.Empty("没有匹配的货币对") else
            ProviderResult.Success(hits, providerId = id, fetchedAt = now())
    }

    /** 折算汇率：Frankfurter（ECB）主源 → open.er-api → fawazahmed0。 */
    override suspend fun fxRate(target: Currency): ProviderResult<BigDecimal> {
        if (target == Currency.CNY) {
            return ProviderResult.Success(BigDecimal.ONE, providerId = id, fetchedAt = now())
        }
        val rates = runCatching { FxRateProvider.fetch(now) }.getOrNull()
            ?: return ProviderResult.Failure("暂无 ${target.code}/CNY 汇率")
        val rate = rates.rateFor(target)
            ?: return ProviderResult.Failure("暂无 ${target.code}/CNY 汇率")
        return ProviderResult.Success(rate, providerId = rates.providerId, fetchedAt = rates.fetchedAt)
    }

    private suspend fun fetchQuote(symbol: Symbol): Quote? {
        val instrument = FxInstruments.fromSymbolOrNull(symbol) ?: return null
        val url = "$YAHOO_BASE/${YahooChartParsing.yahooCode(symbol)}?interval=1m&range=1d"
        val text = runCatching { HttpFactory.getText(url) }.getOrNull() ?: return null
        val chart = YahooChartParsing.parseQuote(text) ?: return null
        return Quote(
            symbol = symbol,
            name = instrument.displayName,
            latestPrice = chart.mid,
            prevClose = chart.prevClose,
            change = chart.mid - chart.prevClose,
            changePercent = chart.changePercent,
            currency = instrument.quote,
            timestamp = YahooChartParsing.formatTimestamp(chart.timestampMillis),
            fetchedAt = now()
        )
    }

    companion object {
        const val YAHOO_BASE = "https://query1.finance.yahoo.com/v8/finance/chart"
        const val START_GAP_MILLIS = 1_200L
    }
}
