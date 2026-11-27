package com.stocksim.app.core.rules

import com.stocksim.app.core.model.FeeConfig
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month

/**
 * 美股规则：T+0、1 股起（含碎股）、无涨跌幅限制、交易所时区 09:30-16:00 ET
 * （夏令时/冬令时由 America/New_York 的 ZoneRules 自动处理，盘前盘后不交易）；
 * 佣金取自 FeeConfig（默认 0 = 零佣金），不硬编码。
 */
class UsRules(
    private val now: () -> Long = System::currentTimeMillis
) : MarketRules {

    override val market: Market = Market.US

    override fun lotSize(symbol: Symbol): Int = 1

    override fun isTPlusOne(): Boolean = false

    override fun priceLimitPercent(symbol: Symbol, name: String?): Double? = null

    override fun limitUpPrice(prevClose: Double, symbol: Symbol, name: String?): Money? = null

    override fun limitDownPrice(prevClose: Double, symbol: Symbol, name: String?): Money? = null

    override fun isSuspended(quote: Quote): Boolean {
        if (quote.suspended) return true
        if (quote.latestPrice.isNaN() || quote.latestPrice <= 0.0) return true
        if (quote.fetchedAt <= 0L) return false
        return now() - quote.fetchedAt > STALE_QUOTE_MILLIS
    }

    override fun sessionAt(epochMillis: Long): MarketSession {
        if (!isTradingDay(epochMillis)) return CLOSED
        val time = Instant.ofEpochMilli(epochMillis).atZone(Market.US.zoneId).toLocalTime()
        return when {
            time.isBefore(PRE_MARKET_START) -> CLOSED
            time.isBefore(REGULAR_OPEN) -> MarketSession(MarketPhase.PRE_OPEN, false, false)
            time.isBefore(NOON) -> MarketSession(MarketPhase.MORNING, true, true)
            time.isBefore(REGULAR_CLOSE) -> MarketSession(MarketPhase.AFTERNOON, true, true)
            else -> CLOSED
        }
    }

    override fun isTradingDay(epochMillis: Long): Boolean {
        val date = Instant.ofEpochMilli(epochMillis).atZone(Market.US.zoneId).toLocalDate()
        if (date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY) return false
        return !isUsHoliday(date)
    }

    override fun fees(side: OrderSide, amount: Money, config: FeeConfig): FeeBreakdown {
        if (!amount.isPositive) return FeeBreakdown(Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO)
        val commission = maxOf(amount.timesRate(config.usCommissionRate), config.usMinCommission)
        return FeeBreakdown(commission, Money.ZERO, Money.ZERO, commission)
    }

    /** NYSE 主要节假日（observed 平移；Good Friday 从简略过）。 */
    private fun isUsHoliday(date: LocalDate): Boolean {
        val year = date.year
        val observed: (LocalDate) -> LocalDate = { day ->
            when (day.dayOfWeek) {
                DayOfWeek.SATURDAY -> day.minusDays(1)
                DayOfWeek.SUNDAY -> day.plusDays(1)
                else -> day
            }
        }
        val holidays = listOf(
            observed(LocalDate.of(year, 1, 1)),                       // 元旦
            nthWeekday(year, Month.JANUARY, DayOfWeek.MONDAY, 3),     // 马丁·路德·金日
            nthWeekday(year, Month.FEBRUARY, DayOfWeek.MONDAY, 3),    // 总统日
            lastWeekday(year, Month.MAY, DayOfWeek.MONDAY),           // 阵亡将士纪念日
            observed(LocalDate.of(year, 6, 19)),                      // 六月节
            observed(LocalDate.of(year, 7, 4)),                       // 独立日
            nthWeekday(year, Month.SEPTEMBER, DayOfWeek.MONDAY, 1),   // 劳动节
            nthWeekday(year, Month.NOVEMBER, DayOfWeek.THURSDAY, 4),  // 感恩节
            observed(LocalDate.of(year, 12, 25))                      // 圣诞
        )
        return holidays.contains(date)
    }

    private fun nthWeekday(year: Int, month: Month, weekday: DayOfWeek, ordinal: Int): LocalDate {
        var day = LocalDate.of(year, month, 1)
        while (day.dayOfWeek != weekday) day = day.plusDays(1)
        return day.plusWeeks((ordinal - 1).toLong())
    }

    private fun lastWeekday(year: Int, month: Month, weekday: DayOfWeek): LocalDate {
        var day = LocalDate.of(year, month, 1)
        day = day.withDayOfMonth(day.lengthOfMonth())
        while (day.dayOfWeek != weekday) day = day.minusDays(1)
        return day
    }

    private companion object {
        const val STALE_QUOTE_MILLIS = 900_000L
        val CLOSED = MarketSession(MarketPhase.CLOSED, false, false)
        val PRE_MARKET_START: LocalTime = LocalTime.of(4, 0)
        val REGULAR_OPEN: LocalTime = LocalTime.of(9, 30)
        val NOON: LocalTime = LocalTime.of(12, 0)
        val REGULAR_CLOSE: LocalTime = LocalTime.of(16, 0)
    }
}
