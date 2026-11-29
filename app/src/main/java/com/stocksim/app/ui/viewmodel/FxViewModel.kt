package com.stocksim.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stocksim.app.core.engine.FxMarginEngine
import com.stocksim.app.core.engine.FxTradingEngine
import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FxInstrument
import com.stocksim.app.core.model.FxInstruments
import com.stocksim.app.core.model.FxPosition
import com.stocksim.app.core.model.FxPrice
import com.stocksim.app.core.model.FxRates
import com.stocksim.app.core.model.FxSide
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.data.provider.dataOrNull
import com.stocksim.app.data.repo.FxTradeOutcome
import com.stocksim.app.data.repo.QuoteRepository
import com.stocksim.app.data.repo.SettingsRepository
import com.stocksim.app.data.repo.TradingRepository
import java.math.BigDecimal
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 详情页 K 线周期（复用 [KlinePeriod]，UI 只显示中文标签）。 */
enum class FxPeriod(val label: String, val period: KlinePeriod) {
    DAY("日K", KlinePeriod.DAY),
    WEEK("周K", KlinePeriod.WEEK),
    MONTH("月K", KlinePeriod.MONTH)
}

data class FxPairUi(
    val instrument: FxInstrument,
    val quote: Quote?,
    val positions: Int
)

data class FxUiState(
    val pairs: List<FxPairUi> = emptyList(),
    val account: AccountState? = null,
    val positions: List<FxPosition> = emptyList(),
    val equity: Money? = null,
    val usedMargin: Money = Money.ZERO,
    val totalFloatingPnl: Money = Money.ZERO,
    val marginLevel: Int? = null,
    val fxRates: FxRates? = null,
    val quotes: Map<Symbol, Quote> = emptyMap(),
    val quotesResult: ProviderResult<Map<Symbol, Quote>>? = null,
    val loading: Boolean = false,
    val message: String? = null
)

data class FxDetailUiState(
    val pair: String? = null,
    val quote: Quote? = null,
    val quoteResult: ProviderResult<Map<Symbol, Quote>>? = null,
    val candles: List<Candle> = emptyList(),
    val candleResult: ProviderResult<List<Candle>>? = null,
    val period: FxPeriod = FxPeriod.DAY,
    val loading: Boolean = false,
    val message: String? = null,
    val leverage: Int = FxMarginEngine.DEFAULT_LEVERAGE,
    val positions: List<FxPosition> = emptyList()
)

/**
 * 外汇行情 + 详情 + 保证金交易。
 *
 * 账户结算币种是 CNY：权益、保证金水平都要求行情与汇率齐全，缺任何一项就给 null，UI 渲染 "—"。
 * 手数文本一律走 BigDecimal 换算成 microLots（0.01 手 = 10_000 microLots），不允许经过 Double。
 */
class FxViewModel(
    private val tradingRepository: TradingRepository,
    private val quoteRepository: QuoteRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(FxUiState())
    val uiState: StateFlow<FxUiState> = _uiState.asStateFlow()

    private val _detailState = MutableStateFlow(FxDetailUiState())
    val detailUiState: StateFlow<FxDetailUiState> = _detailState.asStateFlow()

    private var screenActive = false
    private var refreshing = false
    private var lastRefreshAt = 0L
    private var autoRefresh = true
    private var intervalMillis = 5_000L

    init {
        viewModelScope.launch {
            tradingRepository.observeAccount().collect { account ->
                _uiState.update { recalc(it.copy(account = account)) }
            }
        }
        viewModelScope.launch {
            tradingRepository.observeFxPositions().collect { positions ->
                _uiState.update { recalc(it.copy(positions = positions)) }
                _detailState.update { it.copy(positions = positions) }
            }
        }
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                autoRefresh = settings.autoRefreshEnabled
                intervalMillis = settings.refreshIntervalSeconds.coerceAtLeast(1) * 1_000L
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(1_000)
                if (!screenActive || !autoRefresh || refreshing) continue
                if (System.currentTimeMillis() - lastRefreshAt >= intervalMillis) {
                    refresh(force = false)
                }
            }
        }
    }

    fun setActive(active: Boolean) {
        screenActive = active
        if (active) refresh(force = false)
    }

    fun refresh(force: Boolean = false) {
        if (refreshing) return
        refreshing = true
        _uiState.update { it.copy(loading = true) }
        viewModelScope.launch {
            try {
                val rates = runCatching { quoteRepository.fxRates() }.getOrNull()
                val symbols = FxInstruments.ALL.map { instrument -> Symbol(Market.FX, instrument.pair) }
                val result = runCatching { quoteRepository.quotes(symbols, force) }
                    .getOrElse { error ->
                        ProviderResult.Failure(error.message ?: "外汇行情获取失败")
                    }
                val quotes = result.dataOrNull()
                    ?: runCatching { quoteRepository.cachedQuotes(symbols) }.getOrDefault(emptyMap())
                lastRefreshAt = System.currentTimeMillis()
                _uiState.update { state ->
                    recalc(
                        state.copy(
                            quotes = quotes,
                            quotesResult = result,
                            fxRates = rates ?: state.fxRates,
                            loading = false
                        )
                    )
                }
                _detailState.update { detail ->
                    val pair = detail.pair ?: return@update detail
                    val symbol = Symbol(Market.FX, pair)
                    detail.copy(
                        quote = quotes[symbol] ?: detail.quote,
                        quoteResult = result,
                        loading = false
                    )
                }
            } finally {
                refreshing = false
                _uiState.update { if (it.loading) it.copy(loading = false) else it }
            }
        }
    }

    // ------------------------------------------------------------------ 详情

    fun selectPair(pair: String) {
        val instrument = FxInstruments.fromPairOrNull(pair) ?: return
        val symbol = Symbol(Market.FX, instrument.pair)
        _detailState.update { detail ->
            detail.copy(
                pair = instrument.pair,
                quote = _uiState.value.quotes[symbol] ?: detail.quote,
                candles = emptyList(),
                candleResult = null,
                loading = true
            )
        }
        viewModelScope.launch {
            val result = runCatching { quoteRepository.quotes(listOf(symbol), true) }
                .getOrElse { error -> ProviderResult.Failure(error.message ?: "行情获取失败") }
            _detailState.update { detail ->
                detail.copy(
                    quote = result.dataOrNull()?.get(symbol) ?: detail.quote,
                    quoteResult = result
                )
            }
        }
        loadCandles(instrument.pair, _detailState.value.period)
    }

    fun setPeriod(period: FxPeriod) {
        _detailState.update { it.copy(period = period) }
        _detailState.value.pair?.let { pair -> loadCandles(pair, period) }
    }

    fun setLeverage(leverage: Int) {
        if (leverage !in FxMarginEngine.LEVERAGES) return
        _detailState.update { it.copy(leverage = leverage) }
    }

    /** 详情页下单入口：用当前选中 pair 与杠杆。 */
    fun open(side: FxSide, lotsText: String) {
        val pair = _detailState.value.pair ?: return
        _detailState.update { it.copy(message = null) }
        openPosition(pair, side, lotsText, _detailState.value.leverage)
    }

    // ------------------------------------------------------------------ 下单 / 平仓

    fun openPosition(pair: String, side: FxSide, lotsText: String, leverage: Int) {
        val instrument = FxInstruments.fromPairOrNull(pair) ?: return
        if (leverage !in FxMarginEngine.LEVERAGES) {
            publishMessage("杠杆不在可选范围内")
            return
        }
        val microLots = parseMicroLots(lotsText)
        if (microLots == null) {
            publishMessage("手数格式不正确：需为 0.01 手的整数倍（如 0.10）")
            return
        }
        val symbol = Symbol(Market.FX, instrument.pair)
        val quote = _uiState.value.quotes[symbol] ?: _detailState.value.quote
        if (quote == null || quote.latestPrice <= 0.0) {
            publishMessage("暂无 ${instrument.pair} 行情，无法下单")
            return
        }
        val midPrice = FxPrice.fromBigDecimal(BigDecimal.valueOf(quote.latestPrice), instrument.priceScale)
        val quoteToAccount = _uiState.value.fxRates?.rateFor(instrument.quote)
        if (instrument.quote != Currency.CNY && quoteToAccount == null) {
            publishMessage("缺少 ${instrument.quote.code}→CNY 汇率，暂无法开仓")
            return
        }
        viewModelScope.launch {
            val outcome = runCatching {
                tradingRepository.openFxPosition(
                    pair = instrument.pair,
                    side = side,
                    microLots = microLots,
                    leverage = leverage,
                    midPrice = midPrice,
                    quoteToAccount = quoteToAccount
                )
            }.getOrElse { error ->
                FxTradeOutcome.Failure(error.message ?: "开仓失败：网络或数据异常")
            }
            publishMessage(outcome.message)
            refresh(force = true)
        }
    }

    fun closePosition(id: Long) {
        val position = _uiState.value.positions.firstOrNull { it.id == id }
            ?: _detailState.value.positions.firstOrNull { it.id == id }
        if (position == null) {
            publishMessage("持仓不存在，可能已被平仓")
            return
        }
        val instrument = position.instrument
        val symbol = Symbol(Market.FX, instrument.pair)
        val quote = _uiState.value.quotes[symbol]
        if (quote == null || quote.latestPrice <= 0.0) {
            publishMessage("暂无 ${instrument.pair} 行情，无法平仓")
            return
        }
        val midPrice = FxPrice.fromBigDecimal(BigDecimal.valueOf(quote.latestPrice), instrument.priceScale)
        val quoteToAccount = _uiState.value.fxRates?.rateFor(instrument.quote)
        if (instrument.quote != Currency.CNY && quoteToAccount == null) {
            publishMessage("缺少 ${instrument.quote.code}→CNY 汇率，暂无法平仓")
            return
        }
        viewModelScope.launch {
            val outcome = runCatching {
                tradingRepository.closeFxPosition(
                    id = id,
                    midPrice = midPrice,
                    quoteToAccount = quoteToAccount
                )
            }.getOrElse { error ->
                FxTradeOutcome.Failure(error.message ?: "平仓失败：网络或数据异常")
            }
            publishMessage(outcome.message)
            refresh(force = true)
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
        _detailState.update { it.copy(message = null) }
    }

    // ------------------------------------------------------------------ 内部

    private fun loadCandles(pair: String, period: FxPeriod) {
        viewModelScope.launch {
            _detailState.update { it.copy(loading = true) }
            val result = runCatching {
                quoteRepository.kline(Symbol(Market.FX, pair), period.period, 240)
            }.getOrElse { error ->
                ProviderResult.Failure(error.message ?: "K 线获取失败")
            }
            _detailState.update { detail ->
                detail.copy(
                    candles = result.dataOrNull().orEmpty(),
                    candleResult = result,
                    loading = false
                )
            }
        }
    }

    private fun publishMessage(message: String) {
        _uiState.update { it.copy(message = message) }
        _detailState.update { it.copy(message = message) }
    }

    /** "0.10" -> 100_000 microLots；非 0.01 手整数倍 / 格式错误返回 null。 */
    private fun parseMicroLots(lotsText: String): Long? {
        val value = lotsText.trim().replace(",", "").toBigDecimalOrNull() ?: return null
        if (value.signum() <= 0) return null
        val scaled = value.multiply(BigDecimal.valueOf(FxMarginEngine.MICRO_LOTS_PER_LOT))
        if (scaled.stripTrailingZeros().scale() > 0) return null
        val microLots = scaled.toLong()
        if (microLots < FxMarginEngine.MIN_MICRO_LOTS) return null
        if (microLots % FxMarginEngine.STEP_MICRO_LOTS != 0L) return null
        return microLots
    }

    private fun recalc(state: FxUiState): FxUiState {
        val usedMargin = Money(state.positions.sumOf { position -> position.margin.minorUnits })
        val quotesMap = HashMap<String, FxPrice>()
        state.quotes.forEach { (symbol, quote) ->
            if (symbol.market != Market.FX || quote.latestPrice <= 0.0) return@forEach
            val instrument = FxInstruments.fromPairOrNull(symbol.code) ?: return@forEach
            quotesMap[instrument.pair] =
                FxPrice.fromBigDecimal(BigDecimal.valueOf(quote.latestPrice), instrument.priceScale)
        }
        val ratesMap: Map<Currency, BigDecimal?> = state.fxRates?.cny ?: emptyMap()
        val totalFloatingPnl = state.positions.fold(Money.ZERO) { acc, position ->
            val mid = quotesMap[position.instrument.pair] ?: return@fold acc
            val rate = state.fxRates?.rateFor(position.instrument.quote) ?: return@fold acc
            val bid = FxMarginEngine.bidPrice(mid, position.instrument)
            val ask = FxMarginEngine.askPrice(mid, position.instrument)
            val pnl = FxMarginEngine.floatingPnl(position, bid, ask, rate) ?: return@fold acc
            acc.plus(pnl)
        }
        val equity = state.account?.let { account ->
            runCatching {
                FxTradingEngine.accountEquity(account, state.positions, quotesMap, ratesMap)
            }.getOrNull()
        }
        val marginLevel = equity?.let { value ->
            FxMarginEngine.marginLevel(value, usedMargin)
        }
        val pairs = FxInstruments.ALL.map { instrument ->
            FxPairUi(
                instrument = instrument,
                quote = state.quotes[Symbol(Market.FX, instrument.pair)],
                positions = state.positions.count { position -> position.instrument.pair == instrument.pair }
            )
        }
        return state.copy(
            pairs = pairs,
            usedMargin = usedMargin,
            totalFloatingPnl = totalFloatingPnl,
            equity = equity,
            marginLevel = marginLevel
        )
    }
}
