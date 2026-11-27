package com.stocksim.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.data.provider.dataOrNull
import com.stocksim.app.data.repo.QuoteRepository
import com.stocksim.app.data.repo.SettingsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class SearchUiState(
    val keyword: String = "",
    val result: ProviderResult<List<Symbol>>? = null,
    val searching: Boolean = false
)

data class QuotesUiState(
    val watchlist: List<Symbol> = emptyList(),
    val quotes: Map<Symbol, Quote> = emptyMap(),
    val quotesResult: ProviderResult<Map<Symbol, Quote>>? = null,
    val indices: List<Quote> = emptyList(),
    val indicesResult: ProviderResult<List<Quote>>? = null,
    val sparklines: Map<String, List<Double>> = emptyMap(),
    val refreshing: Boolean = false,
    val nowMillis: Long = System.currentTimeMillis(),
    val search: SearchUiState = SearchUiState()
) {
    fun quoteFor(symbol: Symbol): Quote? = quotes[symbol]
}

class QuotesViewModel(
    private val quoteRepository: QuoteRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(QuotesUiState())
    val uiState: StateFlow<QuotesUiState> = _uiState.asStateFlow()

    private var screenActive = false
    private var refreshing = false
    private var lastRefreshAt = 0L
    private var queryJob: Job? = null
    private val sparkLoading = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            quoteRepository.loadWatchlist()
            quoteRepository.watchlist.collect { symbols ->
                _uiState.update { it.copy(watchlist = symbols) }
                refresh(force = false)
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(2_000L)
                if (!screenActive) continue
                if (!settingsRepository.settings.value.autoRefreshEnabled) continue
                val interval = quoteRepository.currentPollIntervalMillis().coerceAtLeast(2_000L)
                if (System.currentTimeMillis() - lastRefreshAt >= interval) refresh(force = true)
            }
        }
    }

    fun setActive(active: Boolean) {
        screenActive = active
        if (active && System.currentTimeMillis() - lastRefreshAt > 3_000L) refresh(force = false)
    }

    fun refresh(force: Boolean = true) {
        viewModelScope.launch {
            if (refreshing) return@launch
            refreshing = true
            _uiState.update { it.copy(refreshing = true, nowMillis = System.currentTimeMillis()) }
            try {
                val symbols = _uiState.value.watchlist
                if (symbols.isNotEmpty()) {
                    val cached = quoteRepository.cachedQuotes(symbols)
                    if (cached.isNotEmpty()) {
                        _uiState.update { state -> state.copy(quotes = state.quotes + cached) }
                    }
                    val result = quoteRepository.quotes(symbols, force)
                    val fresh = result.dataOrNull()
                    _uiState.update { state ->
                        state.copy(
                            quotesResult = result,
                            quotes = if (fresh != null) state.quotes + fresh else state.quotes
                        )
                    }
                    fresh?.keys?.forEach { loadSparkline(it) }
                } else {
                    _uiState.update { state -> state.copy(quotesResult = ProviderResult.Empty("自选为空")) }
                }
                val indices = quoteRepository.indexQuotes()
                _uiState.update { state ->
                    state.copy(
                        indicesResult = indices,
                        indices = indices.dataOrNull() ?: state.indices
                    )
                }
            } finally {
                refreshing = false
                lastRefreshAt = System.currentTimeMillis()
                _uiState.update { it.copy(refreshing = false, nowMillis = System.currentTimeMillis()) }
            }
        }
    }

    private fun loadSparkline(symbol: Symbol) {
        if (_uiState.value.sparklines.containsKey(symbol.key) || !sparkLoading.add(symbol.key)) return
        viewModelScope.launch {
            try {
                val result = quoteRepository.kline(symbol, KlinePeriod.DAY, 30)
                val closes = result.dataOrNull()?.map { candle -> candle.close }.orEmpty()
                if (closes.size >= 2) {
                    _uiState.update { state -> state.copy(sparklines = state.sparklines + (symbol.key to closes)) }
                }
            } finally {
                sparkLoading.remove(symbol.key)
            }
        }
    }

    fun updateSearchKeyword(keyword: String) {
        queryJob?.cancel()
        _uiState.update { it.copy(search = it.search.copy(keyword = keyword)) }
        if (keyword.isBlank()) {
            _uiState.update { it.copy(search = SearchUiState(keyword = keyword)) }
            return
        }
        queryJob = viewModelScope.launch {
            delay(300L)
            _uiState.update { it.copy(search = it.search.copy(searching = true)) }
            val result = quoteRepository.search(keyword.trim())
            _uiState.update { it.copy(search = it.search.copy(result = result, searching = false)) }
        }
    }

    fun clearSearch() {
        queryJob?.cancel()
        _uiState.update { it.copy(search = SearchUiState()) }
    }

    fun addToWatchlist(symbol: Symbol) {
        viewModelScope.launch {
            quoteRepository.addToWatchlist(symbol)
            refresh(force = false)
        }
    }

    fun removeFromWatchlist(symbol: Symbol) {
        viewModelScope.launch {
            quoteRepository.removeFromWatchlist(symbol)
            _uiState.update { state -> state.copy(quotes = state.quotes - symbol) }
        }
    }
}
