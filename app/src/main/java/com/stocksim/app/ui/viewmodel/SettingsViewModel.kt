package com.stocksim.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.AppSettings
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.PriceColorMode
import com.stocksim.app.core.model.ThemeMode
import com.stocksim.app.data.repo.SettingsRepository
import com.stocksim.app.data.repo.TradingRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val providerId: String = "",
    val account: AccountState = AccountState(cashCny = Money.ZERO, cashUsd = Money.ZERO),
    val adjusting: Boolean = false,
    val resetting: Boolean = false,
    val confirmReset: Boolean = false,
    val message: String? = null
)

/** 设置页：读写 AppSettings，重置账户需要二次确认。 */
class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val tradingRepository: TradingRepository,
    private val providerId: String
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState(providerId = providerId))
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val _exportCsv = MutableStateFlow<String?>(null)
    val exportCsv: StateFlow<String?> = _exportCsv.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            tradingRepository.observeAccount().collect { account ->
                _uiState.update { it.copy(account = account) }
            }
        }
    }

    /** 手动调整现金：delta 为正=入金，为负=出金。 */
    fun adjustCash(currency: Currency, delta: Money) {
        if (_uiState.value.adjusting) return
        _uiState.update { it.copy(adjusting = true) }
        viewModelScope.launch {
            val message = try {
                tradingRepository.adjustCash(currency, delta)
            } catch (error: Exception) {
                "调整失败：${error.message ?: "未知错误"}"
            }
            _uiState.update { it.copy(adjusting = false, message = message) }
        }
    }

    fun setRefreshInterval(seconds: Int) {
        val safe = seconds.coerceIn(1, 60)
        update { it.copy(refreshIntervalSeconds = safe) }
    }

    fun setAutoRefresh(enabled: Boolean) {
        update { it.copy(autoRefreshEnabled = enabled) }
    }

    fun setPriceColorMode(mode: PriceColorMode) {
        update { it.copy(priceColorMode = mode) }
    }

    fun setThemeMode(mode: ThemeMode) {
        update { it.copy(themeMode = mode) }
    }

    fun setAshareLotSize(size: Int) {
        val safe = size.coerceAtLeast(1)
        update { it.copy(ashareLotSize = safe) }
    }

    fun setHkLotSize(size: Int) {
        val safe = size.coerceAtLeast(1)
        update { it.copy(hkDefaultLotSize = safe) }
    }

    fun setPriceLimitEnabled(enabled: Boolean) {
        update { it.copy(asharePriceLimitEnabled = enabled) }
    }

    fun requestReset() {
        _uiState.update { it.copy(confirmReset = true) }
    }

    fun cancelReset() {
        _uiState.update { it.copy(confirmReset = false) }
    }

    fun resetAccount() {
        if (_uiState.value.resetting) return
        _uiState.update { it.copy(resetting = true, confirmReset = false) }
        viewModelScope.launch {
            val message = try {
                tradingRepository.resetAccount()
                "账户已重置：持仓、委托、成交记录已清空"
            } catch (error: Exception) {
                "重置失败：${error.message ?: "未知错误"}"
            }
            _uiState.update { it.copy(resetting = false, message = message) }
        }
    }

    fun prepareExport() {
        viewModelScope.launch {
            val csv = try {
                tradingRepository.exportCsv()
            } catch (error: Exception) {
                null
            }
            if (csv.isNullOrBlank()) {
                _uiState.update { it.copy(message = "导出失败：无法生成 CSV") }
            } else {
                _exportCsv.value = csv
            }
        }
    }

    fun consumeExport() {
        _exportCsv.value = null
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            settingsRepository.update(transform)
        }
    }
}
