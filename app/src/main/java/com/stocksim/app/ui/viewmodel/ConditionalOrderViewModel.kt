package com.stocksim.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stocksim.app.core.model.ConditionalOrder
import com.stocksim.app.core.model.ConditionalOrderType
import com.stocksim.app.core.model.ConditionalOrderStatus
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.data.provider.dataOrNull
import com.stocksim.app.data.repo.ConditionalOrderRepository
import com.stocksim.app.data.repo.QuoteRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal

data class ConditionalOrdersUiState(
    val orders: List<ConditionalOrder> = emptyList(),
    val quotes: Map<Symbol, Quote> = emptyMap(),
    val loading: Boolean = false,
    val message: String? = null,
    val nowMillis: Long = System.currentTimeMillis()
)

/**
 * 条件单列表：仓库 Flow 推送后自动刷新，行情只用来补标的名和现价。
 * 取消失败（已触发/不存在）给出明确文案，不静默。
 */
class ConditionalOrderViewModel(
    private val conditionalOrderRepository: ConditionalOrderRepository,
    private val quoteRepository: QuoteRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ConditionalOrdersUiState())
    val uiState: StateFlow<ConditionalOrdersUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            conditionalOrderRepository.observeAll().collect { orders ->
                _uiState.update {
                    it.copy(orders = sortOrders(orders), nowMillis = System.currentTimeMillis())
                }
                loadQuotes(force = false)
            }
        }
    }

    fun refresh(force: Boolean = false) {
        loadQuotes(force = force)
    }

    fun cancel(orderId: Long) {
        viewModelScope.launch {
            val order = _uiState.value.orders.firstOrNull { it.id == orderId }
            val label = order?.let { "${it.symbol.code} ${it.type.label}" } ?: "条件单"
            val cancelled = runCatching { conditionalOrderRepository.cancel(orderId) }
                .getOrDefault(false)
            _uiState.update {
                it.copy(
                    message = if (cancelled) {
                        "已取消 $label"
                    } else {
                        "取消失败：条件单可能已触发或不存在"
                    }
                )
            }
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun loadQuotes(force: Boolean) {
        val symbols = _uiState.value.orders.map { order -> order.symbol }.distinct()
        if (symbols.isEmpty()) {
            _uiState.update { it.copy(loading = false) }
            return
        }
        _uiState.update { it.copy(loading = true) }
        viewModelScope.launch {
            val result = runCatching { quoteRepository.quotes(symbols, force) }
                .getOrElse { error ->
                    ProviderResult.Failure(error.message ?: "行情获取失败")
                }
            val quotes = result.dataOrNull()
                ?: runCatching { quoteRepository.cachedQuotes(symbols) }.getOrDefault(emptyMap())
            _uiState.update {
                it.copy(quotes = quotes, loading = false, nowMillis = System.currentTimeMillis())
            }
        }
    }

    /**
     * 保存三条价格线（空字符串表示删除该线）。
     *
     * 价格用 BigDecimal 直传仓库，不在 UI 层做 Double 转换，避免 5 位小数被截断。
     */
    fun saveLines(
        symbol: Symbol,
        buyEntry: String?,
        stopLoss: String?,
        takeProfit: String?,
        quantity: Long
    ) {
        val buy = parsePrice(buyEntry)
        val stop = parsePrice(stopLoss)
        val take = parsePrice(takeProfit)
        if (buyEntry?.isNotBlank() == true && buy == null) {
            _uiState.update { it.copy(message = "买入线价格格式不正确") }
            return
        }
        if (stopLoss?.isNotBlank() == true && stop == null) {
            _uiState.update { it.copy(message = "止损线价格格式不正确") }
            return
        }
        if (takeProfit?.isNotBlank() == true && take == null) {
            _uiState.update { it.copy(message = "止盈线价格格式不正确") }
            return
        }
        if (buy == null && stop == null && take == null) {
            _uiState.update { it.copy(message = "至少设置一条价格线") }
            return
        }
        viewModelScope.launch {
            val message = runCatching {
                conditionalOrderRepository.saveLines(symbol, buy, stop, take, quantity.toInt())
            }.getOrElse { error ->
                "保存失败：${error.message ?: "未知错误"}"
            }
            _uiState.update { it.copy(message = message) }
        }
    }

    private fun parsePrice(text: String?): BigDecimal? {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val value = trimmed.toBigDecimalOrNull() ?: return null
        if (value.signum() <= 0) return null
        return value
    }

    private fun sortOrders(orders: List<ConditionalOrder>): List<ConditionalOrder> =
        orders.sortedWith(
            compareBy<ConditionalOrder> { order ->
                if (order.status == ConditionalOrderStatus.ACTIVE) 0 else 1
            }.thenByDescending { order -> order.createdAt }
        )
}
