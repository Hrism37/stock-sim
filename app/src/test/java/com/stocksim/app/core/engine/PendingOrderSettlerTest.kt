package com.stocksim.app.core.engine

import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.Order
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.OrderStatus
import com.stocksim.app.core.model.OrderType
import com.stocksim.app.core.model.Symbol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingOrderSettlerTest {

    private val symbol = Symbol(Market.ASHARE, "600519")

    private fun order(
        side: OrderSide,
        type: OrderType,
        limit: Money? = null
    ) = Order(
        id = 1L,
        symbol = symbol,
        side = side,
        quantity = 100,
        orderType = type,
        limitPrice = limit,
        status = OrderStatus.PENDING,
        createdAt = 1_700_000_000_000L
    )

    private fun point(time: String, price: Double) = MinutePoint(time, price, 0L, 0.0)

    private fun day(date: String, open: Double, high: Double, low: Double, close: Double) =
        Candle(date = date, open = open, close = close, high = high, low = low, volume = 0L)

    @Test
    fun marketPreorderFillsAtFirstIntradayPoint() {
        val decision = PendingOrderSettler.decide(
            order = order(OrderSide.BUY, OrderType.MARKET),
            intraday = listOf(point("0930", 1_500.0), point("0931", 1_510.0)),
            daily = emptyList()
        )
        assertEquals(Money.fromDecimal("1500.00", Currency.CNY), decision?.price)
    }

    @Test
    fun marketPreorderWithoutIntradayUsesFirstDailyOpen() {
        val decision = PendingOrderSettler.decide(
            order = order(OrderSide.BUY, OrderType.MARKET),
            intraday = emptyList(),
            daily = listOf(
                day("2026-11-20", 1400.0, 1420.0, 1390.0, 1410.0),
                day("2026-11-21", 1500.0, 1510.0, 1490.0, 1500.0)
            ),
            fromDate = "2026-11-21"
        )
        assertEquals(Money.fromDecimal("1500.00", Currency.CNY), decision?.price)
    }

    @Test
    fun limitBuyFillsAtLimitWhenTouchedIntraday() {
        val decision = PendingOrderSettler.decide(
            order = order(OrderSide.BUY, OrderType.LIMIT, Money.fromDecimal("1480.00", Currency.CNY)),
            intraday = listOf(point("0930", 1500.0), point("1000", 1479.0)),
            daily = emptyList()
        )
        assertEquals(Money.fromDecimal("1480.00", Currency.CNY), decision?.price)
    }

    @Test
    fun limitSellFillsAtLimitWhenTouchedIntraday() {
        val decision = PendingOrderSettler.decide(
            order = order(OrderSide.SELL, OrderType.LIMIT, Money.fromDecimal("1520.00", Currency.CNY)),
            intraday = listOf(point("0930", 1500.0), point("1030", 1525.0)),
            daily = emptyList()
        )
        assertEquals(Money.fromDecimal("1520.00", Currency.CNY), decision?.price)
    }

    @Test
    fun limitBuyNotTouchedStaysPending() {
        val decision = PendingOrderSettler.decide(
            order = order(OrderSide.BUY, OrderType.LIMIT, Money.fromDecimal("1400.00", Currency.CNY)),
            intraday = listOf(point("0930", 1500.0), point("1030", 1480.0)),
            daily = emptyList()
        )
        assertNull(decision)
    }

    @Test
    fun limitFallsBackToDailyRange() {
        val decision = PendingOrderSettler.decide(
            order = order(OrderSide.BUY, OrderType.LIMIT, Money.fromDecimal("1450.00", Currency.CNY)),
            intraday = emptyList(),
            daily = listOf(day("2026-11-20", 1500.0, 1520.0, 1440.0, 1500.0)),
            fromDate = "2026-11-19"
        )
        assertEquals(Money.fromDecimal("1450.00", Currency.CNY), decision?.price)
    }

    @Test
    fun candlesBeforeOrderDateAreIgnored() {
        // 委托之前那天的低点触及过限价，但委托之后没有 → 不应成交。
        val decision = PendingOrderSettler.decide(
            order = order(OrderSide.BUY, OrderType.LIMIT, Money.fromDecimal("1450.00", Currency.CNY)),
            intraday = emptyList(),
            daily = listOf(day("2026-11-18", 1500.0, 1520.0, 1440.0, 1500.0)),
            fromDate = "2026-11-19"
        )
        assertNull(decision)
    }

    @Test
    fun emptyHistoryReturnsNull() {
        assertNull(
            PendingOrderSettler.decide(
                order = order(OrderSide.BUY, OrderType.MARKET),
                intraday = emptyList(),
                daily = emptyList()
            )
        )
        assertNull(
            PendingOrderSettler.decide(
                order = order(OrderSide.BUY, OrderType.LIMIT, Money.fromDecimal("1.00", Currency.CNY)),
                intraday = emptyList(),
                daily = emptyList()
            )
        )
    }
}
