package com.stocksim.app.ui.components

import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.MoneyFormat
import com.stocksim.app.core.model.Quote
import com.stocksim.app.data.provider.ProviderResult
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 纯 Kotlin 的价格/金额格式化，不依赖 Android 框架，可直接被 JVM 单测覆盖。
 *
 * 红线（第 0 轮 + 第 3 轮约束）：任何“取不到数据”的路径最终都必须让用户看见失败，
 * 价格/金额一律渲染 "—"，绝不能渲染成 0。
 */
object PriceFormat {

    const val DASH: String = "—"

    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)

    /** 行情价：null / NaN / 无穷 / <=0 全是 "—"（0 不是真实价格）。 */
    fun formatPriceOrDash(value: Double?): String {
        if (value == null || value.isNaN() || value.isInfinite() || value <= 0.0) return DASH
        return MoneyFormat.price(value)
    }

    /**
     * 把“这次行情的整体结果”和“单只股票的报价”合并成展示价：
     * Failure / Empty 时即使手里有旧 Quote 也必须渲染 "—"（避免把失败画成有效价）。
     */
    fun priceForResult(result: ProviderResult<*>?, quote: Quote?): String {
        if (result is ProviderResult.Failure || result is ProviderResult.Empty) return DASH
        return formatPriceOrDash(quote?.latestPrice)
    }

    fun formatAmountOrDash(amount: Money?): String =
        if (amount == null) DASH else MoneyFormat.format(amount)

    fun formatMoneyOrDash(amount: Money?, currency: Currency?): String =
        if (amount == null) DASH else MoneyFormat.format(amount, currency)

    fun formatSignedMoneyOrDash(amount: Money?, currency: Currency?): String =
        if (amount == null) DASH else MoneyFormat.formatSigned(amount, currency)

    fun formatPercentOrDash(value: Double?): String =
        if (value == null || value.isNaN() || value.isInfinite()) DASH else MoneyFormat.percent(value)

    fun formatPercentOrDash(value: BigDecimal?): String =
        if (value == null) DASH else formatPercentOrDash(value.toDouble())

    /** 涨跌额（价格单位，带正负号）。 */
    fun formatSignedPriceOrDash(change: Double?): String {
        if (change == null || change.isNaN() || change.isInfinite()) return DASH
        val sign = if (change > 0.0) "+" else ""
        return sign + BigDecimal.valueOf(change).setScale(2, RoundingMode.HALF_UP).toPlainString()
    }

    fun formatQuantityOrDash(value: Long?): String =
        if (value == null || value <= 0L) DASH else MoneyFormat.quantity(value)

    /** 成交量：null/0 渲染 "—"，否则按 万/亿 缩略（单位由调用方按市场补）。 */
    fun formatVolumeOrDash(value: Long?): String {
        if (value == null || value <= 0L) return DASH
        return formatCompact(value.toDouble())
    }

    /** 成交额 / 总市值等大数字，null 或非正数渲染 "—"。 */
    fun formatLargeNumberOrDash(value: Double?): String {
        if (value == null || value.isNaN() || value.isInfinite() || value <= 0.0) return DASH
        return formatCompact(value)
    }

    fun formatCompact(value: Double): String {
        if (value.isNaN() || value.isInfinite() || value <= 0.0) return DASH
        return when {
            value >= 1_0000_0000_0000.0 -> scaled(value / 1_0000_0000_0000.0) + "万亿"
            value >= 1_0000_0000.0 -> scaled(value / 1_0000_0000.0) + "亿"
            value >= 1_0000.0 -> scaled(value / 1_0000.0) + "万"
            else -> scaled(value)
        }
    }

    private fun scaled(value: Double): String =
        BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString()

    /** 浮盈相对成本的百分比，例如 "+12.34%"；成本为 0 或缺失时返回 "—"。 */
    fun formatSignedPercentage(pnl: Money?, cost: Money?): String {
        if (pnl == null || cost == null || cost.isZero) return DASH
        if (pnl.isZero) return "0.00%"
        val percent = pnl.toBigDecimal()
            .multiply(BigDecimal(100))
            .divide(cost.toBigDecimal(), 4, RoundingMode.HALF_UP)
            .setScale(2, RoundingMode.HALF_UP)
        return if (percent.signum() > 0) "+${percent.toPlainString()}%" else "${percent.toPlainString()}%"
    }

    fun clockLabel(epochMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis).atZone(zoneId).format(CLOCK)

    /**
     * 行情来源脚注：
     * Success -> "更新于 16:00"
     * Stale   -> "更新于 16:00 · 离线数据"
     * Empty   -> "暂无数据"
     * Failure -> "行情获取失败"
     */
    fun sourceLabel(
        result: ProviderResult<*>?,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String = when (result) {
        null -> "等待行情数据"
        is ProviderResult.Success -> "更新于 ${clockLabel(result.fetchedAt, zoneId)}"
        is ProviderResult.Stale -> "更新于 ${clockLabel(nowMillis - result.ageMillis, zoneId)} · 离线数据"
        is ProviderResult.Empty -> "暂无数据"
        is ProviderResult.Failure -> "行情获取失败"
    }

    /** A股时间戳形如 20261127161454；其它市场原样展示。 */
    fun formatQuoteTimestamp(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return DASH
        if (text.length == 14 && text.all { it.isDigit() }) {
            return "${text.substring(0, 4)}-${text.substring(4, 6)}-${text.substring(6, 8)} " +
                "${text.substring(8, 10)}:${text.substring(10, 12)}"
        }
        return text
    }
}
