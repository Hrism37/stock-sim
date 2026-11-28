package com.stocksim.app.ui.charts

import com.stocksim.app.core.model.KlinePeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM tests for the pure chart math (no Android classes touched). */
class ChartMathTest {

    private val epsilon = 1e-9

    // ------------------------------------------------------------------ MA

    @Test
    fun `moving average pads the head with NaN`() {
        val values = doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0)
        val ma = ChartMath.movingAverage(values, 3)
        assertEquals(5, ma.size)
        assertTrue(ma[0].isNaN())
        assertTrue(ma[1].isNaN())
        assertEquals(2.0, ma[2], epsilon)
        assertEquals(3.0, ma[3], epsilon)
        assertEquals(4.0, ma[4], epsilon)
    }

    @Test
    fun `moving average handles period one and oversized periods`() {
        val values = doubleArrayOf(2.0, 4.0, 6.0)
        assertArrayEquals(values, ChartMath.movingAverage(values, 1))
        val oversized = ChartMath.movingAverage(values, 5)
        assertEquals(3, oversized.size)
        assertTrue(oversized.all { it.isNaN() })
    }

    @Test
    fun `moving average ignores non finite samples`() {
        val values = doubleArrayOf(1.0, Double.NaN, 3.0, 4.0)
        val ma = ChartMath.movingAverage(values, 2)
        assertTrue(ma[0].isNaN())
        assertTrue(ma[1].isNaN())
        assertTrue(ma[2].isNaN())
        assertEquals(3.5, ma[3], epsilon)
    }

    // -------------------------------------------------------------- zoom

    @Test
    fun `visible count clamps between 30 and 300`() {
        assertEquals(30, ChartMath.clampVisible(10, 500))
        assertEquals(30, ChartMath.clampVisible(-5, 500))
        assertEquals(300, ChartMath.clampVisible(5000, 500))
        assertEquals(90, ChartMath.clampVisible(90, 500))
        assertEquals(300, ChartMath.clampVisible(300, 500))
    }

    @Test
    fun `visible count never exceeds total and empty data is zero`() {
        assertEquals(20, ChartMath.clampVisible(90, 20))
        assertEquals(1, ChartMath.clampVisible(30, 1))
        assertEquals(0, ChartMath.clampVisible(90, 0))
        assertEquals(0, ChartMath.clampVisible(Float.NaN, 0))
    }

    @Test
    fun `pinch zoom maps to clamped visible counts`() {
        assertEquals(45, ChartMath.zoomVisible(90, 2f, 500))
        assertEquals(180, ChartMath.zoomVisible(90, 0.5f, 500))
        assertEquals(300, ChartMath.zoomVisible(90, 0.05f, 500))
        assertEquals(30, ChartMath.zoomVisible(90, 10f, 500))
        assertEquals(0, ChartMath.zoomVisible(90, 2f, 0))
        assertEquals(90, ChartMath.zoomVisible(90, Float.NaN, 500))
    }

    @Test
    fun `scroll offset and visible start are consistent`() {
        assertEquals(410, ChartMath.maxScrollOffset(500, 90))
        assertEquals(0, ChartMath.maxScrollOffset(60, 90))
        assertEquals(410f, ChartMath.visibleStart(500, 90, 0f), 1e-6f)
        assertEquals(210f, ChartMath.visibleStart(500, 90, 200f), 1e-6f)
        assertEquals(0f, ChartMath.visibleStart(500, 90, 1000f), 1e-6f)
        assertEquals(0f, ChartMath.visibleStart(40, 40, 0f), 1e-6f)
        assertEquals(0f, ChartMath.visibleStart(0, 0, 0f), 1e-6f)
        assertEquals(410f, ChartMath.clampScrollOffset(999f, 500, 90), 1e-6f)
    }

    @Test
    fun `bar hit testing clamps into range`() {
        assertEquals(10, ChartMath.barIndexAt(0f, 0f, 10f, 10f, 100))
        assertEquals(10, ChartMath.barIndexAt(-50f, 0f, 10f, 10f, 100))
        assertEquals(99, ChartMath.barIndexAt(5000f, 0f, 10f, 10f, 100))
        assertEquals(-1, ChartMath.barIndexAt(10f, 0f, 10f, 0f, 0))
        assertEquals(0, ChartMath.barIndexAt(10f, 0f, 0f, 0f, 10))
    }

    // -------------------------------------------------------- normalising

    @Test
    fun `normalise uses the first finite value as 100`() {
        val normalised = ChartMath.normalizeBase100(doubleArrayOf(2.0, 4.0, 1.0))
        assertEquals(100.0, normalised[0], epsilon)
        assertEquals(200.0, normalised[1], epsilon)
        assertEquals(50.0, normalised[2], epsilon)
    }

    @Test
    fun `normalise skips leading NaN and keeps missing points`() {
        val normalised = ChartMath.normalizeBase100(doubleArrayOf(Double.NaN, 5.0, 10.0))
        assertTrue(normalised[0].isNaN())
        assertEquals(100.0, normalised[1], epsilon)
        assertEquals(200.0, normalised[2], epsilon)
    }

    @Test
    fun `normalise with no usable base yields all NaN`() {
        val zero = ChartMath.normalizeBase100(doubleArrayOf(0.0, 0.0))
        assertTrue(zero.all { it.isNaN() })
        assertTrue(ChartMath.normalizeBase100(DoubleArray(0)).isEmpty())
    }

    @Test
    fun `relative percent is NaN when base is unusable`() {
        assertEquals(50.0, ChartMath.relativePercent(150.0, 100.0), epsilon)
        assertTrue(ChartMath.relativePercent(10.0, 0.0).isNaN())
        assertTrue(ChartMath.relativePercent(Double.NaN, 100.0).isNaN())
    }

    // ------------------------------------------------------------- bounds

    @Test
    fun `mapY puts the minimum at the bottom and handles degenerate input`() {
        assertEquals(100f, ChartMath.mapY(0.0, 0.0, 10.0, 0f, 100f), 1e-4f)
        assertEquals(0f, ChartMath.mapY(10.0, 0.0, 10.0, 0f, 100f), 1e-4f)
        assertEquals(50f, ChartMath.mapY(5.0, 0.0, 10.0, 0f, 100f), 1e-4f)
        assertEquals(50f, ChartMath.mapY(3.0, 3.0, 3.0, 0f, 100f), 1e-4f)
        assertEquals(100f, ChartMath.mapY(Double.NaN, 0.0, 10.0, 0f, 100f), 1e-4f)
    }

    @Test
    fun `visible price range includes overlays and padding`() {
        val highs = doubleArrayOf(10.0, 11.0, 12.0, 13.0)
        val lows = doubleArrayOf(9.0, 9.5, 10.0, 11.0)
        val overlay = doubleArrayOf(Double.NaN, Double.NaN, 14.0, 8.0)
        val bounds = ChartMath.visiblePriceRange(highs, lows, 0f, 4, listOf(overlay))
        assertTrue(bounds.max >= 14.0)
        assertTrue(bounds.min <= 8.0)
        assertEquals(0.0, ChartMath.visiblePriceRange(DoubleArray(0), DoubleArray(0), 0f, 10).min, epsilon)
    }

    // -------------------------------------------------------------- donut

    @Test
    fun `donut arcs start at the top and sum to 360`() {
        val arcs = ChartMath.donutArcs(doubleArrayOf(1.0, 1.0, 1.0))
        assertEquals(3, arcs.size)
        assertEquals(-90f, arcs[0].startAngle, 1e-4f)
        var sweepSum = 0f
        for (arc in arcs) {
            sweepSum += arc.sweepAngle
            assertEquals(120f, arc.sweepAngle, 1e-3f)
        }
        assertEquals(360f, sweepSum, 1e-3f)
    }

    @Test
    fun `donut arcs keep zero placeholders and skip unusable input`() {
        val arcs = ChartMath.donutArcs(doubleArrayOf(0.0, 2.0, 0.0, 2.0))
        assertEquals(4, arcs.size)
        assertEquals(0f, arcs[0].sweepAngle, 0f)
        assertEquals(0f, arcs[2].sweepAngle, 0f)
        assertEquals(180f, arcs[1].sweepAngle, 1e-3f)
        assertEquals(180f, arcs[3].sweepAngle, 1e-3f)
        assertTrue(ChartMath.donutArcs(DoubleArray(0)).isEmpty())
        assertTrue(ChartMath.donutArcs(doubleArrayOf(0.0, 0.0)).isEmpty())
        assertTrue(ChartMath.donutArcs(doubleArrayOf(Double.NaN, -1.0)).isEmpty())
    }

    @Test
    fun `single donut slice is a full ring`() {
        val arcs = ChartMath.donutArcs(doubleArrayOf(5.0))
        assertEquals(1, arcs.size)
        assertEquals(360f, arcs[0].sweepAngle, 1e-3f)
    }

    @Test
    fun `donut hit testing maps angle to slice`() {
        val arcs = ChartMath.donutArcs(doubleArrayOf(1.0, 1.0, 1.0))
        assertEquals(0, ChartMath.donutIndexAt(-90f, arcs))
        assertEquals(0, ChartMath.donutIndexAt(0f, arcs))
        assertEquals(1, ChartMath.donutIndexAt(30f, arcs))
        assertEquals(1, ChartMath.donutIndexAt(60f, arcs))
        assertEquals(2, ChartMath.donutIndexAt(150f, arcs))
        assertEquals(2, ChartMath.donutIndexAt(200f, arcs))
        assertEquals(-1, ChartMath.donutIndexAt(45f, emptyList()))
    }

    // ------------------------------------------------------------- labels

    @Test
    fun `date axis labels follow the period`() {
        assertEquals("06-03", ChartMath.dateAxisLabel("2026-06-03", KlinePeriod.DAY))
        assertEquals("2026-06", ChartMath.dateAxisLabel("2026-06-03", KlinePeriod.WEEK))
        assertEquals("2026-06", ChartMath.dateAxisLabel("2026-06-03", KlinePeriod.MONTH))
        assertEquals("", ChartMath.dateAxisLabel("", KlinePeriod.DAY))
        assertEquals("2026", ChartMath.dateAxisLabel("2026", KlinePeriod.DAY))
    }

    @Test
    fun `volume compaction is readable`() {
        assertEquals("8.00万", ChartMath.compactVolume(80_000L))
        assertEquals("1.20亿", ChartMath.compactVolume(120_000_000L))
        assertEquals("999", ChartMath.compactVolume(999L))
        assertFalse(ChartMath.compactVolume(0L).isEmpty())
    }

    @Test
    fun `label indices stay inside the window`() {
        val indices = ChartMath.labelIndices(10f, 30, 100, 3)
        assertEquals(3, indices.size)
        assertTrue(indices[0] >= 10)
        assertTrue(indices[2] <= 39)
        assertTrue(ChartMath.labelIndices(0f, 0, 0).isEmpty())
        assertNotNull(ChartMath.labelIndices(0f, 20, 20, 3))
    }

    // ------------------------------------------------- empty / single data

    @Test
    fun `empty and single point inputs never crash`() {
        assertTrue(ChartMath.movingAverage(DoubleArray(0), 5).isEmpty())
        assertEquals(0, ChartMath.normalizeBase100(DoubleArray(0)).size)
        assertTrue(ChartMath.donutArcs(DoubleArray(0)).isEmpty())
        assertEquals(-1, ChartMath.donutIndexAt(Float.NaN, emptyList()))
        assertEquals(0, ChartMath.clampVisible(90, 0))
        assertEquals(0, ChartMath.zoomVisible(90, 2f, 0))
        assertEquals(0f, ChartMath.visibleStart(0, 0, 0f), 1e-6f)
        assertEquals(-1, ChartMath.barIndexAt(0f, 0f, 0f, 0f, 0))
        assertTrue(ChartMath.labelIndices(0f, 0, 0).isEmpty())
        assertEquals(0.0, ChartMath.seriesBounds(DoubleArray(0)).min, epsilon)
        assertTrue(ChartMath.formatPrice(Double.NaN) == "—")

        val single = ChartMath.movingAverage(doubleArrayOf(5.0), 1)
        assertEquals(1, single.size)
        assertEquals(5.0, single[0], epsilon)
        assertEquals(100.0, ChartMath.normalizeBase100(doubleArrayOf(5.0))[0], epsilon)
    }

    private fun assertArrayEquals(expected: DoubleArray, actual: DoubleArray) {
        assertEquals(expected.size, actual.size)
        for (i in expected.indices) {
            assertEquals(expected[i], actual[i], epsilon)
        }
    }
}
