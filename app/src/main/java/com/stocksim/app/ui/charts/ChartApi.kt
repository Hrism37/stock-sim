package com.stocksim.app.ui.charts

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.stocksim.app.core.engine.EquityPoint
import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.Money

/**
 * Public chart API used by the screens. Implementations are hand-drawn Compose
 * Canvas only (no third-party chart library). Signatures are frozen: the UI and
 * chart layers are written in parallel.
 */
data class DonutSlice(
    val label: String,
    val value: Money,
    /** Share of the total, 0..100, pre-computed by the caller. */
    val percent: Double,
    val color: Color
)

/** 30-point close-price sparkline: no axes, terminal dot, up/down coloured. */
@Composable
fun PriceSparkline(
    closes: List<Double>,
    lineColor: Color,
    modifier: Modifier = Modifier,
    fillColor: Color = lineColor.copy(alpha = 0.08f)
) {
    SparklineContent(
        closes = closes,
        lineColor = lineColor,
        modifier = modifier,
        fillColor = fillColor
    )
}

/**
 * Candlestick + optional MA lines + volume sub-chart + crosshair.
 * Long-press drag = crosshair, horizontal drag = scroll history, pinch = zoom.
 */
@Composable
fun KLineChart(
    candles: List<Candle>,
    upColor: Color,
    downColor: Color,
    modifier: Modifier = Modifier,
    period: KlinePeriod = KlinePeriod.DAY,
    maPeriods: Set<Int> = emptySet(),
    maColors: List<Color> = emptyList(),
    onRequestMoreHistory: (() -> Unit)? = null
) {
    KLineContent(
        candles = candles,
        upColor = upColor,
        downColor = downColor,
        modifier = modifier,
        period = period,
        maPeriods = maPeriods,
        maColors = maColors,
        onRequestMoreHistory = onRequestMoreHistory
    )
}

/** Equity curve with optional benchmark normalised to 100. */
@Composable
fun EquityLineChart(
    points: List<EquityPoint>,
    accentColor: Color,
    modifier: Modifier = Modifier,
    benchmark: List<EquityPoint>? = null,
    benchmarkColor: Color = Color(0xFFA3AAB8)
) {
    EquityChartContent(
        points = points,
        accentColor = accentColor,
        modifier = modifier,
        benchmark = benchmark,
        benchmarkColor = benchmarkColor
    )
}

/** Position share donut, max 6 slices + 其他; tapping a slice highlights it. */
@Composable
fun DonutChart(
    slices: List<DonutSlice>,
    modifier: Modifier = Modifier,
    selectedIndex: Int = -1,
    onSliceSelected: (Int) -> Unit = {}
) {
    DonutContent(
        slices = slices,
        modifier = modifier,
        selectedIndex = selectedIndex,
        onSliceSelected = onSliceSelected
    )
}
