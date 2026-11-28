package com.stocksim.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stocksim.app.core.engine.EquityCurve
import com.stocksim.app.core.engine.EquityCurveBuilder
import com.stocksim.app.core.engine.EquityRange
import com.stocksim.app.core.engine.EquityStats
import com.stocksim.app.core.engine.PortfolioCalculator
import com.stocksim.app.core.engine.PortfolioSummary
import com.stocksim.app.core.model.AccountSnapshot
import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Fill
import com.stocksim.app.core.model.FxRates
import com.stocksim.app.core.model.FxTrade
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.Position
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.data.repo.QuoteRepository
import com.stocksim.app.data.repo.SettingsRepository
import com.stocksim.app.data.repo.TradingRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode

/** 持仓占比条目；颜色由屏幕层按主题决定，ViewModel 只提供数据。 */
data class AllocationItem(
    val label: String,
    val value: Money,
    val percent: Double
)

data class PortfolioUiState(
    val account: AccountState? = null,
    val positions: List<Position> = emptyList(),
    val fills: List<Fill> = emptyList(),
    val quotes: Map<Symbol, Quote> = emptyMap(),
    val fxRate: BigDecimal? = null,
    val fxRates: FxRates? = null,
    val fxTrades: List<FxTrade> = emptyList(),
    val fxTrading: Boolean = false,
    val message: String? = null,
    val range: EquityRange = EquityRange.MONTH,
    val summary: PortfolioSummary? = null,
    val curve: EquityCurve = EquityCurve(points = emptyList()),
    val stats: EquityStats? = null,
    val allocation: List<AllocationItem> = emptyList(),
    val winRatePercent: Double? = null,
    val tradeCount: Int = 0,
    val averageHoldDays: Double? = null,
    val recentFills: List<Fill> = emptyList(),
    val loading: Boolean = false,
    val nowMillis: Long = System.currentTimeMillis()
)

/** 资产页：账户 / 持仓 / 成交 四路数据 + 行情快照 + 汇率，汇总成组合视图。 */
class PortfolioViewModel(
    private val tradingRepository: TradingRepository,
    private val quoteRepository: QuoteRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val calculator = PortfolioCalculator()
    private val curveBuilder = EquityCurveBuilder()

    private val _uiState = MutableStateFlow(PortfolioUiState())
    val uiState: StateFlow<PortfolioUiState> = _uiState.asStateFlow()

    private var snapshots: List<AccountSnapshot> = emptyList()
    private var initialCapitalCny: Money = Money.ZERO
    private var initialCapitalUsd: Money = Money.ZERO
    private var screenActive = false
    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            combine(
                tradingRepository.observeAccount(),
                tradingRepository.observePositions(),
                tradingRepository.observeFills()
            ) { account, positions, fills ->
                Triple(account, positions, fills)
            }.collect { (account, positions, fills) ->
                _uiState.update { state ->
                    state.copy(
                        account = account,
                        positions = positions,
                        fills = fills,
                        recentFills = fills.sortedByDescending { fill -> fill.filledAt }.take(10),
                        tradeCount = fills.size,
                        winRatePercent = winRatePercent(fills),
                        averageHoldDays = averageHoldDays(positions),
                        nowMillis = System.currentTimeMillis()
                    )
                }
                recalculate()
                refreshMarket(force = false)
            }
        }
        viewModelScope.launch {
            tradingRepository.observeFxTrades().collect { trades ->
                _uiState.update { it.copy(fxTrades = trades) }
            }
        }
        viewModelScope.launch {
            tradingRepository.observeSnapshots().collect { list ->
                snapshots = list
                recalculate()
            }
        }
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                initialCapitalCny = settings.initialCashCny
                initialCapitalUsd = settings.initialCashUsd
                recalculate()
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(2_000)
                _uiState.update { it.copy(nowMillis = System.currentTimeMillis()) }
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(5_000)
                if (screenActive) {
                    refreshMarket(force = false)
                }
            }
        }
    }

    fun setActive(active: Boolean) {
        screenActive = active
        if (active && _uiState.value.quotes.isEmpty() && !_uiState.value.loading) {
            refresh(force = false)
        }
    }

    fun setRange(range: EquityRange) {
        if (range == _uiState.value.range) return
        _uiState.update { it.copy(range = range) }
        recalculate()
    }

    fun refresh(force: Boolean = true) {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(loading = true) }
            loadFxRate()
            refreshMarket(force)
            recalculate()
            _uiState.update { it.copy(loading = false, nowMillis = System.currentTimeMillis()) }
        }
    }

    private suspend fun loadFxRate() {
        val rates = runCatching { quoteRepository.fxRates() }.getOrNull()
        if (rates != null) {
            _uiState.update { it.copy(fxRates = rates, fxRate = rates.usdCny) }
            return
        }
        when (val result = quoteRepository.fxRate(Currency.CNY)) {
            is ProviderResult.Success -> _uiState.update { it.copy(fxRate = result.data) }
            else -> Unit
        }
    }

    /** 用人民币买入/卖出外币；金额文本以“外币单位”输入，例如 100 = 100 美元。 */
    fun tradeFx(currency: Currency, buy: Boolean, amountText: String) {
        if (_uiState.value.fxTrading) return
        val rates = _uiState.value.fxRates
        if (rates == null) {
            _uiState.update { it.copy(message = "暂无汇率，无法兑换（不做 1:1 折算）") }
            return
        }
        val amount = runCatching { Money.fromDecimal(amountText.trim(), currency) }.getOrNull()
        if (amount == null || amount <= Money.ZERO) {
            _uiState.update { it.copy(message = "请输入有效的兑换金额") }
            return
        }
        _uiState.update { it.copy(fxTrading = true) }
        viewModelScope.launch {
            val message = try {
                tradingRepository.tradeFx(currency, buy, amount, rates)
            } catch (error: Exception) {
                "兑换失败：${error.message ?: "未知错误"}"
            }
            _uiState.update { it.copy(fxTrading = false, message = message) }
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private suspend fun refreshMarket(force: Boolean) {
        val symbols = _uiState.value.positions.map { position -> position.symbol }.distinct()
        if (symbols.isEmpty()) return
        when (val result = quoteRepository.quotes(symbols, force)) {
            is ProviderResult.Success -> _uiState.update { state ->
                state.copy(quotes = state.quotes + result.data, nowMillis = System.currentTimeMillis())
            }
            is ProviderResult.Stale -> _uiState.update { state ->
                state.copy(quotes = state.quotes + result.data, nowMillis = System.currentTimeMillis())
            }
            else -> Unit
        }
    }

    private fun recalculate() {
        val state = _uiState.value
        val account = state.account
        val summary = account?.let { snapshot ->
            runCatching {
                calculator.compute(
                    snapshot,
                    state.quotes,
                    state.fxRate,
                    initialCapitalCny,
                    initialCapitalUsd,
                    fxCnyRates = state.fxRates?.let { rates ->
                        mapOf(
                            Currency.AUD to rates.audCny,
                            Currency.JPY to rates.jpyCny,
                            Currency.GBP to rates.gbpCny,
                            Currency.USD to rates.usdCny
                        )
                    } ?: emptyMap()
                )
            }.getOrNull()
        }
        val curve = runCatching {
            curveBuilder.build(snapshots, state.range)
        }.getOrNull() ?: EquityCurve(points = emptyList())
        val stats = runCatching { curveBuilder.stats(curve) }.getOrNull()
        val allocation = buildAllocation(state.positions, state.quotes, state.fxRate)
        _uiState.update {
            it.copy(
                summary = summary,
                curve = curve,
                stats = stats,
                allocation = allocation
            )
        }
    }

    private fun buildAllocation(
        positions: List<Position>,
        quotes: Map<Symbol, Quote>,
        fxRate: BigDecimal?
    ): List<AllocationItem> {
        val parts = positions.mapNotNull { position ->
            val quote = quotes[position.symbol] ?: return@mapNotNull null
            val price = quote.latestPrice
            if (price <= 0.0 || position.quantity <= 0) return@mapNotNull null
            val value = Money.fromDouble(price).times(position.quantity)
            val valueCny = if (position.marketCurrency == Currency.USD && fxRate != null) {
                value.timesRate(fxRate)
            } else {
                value
            }
            val label = quote.name.ifBlank { position.symbol.code }
            label to valueCny
        }
        if (parts.isEmpty()) return emptyList()
        val total = parts.fold(Money.ZERO) { acc, part -> acc.plus(part.second) }
        if (total.isZero) {
            return parts.map { part -> AllocationItem(part.first, part.second, 0.0) }
        }
        val totalDecimal = total.toBigDecimal()
        return parts.map { part ->
            val percent = part.second.toBigDecimal()
                .divide(totalDecimal, 6, RoundingMode.HALF_UP)
                .multiply(BigDecimal(100))
                .toDouble()
            AllocationItem(part.first, part.second, percent)
        }
    }

    private fun winRatePercent(fills: List<Fill>): Double? {
        val closed = fills.filter { fill -> fill.realizedPnl != null }
        if (closed.isEmpty()) return null
        val wins = closed.count { fill -> fill.realizedPnl!!.isPositive }
        return wins * 100.0 / closed.size
    }

    private fun averageHoldDays(positions: List<Position>): Double? {
        if (positions.isEmpty()) return null
        val now = System.currentTimeMillis()
        val days = positions.map { position ->
            ((now - position.openedAt).coerceAtLeast(0L)) / 86_400_000.0
        }
        return days.average()
    }
}
