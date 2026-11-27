package com.stocksim.app.core.engine

import com.stocksim.app.core.model.AccountSnapshot
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/**
 * 用每日收盘快照构建资产曲线并计算统计指标。
 *
 * 约定：
 * - 同一 day 只保留最后写入（takenAt 最大）的快照，输出按 day 升序。
 * - range.days 以最后一天为锚，保留 [last-(days-1), last] 的点；day 解析失败的点不丢弃。
 * - 统计只使用 totalCny 非空的点；样本自然日跨度 < 30 天时不给年化（样本不足）。
 */
class EquityCurveBuilder {

    fun build(snapshots: List<AccountSnapshot>, range: EquityRange): EquityCurve {
        val byDay = LinkedHashMap<String, AccountSnapshot>()
        snapshots.sortedBy { it.takenAt }.forEach { snapshot ->
            byDay[snapshot.day] = snapshot
        }
        val ordered = byDay.values.sortedBy { it.day }
        val days = range.days
        val selected =
            if (days == null || days <= 0) ordered else withinRange(ordered, days)
        return EquityCurve(
            points = selected.map { EquityPoint(day = it.day, totalCny = it.totalCny) }
        )
    }

    fun stats(curve: EquityCurve): EquityStats {
        val priced = curve.points.filter { it.totalCny != null }
        if (priced.size < 2) {
            return EquityStats(
                cumulativeReturnPercent = null,
                maxDrawdownPercent = null,
                annualizedPercent = null,
                sampleDays = priced.size,
                insufficientSample = true
            )
        }

        val first = priced.first().totalCny!!.toBigDecimal()
        val last = priced.last().totalCny!!.toBigDecimal()
        val sampleDays = sampleDays(priced)

        val cumulative =
            if (first.signum() > 0) {
                last.subtract(first)
                    .multiply(HUNDRED)
                    .divide(first, 2, RoundingMode.HALF_UP)
            } else {
                null
            }

        val maxDrawdown = maxDrawdown(priced)
        val insufficient = sampleDays < MIN_SAMPLE_DAYS
        val annualized =
            if (insufficient || cumulative == null || sampleDays <= 0) {
                null
            } else {
                cumulative.multiply(BigDecimal(365))
                    .divide(BigDecimal(sampleDays), 2, RoundingMode.HALF_UP)
            }

        return EquityStats(
            cumulativeReturnPercent = cumulative,
            maxDrawdownPercent = maxDrawdown,
            annualizedPercent = annualized,
            sampleDays = sampleDays,
            insufficientSample = insufficient
        )
    }

    private fun withinRange(points: List<AccountSnapshot>, days: Int): List<AccountSnapshot> {
        if (points.isEmpty()) return points
        val latest = parseDay(points.last().day) ?: return points.takeLast(days)
        val cutoff = latest.minusDays((days - 1).toLong())
        return points.filter { point ->
            val day = parseDay(point.day)
            day == null || !day.isBefore(cutoff)
        }
    }

    private fun sampleDays(points: List<EquityPoint>): Int {
        val first = parseDay(points.first().day)
        val last = parseDay(points.last().day)
        return if (first != null && last != null) {
            (ChronoUnit.DAYS.between(first, last).toInt() + 1).coerceAtLeast(1)
        } else {
            points.size
        }
    }

    private fun maxDrawdown(points: List<EquityPoint>): BigDecimal {
        var peak = BigDecimal.ZERO
        var worst = BigDecimal.ZERO
        var started = false
        for (point in points) {
            val value = point.totalCny?.toBigDecimal() ?: continue
            if (!started) {
                started = true
                peak = value
                continue
            }
            if (value > peak) peak = value
            if (peak.signum() > 0) {
                val drawdown = peak.subtract(value)
                    .multiply(HUNDRED)
                    .divide(peak, 2, RoundingMode.HALF_UP)
                if (drawdown > worst) worst = drawdown
            }
        }
        return worst.setScale(2, RoundingMode.HALF_UP)
    }

    private fun parseDay(day: String): LocalDate? =
        try {
            LocalDate.parse(day)
        } catch (e: DateTimeParseException) {
            null
        }

    private companion object {
        val HUNDRED = BigDecimal(100)
        const val MIN_SAMPLE_DAYS = 30
    }
}
