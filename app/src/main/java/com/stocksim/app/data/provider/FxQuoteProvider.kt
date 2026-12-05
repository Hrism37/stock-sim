package com.stocksim.app.data.provider

import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FxInstruments
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.tencent.TencentFxParsing
import com.stocksim.app.data.remote.GbkBody
import com.stocksim.app.data.remote.HttpFactory
import com.stocksim.app.data.remote.TencentEndpoints
import java.math.BigDecimal

/**
 * 外汇行情源：腾讯外汇（`wh` 代码）。
 *
 * 为什么不用 Yahoo：实测本机网络到 query1/query2.finance.yahoo.com 全部超时
 * （10 秒无响应），外汇页整页取不到数据；腾讯 `qt.gtimg.cn` 的 wh 系列稳定可用。
 *
 * 档位：B 档 —— 有实时报价与日/周/月线，没有分钟级分时（minute 接口只回一个点），
 * 因此 [intraday] 返回 Empty，详情页只显示 K 线周期，不做分时。
 */
class FxQuoteProvider(
    private val now: () -> Long = System::currentTimeMillis
) : QuoteProvider {

    override val id: String = "fx-tencent"

    override suspend fun quotes(symbols: List<Symbol>): ProviderResult<List<Quote>> {
        val instruments = symbols
            .filter { it.market == Market.FX }
            .mapNotNull { FxInstruments.fromSymbolOrNull(it) }
            .distinctBy { it.pair }
        if (instruments.isEmpty()) return ProviderResult.Empty("没有外汇标的")
        val url = TencentEndpoints.REALTIME + instruments.joinToString(",") { TencentFxParsing.codeFor(it.pair) }
        return try {
            val text = GbkBody.decode(HttpFactory.getBytes(url))
            val parsed = TencentFxParsing.parseQuotes(text, now())
            if (parsed.isEmpty()) {
                ProviderResult.Failure("外汇行情返回为空")
            } else {
                ProviderResult.Success(parsed.values.toList(), id, now())
            }
        } catch (t: Throwable) {
            ProviderResult.Failure(t.message ?: "外汇行情请求失败")
        }
    }

    override suspend fun kline(
        symbol: Symbol,
        period: KlinePeriod,
        count: Int
    ): ProviderResult<List<Candle>> {
        val instrument = FxInstruments.fromSymbolOrNull(symbol)
            ?: return ProviderResult.Failure("不是外汇标的：${symbol.code}")
        val safeCount = count.coerceIn(30, 800)
        val periodParam = when (period) {
            KlinePeriod.DAY -> "day"
            KlinePeriod.WEEK -> "week"
            KlinePeriod.MONTH -> "month"
        }
        val url = TencentEndpoints.KLINE +
            "${TencentFxParsing.codeFor(instrument.pair)},$periodParam,,,$safeCount,qfq"
        return try {
            val text = HttpFactory.getText(url)
            val candles = TencentFxParsing.parseCandles(text, instrument.pair, period)
            if (candles.isEmpty()) {
                ProviderResult.Failure("外汇 K 线返回为空")
            } else {
                ProviderResult.Success(candles, id, now())
            }
        } catch (t: Throwable) {
            ProviderResult.Failure(t.message ?: "外汇 K 线请求失败")
        }
    }

    override suspend fun intraday(symbol: Symbol): ProviderResult<List<MinutePoint>> =
        ProviderResult.Empty("腾讯外汇接口不提供分钟级分时")

    override suspend fun search(keyword: String): ProviderResult<List<Symbol>> {
        val query = keyword.trim().uppercase()
        if (query.isEmpty()) return ProviderResult.Empty("请输入货币对或名称")
        val hits = FxInstruments.ALL.filter { instrument ->
            instrument.pair.contains(query) ||
                instrument.displayName.contains(keyword.trim()) ||
                instrument.base.code.contains(query) ||
                instrument.quote.code.contains(query)
        }.map { Symbol(Market.FX, it.pair) }
        return if (hits.isEmpty()) {
            ProviderResult.Empty("没有匹配的货币对")
        } else {
            ProviderResult.Success(hits, id, now())
        }
    }

    override suspend fun fxRate(target: Currency): ProviderResult<BigDecimal> {
        val rates = runCatching { FxRateProvider.fetch(now) }.getOrNull()
            ?: return ProviderResult.Failure("汇率接口不可用")
        val rate = rates.rateFor(target) ?: return ProviderResult.Failure("没有 ${target.code} 的汇率")
        return ProviderResult.Success(rate, id, now())
    }
}
