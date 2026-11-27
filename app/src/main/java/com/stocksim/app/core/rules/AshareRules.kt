package com.stocksim.app.core.rules

import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FeeConfig
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime

/**
 * A股规则：100 股整手、T+1、主板 ±10% / 创业板科创板 ±20% / ST ±5%，
 * 佣金 max(成交额×费率, 最低佣金)、印花税仅卖出、过户费双边；费率全部来自 FeeConfig。
 */
class AshareRules : MarketRules {

    override val market: Market = Market.ASHARE

    override fun lotSize(symbol: Symbol): Int = LOT_SIZE

    override fun isTPlusOne(): Boolean = true

    override fun priceLimitPercent(symbol: Symbol, name: String?): Double? {
        val upperName = name?.uppercase() ?: ""
        if (upperName.contains("ST")) return 5.0
        val code = symbol.code
        return when {
            code.startsWith("300") || code.startsWith("301") ||
                code.startsWith("688") || code.startsWith("689") -> 20.0
            else -> 10.0
        }
    }

    override fun limitUpPrice(prevClose: Double, symbol: Symbol, name: String?): Money? {
        val percent = priceLimitPercent(symbol, name) ?: return null
        return limitPrice(prevClose, percent, up = true)
    }

    override fun limitDownPrice(prevClose: Double, symbol: Symbol, name: String?): Money? {
        val percent = priceLimitPercent(symbol, name) ?: return null
        return limitPrice(prevClose, percent, up = false)
    }

    /** 昨收 × (1 ± 限幅)，最终按 0.01 元 HALF_UP 取整（全程 Money 分单位，不用 Double 算钱）。 */
    private fun limitPrice(prevClose: Double, percent: Double, up: Boolean): Money? {
        if (prevClose.isNaN() || prevClose.isInfinite() || prevClose <= 0.0) return null
        val rate = BigDecimal.valueOf(percent).movePointLeft(2)
        val multiplier = if (up) BigDecimal.ONE.add(rate) else BigDecimal.ONE.subtract(rate)
        return Money.fromBigDecimal(BigDecimal.valueOf(prevClose).multiply(multiplier), Currency.CNY)
    }

    override fun isSuspended(quote: Quote): Boolean =
        quote.suspended || quote.latestPrice.isNaN() || quote.latestPrice <= 0.0

    override fun sessionAt(epochMillis: Long): MarketSession {
        if (!isTradingDay(epochMillis)) return CLOSED
        val time = Instant.ofEpochMilli(epochMillis).atZone(Market.ASHARE.zoneId).toLocalTime()
        return when {
            time.isBefore(AUCTION_START) -> MarketSession(MarketPhase.PRE_OPEN, false, false)
            time.isBefore(AUCTION_END) -> MarketSession(MarketPhase.CALL_AUCTION, true, false)
            time.isBefore(MORNING_START) -> MarketSession(MarketPhase.PRE_OPEN, false, false)
            time.isBefore(MORNING_END) -> MarketSession(MarketPhase.MORNING, true, true)
            time.isBefore(AFTERNOON_START) -> MarketSession(MarketPhase.LUNCH_BREAK, false, false)
            time.isBefore(AFTERNOON_END) -> MarketSession(MarketPhase.AFTERNOON, true, true)
            else -> CLOSED
        }
    }

    override fun isTradingDay(epochMillis: Long): Boolean {
        val day = Instant.ofEpochMilli(epochMillis).atZone(Market.ASHARE.zoneId).dayOfWeek
        return day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY
    }

    override fun fees(side: OrderSide, amount: Money, config: FeeConfig): FeeBreakdown {
        if (!amount.isPositive) return FeeBreakdown(Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO)
        val commission = maxOf(amount.timesRate(config.ashareCommissionRate), config.ashareMinCommission)
        val stampDuty = if (side == OrderSide.SELL) amount.timesRate(config.stampDutyRate) else Money.ZERO
        val transferFee = amount.timesRate(config.transferFeeRate)
        return FeeBreakdown(commission, stampDuty, transferFee, commission + stampDuty + transferFee)
    }

    private companion object {
        const val LOT_SIZE = 100
        val CLOSED = MarketSession(MarketPhase.CLOSED, false, false)
        val AUCTION_START: LocalTime = LocalTime.of(9, 15)
        val AUCTION_END: LocalTime = LocalTime.of(9, 25)
        val MORNING_START: LocalTime = LocalTime.of(9, 30)
        val MORNING_END: LocalTime = LocalTime.of(11, 30)
        val AFTERNOON_START: LocalTime = LocalTime.of(13, 0)
        val AFTERNOON_END: LocalTime = LocalTime.of(15, 0)
    }
}
