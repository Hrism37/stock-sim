package com.stocksim.app.data.repo

import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FxRates
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.core.rules.MarketRules
import com.stocksim.app.data.local.AppDatabase
import com.stocksim.app.data.local.WatchlistEntity
import com.stocksim.app.data.local.toCacheEntity
import com.stocksim.app.data.local.toCandle
import com.stocksim.app.data.local.toModel
import com.stocksim.app.data.local.toSymbol
import com.stocksim.app.data.provider.FxRateProvider
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.data.provider.QuoteProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal

/**
 * 行情仓库：批量合并、3 秒节流、失败 5/15/60 秒退避、Room 缓存优先、按交易所时区决定轮询间隔。
 *
 * 约定：任何拿不到的价格都不伪造 —— 有缓存给 [ProviderResult.Stale]，没缓存给 Failure，
 * UI 对缺失项渲染 "—"。
 */
class QuoteRepositoryImpl(
    private val provider: QuoteProvider,
    private val database: AppDatabase,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
    private val rules: Map<Market, MarketRules>,
    private val now: () -> Long = System::currentTimeMillis,
    private val indexSource: (suspend () -> ProviderResult<List<Quote>>)? = null
) : QuoteRepository {

    override val providerId: String get() = provider.id

    private val watchlistFlow = MutableStateFlow<List<Symbol>>(emptyList())
    override val watchlist: StateFlow<List<Symbol>> = watchlistFlow

    private val batchMutex = Mutex()
    private val lastBatchAt = HashMap<String, Long>()
    private var fxCache: FxRates? = null
    private var consecutiveFailures = 0
    private var backoffUntil = 0L

    override suspend fun loadWatchlist() {
        val dao = database.watchlistDao()
        if (dao.count() == 0) {
            DEFAULT_WATCHLIST.forEachIndexed { index, symbol ->
                dao.upsert(
                    WatchlistEntity(
                        symbolKey = symbol.key,
                        market = symbol.market.name,
                        code = symbol.code,
                        sortOrder = index,
                        addedAt = now()
                    )
                )
            }
        }
        watchlistFlow.value = dao.getAll().map { it.toSymbol() }
    }

    override suspend fun addToWatchlist(symbol: Symbol) {
        val dao = database.watchlistDao()
        val nextOrder = (dao.maxSortOrder() ?: -1) + 1
        dao.upsert(
            WatchlistEntity(
                symbolKey = symbol.key,
                market = symbol.market.name,
                code = symbol.code,
                sortOrder = nextOrder,
                addedAt = now()
            )
        )
        watchlistFlow.value = dao.getAll().map { it.toSymbol() }
    }

    override suspend fun removeFromWatchlist(symbol: Symbol) {
        val dao = database.watchlistDao()
        dao.delete(symbol.key)
        watchlistFlow.value = dao.getAll().map { it.toSymbol() }
    }

    override suspend fun quotes(
        symbols: List<Symbol>,
        force: Boolean
    ): ProviderResult<Map<Symbol, Quote>> {
        val requested = symbols.distinct()
        if (requested.isEmpty()) return ProviderResult.Empty("没有需要查询的标的")
        val batchKey = requested.sortedBy { it.key }.joinToString(",") { it.key }

        return batchMutex.withLock {
            val current = now()
            if (!force) {
                val last = lastBatchAt[batchKey]
                if (last != null && current - last in 0L until THROTTLE_MILLIS) {
                    val cached = cachedQuotesInternal(requested)
                    if (cached.size == requested.size) {
                        return@withLock staleOf(cached, current, "3 秒内不重复请求，展示本地缓存")
                    }
                }
                if (current < backoffUntil) {
                    val cached = cachedQuotesInternal(requested)
                    if (cached.isNotEmpty()) {
                        return@withLock staleOf(cached, current, "行情源冷却中，展示本地缓存")
                    }
                    return@withLock ProviderResult.Failure(
                        "行情源冷却中，请 ${(backoffUntil - current) / 1000L + 1} 秒后再试"
                    )
                }
            }
            lastBatchAt[batchKey] = current

            when (val result = provider.quotes(requested)) {
                is ProviderResult.Success -> {
                    consecutiveFailures = 0
                    backoffUntil = 0L
                    if (result.data.isNotEmpty()) {
                        database.quoteCacheDao().upsertAll(result.data.map { it.toCacheEntity() })
                    }
                    ProviderResult.Success(
                        result.data.associateBy { it.symbol },
                        result.providerId,
                        result.fetchedAt
                    )
                }
                is ProviderResult.Stale -> ProviderResult.Stale(
                    result.data.associateBy { it.symbol },
                    result.ageMillis,
                    result.reason
                )
                is ProviderResult.Failure -> {
                    consecutiveFailures += 1
                    backoffUntil = current + backoffFor(consecutiveFailures)
                    val cached = cachedQuotesInternal(requested)
                    if (cached.isNotEmpty()) {
                        staleOf(cached, current, "网络异常，展示离线缓存（${result.reason}）")
                    } else {
                        result
                    }
                }
                is ProviderResult.Empty -> result
            }
        }
    }

    override suspend fun cachedQuotes(symbols: List<Symbol>): Map<Symbol, Quote> =
        cachedQuotesInternal(symbols)

    override suspend fun kline(
        symbol: Symbol,
        period: KlinePeriod,
        count: Int
    ): ProviderResult<List<Candle>> {
        val result = provider.kline(symbol, period, count)
        return when (result) {
            is ProviderResult.Success -> {
                if (result.data.isNotEmpty()) {
                    database.klineCacheDao().upsertAll(
                        result.data.map { it.toCacheEntity(symbol, period, result.fetchedAt) }
                    )
                }
                result
            }
            is ProviderResult.Failure -> {
                val cached = database.klineCacheDao()
                    .getRecent(symbol.key, period.name, count)
                    .map { it.toCandle() }
                    .reversed()
                if (cached.isEmpty()) {
                    result
                } else {
                    val newest = database.klineCacheDao()
                        .latestFetchedAt(symbol.key, period.name) ?: 0L
                    ProviderResult.Stale(
                        cached,
                        (now() - newest).coerceAtLeast(0L),
                        "网络异常，展示已缓存的K线"
                    )
                }
            }
            else -> result
        }
    }

    override suspend fun intraday(symbol: Symbol): ProviderResult<List<MinutePoint>> =
        provider.intraday(symbol)

    override suspend fun search(keyword: String): ProviderResult<List<Symbol>> =
        provider.search(keyword)

    override suspend fun fxRate(target: Currency): ProviderResult<BigDecimal> =
        provider.fxRate(target)

    override suspend fun fxRates(): FxRates? {
        val cached = fxCache
        if (cached != null && now() - cached.fetchedAt < FX_CACHE_MILLIS) return cached
        val fetched = try {
            FxRateProvider.fetch(now)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: tencentFxRates()
        if (fetched != null) fxCache = fetched
        return fetched ?: cached
    }

    /** 免费汇率接口全挂时，退回腾讯 whUSDCNY（只有 USD/CNY，其余币种保持缺失）。 */
    private suspend fun tencentFxRates(): FxRates? {
        val result = runCatching { provider.fxRate(Currency.USD) }.getOrNull()
        val rate = (result as? ProviderResult.Success)?.data ?: return null
        if (rate.signum() <= 0) return null
        return FxRates(
            cny = mapOf(Currency.USD to rate),
            providerId = "$providerId:tencent",
            fetchedAt = now()
        )
    }

    override suspend fun indexQuotes(): ProviderResult<List<Quote>> =
        indexSource?.invoke() ?: ProviderResult.Failure("未配置指数数据源")

    override fun currentPollIntervalMillis(): Long {
        if (!settings.settings.value.autoRefreshEnabled) return 0L
        val at = now()
        var continuous = false
        var acceptsOrders = false
        for (rule in rules.values) {
            if (!rule.isTradingDay(at)) continue
            val session = rule.sessionAt(at)
            if (session.continuousTrading) continuous = true
            if (session.acceptsOrders) acceptsOrders = true
        }
        return when {
            continuous -> settings.settings.value.refreshIntervalSeconds.coerceAtLeast(1) * 1000L
            acceptsOrders -> 15_000L
            else -> 0L
        }
    }

    private suspend fun cachedQuotesInternal(symbols: List<Symbol>): Map<Symbol, Quote> {
        if (symbols.isEmpty()) return emptyMap()
        return database.quoteCacheDao()
            .getQuotes(symbols.map { it.key })
            .map { it.toModel() }
            .associateBy { it.symbol }
    }

    private fun staleOf(
        cached: Map<Symbol, Quote>,
        current: Long,
        reason: String
    ): ProviderResult<Map<Symbol, Quote>> {
        val newest = cached.values.maxOf { it.fetchedAt }
        return ProviderResult.Stale(cached, (current - newest).coerceAtLeast(0L), reason)
    }

    private fun backoffFor(failures: Int): Long = when {
        failures <= 1 -> 5_000L
        failures == 2 -> 15_000L
        else -> 60_000L
    }

    private companion object {
        const val FX_CACHE_MILLIS = 60_000L
        const val THROTTLE_MILLIS = 3_000L
        val DEFAULT_WATCHLIST = listOf(
            Symbol(Market.ASHARE, "600519"),
            Symbol(Market.ASHARE, "000001"),
            Symbol(Market.ASHARE, "300750"),
            Symbol(Market.US, "AAPL"),
            Symbol(Market.HK, "00700")
        )
    }
}
