package com.stocksim.app.core.rules

import com.stocksim.app.core.model.FeeConfig
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * 外汇保证金规则（G-4）：
 * - 时段：周日 17:00 开盘 → 周五 17:00 收盘（America/New_York），期间 24 小时连续。
 * - T+0，无涨跌幅限制，不用「整手」概念（手数以 microLots 校验）。
 * - 报价超过 36 小时视为不可交易（免费日更源的口径保护）。
 * - 成本 = 点差（已含在 ask/bid）+ 可配置的每标准手固定佣金。
 *
 * 时区一律走 [ZONE]（夏令时由 JDK 处理），禁止手写 UTC 偏移、禁止依赖设备时区。
 */
class FxRules(private val now: () -> Long = System::currentTimeMillis) : MarketRules {

    override val market: Market = Market.FX

    override fun lotSize(symbol: Symbol): Int = 1

    override fun isTPlusOne(): Boolean = false

    override fun priceLimitPercent(symbol: Symbol, name: String?): Double? = null

    override fun limitUpPrice(prevClose: Double, symbol: Symbol, name: String?): Money? = null

    override fun limitDownPrice(prevClose: Double, symbol: Symbol, name: String?): Money? = null

    override fun isSuspended(quote: Quote): Boolean {
        if (quote.suspended) return true
        if (quote.latestPrice <= 0.0) return true
        if (quote.fetchedAt <= 0L) return false
        return now() - quote.fetchedAt > MAX_QUOTE_AGE_MILLIS
    }

    override fun sessionAt(epochMillis: Long): MarketSession {
        val ny = ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZONE)
        val day = ny.dayOfWeek
        val hour = ny.hour
        val closed = when (day) {
            DayOfWeek.SATURDAY -> true
            DayOfWeek.FRIDAY -> hour >= CLOSE_HOUR
            DayOfWeek.SUNDAY -> hour < OPEN_HOUR
            else -> false
        }
        return if (closed) {
            MarketSession(MarketPhase.CLOSED, acceptsOrders = false, continuousTrading = false)
        } else {
            MarketSession(MarketPhase.MORNING, acceptsOrders = true, continuousTrading = true)
        }
    }

    override fun isTradingDay(epochMillis: Long): Boolean = sessionAt(epochMillis).acceptsOrders

    /** 点差已含在报价里，这里只返回固定佣金口径（按 amount 无法推手数，故为 0，实际佣金见 [commissionForMicroLots]）。 */
    override fun fees(side: OrderSide, amount: Money, config: FeeConfig): FeeBreakdown = FeeBreakdown(
        commission = Money.ZERO,
        stampDuty = Money.ZERO,
        transferFee = Money.ZERO,
        total = Money.ZERO
    )

    /** 每标准手固定佣金 × 手数（microLots / 1_000_000）。 */
    fun commissionForMicroLots(microLots: Long, config: FeeConfig): Money {
        val perLot = config.fxCommissionPerLot
        if (perLot.isZero || microLots <= 0) return Money.ZERO
        val value = perLot.toBigDecimal()
            .multiply(java.math.BigDecimal.valueOf(microLots, 6))
        return Money(value.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong())
    }

    /** 下一次开盘时间（epoch millis，纽约 17:00）；当前正在盘中时返回下周日。 */
    fun nextOpenAt(epochMillis: Long): Long {
        val ny = ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZONE)
        var candidate = ZonedDateTime.of(ny.toLocalDate(), java.time.LocalTime.of(OPEN_HOUR, 0), ZONE)
        var guard = 0
        while (guard < 8) {
            if (candidate.dayOfWeek == DayOfWeek.SUNDAY && candidate.toInstant().toEpochMilli() > epochMillis) {
                return candidate.toInstant().toEpochMilli()
            }
            candidate = candidate.plusDays(1)
            guard++
        }
        return candidate.toInstant().toEpochMilli()
    }

    /** 休市文案（含下次开盘时间，按设备展示时区格式化；禁止硬编码「周一 06:00」）。 */
    fun sessionHint(epochMillis: Long): String {
        if (sessionAt(epochMillis).acceptsOrders) return "外汇市场交易中（24 小时连续）"
        val next = nextOpenAt(epochMillis)
        val text = ZonedDateTime.ofInstant(Instant.ofEpochMilli(next), ZoneId.systemDefault())
            .format(HINT_FORMATTER)
        return "外汇市场休市，下次开盘 $text"
    }

    companion object {
        val ZONE: ZoneId = ZoneId.of("America/New_York")
        const val OPEN_HOUR: Int = 17
        const val CLOSE_HOUR: Int = 17
        const val MAX_QUOTE_AGE_MILLIS: Long = 36L * 60 * 60 * 1000
        private val HINT_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
    }
}
