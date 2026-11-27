package com.stocksim.app.data.provider

import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import java.math.BigDecimal

/** One upstream market-data source. The Tencent feed is the only primary source. */
interface QuoteProvider {
    val id: String

    suspend fun quotes(symbols: List<Symbol>): ProviderResult<List<Quote>>

    suspend fun kline(symbol: Symbol, period: KlinePeriod, count: Int): ProviderResult<List<Candle>>

    suspend fun intraday(symbol: Symbol): ProviderResult<List<MinutePoint>>

    suspend fun search(keyword: String): ProviderResult<List<Symbol>>

    suspend fun fxRate(target: Currency): ProviderResult<BigDecimal>
}
