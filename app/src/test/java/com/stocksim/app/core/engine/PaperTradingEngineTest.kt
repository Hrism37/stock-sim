package com.stocksim.app.core.engine

import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.FeeConfig
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.OrderStatus
import com.stocksim.app.core.model.OrderType
import com.stocksim.app.core.model.Position
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.core.rules.AshareRules
import com.stocksim.app.core.rules.HkRules
import com.stocksim.app.core.rules.UsRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 交易引擎单测：固定时钟、纯 JVM、不打网络。引擎永远由传入的 AccountState 驱动，
 * 测试里“次日可卖”通过把 availableQuantity 回补来模拟 repository 的日切。
 */
class PaperTradingEngineTest {

    private val ashare = Symbol(Market.ASHARE, "600519")
    private val growthBoard = Symbol(Market.ASHARE, "300750")
    private val stStock = Symbol(Market.ASHARE, "600000")
    private val us = Symbol(Market.US, "AAPL")

    /** 2026-11-27 是周五；A股是交易日，美股感恩节次日也是交易日。 */
    private val ashareNow: Long = millis("Asia/Shanghai", 2026, 11, 27, 10, 0)
    private val usNow: Long = millis("America/New_York", 2026, 11, 27, 10, 0)

    private fun millis(zone: String, year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute)
            .atZone(ZoneId.of(zone))
            .toInstant()
            .toEpochMilli()

    private fun engine(now: () -> Long): PaperTradingEngine =
        PaperTradingEngine(
            rulesProvider = { market ->
                when (market) {
                    Market.ASHARE -> AshareRules()
                    Market.US -> UsRules(now = now)
                    Market.HK -> HkRules(now = now)
                    Market.FX -> com.stocksim.app.core.rules.FxRules(now = now)
                }
            },
            feeConfigProvider = { FeeConfig() },
            now = now
        )

    private fun quote(
        symbol: Symbol,
        price: Double,
        prevClose: Double = price,
        name: String = "测试",
        suspended: Boolean = false
    ): Quote = Quote(
        symbol = symbol,
        name = name,
        latestPrice = price,
        prevClose = prevClose,
        suspended = suspended
    )

    private fun account(cashCny: Long = 1_000_000L, cashUsd: Long = 1_000_000L): AccountState =
        AccountState(Money(cashCny), Money(cashUsd))

    private fun accountWithPosition(
        symbol: Symbol,
        quantity: Int,
        available: Int = quantity,
        costTotal: Money = Money(100_000),
        cash: Money = Money(1_000_000)
    ): AccountState = AccountState(
        cashCny = cash,
        cashUsd = Money(1_000_000),
        positions = mapOf(
            symbol to Position(
                symbol = symbol,
                quantity = quantity,
                availableQuantity = available,
                costTotal = costTotal,
                realizedPnl = Money.ZERO,
                openedAt = ashareNow
            )
        )
    )

    private fun rollover(account: AccountState): AccountState =
        account.copy(
            positions = account.positions.mapValues { (_, position) ->
                position.copy(availableQuantity = position.quantity)
            }
        )

    private fun rejected(result: OrderResult): OrderResult.Rejected {
        assertTrue("期望被拒绝，实际 $result", result is OrderResult.Rejected)
        return result as OrderResult.Rejected
    }

    private fun filled(result: OrderResult): OrderResult.Filled {
        assertTrue("期望成交，实际 $result", result is OrderResult.Filled)
        return result as OrderResult.Filled
    }

    // ---------- A股：成交、费用、T+1 ----------

    @Test
    fun ashareMarketBuyChargesFeesAndFreezesForTPlusOne() {
        val engine = engine { ashareNow }
        val result = filled(
            engine.placeOrder(ashare, OrderSide.BUY, 100, OrderType.MARKET, null, quote(ashare, 10.00), account())
        )
        // 100 股 × 10.00 = 100_000 分；佣金 max(25,500)=500，过户费 1，无印花税 → 501
        assertEquals(Money(501), result.fill.fee)
        assertEquals(Money(899_499), result.account.cashCny)
        assertNull(result.fill.realizedPnl)
        assertEquals(OrderStatus.FILLED, result.order.status)

        val position = result.account.positions.getValue(ashare)
        assertEquals(100, position.quantity)
        assertEquals(0, position.availableQuantity) // T+1：当日买入不可卖
        assertEquals(Money(100_000), position.costTotal)
    }

    @Test
    fun ashareSameDaySellIsRejected() {
        val engine = engine { ashareNow }
        val bought = filled(
            engine.placeOrder(ashare, OrderSide.BUY, 100, OrderType.MARKET, null, quote(ashare, 10.00), account())
        )
        val sell = engine.placeOrder(
            ashare, OrderSide.SELL, 100, OrderType.MARKET, null, quote(ashare, 10.50, prevClose = 10.00), bought.account
        )
        assertEquals(RejectReason.INSUFFICIENT_POSITION, rejected(sell).reason)
    }

    @Test
    fun ashareNextDaySellRealisesProfit() {
        val engine = engine { ashareNow }
        val bought = filled(
            engine.placeOrder(ashare, OrderSide.BUY, 100, OrderType.MARKET, null, quote(ashare, 10.00), account())
        )
        val sell = filled(
            engine.placeOrder(
                ashare, OrderSide.SELL, 100, OrderType.MARKET, null,
                quote(ashare, 12.00, prevClose = 10.00), rollover(bought.account)
            )
        )
        // 120_000 - 500 佣金 - 60 印花税 - 1 过户费 = 119_439
        assertEquals(Money(119_439), sell.account.cashCny - bought.account.cashCny)
        assertEquals(Money(19_439), sell.fill.realizedPnl)
        assertEquals(Money(19_439), sell.account.realizedPnlCny)
        assertTrue(sell.account.positions.isEmpty())
    }

    @Test
    fun asharePartialSellKeepsAverageCost() {
        val engine = engine { ashareNow }
        val bought = filled(
            engine.placeOrder(ashare, OrderSide.BUY, 200, OrderType.MARKET, null, quote(ashare, 10.00), account())
        )
        // 200_000 成交额：佣金 500 + 过户费 2 = 502
        assertEquals(Money(799_498), bought.account.cashCny)

        val sell = filled(
            engine.placeOrder(
                ashare, OrderSide.SELL, 100, OrderType.MARKET, null,
                quote(ashare, 11.00, prevClose = 10.00), rollover(bought.account)
            )
        )
        val position = sell.account.positions.getValue(ashare)
        assertEquals(100, position.quantity)
        assertEquals(100, position.availableQuantity)
        assertEquals(Money(100_000), position.costTotal) // 200 股成本 200_000，卖出 100 股按比例减半
        assertEquals(Money(1_000), position.averageCost) // 成本单价不变（¥10.00）
        // 110_000 - 100_000 成本 - (500+55+1) 费用 = 9_444
        assertEquals(Money(9_444), sell.fill.realizedPnl)
    }

    @Test
    fun clearingAndRebuyingStartsNewPositionSegment() {
        var clock = ashareNow
        val engine = engine { clock }
        val firstBuy = filled(
            engine.placeOrder(ashare, OrderSide.BUY, 100, OrderType.MARKET, null, quote(ashare, 10.00), account())
        )
        val firstSegment = firstBuy.account.positions.getValue(ashare).segmentId

        val sell = filled(
            engine.placeOrder(
                ashare, OrderSide.SELL, 100, OrderType.MARKET, null,
                quote(ashare, 10.50, prevClose = 10.00), rollover(firstBuy.account)
            )
        )
        assertTrue(sell.account.positions.isEmpty())

        clock = ashareNow + 60_000
        val secondBuy = filled(
            engine.placeOrder(ashare, OrderSide.BUY, 100, OrderType.MARKET, null, quote(ashare, 10.00), sell.account)
        )
        val position = secondBuy.account.positions.getValue(ashare)
        assertEquals(100, position.quantity)
        assertEquals(0, position.availableQuantity)
        assertEquals(Money(100_000), position.costTotal)
        assertEquals(Money.ZERO, position.realizedPnl)
        assertTrue("清仓再买应开新仓位段", position.segmentId != firstSegment)
    }

    // ---------- A股：校验顺序与涨跌停 ----------

    @Test
    fun ashareOddLotIsRejected() {
        val engine = engine { ashareNow }
        val result = engine.placeOrder(ashare, OrderSide.BUY, 150, OrderType.MARKET, null, quote(ashare, 10.00), account())
        assertEquals(RejectReason.INVALID_LOT, rejected(result).reason)
    }

    @Test
    fun zeroQuantityIsRejected() {
        val engine = engine { ashareNow }
        val result = engine.placeOrder(ashare, OrderSide.BUY, 0, OrderType.MARKET, null, quote(ashare, 10.00), account())
        assertEquals(RejectReason.INVALID_ORDER, rejected(result).reason)
    }

    @Test
    fun limitOrderWithoutPriceIsRejected() {
        val engine = engine { ashareNow }
        val result = engine.placeOrder(ashare, OrderSide.BUY, 100, OrderType.LIMIT, null, quote(ashare, 10.00), account())
        assertEquals(RejectReason.INVALID_ORDER, rejected(result).reason)
    }

    @Test
    fun ashareLimitUpBlocksBuying() {
        val engine = engine { ashareNow }
        // 主板昨收 10.00 → 涨停 11.00
        val result = engine.placeOrder(ashare, OrderSide.BUY, 100, OrderType.MARKET, null, quote(ashare, 11.00, prevClose = 10.00), account())
        assertEquals(RejectReason.PRICE_LIMIT_UP, rejected(result).reason)
    }

    @Test
    fun ashareLimitDownBlocksSelling() {
        val engine = engine { ashareNow }
        val result = engine.placeOrder(
            ashare, OrderSide.SELL, 100, OrderType.MARKET, null,
            quote(ashare, 9.00, prevClose = 10.00), accountWithPosition(ashare, 100)
        )
        assertEquals(RejectReason.PRICE_LIMIT_DOWN, rejected(result).reason)
    }

    @Test
    fun stStockUsesFivePercentLimit() {
        val engine = engine { ashareNow }
        val buy = engine.placeOrder(
            stStock, OrderSide.BUY, 100, OrderType.MARKET, null,
            quote(stStock, 10.50, prevClose = 10.00, name = "*ST测试"), account()
        )
        assertEquals(RejectReason.PRICE_LIMIT_UP, rejected(buy).reason)

        val sell = engine.placeOrder(
            stStock, OrderSide.SELL, 100, OrderType.MARKET, null,
            quote(stStock, 9.50, prevClose = 10.00, name = "*ST测试"), accountWithPosition(stStock, 100)
        )
        assertEquals(RejectReason.PRICE_LIMIT_DOWN, rejected(sell).reason)
    }

    @Test
    fun growthBoardUsesTwentyPercentLimit() {
        val engine = engine { ashareNow }
        val buy = engine.placeOrder(
            growthBoard, OrderSide.BUY, 100, OrderType.MARKET, null,
            quote(growthBoard, 12.00, prevClose = 10.00), account()
        )
        assertEquals(RejectReason.PRICE_LIMIT_UP, rejected(buy).reason)

        val sell = engine.placeOrder(
            growthBoard, OrderSide.SELL, 100, OrderType.MARKET, null,
            quote(growthBoard, 8.00, prevClose = 10.00), accountWithPosition(growthBoard, 100)
        )
        assertEquals(RejectReason.PRICE_LIMIT_DOWN, rejected(sell).reason)
    }

    @Test
    fun suspendedSymbolIsRejected() {
        val engine = engine { ashareNow }
        val result = engine.placeOrder(
            ashare, OrderSide.BUY, 100, OrderType.MARKET, null,
            quote(ashare, 10.00, suspended = true), account()
        )
        assertEquals(RejectReason.SUSPENDED, rejected(result).reason)
    }

    @Test
    fun ordersOutsideSessionBecomePreorders() {
        val closedClock = millis("Asia/Shanghai", 2026, 11, 27, 20, 0)
        val ashareResult = engine { closedClock }
            .placeOrder(ashare, OrderSide.BUY, 100, OrderType.MARKET, null, quote(ashare, 10.00), account())
        assertTrue("收盘后下单应挂成预约单", ashareResult is OrderResult.Pending)

        val preMarketClock = millis("America/New_York", 2026, 11, 27, 8, 30)
        val usResult = engine { preMarketClock }
            .placeOrder(us, OrderSide.BUY, 1, OrderType.MARKET, null, quote(us, 200.00), account())
        assertTrue("盘前下单应挂成预约单", usResult is OrderResult.Pending)
    }

    @Test
    fun preorderMarketOrderFillsAtNextOpen() {
        // 周五收盘后挂单，下周一开盘按最新价整单成交。
        val closedClock = millis("Asia/Shanghai", 2026, 11, 27, 20, 0)
        val placed = engine { closedClock }
            .placeOrder(ashare, OrderSide.BUY, 100, OrderType.MARKET, null, quote(ashare, 10.00), account())
        val pending = placed as OrderResult.Pending

        val openClock = millis("Asia/Shanghai", 2026, 11, 30, 10, 0)
        val results = engine { openClock }.evaluatePendingOrders(
            listOf(pending.order),
            mapOf(ashare to quote(ashare, 10.50)),
            account()
        )
        val filled = results.single() as OrderResult.Filled
        assertEquals("开盘价成交", Money(1050), filled.order.filledPrice)
        assertEquals(100, filled.fill.quantity)
        assertTrue("成交应扣佣金", filled.fill.fee.isPositive)
    }

    // ---------- 资金与可卖量 ----------

    @Test
    fun insufficientCashIsRejected() {
        val engine = engine { ashareNow }
        val result = engine.placeOrder(
            ashare, OrderSide.BUY, 100, OrderType.MARKET, null,
            quote(ashare, 10.00), AccountState(Money(50_000), Money(1_000_000))
        )
        assertEquals(RejectReason.INSUFFICIENT_CASH, rejected(result).reason)
    }

    @Test
    fun minimumCommissionBranchIsApplied() {
        val engine = engine { ashareNow }
        // 100 股 × 2.00 = 20_000 分：万 2.5 = 5 分 < 最低佣金 500 分
        val result = filled(
            engine.placeOrder(ashare, OrderSide.BUY, 100, OrderType.MARKET, null, quote(ashare, 2.00), account())
        )
        assertEquals(Money(500), result.fill.fee)
        assertEquals(Money(979_500), result.account.cashCny)
    }

    // ---------- 美股：碎股、T+0、零佣金 ----------

    @Test
    fun usBuyOneShareIsCommittedAndTPlusZero() {
        val engine = engine { usNow }
        val buy = filled(
            engine.placeOrder(us, OrderSide.BUY, 1, OrderType.MARKET, null, quote(us, 200.00), account())
        )
        // 美股默认零佣金
        assertEquals(Money.ZERO, buy.fill.fee)
        assertEquals(Money(980_000), buy.account.cashUsd)
        val position = buy.account.positions.getValue(us)
        assertEquals(1, position.quantity)
        assertEquals(1, position.availableQuantity) // T+0 当日可卖

        val sell = filled(
            engine.placeOrder(us, OrderSide.SELL, 1, OrderType.MARKET, null, quote(us, 210.00), buy.account)
        )
        assertEquals(Money(1_001_000), sell.account.cashUsd)
        assertEquals(Money(1_000), sell.fill.realizedPnl)
        assertTrue(sell.account.positions.isEmpty())
    }

    // ---------- 限价单状态机 ----------

    @Test
    fun limitBuyRestsThenFillsOnRefresh() {
        val engine = engine { ashareNow }
        val pending = engine.placeOrder(ashare, OrderSide.BUY, 100, OrderType.LIMIT, Money(980), quote(ashare, 10.00), account())
        assertTrue(pending is OrderResult.Pending)
        val order = (pending as OrderResult.Pending).order
        assertEquals(OrderStatus.PENDING, order.status)

        // 行情 9.85 高于限价 9.80，不触发，保持 PENDING 且不返回结果
        val notTriggered = engine.evaluatePendingOrders(
            listOf(order), mapOf(ashare to quote(ashare, 9.85)), account()
        )
        assertTrue(notTriggered.isEmpty())

        // 行情 9.75 低于限价，整单按最新价成交
        val results = engine.evaluatePendingOrders(
            listOf(order), mapOf(ashare to quote(ashare, 9.75)), account()
        )
        assertEquals(1, results.size)
        val fill = filled(results.single())
        assertEquals(Money(975), fill.fill.price)
        assertEquals(Money(501), fill.fill.fee) // 97_500×0.00025=24.375→500 最低佣金 + 过户费 1
        assertEquals(Money(901_999), fill.account.cashCny)
    }

    @Test
    fun limitSellFillsWhenPriceReachesLimit() {
        val engine = engine { ashareNow }
        val acc = accountWithPosition(ashare, 100)
        val pending = engine.placeOrder(
            ashare, OrderSide.SELL, 100, OrderType.LIMIT, Money(1180), quote(ashare, 11.50, prevClose = 10.00), acc
        )
        assertTrue(pending is OrderResult.Pending)
        val results = engine.evaluatePendingOrders(
            listOf((pending as OrderResult.Pending).order),
            mapOf(ashare to quote(ashare, 11.90, prevClose = 10.00)),
            acc
        )
        val fill = filled(results.single())
        assertEquals(Money(1190), fill.fill.price)
    }

    @Test
    fun restingOrdersReserveCashAndReleaseItOnFill() {
        val engine = engine { ashareNow }
        val acc = AccountState(Money(250_000), Money(1_000_000))
        val first = engine.placeOrder(ashare, OrderSide.BUY, 100, OrderType.LIMIT, Money(1000), quote(ashare, 10.00), acc)
        assertTrue(first is OrderResult.Pending)
        val firstOrder = (first as OrderResult.Pending).order

        // 同价第二笔：扣除第一笔占用（100_000+501）后仍够
        val second = engine.placeOrder(ashare, OrderSide.BUY, 100, OrderType.LIMIT, Money(1000), quote(ashare, 10.00), acc, listOf(firstOrder))
        assertTrue(second is OrderResult.Pending)
        val secondOrder = (second as OrderResult.Pending).order

        // 只剩 150_000 时，第一笔占用后不够再买一手
        val tight = AccountState(Money(150_000), Money(1_000_000))
        val rejectedByReservation = engine.placeOrder(ashare, OrderSide.BUY, 100, OrderType.MARKET, null, quote(ashare, 10.00), tight, listOf(firstOrder))
        assertEquals(RejectReason.INSUFFICIENT_CASH, rejected(rejectedByReservation).reason)

        // 第一笔按 9.90 成交后，现金 150_499；仍有第二笔占用时买入被拒
        val firstFill = filled(
            engine.evaluatePendingOrders(listOf(firstOrder), mapOf(ashare to quote(ashare, 9.90, prevClose = 10.00)), acc).single()
        )
        assertEquals(Money(150_499), firstFill.account.cashCny)
        val stillBlocked = engine.placeOrder(
            ashare, OrderSide.BUY, 100, OrderType.MARKET, null,
            quote(ashare, 10.00), firstFill.account, listOf(secondOrder)
        )
        assertEquals(RejectReason.INSUFFICIENT_CASH, rejected(stillBlocked).reason)

        // 撤掉挂单后占用释放，资金足够成交
        val allowed = engine.placeOrder(ashare, OrderSide.BUY, 100, OrderType.MARKET, null, quote(ashare, 10.00), firstFill.account)
        filled(allowed)
    }
}
