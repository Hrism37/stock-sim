package com.stocksim.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.data.provider.dataOrNull
import com.stocksim.app.data.repo.QuoteRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DetailTab(val label: String) {
    INTRADAY("分时"),
    DAY("日K"),
    WEEK("周K"),
    MONTH("月K");

    val period: KlinePeriod
        get() = when (this) {
            DAY -> KlinePeriod.DAY
            WEEK -> KlinePeriod.WEEK
            MONTH -> KlinePeriod.MONTH
            INTRADAY -> KlinePeriod.DAY
        }
}

data class DetailUiState(
    val symbol: Symbol? = null,
    val quote: Quote? = null,
    val quoteResult: ProviderResult<Map<Symbol, Quote>>? = null,
    val tab: DetailTab = DetailTab.INTRADAY,
    val candles: List<Candle> = emptyList(),
    val candleResult: ProviderResult<List<Candle>>? = null,
    val intraday: List<MinutePoint> = emptyList(),
    val intradayResult: ProviderResult<List<MinutePoint>>? = null,
    val loading: Boolean = false,
    val nowMillis: Long = System.currentTimeMillis()
)

class DetailViewModel(
    private val quoteRepository: QuoteRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DetailUiState())
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    private var screenActive = false
    private var lastRefreshAt = 0L

    fun setActive(active: Boolean) {
        screenActive = active
        if (active && System.currentTimeMillis() - lastRefreshAt > 3_000L) refresh(force = false)
    }

    /** 选中标的：同一只且已有报价时只刷新，不重建数据。 */
    fun select(symbol: Symbol) {
        val current = _uiState.value
        if (current.symbol == symbol && current.quote != null) {
            if (System.currentTimeMillis() - lastRefreshAt > 3_000L) refresh(force = false)
            return
        }
        _uiState.update {
            it.copy(
                symbol = symbol,
                quote = null,
                quoteResult = null,
                candles = emptyList(),
                candleResult = null,
                intraday = emptyList(),
                intradayResult = null
            )
        }
        refresh(force = false)
    }

    fun setTab(tab: DetailTab) {
        if (_uiState.value.tab == tab) return
        _uiState.update { it.copy(tab = tab) }
        _uiState.value.symbol?.let { symbol ->
            viewModelScope.launch { loadChart(symbol, tab, force = false) }
        }
    }

    fun refresh(force: Boolean = true) {
        val symbol = _uiState.value.symbol ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true) }
            try {
                val result = quoteRepository.quotes(listOf(symbol), force)
                _uiState.update { state ->
                    state.copy(
                        quoteResult = result,
                        quote = result.dataOrNull()?.get(symbol) ?: state.quote,
                        nowMillis = System.currentTimeMillis()
                    )
                }
                loadChart(symbol, _uiState.value.tab, force)
            } finally {
                _uiState.update { it.copy(loading = false) }
                lastRefreshAt = System.currentTimeMillis()
            }
        }
    }

    private suspend fun loadChart(symbol: Symbol, tab: DetailTab, force: Boolean) {
        if (tab == DetailTab.INTRADAY) {
            val result = quoteRepository.intraday(symbol)
            _uiState.update { state ->
                state.copy(intradayResult = result, intraday = result.dataOrNull() ?: state.intraday)
            }
        } else {
            val result = quoteRepository.kline(symbol, tab.period, 320)
            _uiState.update { state ->
                state.copy(candleResult = result, candles = result.dataOrNull() ?: state.candles)
            }
        }
    }

    /** 图表滑到最左请求更早历史：向 repository 要更多根。 */
    fun loadMoreHistory() {
        val symbol = _uiState.value.symbol ?: return
        val tab = _uiState.value.tab
        if (tab == DetailTab.INTRADAY) return
        viewModelScope.launch {
            val result = quoteRepository.kline(symbol, tab.period, 640)
            _uiState.update { state ->
                state.copy(candleResult = result, candles = result.dataOrNull() ?: state.candles)
            }
        }
    }
}
