package com.stocksim.app.core.rules

import com.stocksim.app.core.model.FeeConfig
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol

enum class MarketPhase {
    CLOSED,
    PRE_OPEN,
    CALL_AUCTION,
    MORNING,
    LUNCH_BREAK,
    AFTERNOON,
    CLOSING_AUCTION
}

data class MarketSession(
    val phase: MarketPhase,
    val acceptsOrders: Boolean,
    /** True when the market is in continuous trading (used to pick the 5s poll cadence). */
    val continuousTrading: Boolean
)

data class FeeBreakdown(
    val commission: Money,
    val stampDuty: Money,
    val transferFee: Money,
    val total: Money
)

/**
 * Per-market trading rules. All time decisions use the exchange zone — never the
 * device default time zone.
 */
interface MarketRules {
    val market: Market

    fun lotSize(symbol: Symbol): Int

    fun isTPlusOne(): Boolean

    /** Null means the market has no price limit for that instrument. */
    fun priceLimitPercent(symbol: Symbol, name: String?): Double?

    fun limitUpPrice(prevClose: Double, symbol: Symbol, name: String?): Money?

    fun limitDownPrice(prevClose: Double, symbol: Symbol, name: String?): Money?

    fun isSuspended(quote: Quote): Boolean

    fun sessionAt(epochMillis: Long): MarketSession

    fun isTradingDay(epochMillis: Long): Boolean

    fun fees(side: OrderSide, amount: Money, config: FeeConfig): FeeBreakdown
}
