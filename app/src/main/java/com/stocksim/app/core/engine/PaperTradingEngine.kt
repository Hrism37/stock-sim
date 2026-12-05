package com.stocksim.app.core.engine

import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FeeConfig
import com.stocksim.app.core.model.Fill
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.Order
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.OrderStatus
import com.stocksim.app.core.model.OrderType
import com.stocksim.app.core.model.Position
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.core.rules.MarketRules
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Pure, framework-free simulated trading engine.
 *
 * Every decision is a function of the passed [AccountState]; callers (the
 * repository) persist the resulting order/fill/position atomically.
 */
class PaperTradingEngine(
    private val rulesProvider: (Market) -> MarketRules,
    private val feeConfigProvider: () -> FeeConfig,
    private val now: () -> Long = System::currentTimeMillis
) {

    /**
     * Validates and (for marketable orders) fills an order. Validation order is
     * fixed: 交易时段 → 停牌 → 涨跌幅限制 → 数量与整手 → 买入资金 → 卖出可卖数量.
     */
    fun placeOrder(
        symbol: Symbol,
        side: OrderSide,
        quantity: Int,
        orderType: OrderType,
        limitPrice: Money?,
        quoteAt: Quote,
        account: AccountState,
        pendingOrders: List<Order> = emptyList()
    ): OrderResult {
        val timestamp = now()
        val rules = rulesProvider(symbol.market)

        // 1) 交易时段：非交易时段可提前下单，挂成“预约单”，开盘后由 evaluatePendingOrders 触发。
        val preorder = !rules.sessionAt(timestamp).acceptsOrders
        if (quoteAt.symbol != symbol) {
            return rejected(RejectReason.INVALID_ORDER, "行情与委托标的不一致")
        }
        // 2) 停牌（预约单在开盘后再校验，收盘后的过期行情不代表停牌）
        if (!preorder && rules.isSuspended(quoteAt)) {
            return rejected(RejectReason.SUSPENDED, "${quoteAt.name}（${symbol.code}）当前停牌，暂不可${side.label}")
        }
        val quotePrice = Money.fromDouble(quoteAt.latestPrice)
        if (quotePrice <= Money.ZERO) {
            return rejected(RejectReason.NO_QUOTE, "暂无有效行情，无法${side.label}")
        }
        // 3) 涨跌幅限制：涨停禁买、跌停禁卖（预约单在开盘触发时再判断）
        if (!preorder) when (side) {
            OrderSide.BUY -> {
                val limitUp = rules.limitUpPrice(quoteAt.prevClose, symbol, quoteAt.name)
                if (limitUp != null && quotePrice >= limitUp) {
                    return rejected(RejectReason.PRICE_LIMIT_UP, "已涨停（${limitUp.toDecimalString()}），禁止买入")
                }
            }
            OrderSide.SELL -> {
                val limitDown = rules.limitDownPrice(quoteAt.prevClose, symbol, quoteAt.name)
                if (limitDown != null && quotePrice <= limitDown) {
                    return rejected(RejectReason.PRICE_LIMIT_DOWN, "已跌停（${limitDown.toDecimalString()}），禁止卖出")
                }
            }
        }
        // 4) 数量与整手
        if (quantity <= 0) return rejected(RejectReason.INVALID_ORDER, "委托数量必须大于 0")
        val lot = rules.lotSize(symbol)
        if (lot > 1 && quantity % lot != 0) {
            return rejected(RejectReason.INVALID_LOT, "${symbol.market.displayName}每手 $lot 股，委托数量必须为 $lot 的整数倍")
        }
        // 5) 委托价
        val orderPrice: Money = if (orderType == OrderType.LIMIT) {
            val requested = limitPrice
            if (requested == null || requested <= Money.ZERO) {
                return rejected(RejectReason.INVALID_ORDER, "限价委托必须填写有效委托价")
            }
            requested
        } else {
            quotePrice
        }
        // 6) 买入资金 / 卖出可卖数量（T+1 用 availableQuantity 表示冻结后的可卖量）
        val feeConfig = feeConfigProvider()
        val currency = symbol.market.currency
        if (side == OrderSide.BUY) {
            val gross = orderPrice * quantity
            val feeTotal = rules.fees(side, gross, feeConfig).total
            val wallet = CashLedger.walletOf(currency, account.cashCny, account.cashUsd, account.foreignCash)
            val reserved = reservedCash(currency, pendingOrders, feeConfig)
            val available = wallet - reserved
            val required = gross + feeTotal
            if (available < required) {
                return rejected(
                    RejectReason.INSUFFICIENT_CASH,
                    "可用资金不足：需要 ${required.toDecimalString()}，可用 ${available.toDecimalString()}"
                )
            }
        } else {
            val position = account.positions[symbol]
            val pendingSell = pendingOrders
                .filter { it.symbol == symbol && it.side == OrderSide.SELL && it.status == OrderStatus.PENDING }
                .sumOf { it.quantity }
            val available = (position?.availableQuantity ?: 0) - pendingSell
            if (available < quantity) {
                return rejected(RejectReason.INSUFFICIENT_POSITION, "可卖数量不足：可卖 $available 股，委托 $quantity 股")
            }
        }

        val order = Order(
            id = 0L,
            symbol = symbol,
            side = side,
            quantity = quantity,
            orderType = orderType,
            limitPrice = limitPrice,
            status = OrderStatus.PENDING,
            createdAt = timestamp,
            updatedAt = timestamp
        )
        // 限价单只挂单，等待 evaluatePendingOrders 触发；市价单立即整单成交。
        // 非交易时段的市价单同样挂成预约单，开盘后按最新价触发。
        if (orderType == OrderType.LIMIT || preorder) return OrderResult.Pending(order)
        return settle(order, quotePrice, account, rules, feeConfig, timestamp)
    }

    /**
     * Resting limit orders are re-evaluated on every quote refresh. No partial
     * fills: an order is filled whole or keeps waiting.
     *
     * 只有状态发生变化的委托才出现在返回值里（Filled / Rejected）；未触发或没有
     * 新鲜行情的委托保持 PENDING，不产生条目。
     */
    fun evaluatePendingOrders(
        pending: List<Order>,
        quotes: Map<Symbol, Quote>,
        account: AccountState
    ): List<OrderResult> {
        val results = mutableListOf<OrderResult>()
        var working = account
        val feeConfig = feeConfigProvider()
        val timestamp = now()
        for (order in pending.sortedBy { it.createdAt }) {
            if (order.status != OrderStatus.PENDING) continue
            val rules = rulesProvider(order.symbol.market)
            val quote = quotes[order.symbol] ?: continue
            if (!rules.sessionAt(timestamp).acceptsOrders) continue
            if (rules.isSuspended(quote)) continue
            val marketPrice = Money.fromDouble(quote.latestPrice)
            if (marketPrice <= Money.ZERO) continue
            // 非交易时段下的市价预约单：开盘后按最新价整单成交。
            if (order.orderType == OrderType.MARKET) {
                when (val result = settle(order, marketPrice, working, rules, feeConfig, timestamp)) {
                    is OrderResult.Filled -> {
                        working = result.account
                        results += result
                    }
                    is OrderResult.Rejected -> results += result
                    is OrderResult.Pending -> Unit
                }
                continue
            }
            val limit = order.limitPrice ?: continue
            val triggered = when (order.side) {
                OrderSide.BUY -> marketPrice <= limit
                OrderSide.SELL -> marketPrice >= limit
            }
            if (!triggered) continue
            // 成交价用刷新时的最新价：限价单按“不差于限价”的价格整单成交。
            when (val result = settle(order, marketPrice, working, rules, feeConfig, timestamp)) {
                is OrderResult.Filled -> {
                    working = result.account
                    results += result
                }
                is OrderResult.Rejected -> results += result
                is OrderResult.Pending -> Unit
            }
        }
        return results
    }

    /**
     * 按历史判定的成交价直接结算一条挂单（[PendingOrderSettler] 给出价格）。
     * 校验与状态写入仍复用 settle()，保证手续费、T+1、加权成本口径一致。
     */
    fun fillPendingAt(order: Order, fillPrice: Money, account: AccountState): OrderResult =
        settle(
            order = order,
            fillPrice = fillPrice,
            account = account,
            rules = rulesProvider(order.symbol.market),
            feeConfig = feeConfigProvider(),
            timestamp = now()
        )

    private fun settle(
        order: Order,
        fillPrice: Money,
        account: AccountState,
        rules: MarketRules,
        feeConfig: FeeConfig,
        timestamp: Long
    ): OrderResult {
        val gross = fillPrice * order.quantity
        val fees = rules.fees(order.side, gross, feeConfig)
        val currency = order.symbol.market.currency
        val filledOrder = order.copy(
            status = OrderStatus.FILLED,
            updatedAt = timestamp,
            filledPrice = fillPrice,
            fee = fees.total,
            filledAt = timestamp
        )
        return when (order.side) {
            OrderSide.BUY -> {
                val wallet = CashLedger.walletOf(currency, account.cashCny, account.cashUsd, account.foreignCash)
                val after = CashLedger.debit(wallet, gross + fees.total)
                    ?: return rejected(RejectReason.INSUFFICIENT_CASH, "可用资金不足，无法成交")
                val existing = account.positions[order.symbol]
                val position = Position(
                    symbol = order.symbol,
                    quantity = (existing?.quantity ?: 0) + order.quantity,
                    availableQuantity = (existing?.availableQuantity ?: 0) + if (rules.isTPlusOne()) 0 else order.quantity,
                    costTotal = (existing?.costTotal ?: Money.ZERO) + gross,
                    realizedPnl = existing?.realizedPnl ?: Money.ZERO,
                    openedAt = existing?.openedAt ?: timestamp,
                    updatedAt = timestamp,
                    segmentId = existing?.segmentId ?: timestamp
                )
                val filledAccount = withCash(account, currency, after)
                    .copy(positions = account.positions + (order.symbol to position))
                OrderResult.Filled(
                    order = filledOrder,
                    fill = Fill(
                        orderId = order.id,
                        symbol = order.symbol,
                        side = order.side,
                        quantity = order.quantity,
                        price = fillPrice,
                        fee = fees.total,
                        realizedPnl = null,
                        filledAt = timestamp
                    ),
                    account = filledAccount
                )
            }
            OrderSide.SELL -> {
                val existing = account.positions[order.symbol]
                    ?: return rejected(RejectReason.INSUFFICIENT_POSITION, "无可卖持仓，无法卖出")
                if (existing.availableQuantity < order.quantity) {
                    return rejected(RejectReason.INSUFFICIENT_POSITION, "可卖数量不足，无法卖出")
                }
                val costRemoved = removeCost(existing.costTotal, existing.quantity, order.quantity)
                val realized = gross - costRemoved - fees.total
                val remaining = existing.quantity - order.quantity
                val positions = account.positions.toMutableMap()
                if (remaining <= 0) {
                    // 清仓：移除持仓，之后再买入会生成新的 segmentId。
                    positions.remove(order.symbol)
                } else {
                    positions[order.symbol] = existing.copy(
                        quantity = remaining,
                        availableQuantity = existing.availableQuantity - order.quantity,
                        costTotal = existing.costTotal - costRemoved,
                        realizedPnl = existing.realizedPnl + realized,
                        updatedAt = timestamp
                    )
                }
                val wallet = CashLedger.walletOf(currency, account.cashCny, account.cashUsd, account.foreignCash)
                val filledAccount = withRealized(
                    withCash(account, currency, CashLedger.credit(wallet, gross - fees.total))
                        .copy(positions = positions),
                    currency,
                    realized
                )
                OrderResult.Filled(
                    order = filledOrder,
                    fill = Fill(
                        orderId = order.id,
                        symbol = order.symbol,
                        side = order.side,
                        quantity = order.quantity,
                        price = fillPrice,
                        fee = fees.total,
                        realizedPnl = realized,
                        filledAt = timestamp
                    ),
                    account = filledAccount
                )
            }
        }
    }

    /** 已挂未成交买单占用资金 = 限价 × 数量 + 该笔费用。 */
    private fun reservedCash(currency: Currency, pendingOrders: List<Order>, feeConfig: FeeConfig): Money {
        var total = Money.ZERO
        for (order in pendingOrders) {
            if (order.side != OrderSide.BUY || order.status != OrderStatus.PENDING) continue
            if (order.symbol.market.currency != currency) continue
            val price = order.limitPrice ?: continue
            val gross = price * order.quantity
            total += gross + rulesProvider(order.symbol.market).fees(order.side, gross, feeConfig).total
        }
        return total
    }

    /** 双钱包契约：CNY 与 HKD 共用 CNY 钱包（与 CashLedger.walletOf 的约定一致），USD 独立。 */
    private fun withCash(account: AccountState, currency: Currency, amount: Money): AccountState =
        account.withCash(currency, amount)

    private fun withRealized(account: AccountState, currency: Currency, delta: Money): AccountState =
        when (currency) {
            Currency.CNY -> account.copy(realizedPnlCny = account.realizedPnlCny + delta)
            Currency.USD -> account.copy(realizedPnlUsd = account.realizedPnlUsd + delta)
            Currency.HKD -> account.copy(realizedPnlHkd = account.realizedPnlHkd + delta)
            else -> account
        }

    private fun removeCost(costTotal: Money, quantity: Int, sold: Int): Money {
        if (quantity <= 0 || sold <= 0) return Money.ZERO
        if (sold >= quantity) return costTotal
        return Money(
            BigDecimal.valueOf(costTotal.minorUnits)
                .multiply(BigDecimal.valueOf(sold.toLong()))
                .divide(BigDecimal.valueOf(quantity.toLong()), 0, RoundingMode.HALF_UP)
                .toLong()
        )
    }

    private fun rejected(reason: RejectReason, message: String): OrderResult =
        OrderResult.Rejected(reason, message)
}
