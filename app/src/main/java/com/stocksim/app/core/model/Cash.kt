package com.stocksim.app.core.model

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 带币种的金额包装。
 *
 * 为什么不用 `Money(currency, minorUnits)`：现有 data/ui 层全部按 `Money(minorUnits)` 记账，
 * 改造签名会波及股票侧所有调用点且违反「股票侧行为一字不变」；用 Cash 包装即可在 core 内
 * 提供类型安全的跨币种拦截，而 `Money` 保持纯最小单位不变。
 *
 * 铁律：不同币种的 Cash 相加直接抛 [IllegalArgumentException]，禁止静默换算。
 */
data class Cash(val currency: Currency, val amount: Money) : Comparable<Cash> {

    val minorUnits: Long get() = amount.minorUnits

    /** 该币种的最小单位对应的十进制数值（JPY 用 0 位，其余 2 位）。 */
    fun decimal(): BigDecimal = BigDecimal.valueOf(amount.minorUnits, currency.minorUnitScale)

    operator fun plus(other: Cash): Cash {
        requireSame(other)
        return Cash(currency, amount + other.amount)
    }

    operator fun minus(other: Cash): Cash {
        requireSame(other)
        return Cash(currency, amount - other.amount)
    }

    operator fun times(multiplier: Long): Cash = Cash(currency, Money(amount.minorUnits * multiplier))

    operator fun unaryMinus(): Cash = Cash(currency, Money(-amount.minorUnits))

    override fun compareTo(other: Cash): Int {
        requireSame(other)
        return amount.compareTo(other.amount)
    }

    fun isZero(): Boolean = amount.isZero

    /**
     * 折算成人民币金额。[rate] 为「1 单位本币可兑换多少 CNY」。
     * 中间量用 BigDecimal，最终按 CNY 最小单位（分）HALF_UP 落 Money。
     */
    fun toCny(rate: BigDecimal): Money {
        require(rate.signum() > 0) { "汇率必须为正数" }
        val cny = decimal().multiply(rate).movePointRight(2).setScale(0, RoundingMode.HALF_UP)
        return Money(cny.toLong())
    }

    private fun requireSame(other: Cash) {
        require(currency == other.currency) {
            "跨币种运算不合法：${currency.code} 与 ${other.currency.code}"
        }
    }

    companion object {
        fun of(currency: Currency, minorUnits: Long): Cash = Cash(currency, Money(minorUnits))

        fun zero(currency: Currency): Cash = Cash(currency, Money.ZERO)

        fun fromDecimal(text: String, currency: Currency): Cash =
            Cash(currency, Money.fromDecimal(text, currency))
    }
}
