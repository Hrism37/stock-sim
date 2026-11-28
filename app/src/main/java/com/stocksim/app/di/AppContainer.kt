package com.stocksim.app.di

import android.content.Context
import com.stocksim.app.core.engine.PaperTradingEngine
import com.stocksim.app.core.model.Market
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
        )
    }

    private companion object {
        const val WAITER_IDLE_MILLIS = 60_000L
    }
}
