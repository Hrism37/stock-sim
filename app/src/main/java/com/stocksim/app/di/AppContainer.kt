package com.stocksim.app.di

import android.content.Context
import com.stocksim.app.core.engine.PaperTradingEngine
import com.stocksim.app.core.model.FxPrice
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.OrderStatus
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.core.rules.AshareRules
import com.stocksim.app.core.rules.FxRules
import com.stocksim.app.core.rules.HkRules
import com.stocksim.app.core.rules.MarketRules
import com.stocksim.app.core.rules.UsRules
import com.stocksim.app.data.local.AppDatabase
import com.stocksim.app.data.local.SettingsStore
import com.stocksim.app.data.local.toModel
import com.stocksim.app.data.provider.FallbackQuoteProvider
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.data.provider.TencentQuoteProvider
import com.stocksim.app.data.repo.ConditionalOrderRepository
import com.stocksim.app.data.repo.ConditionalOrderRepositoryImpl
import com.stocksim.app.data.repo.QuoteRepository
import com.stocksim.app.data.repo.QuoteRepositoryImpl
import com.stocksim.app.data.repo.SettingsRepository
import com.stocksim.app.data.repo.SettingsRepositoryImpl
import com.stocksim.app.data.repo.TradingRepository
import com.stocksim.app.data.repo.TradingRepositoryImpl
import com.stocksim.app.data.repo.PendingOrderHistory
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Hand-wired dependency container (no DI framework by design).
 * Screens only see the repository interfaces.
 */
class AppContainer(private val context: Context) {

    @Suppress("unused")
    private val appContext: Context = context.applicationContext

    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val database: AppDatabase by lazy { AppDatabase.create(appContext) }

    private val settingsStore: SettingsStore by lazy { SettingsStore(appContext) }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepositoryImpl(settingsStore, applicationScope)
    }

    private val rules: Map<Market, MarketRules> = mapOf(
        Market.ASHARE to AshareRules(),
        Market.US to UsRules(),
        Market.HK to HkRules(),
        // 外汇 24 小时连续、周日晚至周五晚；规则独立，不污染股票侧。
        Market.FX to FxRules()
    )

    private val tencentProvider: TencentQuoteProvider by lazy { TencentQuoteProvider() }

    /** 网络失败时用 Room 里的 quote_cache 合成 Stale，UI 显示“离线数据”。 */
    private val fallbackProvider: FallbackQuoteProvider by lazy {
        FallbackQuoteProvider(
            primary = tencentProvider,
            cachedQuotes = { symbols ->
                database.quoteCacheDao()
                    .getQuotes(symbols.map { it.key })
                    .map { it.toModel() }
                    .associateBy { it.symbol }
            }
        )
    }

    val quoteRepository: QuoteRepository by lazy {
        QuoteRepositoryImpl(
            provider = fallbackProvider,
            database = database,
            settings = settingsRepository,
            scope = applicationScope,
            rules = rules,
            indexSource = { tencentProvider.indexQuotes() }
        ).also { repository ->
            applicationScope.launch { repository.loadWatchlist() }
        }
    }

    /**
     * 价格触发线仓库。创建时启动后台巡检：按当前交易时段决定节奏（外汇 30 秒 / 股票按设置），
     * 命中即刻用与手动下单相同的引擎路径成交。
     */
    val conditionalOrderRepository: ConditionalOrderRepository by lazy {
        ConditionalOrderRepositoryImpl(
            database = database,
            tradingRepository = tradingRepository
        ).also { startConditionalOrderWatcher(it) }
    }

    private fun startConditionalOrderWatcher(repository: ConditionalOrderRepository) {
        applicationScope.launch {
            while (true) {
                val symbols = runCatching { repository.activeSymbols() }.getOrDefault(emptyList())
                val interval = quoteRepository.currentPollIntervalMillis()
                if (symbols.isEmpty() || interval <= 0L) {
                    delay(WAITER_IDLE_MILLIS)
                    continue
                }
                delay(interval)
                val quotes = runCatching {
                    when (val result = quoteRepository.quotes(symbols, force = false)) {
                        is ProviderResult.Success -> result.data
                        is ProviderResult.Stale -> result.data
                        else -> emptyMap()
                    }
                }.getOrDefault(emptyMap())
                if (quotes.isNotEmpty()) {
                    runCatching { repository.evaluate(quotes) }
                }
            }
        }
    }

    val tradingRepository: TradingRepository by lazy {
        TradingRepositoryImpl(
            database = database,
            engine = PaperTradingEngine(
                rulesProvider = { market -> rules.getValue(market) },
                feeConfigProvider = { settingsRepository.settings.value.fees }
            ),
            settings = settingsRepository,
            rules = rules
        ).also {
            startFxStopOutWatcher()
            startPendingOrderWatcher()
        }
    }


    /**
     * 挂单巡检：开市后回看委托之后的历史分时/日线，找第一次触及限价的时点成交；
     * 只看“现在是否开市”会把隔夜预约单按错误的现价成交，这里按历史行情判定。
     */
    private fun startPendingOrderWatcher() {
        applicationScope.launch {
            while (true) {
                val interval = runCatching { quoteRepository.currentPollIntervalMillis() }
                    .getOrDefault(0L)
                if (interval <= 0L) {
                    delay(WAITER_IDLE_MILLIS)
                    continue
                }
                delay(interval)
                val pending = runCatching {
                    tradingRepository.observeOrders().first()
                        .filter { it.status == OrderStatus.PENDING }
                }.getOrDefault(emptyList())
                if (pending.isEmpty()) continue
                val symbols = pending.map { it.symbol }.distinct()
                val quoteMap = runCatching {
                    when (val result = quoteRepository.quotes(symbols, force = true)) {
                        is ProviderResult.Success -> result.data
                        is ProviderResult.Stale -> result.data
                        else -> emptyMap()
                    }
                }.getOrDefault(emptyMap())
                if (quoteMap.isEmpty()) continue
                runCatching {
                    tradingRepository.evaluatePendingOrdersWithHistory(quoteMap) { symbol, order ->
                        val fromDate = Instant.ofEpochMilli(order.createdAt)
                            .atZone(symbol.market.zoneId)
                            .toLocalDate()
                            .toString()
                        val intraday = when (val result = quoteRepository.intraday(symbol)) {
                            is ProviderResult.Success -> result.data
                            else -> emptyList()
                        }
                        val daily = when (val result = quoteRepository.kline(symbol, KlinePeriod.DAY, 120)) {
                            is ProviderResult.Success -> result.data
                            is ProviderResult.Stale -> result.data
                            else -> emptyList()
                        }
                        PendingOrderHistory(intraday = intraday, daily = daily, fromDate = fromDate)
                    }
                }
            }
        }
    }

    /** 外汇强平巡检：开市期间按轮询节奏检查保证金水平，< 50% 自动强平。 */
    private fun startFxStopOutWatcher() {
        applicationScope.launch {
            while (true) {
                val interval = runCatching { quoteRepository.currentPollIntervalMillis() }
                    .getOrDefault(0L)
                if (interval <= 0L) {
                    delay(WAITER_IDLE_MILLIS)
                    continue
                }
                delay(interval)
                val positions = runCatching {
                    tradingRepository.observeFxPositions().first()
                }.getOrDefault(emptyList())
                if (positions.isEmpty()) continue
                val symbols = positions
                    .map { position -> Symbol(Market.FX, position.instrument.pair) }
                    .distinct()
                val quoteMap = runCatching {
                    when (val result = quoteRepository.quotes(symbols, force = false)) {
                        is ProviderResult.Success -> result.data
                        is ProviderResult.Stale -> result.data
                        else -> emptyMap()
                    }
                }.getOrDefault(emptyMap())
                if (quoteMap.isEmpty()) continue
                val midPrices = quoteMap.values.mapNotNull { quote ->
                    if (quote.latestPrice <= 0.0) return@mapNotNull null
                    val instrument = com.stocksim.app.core.model.FxInstruments
                        .fromPairOrNull(quote.symbol.code) ?: return@mapNotNull null
                    instrument.pair to FxPrice.fromBigDecimal(
                        java.math.BigDecimal.valueOf(quote.latestPrice),
                        instrument.priceScale
                    )
                }.toMap()
                val rates = runCatching { quoteRepository.fxRates() }.getOrNull()?.cny ?: emptyMap()
                if (midPrices.isEmpty()) continue
                runCatching { tradingRepository.evaluateFxStopOut(midPrices, rates) }
            }
        }
    }

    private companion object {
        const val WAITER_IDLE_MILLIS = 60_000L
    }
}
