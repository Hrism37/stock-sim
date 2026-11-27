package com.stocksim.app.core.model

enum class KlinePeriod(val label: String) {
    DAY("日K"),
    WEEK("周K"),
    MONTH("月K")
}

/** One OHLCV bar. [date] is exchange-local: yyyy-MM-dd. */
data class Candle(
    val date: String,
    val open: Double,
    val close: Double,
    val high: Double,
    val low: Double,
    val volume: Long,
    val amount: Double? = null
) {
    val isUp: Boolean get() = close >= open
    val changePercent: Double get() = if (open == 0.0) 0.0 else (close - open) / open * 100.0
}

/** One intraday minute point from the quote feed. */
data class MinutePoint(
    val time: String,
    val price: Double,
    val cumVolume: Long,
    val cumAmount: Double
)
