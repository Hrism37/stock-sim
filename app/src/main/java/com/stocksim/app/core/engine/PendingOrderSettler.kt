package com.stocksim.app.core.engine

import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.Order
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.OrderType

/**
 * 用「委托之后的历史行情」判断挂单/预约单当时能否成交，而不是只看现在是否开市。
 *
 * 规则（按提示词与用户确认）：
 * - 市价预约单：按开盘后第一笔价格成交（分时首点；没有分时用当日开盘价）。
 * - 限价单：在委托日之后的行情里找第一次触及限价的那一根——
 *   分时逐点判断，日线用最高/最低区间判断；触及即按限价整单成交。
 * - 当天没触及就保持挂单，顺延到之后交易日继续判断。
 * - 历史数据缺失（Empty/Failure）时返回 null，宁可继续挂单也不瞎成交。
 */
object PendingOrderSettler {

    data class Decision(val price: Money)

    fun decide(
        order: Order,
        intraday: List<MinutePoint>,
        daily: List<Candle>,
        fromDate: String? = null
    ): Decision? {
        val points = intraday.mapNotNull { point ->
            Money.fromDouble(point.price).takeIf { it > Money.ZERO }
        }
        if (order.orderType == OrderType.MARKET) {
            points.firstOrNull()?.let { return Decision(it) }
            val first = relevantDays(daily, fromDate).firstOrNull() ?: return null
            val open = Money.fromDouble(first.open).takeIf { it > Money.ZERO } ?: return null
            return Decision(open)
        }

        val limit = order.limitPrice ?: return null
        // 1) 分时：逐分钟判断是否触及
        val hitMinute = points.firstOrNull { price ->
            if (order.side == OrderSide.BUY) price <= limit else price >= limit
        }
        if (hitMinute != null) return Decision(limit)

        // 2) 日线区间兜底：限价落在当日振幅内即视为触及
        for (candle in relevantDays(daily, fromDate)) {
            val low = Money.fromDouble(candle.low)
            val high = Money.fromDouble(candle.high)
            if (order.side == OrderSide.BUY && low <= limit) return Decision(limit)
            if (order.side == OrderSide.SELL && high >= limit) return Decision(limit)
        }
        return null
    }

    private fun relevantDays(daily: List<Candle>, fromDate: String?): List<Candle> =
        if (fromDate == null) daily else daily.filter { it.date >= fromDate }.sortedBy { it.date }
}
