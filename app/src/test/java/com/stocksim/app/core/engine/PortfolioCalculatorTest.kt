package com.stocksim.app.core.engine

import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.Position
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** 资产汇总单测：双币种钱包、汇率缺失、HKD 仓位、缺行情、收益率与回撤无关的指标。 */
class PortfolioCalculatorTest {

    private val calculator = PortfolioCalculator()

    private val cnySymbol = Symbol(Market.ASHARE, "600519")
    private val usdSymbol = Symbol(Market.US, "AAPL")
    private val hkdSymbol = Symbol(Market.HK, "00700")

    private fun quote(symbol: Symbol, price: Double, name: String = "测试"): Quote =
        Quote(symbol = symbol, name = name, latestPrice = price, prevClose = price)

    private fun position(
        symbol: Symbol,
        quantity: Int,
        costTotal: Money,
        available: Int = quantity,
        realizedPnl: Money = Money.ZERO
    ): Position = Position(
        symbol = symbol,
        quantity = quantity,
        availableQuantity = available,
        costTotal = costTotal,
        realizedPnl = realizedPnl,
        openedAt = 0L
    )

    private fun assertBig(expected: String, actual: BigDecimal?) {
        assertTrue("期望 $expected，实际 $actual", actual != null)
        assertEquals(0, actual!!.compareTo(BigDecimal(expected)))
    }

    // ---------- 纯 A股 ----------

    @Test
    fun cnyPortfolioDoesNotNeedFx() {
        val account = AccountState(
            cashCny = Money(400_000),
            cashUsd = Money.ZERO,
            positions = mapOf(cnySymbol to position(cnySymbol, 100, Money(100_000)))
        )
        val summary = calculator.compute(
            account = account,
            quotes = mapOf(cnySymbol to quote(cnySymbol, 12.00)),
            fxUsdCny = null,
            initialCapitalCny = Money(500_000)
        )
        assertEquals(Money(400_000), summary.cashCny)
        assertEquals(Money.ZERO, summary.cashUsd)
        assertEquals(Money(120_000), summary.marketValueCny)
        assertEquals(Money.ZERO, summary.marketValueUsd)
        assertEquals(Money(100_000), summary.costCny)
        assertEquals(Money(20_000), summary.unrealizedPnlCny)
        assertEquals(Money(520_000), summary.totalCny) // 400_000 + 120_000
        assertNull(summary.fxUsdCny)
        assertBig("4.00", summary.totalReturnPercent) // (520_000-500_000)/500_000
    }

    @Test
    fun lossIsReflectedInUnrealizedAndTotalReturn() {
        val account = AccountState(
            cashCny = Money(0),
            cashUsd = Money.ZERO,
            positions = mapOf(cnySymbol to position(cnySymbol, 100, Money(100_000)))
        )
        val summary = calculator.compute(
            account = account,
            quotes = mapOf(cnySymbol to quote(cnySymbol, 9.00)),
            fxUsdCny = null,
            initialCapitalCny = Money(100_000)
        )
        assertEquals(Money(90_000), summary.marketValueCny)
        assertEquals(Money(-10_000), summary.unrealizedPnlCny)
        assertBig("-10.00", summary.totalReturnPercent)
    }

    @Test
    fun realizedPnlIsPassedThrough() {
        val account = AccountState(
            cashCny = Money(10_000),
            cashUsd = Money.ZERO,
            realizedPnlCny = Money(12_345),
            realizedPnlUsd = Money(678)
        )
        val summary = calculator.compute(account, emptyMap(), fxUsdCny = null)
        assertEquals(Money(12_345), summary.realizedPnlCny)
        assertEquals(Money(678), summary.realizedPnlUsd)
        assertEquals(Money(10_000), summary.totalCny)
    }

    // ---------- 美股与汇率 ----------

    @Test
    fun usdPortfolioConvertsWithFx() {
        val account = AccountState(
            cashCny = Money.ZERO,
            cashUsd = Money(100_000),
            positions = mapOf(usdSymbol to position(usdSymbol, 100, Money(200_000)))
        )
        val summary = calculator.compute(
            account = account,
            quotes = mapOf(usdSymbol to quote(usdSymbol, 210.00)),
            fxUsdCny = BigDecimal("7.10"),
            initialCapitalCny = Money.ZERO,
            initialCapitalUsd = Money(300_000)
        )
        assertEquals(Money(210_000), summary.marketValueUsd)
        assertEquals(Money(200_000), summary.costUsd)
        assertEquals(Money(10_000), summary.unrealizedPnlUsd)
        // (100_000 现金 + 210_000 市值) × 7.10 = 2_201_000 分 = ¥22,010
        assertEquals(Money(2_201_000), summary.totalCny)
        assertEquals(BigDecimal("7.10"), summary.fxUsdCny)
        // (2_201_000 - 300_000×7.10) / (300_000×7.10) = (2_201_000-2_130_000)/2_130_000 ≈ +3.33%
        assertBig("3.33", summary.totalReturnPercent)
    }

    @Test
    fun missingFxWithUsdExposureMakesTotalNull() {
        val account = AccountState(
            cashCny = Money(100_000),
            cashUsd = Money(1_000),
            positions = mapOf(usdSymbol to position(usdSymbol, 10, Money(200_000)))
        )
        val summary = calculator.compute(
            account = account,
            quotes = mapOf(usdSymbol to quote(usdSymbol, 210.00)),
            fxUsdCny = null
        )
        assertNull("USD 敞口缺汇率时不得按 1:1 折算", summary.totalCny)
        assertNull(summary.totalReturnPercent)
        assertEquals(Money(210_000), summary.marketValueUsd) // 明细仍给 USD 口径
    }

    @Test
    fun zeroFxIsTreatedAsMissing() {
        val account = AccountState(cashCny = Money.ZERO, cashUsd = Money(1_000))
        val summary = calculator.compute(account, emptyMap(), fxUsdCny = BigDecimal.ZERO)
        assertNull(summary.totalCny)
    }

    // ---------- HKD 仓位 ----------

    @Test
    fun hkPositionMakesTotalNullEvenWithFx() {
        val account = AccountState(
            cashCny = Money(500_000),
            cashUsd = Money.ZERO,
            positions = mapOf(hkdSymbol to position(hkdSymbol, 100, Money(500_000)))
        )
        val summary = calculator.compute(
            account = account,
            quotes = mapOf(hkdSymbol to quote(hkdSymbol, 520.00)),
            fxUsdCny = BigDecimal("7.10")
        )
        assertNull("HKD 仓位缺 HKD/CNY 汇率，总资产必须为 null", summary.totalCny)
        assertEquals(Money(500_000), summary.cashCny) // 现金仍单独展示
        assertEquals(Money.ZERO, summary.marketValueCny) // HKD 不计入 CNY 市值
        assertEquals(Money.ZERO, summary.marketValueUsd)
    }

    // ---------- 缺行情 ----------

    @Test
    fun positionWithoutQuoteMakesTotalNull() {
        val account = AccountState(
            cashCny = Money(100_000),
            cashUsd = Money.ZERO,
            positions = mapOf(cnySymbol to position(cnySymbol, 100, Money(300_000)))
        )
        val summary = calculator.compute(account, emptyMap(), fxUsdCny = null)
        assertEquals(Money(300_000), summary.costCny) // 成本照常统计
        assertEquals(Money.ZERO, summary.marketValueCny)
        assertEquals(Money.ZERO, summary.unrealizedPnlCny) // 无行情不计浮盈
        assertNull("仓位无法估值时总资产不可信", summary.totalCny)
    }

    @Test
    fun zeroQuantityPositionIsIgnored() {
        val account = AccountState(
            cashCny = Money(100_000),
            cashUsd = Money.ZERO,
            positions = mapOf(cnySymbol to position(cnySymbol, 0, Money.ZERO))
        )
        val summary = calculator.compute(account, emptyMap(), fxUsdCny = null)
        assertEquals(Money(100_000), summary.totalCny)
        assertEquals(Money.ZERO, summary.costCny)
    }

    // ---------- positionValue ----------

    @Test
    fun positionValueUsesLatestPrice() {
        assertEquals(
            Money(120_000),
            calculator.positionValue(position(cnySymbol, 100, Money(100_000)), quote(cnySymbol, 12.00))
        )
        assertEquals(
            Money(210_000),
            calculator.positionValue(position(usdSymbol, 10, Money(200_000)), quote(usdSymbol, 210.00))
        )
    }

    @Test
    fun positionValueFallsBackToZero() {
        val pos = position(cnySymbol, 100, Money(100_000))
        assertEquals(Money.ZERO, calculator.positionValue(pos, null))
        assertEquals(Money.ZERO, calculator.positionValue(pos, quote(cnySymbol, 0.0)))
        assertEquals(Money.ZERO, calculator.positionValue(pos, quote(cnySymbol, -1.0)))
        assertEquals(Money.ZERO, calculator.positionValue(pos, quote(cnySymbol, Double.NaN)))
        assertEquals(
            Money.ZERO,
            calculator.positionValue(position(cnySymbol, 0, Money.ZERO), quote(cnySymbol, 12.00))
        )
    }

    @Test
    fun noInitialCapitalMeansNoReturnPercent() {
        val account = AccountState(cashCny = Money(100_000), cashUsd = Money.ZERO)
        val summary = calculator.compute(account, emptyMap(), fxUsdCny = null)
        assertNull(summary.totalReturnPercent)
        assertEquals(Money(100_000), summary.totalCny)
    }
}
