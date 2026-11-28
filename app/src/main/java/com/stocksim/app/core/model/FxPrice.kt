package com.stocksim.app.core.model

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 外汇报价：定点整数 + 固定小数位。
 *
 * 说明：G-2 要求 `@JvmInline value class FxPrice(val raw: Long, val scale: Int)`，但 Kotlin 的
 * inline value class 只允许一个属性，两个属性无法编译；因此改用 data class 保留同样的两个字段
 * 与同样的语义（raw 定点 + 固定 scale），不引入 Double。
 */
data class FxPrice(val raw: Long, val scale: Int) : Comparable<FxPrice> {

    init {
        require(scale >= 0) { "scale 不能为负" }
    }

    fun toBigDecimal(): BigDecimal = BigDecimal.valueOf(raw, scale)

    /** 定长补零输出，位数绝不跳动（USDJPY → "152.341"，EURUSD → "1.08456"）。 */
    fun toDisplayString(): String = toBigDecimal().setScale(scale, RoundingMode.HALF_UP).toPlainString()

    operator fun plus(other: FxPrice): FxPrice {
        requireSameScale(other)
        return FxPrice(raw + other.raw, scale)
    }

    operator fun minus(other: FxPrice): FxPrice {
        requireSameScale(other)
        return FxPrice(raw - other.raw, scale)
    }

    override fun compareTo(other: FxPrice): Int {
        requireSameScale(other)
        return raw.compareTo(other.raw)
    }

    /** 1 pip 对应的 raw 增量：由 G-2 的固定映射决定（JPY 对 scale=3、pip=0.01；其余 scale=5、pip=0.0001）。 */
    val pipRaw: Long get() = when (scale) {
        3 -> 10L
        else -> 10L
    }

    fun plusPips(pips: Int): FxPrice = FxPrice(raw + pipRaw * pips, scale)

    fun minusPips(pips: Int): FxPrice = FxPrice(raw - pipRaw * pips, scale)

    fun multiply(factor: BigDecimal): FxPrice =
        FxPrice(toBigDecimal().multiply(factor).movePointRight(scale).setScale(0, RoundingMode.HALF_UP).toLong(), scale)

    private fun requireSameScale(other: FxPrice) {
        require(scale == other.scale) { "不同 scale 的价格不能运算：$scale vs ${other.scale}" }
    }

    companion object {
        fun fromDecimal(text: String, scale: Int): FxPrice {
            val cleaned = text.trim().replace(",", "")
            val parsed = cleaned.toBigDecimalOrNull() ?: return FxPrice(0L, scale)
            return FxPrice(parsed.movePointRight(scale).setScale(0, RoundingMode.HALF_UP).toLong(), scale)
        }

        fun fromBigDecimal(value: BigDecimal, scale: Int): FxPrice =
            FxPrice(value.movePointRight(scale).setScale(0, RoundingMode.HALF_UP).toLong(), scale)
    }
}
