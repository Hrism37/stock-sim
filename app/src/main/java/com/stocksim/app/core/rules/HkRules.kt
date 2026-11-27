package com.stocksim.app.core.rules

import com.stocksim.app.core.model.FeeConfig
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime

/**
 * 港股规则：T+0、每手股数可配置（默认 100）、无涨跌幅限制；
 * 交易时段 09:30-16:00 HKT，16:00-16:10 收盘竞价；费率全部来自 FeeConfig。
 */
class HkRules(
    private val defaultLotSize: Int = 100,
    private val now: () -> Long = System::currentTimeMillis
) : MarketRules {

    override val market: Market = Market.HK

    override fun lotSize(symbol: Symbol): Int = defaultLotSize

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
        val time = Instant.ofEpochMilli(epochMillis).atZone(Market.HK.zoneId).toLocalTime()
        return when {
            time.isBefore(PRE_OPEN_START) -> CLOSED
            time.isBefore(MORNING_START) -> MarketSession(MarketPhase.PRE_OPEN, false, false)
            time.isBefore(MORNING_END) -> MarketSession(MarketPhase.MORNING, true, true)
            time.isBefore(AFTERNOON_START) -> MarketSession(MarketPhase.LUNCH_BREAK, false, false)
            time.isBefore(REGULAR_CLOSE) -> MarketSession(MarketPhase.AFTERNOON, true, true)
            time.isBefore(CLOSING_AUCTION_END) -> MarketSession(MarketPhase.CLOSING_AUCTION, true, false)
            else -> CLOSED
        }
    }

    override fun isTradingDay(epochMillis: Long): Boolean {
        val day = Instant.ofEpochMilli(epochMillis).atZone(Market.HK.zoneId).dayOfWeek
        return day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY
    }

    override fun fees(side: OrderSide, amount: Money, config: FeeConfig): FeeBreakdown {
        if (!amount.isPositive) return FeeBreakdown(Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO)
        val commission = maxOf(amount.timesRate(config.hkCommissionRate), config.hkMinCommission)
        val stampDuty = amount.timesRate(config.hkStampDutyRate) // 港股印花税买卖双边
        return FeeBreakdown(commission, stampDuty, Money.ZERO, commission + stampDuty)
    }

    private companion object {
        const val STALE_QUOTE_MILLIS = 900_000L
        val CLOSED = MarketSession(MarketPhase.CLOSED, false, false)
        val PRE_OPEN_START: LocalTime = LocalTime.of(9, 0)
        val MORNING_START: LocalTime = LocalTime.of(9, 30)
        val MORNING_END: LocalTime = LocalTime.of(12, 0)
        val AFTERNOON_START: LocalTime = LocalTime.of(13, 0)
        val REGULAR_CLOSE: LocalTime = LocalTime.of(16, 0)
        val CLOSING_AUCTION_END: LocalTime = LocalTime.of(16, 10)
    }
}
