package com.stocksim.app.core.engine

import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FxInstrument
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

/**
 * 外汇保证金交易引擎单测。
 *
 * 记账口径：点差只体现在成交价（BUY 开用 ask、平用 bid；SELL 反之），
 * 开仓现金 = 开仓前现金 - (保证金 + 佣金)，平仓现金 = 平仓前现金 + 保证金 + 浮动盈亏 - 平仓佣金。
 * 全部纯 JVM、固定时间、不打网络。
 */
class FxTradingEngineTest {

    private val usdJpy = FxInstruments.USDJPY // priceScale 3, spread 1 pip, contract 100_000
    private val usdCny = FxInstruments.USDCNY // priceScale 5, spread 3 pips, contract 100_000

    private val jpyToCny = BigDecimal("0.05")
    private val fixedNow = 1_760_000_000_000L

    private fun midJpy(text: String = "152.000"): FxPrice = FxPrice.fromDecimal(text, 3)

    private fun midUsdCny(text: String = "7.10000"): FxPrice = FxPrice.fromDecimal(text, 5)

    private fun account(cashCny: Long = 10_000_000L): AccountState =
        AccountState(cashCny = Money(cashCny), cashUsd = Money.ZERO)

    private fun request(
        microLots: Long = 100_000L, // 0.10 手
        side: FxSide = FxSide.BUY,
        leverage: Int = 30,
        rate: BigDecimal? = jpyToCny,
        commissionPerLot: Money = Money(300), // ¥3.00 / 标准手
        mid: FxPrice = midJpy(),
        instrument: FxInstrument = usdJpy,
        id: Long = 42L,
        now: Long = fixedNow
    ): FxTradingEngine.FxOpenRequest = FxTradingEngine.FxOpenRequest(
        instrument = instrument,
        side = side,
        microLots = microLots,
        midPrice = mid,
        leverage = leverage,
        quoteToAccount = rate,
        commissionPerLot = commissionPerLot,
        now = now,
        id = id
    )

    private fun assertRejected(result: FxTradingEngine.FxOrderResult, reason: String) {
        assertTrue("期望被拒绝，实际 $result", result is FxTradingEngine.FxOrderResult.Rejected)
        assertEquals(reason, (result as FxTradingEngine.FxOrderResult.Rejected).reason)
    }

    /** 开 0.10 手 USDJPY 多头，返回 (持仓, 开仓后账户)。 */
    private fun openJpyLong(): Pair<FxPosition, AccountState> {
        val result = FxTradingEngine.open(account(), request())
        assertTrue("期望开仓成功，实际 $result", result is FxTradingEngine.FxOrderResult.Opened)
        val opened = result as FxTradingEngine.FxOrderResult.Opened
        return opened.position to opened.account
    }

    private fun position(
        id: Long,
        instrument: FxInstrument,
        side: FxSide,
        microLots: Long,
        openPrice: FxPrice,
        margin: Money
    ): FxPosition = FxPosition(
        id = id,
        instrument = instrument,
        side = side,
        microLots = microLots,
        openPrice = openPrice,
        leverage = 30,
        margin = margin,
        openedAt = fixedNow
    )

    // ---------- 开仓：保证金 + 佣金（点差不重复扣） ----------

    @Test
    fun openDeductsOnlyMarginAndCommission() {
        val result = FxTradingEngine.open(account(), request())
        val opened = result as FxTradingEngine.FxOrderResult.Opened
        val pos = opened.position

        // BUY 吃 ask：mid 152.000 + 0.5 pip = 152.005
        assertEquals(FxPrice(152_005L, 3), pos.openPrice)
        assertEquals(42L, pos.id)
        assertEquals(FxSide.BUY, pos.side)
        assertEquals(100_000L, pos.microLots)
        // 保证金 = 0.1×100_000×152.005×0.05/30 = 2,533.42 → 253_342 分
        assertEquals(Money(253_342), pos.margin)
        // 现金 10,000,000 - (253_342 + 30) = 9,746,628（不再额外扣点差 500）
        assertEquals(Money(9_746_628), opened.account.cashCny)
        assertEquals(Money(9_746_628), opened.account.cashFor(Currency.CNY))
        assertEquals(pos.margin.plus(Money(30)), Money(10_000_000) - opened.account.cashCny)
    }

    @Test
    fun openRejectsWhenRateIsMissing() {
        assertRejected(
            FxTradingEngine.open(account(), request(rate = null)),
            FxTradingEngine.REJECT_NO_RATE
        )
        assertRejected(
            FxTradingEngine.open(account(), request(rate = BigDecimal.ZERO)),
            FxTradingEngine.REJECT_NO_RATE
        )
    }

    @Test
    fun openRejectsVolumeNotOnStep() {
        assertRejected(
            FxTradingEngine.open(account(), request(microLots = 15_000L)),
            FxTradingEngine.REJECT_INVALID_VOLUME
        )
        assertRejected(
            FxTradingEngine.open(account(), request(microLots = 0L)),
            FxTradingEngine.REJECT_INVALID_VOLUME
        )
        // 0.01 手（10_000 microLots）合法，保证金约为 0.10 手的 1/10
        val tiny = FxTradingEngine.open(account(), request(microLots = 10_000L))
        assertTrue(tiny is FxTradingEngine.FxOrderResult.Opened)
        assertEquals(Money(25_334), (tiny as FxTradingEngine.FxOrderResult.Opened).position.margin)
    }

    @Test
    fun openRejectsLeverageOutOfRange() {
        assertRejected(
            FxTradingEngine.open(account(), request(leverage = 0)),
            FxTradingEngine.REJECT_INVALID_LEVERAGE
        )
        assertRejected(
            FxTradingEngine.open(account(), request(leverage = 101)),
            FxTradingEngine.REJECT_INVALID_LEVERAGE
        )
    }

    @Test
    fun openRejectsInsufficientCash() {
        // 需要 253_342 + 30 = 253_372；差 1 分就不行
        assertRejected(
            FxTradingEngine.open(account(253_371L), request()),
            FxTradingEngine.REJECT_INSUFFICIENT_CASH
        )
        // 恰好够时可以开仓，现金归零
        val exact = FxTradingEngine.open(account(253_372L), request())
        assertTrue(exact is FxTradingEngine.FxOrderResult.Opened)
        assertEquals(Money.ZERO, (exact as FxTradingEngine.FxOrderResult.Opened).account.cashCny)
    }

    @Test
    fun openRejectsNonTradableInstrument() {
        assertRejected(
            FxTradingEngine.open(account(), request(instrument = usdJpy.copy(tradable = false))),
            FxTradingEngine.REJECT_NOT_TRADABLE
        )
    }

    // ---------- 平仓：BUY 用 bid / SELL 用 ask ----------

    @Test
    fun buyCloseUsesBidAndReturnsMarginPlusPnl() {
        val (pos, accountAfterOpen) = openJpyLong()
        // 平仓 mid 152.100：BUY 按 bid 152.095 平；浮盈 (152.095-152.005)×10,000 = 900 JPY ×0.05 = 4,500 分
        val result = FxTradingEngine.close(accountAfterOpen, pos, midJpy("152.100"), jpyToCny, fixedNow)
        val closed = result as FxTradingEngine.FxOrderResult.Closed
        // 平仓价已含点差，佣金 0 → 已实现盈亏就是浮动盈亏 4,500
        assertEquals(Money(4_500), closed.realizedPnl)
        assertEquals(Money(4_500), closed.position.realizedPnl)
        // 9,746,628 + 253,342 + 4,500
        assertEquals(Money(10_004_470), closed.account.cashCny)
        // 应对应「开仓前现金 10,000,000 + 浮动盈亏 4,500 - 开仓佣金 30」
        assertEquals(Money(10_004_470), account().cashCny + Money(4_470))
    }

    @Test
    fun sellCloseUsesAsk() {
        val opened = FxTradingEngine.open(account(), request(side = FxSide.SELL))
        val openedOk = opened as FxTradingEngine.FxOrderResult.Opened
        // SELL 吃 bid 开仓：151.995，保证金 253,325 分，现金 10,000,000-253,325-30 = 9,746,645
        assertEquals(FxPrice(151_995L, 3), openedOk.position.openPrice)
        assertEquals(Money(253_325), openedOk.position.margin)
        assertEquals(Money(9_746_645), openedOk.account.cashCny)

        // 平仓 mid 152.100：SELL 按 ask 152.105 平；浮亏 (151.995-152.105)×10,000 = -1,100 JPY ×0.05 = -5,500 分
        val closed = FxTradingEngine.close(openedOk.account, openedOk.position, midJpy("152.100"), jpyToCny, fixedNow)
            as FxTradingEngine.FxOrderResult.Closed
        assertEquals(Money(-5_500), closed.realizedPnl)
        // 9,746,645 + 253,325 - 5,500
        assertEquals(Money(9_994_470), closed.account.cashCny)
    }

    @Test
    fun closeCashEqualsInitialPlusPnlMinusCommission() {
        val pos = position(7L, usdJpy, FxSide.BUY, 100_000L, FxPrice(152_005L, 3), Money(200_000))
        val result = FxTradingEngine.close(
            account = account(1_000_000L),
            position = pos,
            exitPrice = midJpy("152.100"),
            quoteToAccount = jpyToCny,
            now = fixedNow,
            commissionPerLot = Money(300)
        ) as FxTradingEngine.FxOrderResult.Closed
        // 浮动盈亏 4,500 - 平仓佣金 30 = 4,470
        assertEquals(Money(4_470), result.realizedPnl)
        // 1,000,000 + 保证金 200,000 + 4,470
        assertEquals(Money(1_204_470), result.account.cashCny)
    }

    @Test
    fun closeRejectsMissingRateOrBadScale() {
        val pos = position(7L, usdJpy, FxSide.BUY, 100_000L, FxPrice(152_005L, 3), Money(200_000))
        assertRejected(
            FxTradingEngine.close(account(), pos, midJpy("152.100"), null, fixedNow),
            FxTradingEngine.REJECT_NO_RATE
        )
        assertRejected(
            FxTradingEngine.close(
                account(), pos, FxPrice.fromDecimal("152.10", 2), jpyToCny, fixedNow
            ),
            FxTradingEngine.REJECT_INVALID_PRICE
        )
    }

    @Test
    fun closeImmediatelyAfterOpenIsAllowed() {
        val (pos, accountAfterOpen) = openJpyLong()
        // T+0：同一个 now，不需要任何等待
        val result = FxTradingEngine.close(accountAfterOpen, pos, midJpy(), jpyToCny, fixedNow)
        assertTrue(result is FxTradingEngine.FxOrderResult.Closed)
        // 同一 mid 平仓：开仓 ask 152.005、平仓 bid 151.995，浮亏 -500 分；佣金 0
        assertEquals(
            Money(-500),
            (result as FxTradingEngine.FxOrderResult.Closed).realizedPnl
        )
        // 9,746,628 + 253,342 - 500
        assertEquals(Money(9_999_470), result.account.cashCny)
    }

    // ---------- 账户权益 ----------

    @Test
    fun accountEquityIncludesFloatingPnl() {
        val (pos, accountAfterOpen) = openJpyLong()
        val equity = FxTradingEngine.accountEquity(
            accountAfterOpen,
            listOf(pos),
            mapOf("USDJPY" to midJpy()),
            mapOf(Currency.JPY to jpyToCny)
        )
        // 9,746,628 + 同一 mid 的浮亏 -500
        assertEquals(Money(9_746_128), equity)
    }

    @Test
    fun accountEquityIsNullWithoutRateOrQuote() {
        val (pos, accountAfterOpen) = openJpyLong()
        assertNull(
            FxTradingEngine.accountEquity(
                accountAfterOpen, listOf(pos), mapOf("USDJPY" to midJpy()), emptyMap()
            )
        )
        assertNull(
            FxTradingEngine.accountEquity(
                accountAfterOpen, listOf(pos), emptyMap(), mapOf(Currency.JPY to jpyToCny)
            )
        )
    }

    @Test
    fun accountEquityWithoutPositionsIsCash() {
        assertEquals(
            Money(1_000_000),
            FxTradingEngine.accountEquity(account(1_000_000L), emptyList(), emptyMap(), emptyMap())
        )
    }

    // ---------- 强平 ----------

    /** USDCNY 多头浮亏 -53,000 分、USDJPY 多头浮亏 -3,000 分，权益 44,000，保证金 160,000。 */
    private fun stopOutSetup(): Triple<List<FxPosition>, Map<String, FxPrice>, Map<Currency, BigDecimal?>> {
        val lossBig = position(1L, usdCny, FxSide.BUY, 1_000_000L, FxPrice(710_015L, 5), Money(60_000))
        val lossSmall = position(2L, usdJpy, FxSide.BUY, 100_000L, FxPrice(152_005L, 3), Money(100_000))
        val quotes = mapOf(
            "USDCNY" to midUsdCny("7.09500"),
            "USDJPY" to midJpy("151.950")
        )
        val rates = mapOf(
            Currency.JPY to jpyToCny,
            Currency.USD to BigDecimal("7.10")
        )
        return Triple(listOf(lossBig, lossSmall), quotes, rates)
    }

    @Test
    fun stopOutBelowFiftyClosesLargestLossFirst() {
        val (positions, quotes, rates) = stopOutSetup()
        val account = account(100_000L)
        val closed = FxTradingEngine.stopOutPositions(positions, quotes, account, rates, fixedNow)

        // 初始：权益 = 100,000 - 53,000 - 3,000 = 44,000；44,000/160,000 ≈ 27.5% → 28%
        val equity = FxTradingEngine.accountEquity(account, positions, quotes, rates)!!
        assertEquals(Money(44_000), equity)
        assertEquals(28, FxMarginEngine.marginLevel(equity, Money(160_000)) ?: -1)

        // 只强平浮亏最大的 USDCNY 多头；平掉后权益 107,000-3,000=104,000 / 保证金 100,000 = 104% ≥ 100%，停止
        assertEquals(1, closed.size)
        val result = closed.single()
        assertEquals(1L, result.position.id)
        // 浮动亏损 -53,000（点差已含在 bid 中）
        assertEquals(Money(-53_000), result.realizedPnl)
        // 100,000 + 保证金 60,000 - 53,000
        assertEquals(Money(107_000), result.account.cashCny)
    }

    @Test
    fun stopOutNotTriggeredAboveFifty() {
        val (positions, quotes, rates) = stopOutSetup()
        // 权益 = 150,000 - 56,000 = 94,000；94,000/160,000 ≈ 58% ≥ 50%，不强平
        val closed = FxTradingEngine.stopOutPositions(positions, quotes, account(150_000L), rates, fixedNow)
        assertTrue(closed.isEmpty())
    }

    @Test
    fun stopOutIsEmptyWhenEquityCannotBeComputed() {
        val (positions, quotes, _) = stopOutSetup()
        val closed = FxTradingEngine.stopOutPositions(
            positions, quotes, account(100_000L), mapOf(Currency.USD to BigDecimal("7.10")), fixedNow
        )
        assertTrue("缺 JPY 汇率时不得猜测强平", closed.isEmpty())
    }

    @Test
    fun stopOutKeepsClosingUntilLevelRecovers() {
        // 三笔持仓：USDCNY 两笔各浮亏 -56,000、USDJPY 一笔浮亏 -3,000，保证金各 50,000，合计 150,000
        val p1 = position(11L, usdCny, FxSide.BUY, 1_000_000L, FxPrice(710_015L, 5), Money(50_000))
        val p2 = position(12L, usdCny, FxSide.BUY, 1_000_000L, FxPrice(710_015L, 5), Money(50_000))
        val p3 = position(13L, usdJpy, FxSide.BUY, 100_000L, FxPrice(152_005L, 3), Money(50_000))
        val quotes = mapOf(
            "USDCNY" to midUsdCny("7.09470"), // 亏损更大
            "USDJPY" to midJpy("151.950")
        )
        val rates = mapOf(Currency.JPY to jpyToCny)
        val account = account(100_000L)
        val closed = FxTradingEngine.stopOutPositions(listOf(p1, p2, p3), quotes, account, rates, fixedNow)
        assertTrue("至少要强平一笔", closed.isNotEmpty())
        // 强平顺序必须按亏损从大到小（先 USDCNY 的两笔，再 USDJPY）
        assertEquals(listOf(11L, 12L), closed.map { it.position.id })
        // 强平后保证金水平必须回到 ≥100（剩余持仓 p3 保证金 50,000）
        val remaining = listOf(p3)
        val equity = FxTradingEngine.accountEquity(closed.last().account, remaining, quotes, rates)!!
        val level = FxMarginEngine.marginLevel(equity, Money(50_000)) ?: -1
        assertTrue("强平后保证金水平应 ≥100，实际 $level", level >= 100)
        // 100,000 + 50,000 - 56,000 + 50,000 - 56,000 = 88,000；再减 p3 浮亏 3,000
        assertEquals(Money(88_000), closed.last().account.cashCny)
        assertEquals(Money(85_000), FxTradingEngine.accountEquity(closed.last().account, remaining, quotes, rates))
    }
}
