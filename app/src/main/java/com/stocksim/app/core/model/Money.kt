package com.stocksim.app.core.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * A monetary amount stored in the smallest currency unit (分 / cent).
 *
 * Money is a value class over [minorUnits]; Double must never be used for money
 * arithmetic anywhere in the app. Market data prices arrive as Double and are
 * converted at the boundary via [fromDouble].
 */
@JvmInline
value class Money(val minorUnits: Long) : Comparable<Money> {

    operator fun plus(other: Money): Money = Money(minorUnits + other.minorUnits)
    operator fun minus(other: Money): Money = Money(minorUnits - other.minorUnits)
    operator fun unaryMinus(): Money = Money(-minorUnits)
    operator fun times(multiplier: Int): Money = Money(minorUnits * multiplier)
    override fun compareTo(other: Money): Int = minorUnits.compareTo(other.minorUnits)

    fun add(other: Money): Money = this + other

    /** Integer division with HALF_UP rounding (used for average cost). */
    fun divide(divisor: Int): Money {
        if (divisor == 0) return ZERO
        return Money(
            BigDecimal.valueOf(minorUnits)
                .divide(BigDecimal(divisor), 0, RoundingMode.HALF_UP)
                .toLong()
        )
    }

    /** Applies a rate (fee, FX) with HALF_UP rounding at the minor-unit level. */
    fun timesRate(rate: BigDecimal): Money = Money(
        BigDecimal.valueOf(minorUnits).multiply(rate).setScale(0, RoundingMode.HALF_UP).toLong()
    )

    /** Allocates this amount by weights, returning remainders to the first buckets. */
    fun allocate(weights: List<BigDecimal>): List<Money> {
        val total = weights.fold(BigDecimal.ZERO) { acc, w -> acc.add(w) }
        if (total.signum() == 0) return weights.map { ZERO }
        val raw = weights.map { w -> BigDecimal.valueOf(minorUnits).multiply(w).divide(total, 0, RoundingMode.DOWN).toLong() }
        var leftover = minorUnits - raw.sum()
        return raw.mapIndexed { index, value ->
            if (leftover > 0) {
                leftover -= 1
                Money(value + 1)
            } else {
                Money(value)
            }
        }
    }

    val isZero: Boolean get() = minorUnits == 0L
    val isNegative: Boolean get() = minorUnits < 0L
    val isPositive: Boolean get() = minorUnits > 0L

    fun toBigDecimal(): BigDecimal = BigDecimal.valueOf(minorUnits, 2)

    fun toDecimalString(): String = toBigDecimal().setScale(2, RoundingMode.HALF_UP).toPlainString()

    override fun toString(): String = toDecimalString()

    companion object {
        val ZERO: Money = Money(0)

        fun of(minorUnits: Long): Money = Money(minorUnits)

        fun fromDouble(value: Double): Money {
            if (value.isNaN() || value.isInfinite()) return ZERO
            return fromBigDecimal(BigDecimal.valueOf(value), Currency.CNY)
        }

        /** Parses a decimal string such as "1472.36" into minor units for [currency]. */
        fun fromDecimal(text: String, currency: Currency): Money {
            val cleaned = text.trim().replace(",", "").replace("$", "").replace("¥", "")
            if (cleaned.isEmpty()) return ZERO
            val parsed = cleaned.toBigDecimalOrNull() ?: return ZERO
            val scaled = parsed.movePointRight(currency.scale).setScale(0, RoundingMode.HALF_UP)
            return Money(scaled.toLong())
        }

        fun fromBigDecimal(value: BigDecimal, currency: Currency): Money =
            Money(value.movePointRight(currency.scale).setScale(0, RoundingMode.HALF_UP).toLong())
    }
}

/** Deterministic (Locale-independent) formatting helpers; all screens use these. */
object MoneyFormat {
    private val symbols = DecimalFormatSymbols(Locale.US)

    fun format(amount: Money, currency: Currency? = null, showSymbol: Boolean = true): String {
        val decimals = currency?.minorUnitScale ?: 2
        val pattern = if (decimals <= 0) "#,##0" else "#,##0." + "0".repeat(decimals)
        val df = DecimalFormat(pattern, symbols)
        val body = df.format(BigDecimal.valueOf(amount.minorUnits, decimals))
        return if (showSymbol && currency != null) "${currency.symbol}$body" else body
    }

    fun formatSigned(amount: Money, currency: Currency? = null): String {
        val sign = when {
            amount.isPositive -> "+"
            amount.isNegative -> "-"
            else -> ""
        }
        val absolute = if (amount.isNegative) Money(-amount.minorUnits) else amount
        return sign + format(absolute, currency)
    }

    fun percent(value: Double, decimals: Int = 2): String {
        if (value.isNaN() || value.isInfinite()) return "—"
        val df = DecimalFormat("0.${"#".repeat(decimals)}", symbols)
        val sign = if (value > 0) "+" else ""
        return "$sign${df.format(value)}%"
    }

    fun percent(value: BigDecimal, decimals: Int = 2): String = percent(value.toDouble(), decimals)

    fun price(value: Double): String {
        if (value.isNaN() || value.isInfinite() || value == 0.0) return "—"
        val df = DecimalFormat("#,##0.00", symbols)
        return df.format(value)
    }

    fun quantity(value: Long): String {
        val df = DecimalFormat("#,##0", symbols)
        return df.format(value)
    }
}
