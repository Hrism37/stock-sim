package com.stocksim.app.core.engine

import com.stocksim.app.core.model.AccountSnapshot
import com.stocksim.app.core.model.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId

/** 资产曲线单测：快照排序/去重、区间过滤、累计收益率、最大回撤、样本不足时的年化。 */
class EquityCurveTest {

    private val builder = EquityCurveBuilder()
    private val shanghai = ZoneId.of("Asia/Shanghai")

    private fun takenAt(day: String): Long =
        LocalDate.parse(day).atStartOfDay(shanghai).toInstant().toEpochMilli()

    private fun snapshot(day: String, total: Money?, takenAt: Long = takenAt(day)): AccountSnapshot =
        AccountSnapshot(
            day = day,
            takenAt = takenAt,
            cashCny = total ?: Money.ZERO,
            cashUsd = Money.ZERO,
            marketValueCny = Money.ZERO,
            marketValueUsd = Money.ZERO,
            totalCny = total
        )

    /** 从 start 起连续 count 天，每天一个快照；totals 依次对应。 */
    private fun series(startDay: String, totals: List<Money?>): List<AccountSnapshot> {
        val start = LocalDate.parse(startDay)
        return totals.mapIndexed { index, total ->
            val day = start.plusDays(index.toLong()).toString()
            snapshot(day, total)
        }
    }

    private fun assertBig(expected: String, actual: BigDecimal?) {
        assertTrue("期望 $expected，实际 $actual", actual != null)
        assertEquals(0, actual!!.compareTo(BigDecimal(expected)))
    }

    // ---------- build ----------

    @Test
    fun buildSortsByDayAndDropsDuplicateDay() {
        val curve = builder.build(
            listOf(
                snapshot("2026-11-03", Money(30_000)),
                snapshot("2026-11-01", Money(10_000)),
                snapshot("2026-11-02", Money(20_000), takenAt = takenAt("2026-11-02") + 1_000L),
                snapshot("2026-11-02", Money(21_000), takenAt = takenAt("2026-11-02") + 2_000L)
            ),
            EquityRange.ALL
        )
        assertEquals(listOf("2026-11-01", "2026-11-02", "2026-11-03"), curve.points.map { it.day })
        assertEquals(Money(21_000), curve.points[1].totalCny) // 同一天后写入的覆盖先写入的
    }

    @Test
    fun weekRangeKeepsLastSevenNaturalDays() {
        val snapshots = series("2026-11-18", (1..10).map { Money(it * 10_000L) })
        val curve = builder.build(snapshots, EquityRange.WEEK)
        assertEquals(7, curve.points.size)
        assertEquals("2026-11-21", curve.points.first().day) // 11-27 往前 6 天
        assertEquals("2026-11-27", curve.points.last().day)
    }

    @Test
    fun monthAndAllRanges() {
        val snapshots = series("2026-10-01", (1..60).map { Money(it * 1_000L) })
        assertEquals(30, builder.build(snapshots, EquityRange.MONTH).points.size)
        assertEquals(60, builder.build(snapshots, EquityRange.ALL).points.size)
        assertNull(EquityRange.ALL.days)
    }

    @Test
    fun emptySnapshotsProduceEmptyCurve() {
        val curve = builder.build(emptyList(), EquityRange.ALL)
        assertTrue(curve.points.isEmpty())
        val stats = builder.stats(curve)
        assertEquals(0, stats.sampleDays)
        assertTrue(stats.insufficientSample)
        assertNull(stats.cumulativeReturnPercent)
        assertNull(stats.maxDrawdownPercent)
        assertNull(stats.annualizedPercent)
    }

    // ---------- stats ----------

    @Test
    fun thirtyDaySeriesHasCumulativeAndAnnualizedReturn() {
        val snapshots = series(
            "2026-01-01",
            listOf(Money(100_000)) + (2..29).map { Money(101_000) } + listOf(Money(110_000))
        )
        val curve = builder.build(snapshots, EquityRange.ALL)
        val stats = builder.stats(curve)
        assertEquals(30, stats.sampleDays)
        assertFalse(stats.insufficientSample)
        assertBig("10.00", stats.cumulativeReturnPercent)
        // 10% × 365 / 30 = 121.67
        assertBig("121.67", stats.annualizedPercent)
        assertBig("0.00", stats.maxDrawdownPercent) // 单调不跌
    }

    @Test
    fun shortSeriesIsInsufficientSampleAndHasNoAnnualizedReturn() {
        val snapshots = series("2026-11-18", (0..9).map { Money(100_000L + it * 1_000L) })
        val stats = builder.stats(builder.build(snapshots, EquityRange.ALL))
        assertTrue(stats.insufficientSample)
        assertNull("样本 <30 天不给年化", stats.annualizedPercent)
        assertEquals(10, stats.sampleDays)
        assertBig("9.00", stats.cumulativeReturnPercent) // 100_000 → 109_000
    }

    @Test
    fun maxDrawdownUsesPeakToTrough() {
        val snapshots = series(
            "2026-11-01",
            listOf(Money(100_000), Money(120_000), Money(90_000), Money(110_000))
        )
        val stats = builder.stats(builder.build(snapshots, EquityRange.ALL))
        // 峰值 120_000 回撤到 90_000 = 25.00%
        assertBig("25.00", stats.maxDrawdownPercent)
        assertBig("10.00", stats.cumulativeReturnPercent) // 100_000 → 110_000
        assertTrue(stats.insufficientSample) // 只有 4 天
    }

    @Test
    fun nullPointsAreSkippedInStatistics() {
        val snapshots = listOf(
            snapshot("2026-11-01", Money(100_000)),
            snapshot("2026-11-02", null),
            snapshot("2026-11-03", Money(110_000))
        )
        val curve = builder.build(snapshots, EquityRange.ALL)
        assertEquals(3, curve.points.size) // 曲线本身保留 null 点
        val stats = builder.stats(curve)
        // 有效点首末为 11-01 与 11-03，含端点共 3 个自然日
        assertEquals(3, stats.sampleDays)
        assertBig("10.00", stats.cumulativeReturnPercent)
        assertTrue(stats.insufficientSample)
        assertNull(stats.annualizedPercent)
    }

    @Test
    fun zeroFirstValueGivesNoCumulativeReturn() {
        val snapshots = series("2026-01-01", listOf(Money.ZERO) + List(30) { Money(1_000) })
        val stats = builder.stats(builder.build(snapshots, EquityRange.ALL))
        assertNull(stats.cumulativeReturnPercent)
        assertNull(stats.annualizedPercent)
        assertEquals(31, stats.sampleDays)
        assertFalse(stats.insufficientSample)
    }
}
