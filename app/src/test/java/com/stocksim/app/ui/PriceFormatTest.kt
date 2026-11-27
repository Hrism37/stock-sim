package com.stocksim.app.ui

import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Money
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.ui.components.PriceFormat
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 格式化层的纯 JVM 单测：重点锁住“失败/无数据绝不能渲染成 0”这条红线，
 * 以及 万/亿/万亿 缩略、三态来源文案。
 */
class PriceFormatTest {

    @Test
    fun `price renders dash for missing or non-positive values`() {
        assertEquals("—", PriceFormat.formatPriceOrDash(null))
        assertEquals("—", PriceFormat.formatPriceOrDash(Double.NaN))
        assertEquals("—", PriceFormat.formatPriceOrDash(0.0))
        assertEquals("—", PriceFormat.formatPriceOrDash(-1.0))
        assertEquals("1,472.36", PriceFormat.formatPriceOrDash(1472.36))
        assertEquals("5.00", PriceFormat.formatPriceOrDash(5.0))
    }

    @Test
    fun `failure and empty override any stale quote with dash`() {
        assertEquals("—", PriceFormat.priceForResult(ProviderResult.Failure("网络断开"), null))
        assertEquals("—", PriceFormat.priceForResult(ProviderResult.Empty("无数据"), null))
        assertEquals("—", PriceFormat.priceForResult(null, null))
    }

    @Test
    fun `success and stale keep the price`() {
        val success = ProviderResult.Success(data = "ok", providerId = "mock", fetchedAt = 0L)
        val stale = ProviderResult.Stale(data = "ok", ageMillis = 60_000L, reason = "cache")
        assertEquals("—", PriceFormat.priceForResult(success, null))
        assertEquals("—", PriceFormat.priceForResult(stale, null))
    }

    @Test
    fun `money and amount fall back to dash`() {
        assertEquals("—", PriceFormat.formatMoneyOrDash(null, Currency.CNY))
        assertEquals("¥12,345.67", PriceFormat.formatMoneyOrDash(Money(1_234_567), Currency.CNY))
        assertEquals("12,345.67", PriceFormat.formatMoneyOrDash(Money(1_234_567), null))
        assertEquals("—", PriceFormat.formatAmountOrDash(null))
        assertEquals("12,345.67", PriceFormat.formatAmountOrDash(Money(1_234_567)))
    }

    @Test
    fun `signed money keeps sign and symbol`() {
        assertEquals("—", PriceFormat.formatSignedMoneyOrDash(null, Currency.CNY))
        assertEquals("+¥1.00", PriceFormat.formatSignedMoneyOrDash(Money(100), Currency.CNY))
        assertEquals("-¥1.00", PriceFormat.formatSignedMoneyOrDash(Money(-100), Currency.CNY))
    }

    @Test
    fun `percent renders dash for missing and sign for gains`() {
        assertEquals("—", PriceFormat.formatPercentOrDash(null as Double?))
        assertEquals("—", PriceFormat.formatPercentOrDash(null as BigDecimal?))
        assertEquals("+12.34%", PriceFormat.formatPercentOrDash(12.34))
        assertEquals("-1.5%", PriceFormat.formatPercentOrDash(-1.5))
        assertEquals("0%", PriceFormat.formatPercentOrDash(0.0))
        assertEquals("+12.34%", PriceFormat.formatPercentOrDash(BigDecimal("12.34")))
    }

    @Test
    fun `signed price and percentage helpers`() {
        assertEquals("—", PriceFormat.formatSignedPriceOrDash(null))
        assertEquals("+1.20", PriceFormat.formatSignedPriceOrDash(1.2))
        assertEquals("-0.35", PriceFormat.formatSignedPriceOrDash(-0.35))
        assertEquals("0.00", PriceFormat.formatSignedPriceOrDash(0.0))
        assertEquals("—", PriceFormat.formatSignedPercentage(null, Money(100)))
        assertEquals("—", PriceFormat.formatSignedPercentage(Money(100), null))
        assertEquals("—", PriceFormat.formatSignedPercentage(Money(100), Money.ZERO))
        assertEquals("0.00%", PriceFormat.formatSignedPercentage(Money.ZERO, Money(100)))
        assertEquals("+12.34%", PriceFormat.formatSignedPercentage(Money(1234), Money(10000)))
        assertEquals("-12.34%", PriceFormat.formatSignedPercentage(Money(-1234), Money(10000)))
    }

    @Test
    fun `quantity and volume fall back to dash`() {
        assertEquals("—", PriceFormat.formatQuantityOrDash(null))
        assertEquals("—", PriceFormat.formatQuantityOrDash(0L))
        assertEquals("100", PriceFormat.formatQuantityOrDash(100L))
        assertEquals("1,234,567", PriceFormat.formatQuantityOrDash(1_234_567L))
        assertEquals("—", PriceFormat.formatVolumeOrDash(null))
        assertEquals("—", PriceFormat.formatVolumeOrDash(0L))
        assertEquals("1.23万", PriceFormat.formatVolumeOrDash(12_345L))
    }

    @Test
    fun `large numbers shrink to 万 亿 万亿`() {
        assertEquals("—", PriceFormat.formatLargeNumberOrDash(null))
        assertEquals("—", PriceFormat.formatLargeNumberOrDash(0.0))
        assertEquals("—", PriceFormat.formatLargeNumberOrDash(Double.NaN))
        assertEquals("1.23万", PriceFormat.formatLargeNumberOrDash(12_345.0))
        assertEquals("1.23亿", PriceFormat.formatLargeNumberOrDash(123_456_789.0))
        assertEquals("1.23万亿", PriceFormat.formatLargeNumberOrDash(1_234_500_000_000.0))
        assertEquals("9999.00", PriceFormat.formatLargeNumberOrDash(9999.0))
    }

    @Test
    fun `source label covers success stale empty failure`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val fetchedAt = Instant.parse("2026-11-27T08:00:00Z").toEpochMilli()
        val success = ProviderResult.Success(data = "ok", providerId = "mock", fetchedAt = fetchedAt)
        val stale = ProviderResult.Stale(data = "ok", ageMillis = 3_600_000L, reason = "cache")
        assertEquals("更新于 16:00", PriceFormat.sourceLabel(success, fetchedAt, zone))
        assertEquals("更新于 16:00 · 离线数据", PriceFormat.sourceLabel(stale, fetchedAt + 3_600_000L, zone))
        assertEquals("暂无数据", PriceFormat.sourceLabel(ProviderResult.Empty("无数据"), fetchedAt, zone))
        assertEquals("行情获取失败", PriceFormat.sourceLabel(ProviderResult.Failure("网络断开"), fetchedAt, zone))
        assertEquals("等待行情数据", PriceFormat.sourceLabel(null, fetchedAt, zone))
    }

    @Test
    fun `quote timestamp formats ashare raw format only`() {
        assertEquals("—", PriceFormat.formatQuoteTimestamp(null))
        assertEquals("—", PriceFormat.formatQuoteTimestamp("  "))
        assertEquals("2026-11-27 16:14", PriceFormat.formatQuoteTimestamp("20261127161454"))
        assertEquals("2026-11-27T16:14:54Z", PriceFormat.formatQuoteTimestamp("2026-11-27T16:14:54Z"))
    }

    @Test
    fun `clock label is zero padded`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val millis = Instant.parse("2026-11-27T08:05:00Z").toEpochMilli()
        assertEquals("16:05", PriceFormat.clockLabel(millis, zone))
    }
}
