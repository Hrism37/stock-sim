package com.stocksim.app.core.engine

import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FxInstrument
import com.stocksim.app.core.model.FxPosition
import com.stocksim.app.core.model.FxPrice
import com.stocksim.app.core.model.FxSide
import com.stocksim.app.core.model.Money
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 外汇保证金交易引擎（纯 Kotlin，不依赖 Room / Android，可直接 JVM 单测）。
 *
 * 记账口径（改动前务必先读，避免把点差算两次）：
 * - 点差只通过「成交价」体现：开仓 BUY 用 ask、SELL 用 bid；平仓 BUY 用 bid、SELL 用 ask。
 *   浮盈计算已经用 bid/ask 成交价，因此开仓和平仓都【不再】单独扣 [FxMarginEngine.spreadCost]。
 *   [FxMarginEngine.spreadCost] 仅供 UI 展示「预估点差成本」，不参与记账。
 * - 开仓现金变动 = -(保证金 + 开仓佣金)。
 * - 平仓现金变动 = +保证金 + 浮动盈亏 - 平仓佣金。
 * - 账户结算币种只有 CNY；缺汇率一律拒绝或返回 null，绝不按 1:1 折算。
 * - HKD 不参与外汇保证金（quote 币种是 JPY/CHF 等时依赖传入的 quoteToAccount）。
 */
object FxTradingEngine {

    /** 手数非法（必须 >0 且是 0.01 手整数倍）。 */
    const val REJECT_INVALID_VOLUME = "INVALID_VOLUME"
    /** 品种处于不可交易状态。 */
    const val REJECT_NOT_TRADABLE = "NOT_TRADABLE"
    /** 杠杆不在 1..100 之间。 */
    const val REJECT_INVALID_LEVERAGE = "INVALID_LEVERAGE"
    /** 缺少报价币种→账户币种汇率（或汇率非正）。 */
    const val REJECT_NO_RATE = "NO_RATE"
    /** 价格精度与品种不一致，或价格非正。 */
    const val REJECT_INVALID_PRICE = "INVALID_PRICE"
    /** 可用 CNY 现金不足以覆盖 保证金 + 佣金。 */
    const val REJECT_INSUFFICIENT_CASH = "INSUFFICIENT_CASH"

    /** 0.01 手 = 10_000 microLots（与 FxMarginEngine 的步进一致）。 */
    private const val MICRO_LOTS_PER_LOT_UNIT = 10_000L

    private val CNY = Currency.CNY

    data class FxOpenRequest(
        val instrument: FxInstrument,
        val side: FxSide,
        val microLots: Long,
        val midPrice: FxPrice,
        val leverage: Int,
        val quoteToAccount: BigDecimal?,
        val commissionPerLot: Money = Money.ZERO,
        val now: Long,
        /** 由仓库层生成的持仓主键；引擎不自行发号。 */
        val id: Long = 0L
    )

    sealed interface FxOrderResult {
        data class Opened(
            val position: FxPosition,
            val account: AccountState,
            val message: String
        ) : FxOrderResult

        data class Closed(
            val position: FxPosition,
            val account: AccountState,
            val realizedPnl: Money,
            val message: String
        ) : FxOrderResult

        data class Rejected(
            val reason: String,
            val message: String
        ) : FxOrderResult
    }

    // ------------------------------------------------------------------ 开仓

    /**
     * 开仓：校验手数 → 可交易 → 杠杆 → 价格精度 → 汇率 → 保证金/佣金 → 资金。
     * 现金只扣 保证金 + 佣金；点差在成交价（ask/bid）里，不重复扣。
     */
    fun open(account: AccountState, request: FxOpenRequest): FxOrderResult {
        val instrument = request.instrument

        if (request.microLots <= 0L || request.microLots % MICRO_LOTS_PER_LOT_UNIT != 0L) {
            return reject(
                REJECT_INVALID_VOLUME,
                "手数必须是 0.01 手的整数倍（${MICRO_LOTS_PER_LOT_UNIT} microLots），当前 ${request.microLots}"
            )
        }
        if (!instrument.tradable) {
            return reject(REJECT_NOT_TRADABLE, "${instrument.pair} 当前不可交易")
        }
        if (request.leverage !in 1..100) {
            return reject(REJECT_INVALID_LEVERAGE, "杠杆必须在 1..100 之间，当前 ${request.leverage}")
        }
        if (request.midPrice.scale != instrument.priceScale || request.midPrice.raw <= 0L) {
            return reject(
                REJECT_INVALID_PRICE,
                "${instrument.pair} 需要 ${instrument.priceScale} 位小数精度且价格为正，当前 ${request.midPrice}"
            )
        }
        val rate = rateOf(instrument.quote, request.quoteToAccount)
            ?: return reject(REJECT_NO_RATE, "缺少 ${instrument.quote}→CNY 汇率，无法折算保证金")

        // BUY 吃 ask，SELL 吃 bid（点差在这里体现一次）。
        val openPrice = if (request.side.isBuy) {
            FxMarginEngine.askPrice(request.midPrice, instrument)
        } else {
            FxMarginEngine.bidPrice(request.midPrice, instrument)
        }

        val margin = FxMarginEngine.requiredMargin(
            microLots = request.microLots,
            openPrice = openPrice,
            leverage = request.leverage,
            quoteToAccount = rate
        ) ?: return reject(REJECT_NO_RATE, "无法按汇率折算保证金")

        val commission = commissionFor(request.commissionPerLot, request.microLots)
        val requiredCash = margin + commission
        val balance = account.cashFor(CNY)
        if (balance < requiredCash) {
            return reject(
                REJECT_INSUFFICIENT_CASH,
                "可用资金不足：需要 ${requiredCash.toDecimalString()}（保证金 ${margin.toDecimalString()} + 佣金 ${commission.toDecimalString()}），" +
                    "可用 ${balance.toDecimalString()}"
            )
        }

        val position = FxPosition(
            id = request.id,
            instrument = instrument,
            side = request.side,
            microLots = request.microLots,
            openPrice = openPrice,
            leverage = request.leverage,
            margin = margin,
            openedAt = request.now,
            realizedPnl = Money.ZERO,
            accountCurrency = CNY
        )
        val message = "开仓成功：${request.side} ${instrument.pair} ${position.lotsText} 手，" +
            "成交价 ${openPrice.toDisplayString()}，保证金 ${margin.toDecimalString()}，佣金 ${commission.toDecimalString()}"
        return FxOrderResult.Opened(position, account.withCash(CNY, balance - requiredCash), message)
    }

    // ------------------------------------------------------------------ 平仓

    /**
     * 平仓：BUY 用 bid、SELL 用 ask 计算浮动盈亏；返还保证金并结算已实现盈亏。
     * 现金变动 = +保证金 + 浮动盈亏 - 平仓佣金（点差已含在 bid/ask 中，不重复扣）。
     * 调用方负责把原持仓从仓单中移除并持久化。
     */
    fun close(
        account: AccountState,
        position: FxPosition,
        exitPrice: FxPrice,
        quoteToAccount: BigDecimal?,
        now: Long,
        commissionPerLot: Money = Money.ZERO
    ): FxOrderResult {
        val instrument = position.instrument
        if (exitPrice.scale != instrument.priceScale || exitPrice.raw <= 0L) {
            return reject(
                REJECT_INVALID_PRICE,
                "${instrument.pair} 需要 ${instrument.priceScale} 位小数精度且价格为正，当前 ${exitPrice}"
            )
        }
        val rate = rateOf(instrument.quote, quoteToAccount)
            ?: return reject(REJECT_NO_RATE, "缺少 ${instrument.quote}→CNY 汇率，无法结算盈亏")

        val bid = FxMarginEngine.bidPrice(exitPrice, instrument)
        val ask = FxMarginEngine.askPrice(exitPrice, instrument)
        val floatingPnl = FxMarginEngine.floatingPnl(position, bid, ask, rate)
            ?: return reject(REJECT_NO_RATE, "无法按汇率折算浮动盈亏")

        val commission = commissionFor(commissionPerLot, position.microLots)
        val realizedPnl = floatingPnl - commission
        val balance = account.cashFor(CNY)
        val closedPosition = position.copy(realizedPnl = position.realizedPnl + realizedPnl)
        val message = "平仓成功：${position.side} ${instrument.pair} ${position.lotsText} 手，" +
            "平仓价 ${exitPrice.toDisplayString()}，已实现盈亏 ${realizedPnl.toDecimalString()}（浮动 ${floatingPnl.toDecimalString()}，佣金 ${commission.toDecimalString()}）"
        return FxOrderResult.Closed(
            position = closedPosition,
            account = account.withCash(CNY, balance + position.margin + realizedPnl),
            realizedPnl = realizedPnl,
            message = message
        )
    }

    // ------------------------------------------------------------------ 权益

    /**
     * 账户权益 = CNY 现金 + 全部持仓按当前报价折算的浮动盈亏。
     * 缺任一报价或汇率（或价格非法）返回 null，绝不按 1:1 猜测。
     */
    fun accountEquity(
        account: AccountState,
        positions: List<FxPosition>,
        quotes: Map<String, FxPrice>,
        quoteToAccount: Map<Currency, BigDecimal?>
    ): Money? {
        var equity = account.cashFor(CNY)
        for (position in positions) {
            val pnl = floatingPnlOf(position, quotes, quoteToAccount) ?: return null
            equity += pnl
        }
        return equity
    }

    // ------------------------------------------------------------------ 强平

    /**
     * 强平：初始保证金水平 < [FxMarginEngine.STOP_OUT_LEVEL] 时启动，按「浮动亏损从大到小」
     * 依次平仓，直到保证金水平 ≥ [FxMarginEngine.MARGIN_CALL_LEVEL] 或没有可结算持仓。
     * 返回按顺序成交的被强平列表；无法计算权益/汇率缺失时不强平（返回空）。
     */
    fun stopOutPositions(
        positions: List<FxPosition>,
        quotes: Map<String, FxPrice>,
        account: AccountState,
        quoteToAccount: Map<Currency, BigDecimal?>,
        now: Long
    ): List<FxOrderResult.Closed> {
        if (positions.isEmpty()) return emptyList()

        val initialEquity = accountEquity(account, positions, quotes, quoteToAccount) ?: return emptyList()
        val initialLevel = FxMarginEngine.marginLevel(initialEquity, totalMargin(positions)) ?: return emptyList()
        if (initialLevel >= FxMarginEngine.STOP_OUT_LEVEL) return emptyList()

        var working = account
        val remaining = positions.toMutableList()
        val liquidated = mutableListOf<FxOrderResult.Closed>()

        while (remaining.isNotEmpty()) {
            val equity = accountEquity(working, remaining, quotes, quoteToAccount) ?: break
            val level = FxMarginEngine.marginLevel(equity, totalMargin(remaining)) ?: break
            if (level >= FxMarginEngine.MARGIN_CALL_LEVEL) break

            // 亏损最大优先；亏损相同按持仓 id 升序，保证结果可复现。
            val candidate = remaining
                .mapNotNull { position ->
                    val pnl = floatingPnlOf(position, quotes, quoteToAccount) ?: return@mapNotNull null
                    position to pnl
                }
                .minWithOrNull(compareBy({ it.second.minorUnits }, { it.first.id }))
                ?.first
                ?: break

            val mid = quoteOf(candidate.instrument, quotes) ?: break
            val rate = rateOf(candidate.instrument.quote, quoteToAccount[candidate.instrument.quote]) ?: break
            val result = close(working, candidate, mid, rate, now)
            remaining.remove(candidate)
            if (result is FxOrderResult.Closed) {
                working = result.account
                liquidated += result
            }
        }
        return liquidated
    }

    // ------------------------------------------------------------------ 内部工具

    private fun totalMargin(positions: List<FxPosition>): Money =
        Money(positions.sumOf { it.margin.minorUnits })

    private fun floatingPnlOf(
        position: FxPosition,
        quotes: Map<String, FxPrice>,
        quoteToAccount: Map<Currency, BigDecimal?>
    ): Money? {
        val instrument = position.instrument
        val mid = quoteOf(instrument, quotes) ?: return null
        if (mid.scale != instrument.priceScale || mid.raw <= 0L) return null
        val rate = rateOf(instrument.quote, quoteToAccount[instrument.quote]) ?: return null
        return FxMarginEngine.floatingPnl(
            position,
            FxMarginEngine.bidPrice(mid, instrument),
            FxMarginEngine.askPrice(mid, instrument),
            rate
        )
    }

    private fun quoteOf(instrument: FxInstrument, quotes: Map<String, FxPrice>): FxPrice? =
        quotes[instrument.pair] ?: quotes[instrument.pair.uppercase()] ?: quotes[instrument.pair.lowercase()]

    /** 账户结算币种为 CNY：CNY 直接 1，其余币种必须给出 >0 的汇率。 */
    private fun rateOf(currency: Currency, rate: BigDecimal?): BigDecimal? =
        if (currency == CNY) BigDecimal.ONE else rate?.takeIf { it > BigDecimal.ZERO }

    /** 佣金 = 每标准手佣金 × 手数（microLots / 1_000_000），四舍五入到分。 */
    private fun commissionFor(commissionPerLot: Money, microLots: Long): Money {
        if (commissionPerLot.isZero || microLots <= 0L) return Money.ZERO
        val lots = BigDecimal.valueOf(microLots, 6)
        return Money(
            BigDecimal.valueOf(commissionPerLot.minorUnits)
                .multiply(lots)
                .setScale(0, RoundingMode.HALF_UP)
                .toLong()
        )
    }

    private fun reject(reason: String, message: String): FxOrderResult.Rejected =
        FxOrderResult.Rejected(reason, message)
}
