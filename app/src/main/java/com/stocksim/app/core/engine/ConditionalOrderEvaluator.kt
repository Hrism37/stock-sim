package com.stocksim.app.core.engine

import com.stocksim.app.core.model.ConditionalOrder
import com.stocksim.app.core.model.ConditionalOrderStatus
import com.stocksim.app.core.model.ConditionalOrderType
import java.math.BigDecimal

/**
 * 价格线的纯判定逻辑（不碰数据库、不碰网络，可 JVM 单测）。
 *
 * 为什么单独抽出来：触发判定是「钱」的边界，UI、轮询和将来的 Python 脚本三处必须是同一套语义。
 */
object ConditionalOrderEvaluator {

    /**
     * 是否命中。（多头 = 持仓为买入，空头 = 外汇卖出持仓。）
     *
     * 多头：买入线 跌到线下买；止损 跌破卖；止盈 涨到线上卖。
     * 空头：止损 涨破卖；止盈 跌破卖。
     */
    fun shouldTrigger(
        type: ConditionalOrderType,
        triggerPrice: BigDecimal,
        latestPrice: BigDecimal,
        longSide: Boolean = true
    ): Boolean = when (type) {
        ConditionalOrderType.BUY_ENTRY -> latestPrice <= triggerPrice
        ConditionalOrderType.STOP_LOSS ->
            if (longSide) latestPrice <= triggerPrice else latestPrice >= triggerPrice
        ConditionalOrderType.TAKE_PROFIT ->
            if (longSide) latestPrice >= triggerPrice else latestPrice <= triggerPrice
    }

    /**
     * 从同一标的的多条线里挑出一条本轮要执行的。
     *
     * 规则：空仓只允许买入线；持仓只允许止损/止盈；同时命中时 止损 > 止盈 > 买入线；
     * 一轮最多执行一条（成交后仓位与资金都变了，再判容易重复下单）。
     */
    fun selectToTrigger(
        orders: List<ConditionalOrder>,
        latestPrice: BigDecimal,
        hasPosition: Boolean,
        longSide: Boolean = true
    ): ConditionalOrder? = orders
        .asSequence()
        .filter { it.status == ConditionalOrderStatus.ACTIVE }
        .filter { order ->
            if (hasPosition) order.type != ConditionalOrderType.BUY_ENTRY
            else order.type == ConditionalOrderType.BUY_ENTRY
        }
        .filter { order -> shouldTrigger(order.type, order.triggerPrice, latestPrice, longSide) }
        .minByOrNull { priority(it.type) }

    /** 数字越小越优先：风控 > 止盈 > 开仓。 */
    fun priority(type: ConditionalOrderType): Int = when (type) {
        ConditionalOrderType.STOP_LOSS -> 0
        ConditionalOrderType.TAKE_PROFIT -> 1
        ConditionalOrderType.BUY_ENTRY -> 2
    }
}
