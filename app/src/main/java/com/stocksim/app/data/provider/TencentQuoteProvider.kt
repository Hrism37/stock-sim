package com.stocksim.app.data.provider

import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.tencent.TencentQuoteParsing
import com.stocksim.app.data.provider.tencent.tencentKlineCodes
import com.stocksim.app.data.provider.tencent.tencentRealtimeCode
import com.stocksim.app.data.remote.GbkBody
import com.stocksim.app.data.remote.HttpFactory
import com.stocksim.app.data.remote.TencentEndpoints
import kotlinx.coroutines.CancellationException
import java.math.BigDecimal

/**
 * 腾讯系行情主源：实时报价（批量）、K线、分时、搜索、汇率。
 *
 * 网络/解码/解析都走 [HttpFactory] + [GbkBody] + [TencentQuoteParsing]，
 * 因此所有失败路径都返回 [ProviderResult.Failure]，绝不产出 0 填充的行情。
 */
class TencentQuoteProvider(
    private val now: () -> Long = System::currentTimeMillis
) : QuoteProvider {

    override val id: String = TencentQuoteParsing.PROVIDER_ID

    private val indexSymbols = listOf(
        Symbol(Market.ASHARE, "sh000001"),
        Symbol(Market.ASHARE, "sz399001"),
        Symbol(Market.ASHARE, "sz399006"),
        Symbol(Market.US, "DJI"),
        Symbol(Market.US, "IXIC"),
        Symbol(Market.US, "INX")
    )

    override suspend fun quotes(symbols: List<Symbol>): ProviderResult<List<Quote>> {
        if (symbols.isEmpty()) return ProviderResult.Empty("没有需要查询的标的")
        val fetchedAt = now()
        return try {
            val codes = symbols.map { it.tencentRealtimeCode() }
            val text = GbkBody.decode(HttpFactory.getBytes(TencentEndpoints.realtime(codes)))
            TencentQuoteParsing.parseQuotes(text, symbols, fetchedAt)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            ProviderResult.Failure("实时行情获取失败：${e.message ?: "网络异常"}")
        }
    }

    override suspend fun kline(
        symbol: Symbol,
        period: KlinePeriod,
        count: Int
    ): ProviderResult<List<Candle>> {
        val fetchedAt = now()
        var lastFailure: String? = null
        for (code in symbol.tencentKlineCodes()) {
            try {
                val text = HttpFactory.getText(TencentEndpoints.kline(code, period, count))
                when (val result = TencentQuoteParsing.parseKline(text, period, fetchedAt)) {
                    is ProviderResult.Success -> return result
                    is ProviderResult.Failure -> lastFailure = result.reason
                    else -> lastFailure = "K线数据缺失（$code）"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                lastFailure = "K线获取失败（$code）：${e.message ?: "网络异常"}"
            }
        }
        return ProviderResult.Failure(lastFailure ?: "K线获取失败（${symbol.code}）")
    }

    override suspend fun intraday(symbol: Symbol): ProviderResult<List<MinutePoint>> {
        val fetchedAt = now()
        var lastFailure: String? = null
        for (code in symbol.tencentKlineCodes()) {
            try {
                val text = HttpFactory.getText(TencentEndpoints.minute(code))
                when (val result = TencentQuoteParsing.parseIntraday(text, fetchedAt)) {
                    is ProviderResult.Success -> return result
                    is ProviderResult.Failure -> lastFailure = result.reason
                    else -> lastFailure = "分时数据缺失（$code）"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                lastFailure = "分时获取失败（$code）：${e.message ?: "网络异常"}"
            }
        }
        return ProviderResult.Failure(lastFailure ?: "分时获取失败（${symbol.code}）")
    }

    override suspend fun search(keyword: String): ProviderResult<List<Symbol>> {
        val query = keyword.trim()
        if (query.isEmpty()) return ProviderResult.Empty("搜索关键词为空")
        val fetchedAt = now()
        return try {
            val text = GbkBody.decode(HttpFactory.getBytes(TencentEndpoints.search(query)))
            TencentQuoteParsing.parseSearch(text, fetchedAt)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            ProviderResult.Failure("搜索失败：${e.message ?: "网络异常"}")
        }
    }

    /**
     * 1 单位 [target] 折合多少 CNY。腾讯 wh 行情失败时回落到 open.er-api.com；
     * 两者都拿不到就 Failure，由上层渲染 "—"，绝不做 1:1。
     */
    override suspend fun fxRate(target: Currency): ProviderResult<BigDecimal> {
        if (target == Currency.CNY) {
            return ProviderResult.Success(BigDecimal.ONE, id, now())
        }
        val pair = when (target) {
            Currency.USD -> "whUSDCNY"
            Currency.HKD -> "whHKDCNY"
            else -> return ProviderResult.Failure("不支持的汇率币种 $target")
        }
        try {
            val text = GbkBody.decode(HttpFactory.getBytes(TencentEndpoints.fx(pair)))
            TencentQuoteParsing.parseTencentFx(text)?.let { rate ->
                return ProviderResult.Success(rate, id, now())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 落到备份源
        }
        try {
            val text = HttpFactory.getText(TencentEndpoints.FX_ER_API)
            TencentQuoteParsing.parseErApiRate(text, target)?.let { rate ->
                return ProviderResult.Success(rate, "$id+er-api", now())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 两者皆失败
        }
        return ProviderResult.Failure("汇率获取失败，不做 1:1 折算")
    }

    /** A股三大指数 + 美股三大指数；供首页指数条使用（非 QuoteProvider 接口方法）。 */
    suspend fun indexQuotes(): ProviderResult<List<Quote>> = quotes(indexSymbols)
}
