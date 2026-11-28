package com.stocksim.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stocksim.app.core.engine.OrderResult
import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.Fill
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.MoneyFormat
import com.stocksim.app.core.model.Order
import com.stocksim.app.core.model.OrderStatus
import com.stocksim.app.core.model.PlaceOrderRequest
import com.stocksim.app.core.model.Position
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.data.provider.dataOrNull
import com.stocksim.app.data.repo.QuoteRepository
import com.stocksim.app.data.repo.SettingsRepository
import com.stocksim.app.data.repo.TradingRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TradeTab(val label: String) {
    POSITIONS("持仓"),
    ORDERS("委托"),
    FILLS("成交"),
    REALIZED("盈亏")
}

data class TradeUiState(
    val positions: List<Position> = emptyList(),
    val orders: List<Order> = emptyList(),
    val fills: List<Fill> = emptyList(),
    val account: AccountState? = null,
    val quotes: Map<Symbol, Quote> = emptyMap(),
    val quotesResult: ProviderResult<Map<Symbol, Quote>>? = null,
    val tab: TradeTab = TradeTab.POSITIONS,
    val ashareLotSize: Int = 100,
    val hkLotSize: Int = 100,
    val placing: Boolean = false,
    val message: String? = null,
    val nowMillis: Long = System.currentTimeMillis()
) {
    val pendingOrders: List<Order>
        get() = orders.filter { it.status == OrderStatus.PENDING }

    fun lotSizeFor(symbol: Symbol): Int = when (symbol.market) {
        Market.ASHARE -> ashareLotSize.coerceAtLeast(1)
        Market.HK -> hkLotSize.coerceAtLeast(1)
        Market.US -> 1
        Market.FX -> 1
    }
}

class TradeViewModel(
    private val tradingRepository: TradingRepository,
    private val quoteRepository: QuoteRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(TradeUiState())
    val uiState: StateFlow<TradeUiState> = _uiState.asStateFlow()

    private var refreshingQuotes = false

    init {
        viewModelScope.launch {
            combine(
                tradingRepository.observePositions(),
                tradingRepository.observeOrders(),
                tradingRepository.observeFills(),
                tradingRepository.observeAccount()
            ) { positions, orders, fills, account ->
                TradeSnapshot(positions, orders, fills, account)
            }.collect { snapshot ->
                _uiState.update {
                    it.copy(
                        positions = snapshot.positions,
                        orders = snapshot.orders,
                        fills = snapshot.fills,
                        account = snapshot.account,
                        nowMillis = System.currentTimeMillis()
                    )
                }
                refreshQuotes(force = false)
            }
        }
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update {
                    it.copy(
                        ashareLotSize = settings.ashareLotSize,
                        hkLotSize = settings.hkDefaultLotSize
                    )
                }
            }
        }
    }

    fun setTab(tab: TradeTab) {
        _uiState.update { it.copy(tab = tab) }
    }

    fun refreshQuotes(force: Boolean = true) {
        viewModelScope.launch {
            if (refreshingQuotes) return@launch
            refreshingQuotes = true
            try {
                val symbols = (_uiState.value.positions.map { it.symbol } + _uiState.value.orders.map { it.symbol })
                    .distinct()
                if (symbols.isEmpty()) return@launch
                val result = quoteRepository.quotes(symbols, force)
                val fresh = result.dataOrNull()
                _uiState.update { state ->
                    state.copy(
                        quotesResult = result,
                        quotes = if (fresh != null) state.quotes + fresh else state.quotes,
                        nowMillis = System.currentTimeMillis()
                    )
                }
            } finally {
                refreshingQuotes = false
            }
        }
    }

    fun placeOrder(request: PlaceOrderRequest, quote: Quote) {
        viewModelScope.launch {
            _uiState.update { it.copy(placing = true) }
            val result = try {
                tradingRepository.placeOrder(request, quote)
            } catch (t: Throwable) {
                null
            }
            val message = when (result) {
                null -> "下单失败：网络或数据异常"
                is OrderResult.Filled -> "已成交 ${result.fill.quantity} 股 @ " +
                    MoneyFormat.format(result.fill.price, request.symbol.market.currency)
                is OrderResult.Pending -> "委托已提交：" +
                    "${request.symbol.code} ${request.side.label} ${request.quantity} 股，等待触发"
                is OrderResult.Rejected -> "下单失败：${result.message}"
            }
            _uiState.update {
                it.copy(placing = false, message = message, nowMillis = System.currentTimeMillis())
            }
            refreshQuotes(force = true)
        }
    }

    fun cancelOrder(orderId: Long) {
        viewModelScope.launch {
            val ok = try {
                tradingRepository.cancelOrder(orderId)
            } catch (t: Throwable) {
                false
            }
            _uiState.update {
                it.copy(message = if (ok) "委托已撤销" else "撤单失败：委托可能已成交")
            }
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private data class TradeSnapshot(
        val positions: List<Position>,
        val orders: List<Order>,
        val fills: List<Fill>,
        val account: AccountState
    )
}
