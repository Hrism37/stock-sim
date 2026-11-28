package com.stocksim.app.data.repo

import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FxInstruments
import com.stocksim.app.core.model.FxRates
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.core.rules.MarketRules
import com.stocksim.app.data.local.AppDatabase
import com.stocksim.app.data.local.FxQuoteEntity
import com.stocksim.app.data.local.WatchlistEntity
import com.stocksim.app.data.local.toCacheEntity
import com.stocksim.app.data.local.toCandle
import com.stocksim.app.data.local.toModel
import com.stocksim.app.data.local.toSymbol
import com.stocksim.app.data.provider.FxQuoteProvider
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
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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

    private val fxProvider = FxQuoteProvider(now)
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
        // 外汇对走独立数据源（Yahoo/ECB），与股票侧完全隔离：失败互不拖累。
        val fxSymbols = requested.filter { it.market == Market.FX }
        val stockSymbols = requested.filter { it.market != Market.FX }
        if (stockSymbols.isEmpty()) return fxQuotes(fxSymbols, force)
        val stockResult = stockQuotes(stockSymbols, force)
        if (fxSymbols.isEmpty()) return stockResult
        val fxResult = fxQuotes(fxSymbols, force)
        return if (stockResult is ProviderResult.Success && fxResult is ProviderResult.Success) {
            ProviderResult.Success(
                stockResult.data + fxResult.data,
                stockResult.providerId,
                maxOf(stockResult.fetchedAt, fxResult.fetchedAt)
            )
        } else {
            stockResult
        }
    }

    private suspend fun stockQuotes(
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

    /** 外汇报价：先给 10 秒内缓存，再并发拉取；失败回落缓存并在 UI 标注离线。 */
    private suspend fun fxQuotes(
        fxSymbols: List<Symbol>,
        force: Boolean
    ): ProviderResult<Map<Symbol, Quote>> {
        if (fxSymbols.isEmpty()) return ProviderResult.Empty("没有外汇标的")
        val current = now()
        val cached = cachedFxQuotes(fxSymbols)
        if (!force && cached.size == fxSymbols.size) {
            val newest = cached.values.maxOf { it.fetchedAt }
            val age = current - newest
            if (age in 0L until FX_CACHE_FRESH_MILLIS) {
                return ProviderResult.Stale(cached, age, "外汇报价 10 秒内缓存")
            }
        }
        return when (val result = fxProvider.quotes(fxSymbols)) {
            is ProviderResult.Success -> {
                val quotes = result.data.associateBy { it.symbol }
                if (quotes.isNotEmpty()) {
                    database.fxQuoteDao().upsertAll(quotes.values.map { it.toFxCacheEntity() })
                    database.quoteCacheDao().upsertAll(quotes.values.map { it.toCacheEntity() })
                }
                ProviderResult.Success(quotes, result.providerId, result.fetchedAt)
            }
            is ProviderResult.Stale -> ProviderResult.Stale(cached, result.ageMillis, result.reason)
            is ProviderResult.Failure -> {
                if (cached.isNotEmpty()) {
                    ProviderResult.Stale(cached, current - cached.values.maxOf { it.fetchedAt }, "外汇行情获取失败，展示离线缓存（${result.reason}）")
                } else {
                    result
                }
            }
            is ProviderResult.Empty -> result
        }
    }

    private suspend fun cachedFxQuotes(fxSymbols: List<Symbol>): Map<Symbol, Quote> {
        val wanted = fxSymbols.mapNotNull { it.code.uppercase() }.toSet()
        if (wanted.isEmpty()) return emptyMap()
        return database.fxQuoteDao().getAll()
            .filter { it.pair in wanted }
            .map { it.toQuote() }
            .associateBy { it.symbol }
    }

    private fun Quote.toFxCacheEntity(): FxQuoteEntity {
        val instrument = FxInstruments.fromSymbolOrNull(symbol)
        val spreadPips = instrument?.spreadPips ?: 0
        val pip = instrument?.pipSize ?: BigDecimal.ZERO
        val half = pip.multiply(BigDecimal(spreadPips)).divide(BigDecimal(2), 8, RoundingMode.HALF_UP)
        val midDecimal = BigDecimal.valueOf(latestPrice)
        return FxQuoteEntity(
            pair = symbol.code.uppercase(),
            base = instrument?.base?.code ?: symbol.code.take(3).uppercase(),
            quote = instrument?.quote?.code ?: symbol.code.takeLast(3).uppercase(),
            displayName = name,
            mid = latestPrice,
            prevClose = prevClose,
            bid = midDecimal.subtract(half).toDouble(),
            ask = midDecimal.add(half).toDouble(),
            changePercent = changePercent,
            timestampMillis = fetchedAt,
            fetchedAt = fetchedAt
        )
    }

    private fun FxQuoteEntity.toQuote(): Quote {
        val market = Market.FX
        val symbol = Symbol(market, pair)
        val prev = prevClose
        val change = if (prev > 0) mid - prev else 0.0
        val percent = if (prev > 0) change / prev * 100.0 else changePercent
        return Quote(
            symbol = symbol,
            name = displayName,
            latestPrice = mid,
            prevClose = prev,
            open = prev,
            high = mid,
            low = mid,
            volume = 0L,
            amount = null,
            turnoverRate = null,
            pe = null,
            pb = null,
            marketCap = null,
            floatMarketCap = null,
            change = change,
            changePercent = percent,
            currency = FxInstruments.fromPairOrNull(pair)?.quote ?: Currency.USD,
            timestamp = FX_TIME_FORMAT.format(Instant.ofEpochMilli(timestampMillis)),
            suspended = false,
            fetchedAt = fetchedAt
        )
    }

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
        // 外汇 24 小时连续：休市的周末不轮询，开市期间固定 30 秒（A 档）。
        val fxRule = rules[Market.FX]
        val fxOpen = fxRule != null && fxRule.isTradingDay(at) && fxRule.sessionAt(at).continuousTrading
        val stockInterval = when {
            continuous -> settings.settings.value.refreshIntervalSeconds.coerceAtLeast(1) * 1000L
            acceptsOrders -> 15_000L
            else -> 0L
        }
        return when {
            fxOpen && stockInterval == 0L -> FX_POLL_INTERVAL_MILLIS
            fxOpen -> minOf(stockInterval, FX_POLL_INTERVAL_MILLIS)
            else -> stockInterval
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

        /** 外汇 A 档（分钟级源）缓存新鲜窗口：10 秒内直接返回缓存，避免重复打 Yahoo。 */
        const val FX_CACHE_FRESH_MILLIS = 10_000L

        /** 外汇 A 档盘中轮询间隔：30 秒（免费源不能用股票那套 5 秒）。 */
        const val FX_POLL_INTERVAL_MILLIS = 30_000L

        const val THROTTLE_MILLIS = 3_000L
        val FX_TIME_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.of("America/New_York"))
        val DEFAULT_WATCHLIST = listOf(
            Symbol(Market.ASHARE, "600519"),
            Symbol(Market.ASHARE, "000001"),
            Symbol(Market.ASHARE, "300750"),
            Symbol(Market.US, "AAPL"),
            Symbol(Market.HK, "00700")
        )
    }
}
