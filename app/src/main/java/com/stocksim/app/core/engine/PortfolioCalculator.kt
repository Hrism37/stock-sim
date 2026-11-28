package com.stocksim.app.core.engine

import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.Cash
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.Position
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 计算市值与盈亏，两个现金钱包保持独立。
 *
 * 约定：
 * - CNY/USD 仓位分别计入各自币种的市值与成本；没有有效行情的仓位只计成本、不计市值，
 *   并让 totalCny 变为 null（无法给出可靠总资产）。
 * - HKD 仓位不折成 CNY（没有可用的 HKD/CNY 汇率），一旦出现就令 totalCny=null，
 *   由 UI 显示“—”，绝不按 1:1 折算。
 * - 有 USD 敞口但缺少 fxUsdCny 时 totalCny=null；只有 CNY 敞口时不需要汇率。
 */
class PortfolioCalculator {

    fun compute(
        account: AccountState,
        quotes: Map<Symbol, Quote>,
        fxUsdCny: BigDecimal?,
        initialCapitalCny: Money = Money.ZERO,
        initialCapitalUsd: Money = Money.ZERO,
        /** USD 之外的外币兑人民币汇率（AUD / JPY / GBP …）。 */
        fxCnyRates: Map<Currency, BigDecimal?> = emptyMap()
    ): PortfolioSummary {
        var marketValueCny = Money.ZERO
        var marketValueUsd = Money.ZERO
        var costCny = Money.ZERO
        var costUsd = Money.ZERO
        var pricedCostCny = Money.ZERO
        var pricedCostUsd = Money.ZERO
        var hasHkdExposure = false
        var hasUnpricedCny = false
        var hasUnpricedUsd = false

        for ((symbol, position) in account.positions) {
            if (position.quantity <= 0) continue
            val quote = quotes[symbol]
            when (symbol.market.currency) {
                Currency.CNY -> {
                    costCny += position.costTotal
                    if (hasUsablePrice(quote)) {
                        marketValueCny += positionValue(position, quote)
                        pricedCostCny += position.costTotal
                    } else {
                        hasUnpricedCny = true
                    }
                }
                Currency.USD -> {
                    costUsd += position.costTotal
                    if (hasUsablePrice(quote)) {
                        marketValueUsd += positionValue(position, quote)
                        pricedCostUsd += position.costTotal
                    } else {
                        hasUnpricedUsd = true
                    }
                }
                else -> hasHkdExposure = true
            }
        }

        val unrealizedPnlCny = marketValueCny - pricedCostCny
        val unrealizedPnlUsd = marketValueUsd - pricedCostUsd

        val usdExposure = account.cashUsd + marketValueUsd
        val fxUsable = fxUsdCny != null && fxUsdCny.signum() > 0
        // 外币现金（USD 之外）逐币种折算；任一有敞口的币种缺汇率，合计就是 "—"。
        var foreignCny = Money.ZERO
        var foreignMissing = false
        for ((currency, cash) in account.foreignCash) {
            if (cash.isZero) continue
            val rate = fxCnyRates[currency]?.takeIf { it.signum() > 0 }
            if (rate == null) foreignMissing = true else foreignCny += Cash(currency, cash).toCny(rate)
        }
        val totalCny: Money? = when {
            hasHkdExposure -> null
            hasUnpricedCny || hasUnpricedUsd -> null
            foreignMissing -> null
            usdExposure.isZero -> account.cashCny + marketValueCny + foreignCny
            !fxUsable -> null
            else -> account.cashCny + marketValueCny + usdExposure.timesRate(fxUsdCny!!) + foreignCny
        }

        val initialTotal: Money? = when {
            initialCapitalUsd.isZero -> initialCapitalCny
            !fxUsable -> null
            else -> initialCapitalCny + initialCapitalUsd.timesRate(fxUsdCny!!)
        }

        val totalReturnPercent: BigDecimal? =
            if (totalCny != null && initialTotal != null && initialTotal.isPositive) {
                totalCny.toBigDecimal()
                    .subtract(initialTotal.toBigDecimal())
                    .multiply(HUNDRED)
                    .divide(initialTotal.toBigDecimal(), 2, RoundingMode.HALF_UP)
            } else {
                null
            }

        return PortfolioSummary(
            cashCny = account.cashCny,
            cashUsd = account.cashUsd,
            marketValueCny = marketValueCny,
            marketValueUsd = marketValueUsd,
            costCny = costCny,
            costUsd = costUsd,
            unrealizedPnlCny = unrealizedPnlCny,
            unrealizedPnlUsd = unrealizedPnlUsd,
            realizedPnlCny = account.realizedPnlCny,
            realizedPnlUsd = account.realizedPnlUsd,
            totalCny = totalCny,
            totalReturnPercent = totalReturnPercent,
            fxUsdCny = fxUsdCny,
            foreignCash = account.foreignCash,
            fxRates = fxCnyRates
        )
    }

    fun positionValue(position: Position, quote: Quote?): Money {
        if (position.quantity <= 0) return Money.ZERO
        if (!hasUsablePrice(quote)) return Money.ZERO
        return Money.fromDouble(quote!!.latestPrice).times(position.quantity)
    }

    private fun hasUsablePrice(quote: Quote?): Boolean {
        if (quote == null) return false
        val price = quote.latestPrice
        return !price.isNaN() && !price.isInfinite() && price > 0.0
    }

    private companion object {
        val HUNDRED = BigDecimal(100)
    }
}
