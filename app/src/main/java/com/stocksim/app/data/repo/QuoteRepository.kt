package com.stocksim.app.data.repo

import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FxRates
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.ProviderResult
import kotlinx.coroutines.flow.StateFlow
import java.math.BigDecimal

interface QuoteRepository {
    val providerId: String

    /** The user's watchlist, persisted locally. */
    val watchlist: StateFlow<List<Symbol>>

    suspend fun loadWatchlist()

    suspend fun addToWatchlist(symbol: Symbol)

    suspend fun removeFromWatchlist(symbol: Symbol)

    /** Cache-first quotes for [symbols]; refetches when older than the throttle window. */
    suspend fun quotes(symbols: List<Symbol>, force: Boolean = false): ProviderResult<Map<Symbol, Quote>>

    /** Cached quotes only — used to render instantly at startup. */
    suspend fun cachedQuotes(symbols: List<Symbol>): Map<Symbol, Quote>

    suspend fun kline(symbol: Symbol, period: KlinePeriod, count: Int = 320): ProviderResult<List<Candle>>

    suspend fun intraday(symbol: Symbol): ProviderResult<List<MinutePoint>>

    suspend fun search(keyword: String): ProviderResult<List<Symbol>>

    suspend fun fxRate(target: Currency): ProviderResult<BigDecimal>

    /** USD/CNY 与 AUD/CNY 快照，60 秒缓存；取不到返回 null（UI 渲染 "—"）。 */
    suspend fun fxRates(): FxRates?

    /** Index strip on the quotes home page (上证/深成/创业板/道指/纳指/标普). */
    suspend fun indexQuotes(): ProviderResult<List<Quote>>

    /** The cadence the UI should poll at, based on exchange sessions. */
    fun currentPollIntervalMillis(): Long
}
