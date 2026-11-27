package com.stocksim.app

import android.app.Application
import com.stocksim.app.di.AppContainer

class StockSimApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
