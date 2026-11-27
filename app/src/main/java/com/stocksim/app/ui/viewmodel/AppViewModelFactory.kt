package com.stocksim.app.ui.viewmodel

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.stocksim.app.di.AppContainer

/**
 * 全 App 唯一的 ViewModel 工厂：只依赖 AppContainer 暴露的 repository 接口。
 * 断点变化/旋转只是重组，不会重建这些 ViewModel，因此不会重复拉全量数据。
 */
object AppViewModelFactory {

    fun create(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            QuotesViewModel(
                quoteRepository = container.quoteRepository,
                settingsRepository = container.settingsRepository
            )
        }
        initializer {
            DetailViewModel(quoteRepository = container.quoteRepository)
        }
        initializer {
            TradeViewModel(
                tradingRepository = container.tradingRepository,
                quoteRepository = container.quoteRepository,
                settingsRepository = container.settingsRepository
            )
        }
        initializer {
            PortfolioViewModel(
                tradingRepository = container.tradingRepository,
                quoteRepository = container.quoteRepository,
                settingsRepository = container.settingsRepository
            )
        }
        initializer {
            SettingsViewModel(
                settingsRepository = container.settingsRepository,
                tradingRepository = container.tradingRepository,
                providerId = container.quoteRepository.providerId
            )
        }
    }
}
