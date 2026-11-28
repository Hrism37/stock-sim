package com.stocksim.app.core.rules

import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FeeConfig
import com.stocksim.app.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

class FxRulesTest {

    private val rules = FxRules()

    private fun ny(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, FxRules.ZONE).toInstant().toEpochMilli()

    private val symbol = Symbol(Market.FX, "USDJPY")

    @Test
    fun saturdayIsClosed() {
        val session = rules.sessionAt(ny(2026, 11, 28, 12))
        assertFalse(session.acceptsOrders)
        assertEquals(MarketPhase.CLOSED, session.phase)
    }

    @Test
    fun fridayAfterCloseAndSundayBeforeOpenAreClosed() {
        assertFalse(rules.sessionAt(ny(2026, 11, 27, 18)).acceptsOrders)
        assertFalse(rules.sessionAt(ny(2026, 11, 29, 12)).acceptsOrders)
    }

    @Test
    fun sundayAfterOpenAndWeekdaysAreContinuous() {
        assertTrue(rules.sessionAt(ny(2026, 11, 29, 18)).acceptsOrders)
        assertTrue(rules.sessionAt(ny(2026, 11, 30, 3)).continuousTrading)
        assertTrue(rules.isTradingDay(ny(2026, 12, 2, 23)))
    }

    @Test
    fun nextOpenIsSundaySeventeenNewYork() {
        val saturdayNoon = ny(2026, 11, 28, 12)
        assertEquals(ny(2026, 11, 29, 17), rules.nextOpenAt(saturdayNoon))
        assertTrue(rules.sessionHint(saturdayNoon).contains("下次开盘"))
    }

    @Test
    fun staleQuoteOlderThan36HoursIsSuspended() {
        val now = ny(2026, 12, 1, 10)
        val rulesNow = FxRules { now }
        val fresh = quote(fetchedAt = now - 60_000)
        val stale = quote(fetchedAt = now - 37L * 60 * 60 * 1000)
        assertFalse(rulesNow.isSuspended(fresh))
        assertTrue(rulesNow.isSuspended(stale))
    }

    @Test
    fun fxIsTPlusZeroAndHasNoPriceLimit() {
        assertFalse(rules.isTPlusOne())
        assertNull(rules.priceLimitPercent(symbol, "USDJPY"))
        assertNull(rules.limitUpPrice(100.0, symbol, "USDJPY"))
        assertEquals(1, rules.lotSize(symbol))
        assertEquals(Market.FX, rules.market)
    }

    @Test
    fun commissionPerStandardLotIsConfigurable() {
        val config = FeeConfig(fxCommissionPerLot = Money(5_000)) // ¥50 / 标准手
        assertEquals(Money(500), rules.commissionForMicroLots(100_000, config)) // 0.10 手
        assertEquals(Money.ZERO, rules.commissionForMicroLots(100_000, FeeConfig()))
        assertEquals(
            FeeBreakdown(Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO),
            rules.fees(OrderSide.BUY, Money(10_000), config)
        )
    }

    private fun quote(fetchedAt: Long): Quote = Quote(
        symbol = symbol,
        name = "美元/日元",
        latestPrice = 152.341,
        prevClose = 152.330,
        currency = Currency.JPY,
        fetchedAt = fetchedAt
    )
}
