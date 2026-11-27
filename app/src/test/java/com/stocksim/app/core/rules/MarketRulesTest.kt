package com.stocksim.app.core.rules

import com.stocksim.app.core.model.FeeConfig
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 交易规则单测：时段/交易日/整手/T+1/涨跌幅/手续费。全部用固定日期，
 * 不读系统时间（UsRules 的行情过期判断注入固定 now）。
 */
class MarketRulesTest {

    private val ashare = AshareRules()
    private val usRules = UsRules()
    private val hkRules = HkRules()

    private val mainBoard = Symbol(Market.ASHARE, "600519")
    private val growthBoard = Symbol(Market.ASHARE, "300750")
    private val starBoard = Symbol(Market.ASHARE, "688981")
    private val stBoard = Symbol(Market.ASHARE, "600123")
    private val usSymbol = Symbol(Market.US, "AAPL")
    private val hkSymbol = Symbol(Market.HK, "00700")

    private fun shanghai(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()

    private fun newYork(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(ZoneId.of("America/New_York")).toInstant().toEpochMilli()

    private fun hongKong(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(ZoneId.of("Asia/Hong_Kong")).toInstant().toEpochMilli()

    private fun quote(
        symbol: Symbol,
        price: Double,
        prevClose: Double = price,
        name: String = "测试",
        suspended: Boolean = false,
        fetchedAt: Long = 0L
    ): Quote = Quote(
        symbol = symbol,
        name = name,
        latestPrice = price,
        prevClose = prevClose,
        suspended = suspended,
        fetchedAt = fetchedAt
    )

    // ---------- A股：时段 ----------

    @Test
    fun ashareSessionBoundaries() {
        val day = { h: Int, m: Int -> shanghai(2026, 11, 27, h, m) }

        val closed = ashare.sessionAt(day(9, 0))
        assertEquals(MarketPhase.CLOSED, closed.phase)
        assertFalse(closed.acceptsOrders)

        val callAuction = ashare.sessionAt(day(9, 20))
        assertEquals(MarketPhase.CALL_AUCTION, callAuction.phase)
        assertTrue(callAuction.acceptsOrders)
        assertFalse(callAuction.continuousTrading)

        val preOpen = ashare.sessionAt(day(9, 26))
        assertEquals(MarketPhase.PRE_OPEN, preOpen.phase)
        assertFalse(preOpen.acceptsOrders)

        val morning = ashare.sessionAt(day(10, 0))
        assertEquals(MarketPhase.MORNING, morning.phase)
        assertTrue(morning.acceptsOrders)
        assertTrue(morning.continuousTrading)

        val lunch = ashare.sessionAt(day(12, 0))
        assertEquals(MarketPhase.LUNCH_BREAK, lunch.phase)
        assertFalse(lunch.acceptsOrders)

        val afternoon = ashare.sessionAt(day(14, 0))
        assertEquals(MarketPhase.AFTERNOON, afternoon.phase)
        assertTrue(afternoon.acceptsOrders)

        // 15:00 整点收盘
        assertEquals(MarketPhase.CLOSED, ashare.sessionAt(day(15, 0)).phase)
        assertEquals(MarketPhase.CLOSED, ashare.sessionAt(day(20, 0)).phase)
    }

    @Test
    fun ashareWeekendIsNotTradingDay() {
        // 2026-11-28 周六
        val saturday = shanghai(2026, 11, 28, 10, 0)
        assertFalse(ashare.isTradingDay(saturday))
        assertEquals(MarketPhase.CLOSED, ashare.sessionAt(saturday).phase)
        // 2026-11-27 周五
        assertTrue(ashare.isTradingDay(shanghai(2026, 11, 27, 10, 0)))
    }

    // ---------- A股：整手 / T+1 ----------

    @Test
    fun ashareLotIsHundredAndTPlusOne() {
        assertEquals(100, ashare.lotSize(mainBoard))
        assertEquals(100, ashare.lotSize(growthBoard))
        assertTrue(ashare.isTPlusOne())
    }

    // ---------- A股：涨跌幅 ----------

    @Test
    fun asharePriceLimitPercentByBoard() {
        assertEquals(10.0, ashare.priceLimitPercent(mainBoard, "贵州茅台")!!, 1e-9)
        assertEquals(20.0, ashare.priceLimitPercent(growthBoard, "宁德时代")!!, 1e-9)
        assertEquals(20.0, ashare.priceLimitPercent(starBoard, "中芯国际")!!, 1e-9)
        assertEquals(20.0, ashare.priceLimitPercent(Symbol(Market.ASHARE, "301111"), "创业板")!!, 1e-9)
        assertEquals(20.0, ashare.priceLimitPercent(Symbol(Market.ASHARE, "689009"), "科创板")!!, 1e-9)
        assertEquals(5.0, ashare.priceLimitPercent(stBoard, "ST测试")!!, 1e-9)
        assertEquals(5.0, ashare.priceLimitPercent(stBoard, "*st小写")!!, 1e-9)
    }

    @Test
    fun ashareLimitPricesRoundToCent() {
        val symbol = Symbol(Market.ASHARE, "600000")
        // 昨收 10.00：主板 ±10%
        assertEquals(Money(1100), ashare.limitUpPrice(10.00, symbol, "浦发银行"))
        assertEquals(Money(900), ashare.limitDownPrice(10.00, symbol, "浦发银行"))
        // 创业板 ±20%
        assertEquals(Money(1200), ashare.limitUpPrice(10.00, growthBoard, "宁德时代"))
        assertEquals(Money(800), ashare.limitDownPrice(10.00, growthBoard, "宁德时代"))
        // ST ±5%
        assertEquals(Money(1050), ashare.limitUpPrice(10.00, stBoard, "*ST测试"))
        assertEquals(Money(950), ashare.limitDownPrice(10.00, stBoard, "*ST测试"))
        // 7.77 × 1.10 = 8.547 → 8.55；7.77 × 0.90 = 6.993 → 6.99
        assertEquals(Money(855), ashare.limitUpPrice(7.77, symbol, "浦发银行"))
        assertEquals(Money(699), ashare.limitDownPrice(7.77, symbol, "浦发银行"))
    }

    @Test
    fun ashareLimitPriceIsNullWithoutValidPrevClose() {
        val symbol = Symbol(Market.ASHARE, "600000")
        assertNull(ashare.limitUpPrice(Double.NaN, symbol, "x"))
        assertNull(ashare.limitDownPrice(0.0, symbol, "x"))
        assertNull(ashare.limitUpPrice(-1.0, symbol, "x"))
    }

    @Test
    fun ashareSuspensionDetected() {
        assertTrue(ashare.isSuspended(quote(mainBoard, 10.0, suspended = true)))
        assertTrue(ashare.isSuspended(quote(mainBoard, 0.0)))
        assertTrue(ashare.isSuspended(quote(mainBoard, Double.NaN)))
        assertFalse(ashare.isSuspended(quote(mainBoard, 10.0)))
    }

    // ---------- A股：手续费 ----------

    @Test
    fun ashareBuyFees() {
        val fees = ashare.fees(OrderSide.BUY, Money(100_000), FeeConfig())
        // 佣金 100_000×0.00025 = 25 → 最低 500；过户费 100_000×0.00001 = 1；无印花税
        assertEquals(Money(500), fees.commission)
        assertEquals(Money.ZERO, fees.stampDuty)
        assertEquals(Money(1), fees.transferFee)
        assertEquals(Money(501), fees.total)
    }

    @Test
    fun ashareSellFeesIncludeStampDuty() {
        val fees = ashare.fees(OrderSide.SELL, Money(120_000), FeeConfig())
        assertEquals(Money(500), fees.commission)
        assertEquals(Money(60), fees.stampDuty) // 120_000×0.0005
        assertEquals(Money(1), fees.transferFee)
        assertEquals(Money(561), fees.total)
    }

    @Test
    fun ashareFeesFollowProvidedConfig() {
        val custom = FeeConfig(
            ashareCommissionRate = BigDecimal("0.001"),
            ashareMinCommission = Money.ZERO,
            stampDutyRate = BigDecimal("0"),
            transferFeeRate = BigDecimal("0")
        )
        val fees = ashare.fees(OrderSide.BUY, Money(100_000), custom)
        assertEquals(Money(100), fees.commission) // 100_000×0.001
        assertEquals(Money.ZERO, fees.stampDuty)
        assertEquals(Money.ZERO, fees.transferFee)
        assertEquals(Money(100), fees.total)
    }

    @Test
    fun nonPositiveAmountChargesNothing() {
        val fees = ashare.fees(OrderSide.BUY, Money.ZERO, FeeConfig())
        assertEquals(Money.ZERO, fees.total)
    }

    // ---------- 美股：时段 / T+0 / 零佣金 ----------

    @Test
    fun usSessionBoundaries() {
        // 2026-11-27 周五（感恩节次日）
        assertEquals(MarketPhase.CLOSED, usRules.sessionAt(newYork(2026, 11, 27, 3, 0)).phase)

        val preOpen = usRules.sessionAt(newYork(2026, 11, 27, 9, 0))
        assertEquals(MarketPhase.PRE_OPEN, preOpen.phase)
        assertFalse(preOpen.acceptsOrders)

        val morning = usRules.sessionAt(newYork(2026, 11, 27, 10, 0))
        assertEquals(MarketPhase.MORNING, morning.phase)
        assertTrue(morning.acceptsOrders)
        assertTrue(morning.continuousTrading)

        assertEquals(MarketPhase.AFTERNOON, usRules.sessionAt(newYork(2026, 11, 27, 15, 0)).phase)
        // 美东 16:00 整点收盘
        assertEquals(MarketPhase.CLOSED, usRules.sessionAt(newYork(2026, 11, 27, 16, 0)).phase)
    }

    @Test
    fun usHolidaysAndObservedShifts() {
        // 2026-11-26 感恩节（11 月第 4 个周四）
        assertFalse(usRules.isTradingDay(newYork(2026, 11, 26, 10, 0)))
        assertEquals(MarketPhase.CLOSED, usRules.sessionAt(newYork(2026, 11, 26, 10, 0)).phase)
        // 2026-07-04 周六独立日 → 前移 07-03 周五休市
        assertFalse(usRules.isTradingDay(newYork(2026, 7, 3, 10, 0)))
        // 2026-01-01 周四元旦
        assertFalse(usRules.isTradingDay(newYork(2026, 1, 1, 10, 0)))
        // 普通周五正常交易
        assertTrue(usRules.isTradingDay(newYork(2026, 11, 27, 10, 0)))
    }

    @Test
    fun usLotAndTSettings() {
        assertEquals(1, usRules.lotSize(usSymbol))
        assertFalse(usRules.isTPlusOne())
        assertNull(usRules.priceLimitPercent(usSymbol, "Apple"))
        assertNull(usRules.limitUpPrice(200.0, usSymbol, "Apple"))
        assertNull(usRules.limitDownPrice(200.0, usSymbol, "Apple"))
    }

    @Test
    fun usFeesAreZeroByDefault() {
        val fees = usRules.fees(OrderSide.BUY, Money(1_000_000), FeeConfig())
        assertEquals(Money.ZERO, fees.commission)
        assertEquals(Money.ZERO, fees.stampDuty)
        assertEquals(Money.ZERO, fees.transferFee)
        assertEquals(Money.ZERO, fees.total)
    }

    @Test
    fun usFeesFollowProvidedConfig() {
        val config = FeeConfig(usCommissionRate = BigDecimal("0.0005"), usMinCommission = Money(1))
        val fees = usRules.fees(OrderSide.SELL, Money(1_000_000), config)
        assertEquals(Money(500), fees.commission) // 1_000_000×0.0005 > 最低 1
        assertEquals(Money(500), fees.total)
    }

    @Test
    fun usStaleQuoteIsSuspended() {
        val fixedNow = newYork(2026, 11, 27, 10, 0)
        val rules = UsRules(now = { fixedNow })
        // 超过 15 分钟
        assertTrue(rules.isSuspended(quote(usSymbol, 200.0, fetchedAt = fixedNow - 900_001L)))
        assertFalse(rules.isSuspended(quote(usSymbol, 200.0, fetchedAt = fixedNow - 60_000L)))
        // fetchedAt=0（未知）不判过期
        assertFalse(rules.isSuspended(quote(usSymbol, 200.0)))
    }

    // ---------- 港股：时段 / 每手 / 费率 ----------

    @Test
    fun hkSessionBoundaries() {
        // 2026-11-27 周五
        assertEquals(MarketPhase.CLOSED, hkRules.sessionAt(hongKong(2026, 11, 27, 8, 0)).phase)

        val preOpen = hkRules.sessionAt(hongKong(2026, 11, 27, 9, 20))
        assertEquals(MarketPhase.PRE_OPEN, preOpen.phase)
        assertFalse(preOpen.acceptsOrders)

        assertEquals(MarketPhase.MORNING, hkRules.sessionAt(hongKong(2026, 11, 27, 10, 0)).phase)
        assertEquals(MarketPhase.LUNCH_BREAK, hkRules.sessionAt(hongKong(2026, 11, 27, 12, 30)).phase)
        assertEquals(MarketPhase.AFTERNOON, hkRules.sessionAt(hongKong(2026, 11, 27, 14, 0)).phase)

        val closingAuction = hkRules.sessionAt(hongKong(2026, 11, 27, 16, 5))
        assertEquals(MarketPhase.CLOSING_AUCTION, closingAuction.phase)
        assertTrue(closingAuction.acceptsOrders)
        assertFalse(closingAuction.continuousTrading)

        assertEquals(MarketPhase.CLOSED, hkRules.sessionAt(hongKong(2026, 11, 27, 16, 20)).phase)
        assertFalse(hkRules.isTradingDay(hongKong(2026, 11, 28, 10, 0))) // 周六
    }

    @Test
    fun hkDefaultLotAndFees() {
        assertEquals(100, hkRules.lotSize(hkSymbol))
        assertEquals(500, HkRules(defaultLotSize = 500).lotSize(hkSymbol))
        assertFalse(hkRules.isTPlusOne())

        val fees = hkRules.fees(OrderSide.BUY, Money(1_000_000), FeeConfig())
        // 佣金 max(250, 最低 5000)=5000；印花税 1_000_000×0.001=1000（双边）
        assertEquals(Money(5000), fees.commission)
        assertEquals(Money(1000), fees.stampDuty)
        assertEquals(Money.ZERO, fees.transferFee)
        assertEquals(Money(6000), fees.total)

        val sellFees = hkRules.fees(OrderSide.SELL, Money(1_000_000), FeeConfig())
        assertEquals(Money(6000), sellFees.total)
    }

    // ---------- 时区：同一瞬间落在不同交易日的判定 ----------

    @Test
    fun sameInstantIsClosedInShanghaiButPreOpenInNewYork() {
        // 2026-11-27 22:00 Asia/Shanghai == 09:00 America/New_York 同日
        val instant = LocalDateTime.of(2026, 11, 27, 22, 0)
            .atZone(ZoneId.of("Asia/Shanghai"))
            .toInstant()
            .toEpochMilli()
        assertEquals(MarketPhase.CLOSED, ashare.sessionAt(instant).phase)
        assertEquals(MarketPhase.PRE_OPEN, usRules.sessionAt(instant).phase)

        // 同一瞬间换算到纽约确认是 09:00
        val newYorkTime = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(instant), ZoneId.of("America/New_York"))
        assertEquals(9, newYorkTime.hour)
        assertEquals(27, newYorkTime.dayOfMonth)
    }

    @Test
    fun hkAndAshareUseSameDayButDifferentSessions() {
        // 2026-11-27 10:00 HKT == 10:00 Asia/Shanghai（同为 UTC+8）
        val instant = hongKong(2026, 11, 27, 10, 0)
        assertEquals(MarketPhase.MORNING, hkRules.sessionAt(instant).phase)
        assertEquals(MarketPhase.MORNING, ashare.sessionAt(instant).phase)
    }
}
