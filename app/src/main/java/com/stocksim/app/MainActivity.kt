package com.stocksim.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.stocksim.app.ui.app.StockSimApp
import com.stocksim.app.ui.theme.StockSimTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            StockSimTheme {
                StockSimApp()
            }
        }
    }
}
