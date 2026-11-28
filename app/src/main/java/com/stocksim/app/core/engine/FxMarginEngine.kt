package com.stocksim.app.core.engine

import com.stocksim.app.core.model.FxInstruments
import com.stocksim.app.core.model.FxPosition
import com.stocksim.app.core.model.FxPrice
import com.stocksim.app.core.model.FxSide
import com.stocksim.app.core.model.Money
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 外汇保证金引擎（纯 Kotlin，可 JVM 单测；不依赖 Room / Android）。
 *
 * 记账约定（G-2 / 7.3）：
 * - 账户币种默认 CNY；**保证金只从账户币种钱包冻结**，浮动盈亏也只结算回账户币种，
 *   其余 7 个币种钱包仅用于换汇持仓与总资产折算展示，不参与保证金冻结。
 *   这样避免 8×8 交叉冻结的组合爆炸。
 * - BUY 成交用 ask，SELL 成交用 bid；ask/bid 由 mid ± spread/2 合成，spread 取自
 *   [com.stocksim.app.core.model.FxInstrument.spreadPips]，禁止在业务分支里写死。
 * - 金额中间量一律 BigDecimal，最终 setScale(0, HALF_UP) 落 [Money]（分）。
 * - 缺 quote→account 汇率时返回 null，由上层拒单；禁止 1:1 冒充。
 */
object FxMarginEngine {

    const val MICRO_LOTS_PER_LOT: Long = 1_000_000L
    const val MIN_MICRO_LOTS: Long = 10_000L
    const val STEP_MICRO_LOTS: Long = 10_000L
    const val DEFAULT_LEVERAGE: Int = 30
    val LEVERAGES: List<Int> = listOf(1, 10, 30, 50, 100)

    /** 保证金水平（百分比整数）：< 100 触发 MarginCall，< 50 强制平仓。 */
    const val MARGIN_CALL_LEVEL: Int = 100
    const val STOP_OUT_LEVEL: Int = 50

    /** CNY 最小单位是分：1 元 = 100 分 = 2 位小数。 */
    private const val CNY_MINOR_SCALE = 2

    fun lots(microLots: Long): BigDecimal = BigDecimal.valueOf(microLots, 6)

    /** 名义价值：手数 × contractSize × 价格，单位为报价币种。 */
    fun notional(
        microLots: Long,
        price: FxPrice,
        contractSize: Long = FxInstruments.DEFAULT_CONTRACT_SIZE
    ): BigDecimal = lots(microLots)
        .multiply(BigDecimal.valueOf(contractSize))
        .multiply(price.toBigDecimal())

    /**
     * 所需保证金（账户币种 CNY）。缺汇率或参数非法返回 null。
     * [quoteToAccount] = 1 单位报价币种可兑换多少 CNY。
     */
    fun requiredMargin(
        microLots: Long,
        openPrice: FxPrice,
        leverage: Int,
        quoteToAccount: BigDecimal?
    ): Money? {
        if (microLots <= 0) return null
        if (leverage < 1) return null
        val rate = quoteToAccount?.takeIf { it.signum() > 0 } ?: return null
        val cny = notional(microLots, openPrice)
            .multiply(rate)
            .divide(BigDecimal.valueOf(leverage.toLong()), 2, RoundingMode.HALF_UP)
        return cnyToMoney(cny)
    }

    /**
     * 浮动盈亏（账户币种 CNY）：BUY 按 bid 平仓、SELL 按 ask 平仓，因此刚开仓即浮亏 = 点差成本。
     */
    fun floatingPnl(
        pos: FxPosition,
        bid: FxPrice,
        ask: FxPrice,
        quoteToAccount: BigDecimal?
    ): Money? {
        val rate = quoteToAccount?.takeIf { it.signum() > 0 } ?: return null
        val closePrice = if (pos.side.isBuy) bid else ask
        val diff = if (pos.side.isBuy) {
            closePrice.toBigDecimal().subtract(pos.openPrice.toBigDecimal())
        } else {
            pos.openPrice.toBigDecimal().subtract(closePrice.toBigDecimal())
        }
        val quoteAmount = diff
            .multiply(BigDecimal.valueOf(pos.instrument.contractSize))
            .multiply(lots(pos.microLots))
        return cnyToMoney(quoteAmount.multiply(rate))
    }

    /** 1 pip 的价值（账户币种 CNY）。缺汇率返回 null。 */
    fun pipValue(
        instrument: com.stocksim.app.core.model.FxInstrument,
        microLots: Long,
        quoteToAccount: BigDecimal?
    ): Money? {
        val rate = quoteToAccount?.takeIf { it.signum() > 0 } ?: return null
        val quoteAmount = instrument.pipSize
            .multiply(BigDecimal.valueOf(instrument.contractSize))
            .multiply(lots(microLots))
        return cnyToMoney(quoteAmount.multiply(rate))
    }

    /** 点差成本 = spread(pips) × pipValue。 */
    fun spreadCost(
        instrument: com.stocksim.app.core.model.FxInstrument,
        microLots: Long,
        quoteToAccount: BigDecimal?
    ): Money? {
        val one = pipValue(instrument, microLots, quoteToAccount) ?: return null
        return Money(one.minorUnits * instrument.spreadPips)
    }

    /** 保证金水平百分比整数；usedMargin 为 0 时返回 null（无持仓，UI 显示 "—"）。 */
    fun marginLevel(equity: Money, usedMargin: Money): Int? {
        if (usedMargin.isZero) return null
        val level = BigDecimal.valueOf(equity.minorUnits)
            .multiply(BigDecimal(100))
            .divide(BigDecimal.valueOf(usedMargin.minorUnits), 0, RoundingMode.HALF_UP)
        return level.toInt()
    }

    /**
     * 反解强平价（保证金水平 = 50%）。无法反解（缺汇率 / 无法形成亏损）返回 null。
     *
     * [usedMarginExSelf] 是本仓之外其他持仓占用的保证金；强平阈值按「本仓 + 其他」一起算。
     * 原签名未带汇率参数，缺汇率时无法换算账户币种，故追加 [quoteToAccount]。
     */
    fun stopOutPrice(
        pos: FxPosition,
        equity: Money,
        usedMarginExSelf: Money,
        quoteToAccount: BigDecimal?
    ): FxPrice? {
        val rate = quoteToAccount?.takeIf { it.signum() > 0 } ?: return null
        val usedTotal = usedMarginExSelf + pos.margin
        if (usedTotal.isZero) return null
        val targetEquity = Money(usedTotal.minorUnits * STOP_OUT_LEVEL / 100)
        val deltaCny = targetEquity - equity
        val units = BigDecimal.valueOf(pos.instrument.contractSize).multiply(lots(pos.microLots))
        if (units.signum() == 0) return null
        val priceDelta = deltaCny.toBigDecimal().divide(rate, 10, RoundingMode.HALF_UP)
            .divide(units, 10, RoundingMode.HALF_UP)
        val stop = if (pos.side == FxSide.BUY) {
            pos.openPrice.toBigDecimal().add(priceDelta)
        } else {
            pos.openPrice.toBigDecimal().subtract(priceDelta)
        }
        return FxPrice.fromBigDecimal(stop, pos.openPrice.scale)
    }

    /** ask = mid + spread/2（向上取整余量），bid = mid - spread/2。 */
    fun askPrice(mid: FxPrice, instrument: com.stocksim.app.core.model.FxInstrument): FxPrice =
        FxPrice(mid.raw + halfSpreadUp(instrument, mid.scale), mid.scale)

    fun bidPrice(mid: FxPrice, instrument: com.stocksim.app.core.model.FxInstrument): FxPrice =
        FxPrice(mid.raw - halfSpreadDown(instrument, mid.scale), mid.scale)

    private fun halfSpreadUp(instrument: com.stocksim.app.core.model.FxInstrument, scale: Int): Long {
        val total = pipRawOf(instrument, scale) * instrument.spreadPips
        return (total + 1) / 2
    }

    private fun halfSpreadDown(instrument: com.stocksim.app.core.model.FxInstrument, scale: Int): Long {
        val total = pipRawOf(instrument, scale) * instrument.spreadPips
        val up = (total + 1) / 2
        return total - up
    }

    private fun pipRawOf(instrument: com.stocksim.app.core.model.FxInstrument, scale: Int): Long =
        if (scale == instrument.priceScale) instrument.pipRaw else FxPrice(0L, scale).pipRaw

    private fun cnyToMoney(cny: BigDecimal): Money =
        Money(cny.movePointRight(CNY_MINOR_SCALE).setScale(0, RoundingMode.HALF_UP).toLong())
}
