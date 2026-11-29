package com.stocksim.app.ui.viewmodel

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.stocksim.app.di.AppContainer

object AppViewModelFactory {

    fun create(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
        initializer {
            QuotesViewModel(
                container.quoteRepository,
                container.settingsRepository
            )
        }
        initializer {
            DetailViewModel(
                container.quoteRepository
            )
        }
        initializer {
            TradeViewModel(
                container.tradingRepository,
                container.quoteRepository,
                container.settingsRepository
            )
        }
        initializer {
            PortfolioViewModel(
                container.tradingRepository,
                container.quoteRepository,
                container.settingsRepository
            )
        }
        initializer {
            SettingsViewModel(
                container.settingsRepository,
                container.tradingRepository,
                container.quoteRepository.providerId
            )
        }
        initializer {
            FxViewModel(
                container.tradingRepository,
                container.quoteRepository,
                container.settingsRepository
            )
        }
        initializer {
            ConditionalOrderViewModel(
                container.conditionalOrderRepository,
                container.quoteRepository
            )
        }
    }
}
