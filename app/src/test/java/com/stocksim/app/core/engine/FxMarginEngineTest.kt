package com.stocksim.app.core.engine

import com.stocksim.app.core.model.Cash
import com.stocksim.app.core.model.FxInstruments
import com.stocksim.app.core.model.FxPosition
import com.stocksim.app.core.model.FxPrice
import com.stocksim.app.core.model.FxSide
import com.stocksim.app.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class FxMarginEngineTest {

    private val jpyRate = BigDecimal("0.0482") // 1 JPY = 0.0482 CNY
    private val usdRate = BigDecimal("7.10") // 1 USD = 7.10 CNY

    @Test
    fun jpyPairUsesThreeDecimalsAndCentPip() {
        assertEquals(3, FxInstruments.USDJPY.priceScale)
        assertEquals(BigDecimal("0.01"), FxInstruments.USDJPY.pipSize)
        assertEquals("152.341", FxPrice.fromDecimal("152.341", 3).toDisplayString())
    }

    @Test
    fun nonJpyPairUsesFiveDecimalsAndTenThousandthPip() {
        assertEquals(5, FxInstruments.EURUSD.priceScale)
        assertEquals(BigDecimal("0.0001"), FxInstruments.EURUSD.pipSize)
        assertEquals("1.08456", FxPrice.fromDecimal("1.08456", 5).toDisplayString())
        assertEquals("1.08466", FxPrice.fromDecimal("1.08456", 5).plusPips(1).toDisplayString())
    }

    @Test
    fun askAndBidBracketMidByHalfSpread() {
        val mid = FxPrice.fromDecimal("152.341", 3)
        assertEquals("152.346", FxMarginEngine.askPrice(mid, FxInstruments.USDJPY).toDisplayString())
        assertEquals("152.336", FxMarginEngine.bidPrice(mid, FxInstruments.USDJPY).toDisplayString())
    }

    @Test
    fun requiredMarginForTenPercentLotUsdJpyIsHandCheckable() {
        val ask = FxMarginEngine.askPrice(FxPrice.fromDecimal("152.341", 3), FxInstruments.USDJPY)
        // 0.1 手 × 100000 × 152.346 = 1,523,460 JPY → ×0.0482 = 73,430.772 CNY → ÷30 = 2,447.6924 → 2,447.69
        assertEquals(Money(244_769), FxMarginEngine.requiredMargin(100_000, ask, 30, jpyRate))
    }

    @Test
    fun marginIsNullWithoutQuoteToAccountRate() {
        val ask = FxMarginEngine.askPrice(FxPrice.fromDecimal("152.341", 3), FxInstruments.USDJPY)
        assertNull(FxMarginEngine.requiredMargin(100_000, ask, 30, null))
    }

    @Test
    fun longPnlIncludesSpreadCostAtOpen() {
        val price = FxPrice.fromDecimal("152.341", 3)
        val ask = FxMarginEngine.askPrice(price, FxInstruments.USDJPY)
        val bid = FxMarginEngine.bidPrice(price, FxInstruments.USDJPY)
        val pos = FxPosition(
            instrument = FxInstruments.USDJPY, side = FxSide.BUY, microLots = 100_000,
            openPrice = ask, leverage = 30, margin = Money(244_769)
        )
        // (152.336 − 152.346) × 100000 × 0.1 = −100 JPY → ×0.0482 = −4.82 CNY
        assertEquals(Money(-482), FxMarginEngine.floatingPnl(pos, bid, ask, jpyRate))
    }

    @Test
    fun shortPnlIncludesSpreadCostAtOpen() {
        val price = FxPrice.fromDecimal("152.341", 3)
        val ask = FxMarginEngine.askPrice(price, FxInstruments.USDJPY)
        val bid = FxMarginEngine.bidPrice(price, FxInstruments.USDJPY)
        val pos = FxPosition(
            instrument = FxInstruments.USDJPY, side = FxSide.SELL, microLots = 100_000,
            openPrice = bid, leverage = 30, margin = Money(244_769)
        )
        assertEquals(Money(-482), FxMarginEngine.floatingPnl(pos, bid, ask, jpyRate))
    }

    @Test
    fun pipValueDiffersBetweenJpyAndNonJpyPairs() {
        // JPY 对：0.01 × 100000 × 0.1 = 100 JPY → 4.82 CNY
        assertEquals(Money(482), FxMarginEngine.pipValue(FxInstruments.USDJPY, 100_000, jpyRate))
        // 非 JPY 对：0.0001 × 100000 × 0.1 = 1 USD → 7.10 CNY
        assertEquals(Money(710), FxMarginEngine.pipValue(FxInstruments.EURUSD, 100_000, usdRate))
    }

    @Test
    fun marginLevelThresholdsAndZeroMargin() {
        assertEquals(50, FxMarginEngine.marginLevel(Money(100_000), Money(200_000)))
        assertEquals(236, FxMarginEngine.marginLevel(Money(2_360_000), Money(1_000_000)))
        assertNull(FxMarginEngine.marginLevel(Money(100_000), Money.ZERO))
    }

    @Test
    fun stopOutPriceIsConsistentWithFiftyPercentLevel() {
        val ask = FxMarginEngine.askPrice(FxPrice.fromDecimal("152.341", 3), FxInstruments.USDJPY)
        val bid = FxMarginEngine.bidPrice(FxPrice.fromDecimal("152.341", 3), FxInstruments.USDJPY)
        val margin = Money(244_769)
        val pos = FxPosition(
            instrument = FxInstruments.USDJPY, side = FxSide.BUY, microLots = 100_000,
            openPrice = ask, leverage = 30, margin = margin
        )
        val stop = FxMarginEngine.stopOutPrice(pos, margin, Money.ZERO, jpyRate)
        assertEquals("149.807", stop?.toDisplayString())
        val pnl = FxMarginEngine.floatingPnl(pos, bid = stop!!, ask = stop, quoteToAccount = jpyRate)!!
        val level = FxMarginEngine.marginLevel(margin + pnl, margin)
        assertEquals(50, level)
    }

    @Test
    fun partialCloseReleasesMarginProportionally() {
        val ask = FxMarginEngine.askPrice(FxPrice.fromDecimal("152.341", 3), FxInstruments.USDJPY)
        val full = FxMarginEngine.requiredMargin(100_000, ask, 30, jpyRate)!!
        val rest = FxMarginEngine.requiredMargin(60_000, ask, 30, jpyRate)!!
        val closed = FxMarginEngine.requiredMargin(40_000, ask, 30, jpyRate)!!
        // 分批折算与整笔折算允许 1 分以内舍入差（HALF_UP 各自落分）
        assertTrue(
            "分批释放与整笔保证金相差应 ≤ 1 分",
            kotlin.math.abs((rest + closed).minorUnits - full.minorUnits) <= 1L
        )
        assertEquals("0.06", FxPosition(
            instrument = FxInstruments.USDJPY, side = FxSide.BUY, microLots = 60_000,
            openPrice = ask, leverage = 30, margin = rest
        ).lotsText)
    }

    @Test
    fun crossCurrencyCashAdditionThrows() {
        try {
            val ignored = Cash.of(com.stocksim.app.core.model.Currency.USD, 100) +
                Cash.of(com.stocksim.app.core.model.Currency.CNY, 100)
            assertEquals("不应执行到这里", 0, ignored.minorUnits)
        } catch (e: IllegalArgumentException) {
            assertEquals(true, e.message!!.contains("跨币种"))
        }
    }
}
