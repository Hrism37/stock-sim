package com.stocksim.app.ui.charts

import com.stocksim.app.core.model.KlinePeriod
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Inclusive price range for the vertical axis. */
data class PriceBounds(val min: Double, val max: Double)

/** One donut segment. Angles are degrees, 0 = 3 o'clock, positive = clockwise. */
data class DonutArc(val startAngle: Float, val sweepAngle: Float)

/**
 * Pure math for the hand-drawn charts. Deliberately free of Android/Compose types
 * so the JVM unit tests can exercise every formula without Robolectric.
 */
internal object ChartMath {

    const val MIN_VISIBLE_BARS = 30
    const val MAX_VISIBLE_BARS = 300
    const val DEFAULT_VISIBLE_BARS = 90
    const val BASE_INDEX = 100.0
    const val PRICE_PADDING_RATIO = 0.04
    const val DONUT_START_ANGLE = -90f
    const val DONUT_TOTAL_DEGREES = 360f

    // ---------------------------------------------------------------- window

    /** Clamps a requested visible candle count to [30, 300], also bounded by total. */
    fun clampVisible(requested: Int, total: Int): Int {
        if (total <= 0) return 0
        val cap = min(MAX_VISIBLE_BARS, total)
        val lower = min(MIN_VISIBLE_BARS, cap)
        return requested.coerceIn(lower, cap)
    }

    fun clampVisible(requested: Float, total: Int): Int {
        if (!requested.isFinite()) return clampVisible(DEFAULT_VISIBLE_BARS, total)
        return clampVisible(requested.roundToInt(), total)
    }

    /** Visible count after one pinch gesture step (zoom > 1 = zoom in = fewer bars). */
    fun zoomVisible(current: Int, zoom: Float, total: Int): Int {
        if (total <= 0) return 0
        val base = if (current <= 0) DEFAULT_VISIBLE_BARS else current
        if (!zoom.isFinite() || zoom <= 0f) return clampVisible(base, total)
        return clampVisible(base.toFloat() / zoom, total)
    }

    /** Largest right offset (in bars) for the given window. */
    fun maxScrollOffset(total: Int, visible: Int): Int {
        if (total <= 0 || visible <= 0) return 0
        return max(0, total - visible)
    }

    fun clampScrollOffset(offset: Float, total: Int, visible: Int): Float {
        if (!offset.isFinite()) return 0f
        return offset.coerceIn(0f, maxScrollOffset(total, visible).toFloat())
    }

    /**
     * Fractional index of the left-most visible bar.
     * rightOffset = 0 shows the newest bars, larger values scroll into history.
     */
    fun visibleStart(total: Int, visible: Int, rightOffset: Float): Float {
        if (total <= 0 || visible <= 0) return 0f
        val maxOffset = maxScrollOffset(total, visible).toFloat()
        val offset = clampScrollOffset(rightOffset, total, visible)
        return (maxOffset - offset).coerceAtLeast(0f)
    }

    /** Bar index under a horizontal touch coordinate (fractional start aware). */
    fun barIndexAt(x: Float, plotLeft: Float, barWidth: Float, start: Float, total: Int): Int {
        if (total <= 0) return -1
        if (barWidth <= 0f || !x.isFinite() || !start.isFinite()) return 0
        val raw = start + (x - plotLeft) / barWidth
        val firstVisible = floor(start).toInt().coerceIn(0, total - 1)
        return floor(raw).toInt().coerceIn(firstVisible, total - 1)
    }

    /** X coordinate of the centre of [index] for the current window. */
    fun barCenterX(index: Int, start: Float, barWidth: Float, plotLeft: Float): Float {
        return plotLeft + (index - start + 0.5f) * barWidth
    }

    fun barWidth(plotWidth: Float, visible: Int): Float {
        if (plotWidth <= 0f || visible <= 0) return 0f
        return plotWidth / visible
    }

    // -------------------------------------------------------------------- MA

    /**
     * Simple moving average. Positions before the first full window are NaN.
     * A window containing a non-finite sample yields NaN for that position.
     */
    fun movingAverage(values: DoubleArray, period: Int): DoubleArray {
        val n = values.size
        val out = DoubleArray(n) { Double.NaN }
        if (n == 0 || period <= 0 || period > n) return out
        var sum = 0.0
        var count = 0
        for (i in 0 until n) {
            val v = values[i]
            if (v.isFinite()) {
                sum += v
                count++
            }
            if (i >= period) {
                val old = values[i - period]
                if (old.isFinite()) {
                    sum -= old
                    count--
                }
            }
            if (i >= period - 1) {
                out[i] = if (count == period) sum / period else Double.NaN
            }
        }
        return out
    }

    // ----------------------------------------------------------- normalising

    /** Scales a series so its first finite non-zero sample becomes 100. */
    fun normalizeBase100(values: DoubleArray): DoubleArray {
        if (values.isEmpty()) return DoubleArray(0)
        var base = 0.0
        for (v in values) {
            if (v.isFinite() && abs(v) > 1e-12) {
                base = v
                break
            }
        }
        val out = DoubleArray(values.size) { Double.NaN }
        if (base == 0.0) return out
        for (i in values.indices) {
            val v = values[i]
            out[i] = if (v.isFinite()) v / base * BASE_INDEX else Double.NaN
        }
        return out
    }

    /** (value / base - 1) * 100, NaN when base is unusable. */
    fun relativePercent(value: Double, base: Double): Double {
        if (!value.isFinite() || !base.isFinite() || abs(base) <= 1e-12) return Double.NaN
        return (value / base - 1.0) * 100.0
    }

    // ---------------------------------------------------------------- bounds

    fun seriesBounds(values: DoubleArray): PriceBounds {
        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY
        for (v in values) {
            if (!v.isFinite()) continue
            if (v < lo) lo = v
            if (v > hi) hi = v
        }
        if (lo > hi) return PriceBounds(0.0, 0.0)
        return PriceBounds(lo, hi)
    }

    /** Adds a small breathing margin so the line never touches the plot edges. */
    fun paddedBounds(bounds: PriceBounds): PriceBounds {
        val span = bounds.max - bounds.min
        val pad = if (span > 0.0) span * PRICE_PADDING_RATIO
        else max(abs(bounds.max) * PRICE_PADDING_RATIO, 0.01)
        return PriceBounds(bounds.min - pad, bounds.max + pad)
    }

    fun combineBounds(a: PriceBounds, b: PriceBounds): PriceBounds {
        return PriceBounds(min(a.min, b.min), max(a.max, b.max))
    }

    /**
     * High/low range of the bars inside [start, start + visible), including any
     * overlay series (MA lines) so those are not clipped by the axis.
     */
    fun visiblePriceRange(
        highs: DoubleArray,
        lows: DoubleArray,
        start: Float,
        visible: Int,
        overlays: List<DoubleArray> = emptyList()
    ): PriceBounds {
        val n = max(highs.size, lows.size)
        if (n == 0 || visible <= 0) return PriceBounds(0.0, 0.0)
        val from = floor(if (start.isFinite()) start else 0f).toInt().coerceIn(0, n - 1)
        val to = min(n, from + visible + 1)
        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY
        for (i in from until to) {
            if (i < highs.size && highs[i].isFinite() && highs[i] > 0.0) {
                if (highs[i] > hi) hi = highs[i]
            }
            if (i < lows.size && lows[i].isFinite() && lows[i] > 0.0) {
                if (lows[i] < lo) lo = lows[i]
            }
            for (overlay in overlays) {
                if (i < overlay.size) {
                    val v = overlay[i]
                    if (v.isFinite() && v > 0.0) {
                        if (v > hi) hi = v
                        if (v < lo) lo = v
                    }
                }
            }
        }
        if (lo > hi) return PriceBounds(0.0, 0.0)
        return paddedBounds(PriceBounds(lo, hi))
    }

    /** Maps a value to a Y coordinate inside [top, bottom]. */
    fun mapY(value: Double, min: Double, max: Double, top: Float, bottom: Float): Float {
        if (!value.isFinite()) return bottom
        val span = max - min
        if (!span.isFinite() || span <= 0.0) return (top + bottom) / 2f
        val ratio = ((value - min) / span).toFloat()
        return bottom - (bottom - top) * ratio
    }

    // ----------------------------------------------------------------- donut

    /**
     * Converts raw weights into clockwise arcs starting at -90 degrees (top).
     * Zero/negative/NaN weights are kept as zero-sweep placeholders so callers can
     * index arcs by slice; an all-empty input yields an empty list.
     */
    fun donutArcs(weights: DoubleArray): List<DonutArc> {
        if (weights.isEmpty()) return emptyList()
        var total = 0.0
        var lastPositive = -1
        for (i in weights.indices) {
            val w = weights[i]
            if (w.isFinite() && w > 0.0) {
                total += w
                lastPositive = i
            }
        }
        if (total <= 0.0 || lastPositive < 0) return emptyList()
        val arcs = ArrayList<DonutArc>(weights.size)
        var acc = 0.0
        for (i in weights.indices) {
            val w = weights[i]
            if (!w.isFinite() || w <= 0.0) {
                arcs.add(DonutArc(0f, 0f))
                continue
            }
            val sweep = if (i == lastPositive) DONUT_TOTAL_DEGREES - acc
            else w / total * DONUT_TOTAL_DEGREES
            arcs.add(DonutArc(DONUT_START_ANGLE + acc.toFloat(), sweep.toFloat()))
            acc += sweep
        }
        return arcs
    }

    /** Angle (degrees, screen space) of a point relative to the donut centre. */
    fun angleAt(dx: Float, dy: Float): Float {
        return Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat()
    }

    /** Index of the arc under [angleDegrees], -1 when outside every arc. */
    fun donutIndexAt(angleDegrees: Float, arcs: List<DonutArc>): Int {
        if (arcs.isEmpty() || !angleDegrees.isFinite()) return -1
        var offset = (angleDegrees - DONUT_START_ANGLE) % DONUT_TOTAL_DEGREES
        if (offset < 0f) offset += DONUT_TOTAL_DEGREES
        var cursor = 0f
        for (i in arcs.indices) {
            val sweep = arcs[i].sweepAngle
            if (sweep <= 0f) continue
            if (offset >= cursor && offset < cursor + sweep) return i
            cursor += sweep
        }
        return -1
    }

    // ----------------------------------------------------------------- labels

    fun labelIndices(start: Float, visible: Int, total: Int, count: Int = 3): IntArray {
        if (total <= 0) return IntArray(0)
        val wanted = count.coerceAtLeast(1)
        val from = ceil(if (start.isFinite()) start else 0f).toInt().coerceIn(0, total - 1)
        val to = floor(from + visible - 1f).toInt().coerceIn(from, total - 1)
        if (wanted == 1 || to == from) return intArrayOf(from)
        val step = (to - from).toFloat() / (wanted - 1)
        return IntArray(wanted) { i ->
            (from + step * i).roundToInt().coerceIn(from, to)
        }
    }

    fun dateAxisLabel(date: String, period: KlinePeriod): String {
        if (date.isBlank()) return ""
        return when (period) {
            KlinePeriod.DAY -> if (date.length >= 10) date.substring(5, 10) else date
            else -> if (date.length >= 7) date.substring(0, 7) else date
        }
    }

    fun compactVolume(volume: Long): String {
        val magnitude = abs(volume.toDouble())
        return when {
            magnitude >= 100_000_000.0 -> String.format(Locale.US, "%.2f亿", volume / 100_000_000.0)
            magnitude >= 10_000.0 -> String.format(Locale.US, "%.2f万", volume / 10_000.0)
            else -> volume.toString()
        }
    }

    fun formatPrice(value: Double): String {
        if (!value.isFinite() || value <= 0.0) return "—"
        return String.format(Locale.US, "%.2f", value)
    }

    fun formatSignedPercent(value: Double): String {
        if (!value.isFinite()) return "—"
        return String.format(Locale.US, "%+.2f%%", value)
    }
}
