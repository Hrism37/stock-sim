package com.stocksim.app.core.engine

import com.stocksim.app.core.model.ConditionalOrder
import com.stocksim.app.core.model.ConditionalOrderStatus
import com.stocksim.app.core.model.ConditionalOrderType
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Symbol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** 第 9 轮前置：买入线 / 止损线 / 止盈线的触发语义。 */
class ConditionalOrderEvaluatorTest {

    private val symbol = Symbol(Market.ASHARE, "600519")

    private fun line(type: ConditionalOrderType, price: String, qty: Int = 100) =
        ConditionalOrder(symbol = symbol, type = type, triggerPrice = BigDecimal(price), quantity = qty)

    @Test
    fun buyEntryTriggersWhenPriceFallsToLine() {
        val buy = line(ConditionalOrderType.BUY_ENTRY, "1500.00")
        assertTrue(ConditionalOrderEvaluator.shouldTrigger(buy.type, buy.triggerPrice, BigDecimal("1499.99")))
        assertTrue(ConditionalOrderEvaluator.shouldTrigger(buy.type, buy.triggerPrice, BigDecimal("1500.00")))
        assertFalse(ConditionalOrderEvaluator.shouldTrigger(buy.type, buy.triggerPrice, BigDecimal("1500.01")))
    }

    @Test
    fun stopLossTriggersOnlyWhenLongBreaksDown() {
        val sl = line(ConditionalOrderType.STOP_LOSS, "1400.00")
        assertTrue(ConditionalOrderEvaluator.shouldTrigger(sl.type, sl.triggerPrice, BigDecimal("1399.00")))
        assertFalse(ConditionalOrderEvaluator.shouldTrigger(sl.type, sl.triggerPrice, BigDecimal("1401.00")))
        // 空头方向翻转：涨破止损线才触发
        assertTrue(
            ConditionalOrderEvaluator.shouldTrigger(
                sl.type, sl.triggerPrice, BigDecimal("1420.00"), longSide = false
            )
        )
    }

    @Test
    fun takeProfitTriggersWhenLongRallies() {
        val tp = line(ConditionalOrderType.TAKE_PROFIT, "1700.00")
        assertTrue(ConditionalOrderEvaluator.shouldTrigger(tp.type, tp.triggerPrice, BigDecimal("1700.01")))
        assertFalse(ConditionalOrderEvaluator.shouldTrigger(tp.type, tp.triggerPrice, BigDecimal("1699.99")))
    }

    @Test
    fun emptyPositionIgnoresStopLossAndTakeProfit() {
        val orders = listOf(
            line(ConditionalOrderType.STOP_LOSS, "1400.00"),
            line(ConditionalOrderType.TAKE_PROFIT, "1700.00")
        )
        // 没有持仓时，即使价格穿了止损线也不该卖出
        assertNull(
            ConditionalOrderEvaluator.selectToTrigger(orders, BigDecimal("1300.00"), hasPosition = false)
        )
    }

    @Test
    fun positionBlocksBuyEntryAndPrefersStopLoss() {
        val orders = listOf(
            line(ConditionalOrderType.BUY_ENTRY, "1500.00"),
            line(ConditionalOrderType.STOP_LOSS, "1450.00"),
            line(ConditionalOrderType.TAKE_PROFIT, "1600.00")
        )
        val picked = ConditionalOrderEvaluator.selectToTrigger(orders, BigDecimal("1440.00"), hasPosition = true)
        assertEquals(ConditionalOrderType.STOP_LOSS, picked?.type)
    }

    @Test
    fun cancelledLinesNeverTrigger() {
        val cancelled = line(ConditionalOrderType.STOP_LOSS, "1400.00")
            .copy(status = ConditionalOrderStatus.CANCELLED)
        assertNull(
            ConditionalOrderEvaluator.selectToTrigger(
                listOf(cancelled), BigDecimal("1300.00"), hasPosition = true
            )
        )
    }

    @Test
    fun oneRoundTriggersAtMostOneLine() {
        val orders = listOf(
            line(ConditionalOrderType.STOP_LOSS, "1450.00"),
            line(ConditionalOrderType.TAKE_PROFIT, "1400.00") // 两条都在 1440 命中：多头下止盈线 >= price 才触发
        )
        val picked = ConditionalOrderEvaluator.selectToTrigger(orders, BigDecimal("1440.00"), hasPosition = true)
        assertEquals(ConditionalOrderType.STOP_LOSS, picked?.type)
    }
}
