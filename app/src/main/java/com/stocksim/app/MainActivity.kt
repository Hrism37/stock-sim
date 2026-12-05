package com.stocksim.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.stocksim.app.core.model.ThemeMode
import com.stocksim.app.ui.app.StockSimApp
import com.stocksim.app.ui.theme.StockSimTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as StockSimApplication).container
        setContent {
            val settings by container.settingsRepository.settings.collectAsState()
            val darkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            StockSimTheme(darkTheme = darkTheme, priceColorMode = settings.priceColorMode) {
                StockSimApp()
            }
        }
    }
}
