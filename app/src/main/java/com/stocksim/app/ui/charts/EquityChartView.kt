package com.stocksim.app.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stocksim.app.core.engine.EquityPoint
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.TextTertiary
import java.util.Locale

/** Everything the draw phase needs, computed once per data/size change. */
private class EquityGeometry(
    val mainLine: Path?,
    val mainFill: Path?,
    val fillBrush: Brush?,
    val mainDot: Offset?,
    val benchmarkLine: Path?,
    val gridYs: FloatArray,
    val gridLabels: List<TextLayoutResult>,
    val timeLabels: List<Pair<Float, TextLayoutResult>>,
    val placeholder: TextLayoutResult?
)

@Composable
internal fun EquityChartContent(
    points: List<EquityPoint>,
    accentColor: Color,
    modifier: Modifier,
    benchmark: List<EquityPoint>?,
    benchmarkColor: Color
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = remember {
        TextStyle(fontSize = 11.sp, color = TextTertiary)
    }
    val gutterRight = with(density) { 46.dp.toPx() }
    val gutterBottom = with(density) { 20.dp.toPx() }
    val inset = with(density) { 2.dp.toPx() }
    val lineWidth = with(density) { 2.dp.toPx() }
    val benchmarkWidth = with(density) { 1.dp.toPx() }
    val hairline = with(density) { 1.dp.toPx() }
    val dotRadius = with(density) { 2.5.dp.toPx() }
    var size by remember { mutableStateOf(IntSize.Zero) }

    val geometry = remember(size, points, benchmark, accentColor, textMeasurer) {
        buildEquityGeometry(
            size = size,
            points = points,
            benchmark = benchmark,
            accentColor = accentColor,
            textMeasurer = textMeasurer,
            labelStyle = labelStyle,
            gutterRight = gutterRight,
            gutterBottom = gutterBottom,
            inset = inset
        )
    }

    Canvas(modifier = modifier.onSizeChanged { size = it }) {
        val plotLeft = inset
        val plotRight = this.size.width - gutterRight
        val plotTop = inset
        val plotBottom = this.size.height - gutterBottom
        val canDraw = plotRight > plotLeft && plotBottom > plotTop
        if (canDraw) {
            val gridY = geometry.gridYs
            for (i in gridY.indices) {
                drawLine(
                    color = Outline,
                    start = Offset(plotLeft, gridY[i]),
                    end = Offset(plotRight, gridY[i]),
                    strokeWidth = hairline
                )
            }
            for (i in geometry.gridLabels.indices) {
                if (i >= gridY.size) break
                val label = geometry.gridLabels[i]
                drawText(
                    textLayoutResult = label,
                    color = TextTertiary,
                    topLeft = Offset(plotRight + 6.dp.toPx(), gridY[i] - label.size.height / 2f)
                )
            }
            clipRect(left = plotLeft, top = plotTop, right = plotRight, bottom = plotBottom) {
                geometry.fillBrush?.let { brush ->
                    geometry.mainFill?.let { fill -> drawPath(path = fill, brush = brush) }
                }
                geometry.benchmarkLine?.let { path ->
                    drawPath(
                        path = path,
                        color = benchmarkColor,
                        style = Stroke(width = benchmarkWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
                geometry.mainLine?.let { path ->
                    drawPath(
                        path = path,
                        color = accentColor,
                        style = Stroke(width = lineWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
                geometry.mainDot?.let { center ->
                    drawCircle(color = accentColor, radius = dotRadius, center = center)
                }
            }
            for (label in geometry.timeLabels) {
                drawText(
                    textLayoutResult = label.second,
                    color = TextTertiary,
                    topLeft = Offset(label.first, plotBottom + 4.dp.toPx())
                )
            }
        }
        geometry.placeholder?.let { label ->
            drawText(
                textLayoutResult = label,
                color = TextTertiary,
                topLeft = Offset(
                    (this.size.width - label.size.width) / 2f,
                    (plotBottom - label.size.height) / 2f
                )
            )
        }
    }
}

private fun buildEquityGeometry(
    size: IntSize,
    points: List<EquityPoint>,
    benchmark: List<EquityPoint>?,
    accentColor: Color,
    textMeasurer: TextMeasurer,
    labelStyle: TextStyle,
    gutterRight: Float,
    gutterBottom: Float,
    inset: Float
): EquityGeometry {
    val placeholder = textMeasurer.measure(
        text = AnnotatedString("暂无资产曲线"),
        style = labelStyle,
        maxLines = 1,
        softWrap = false
    )
    val empty = EquityGeometry(
        mainLine = null,
        mainFill = null,
        fillBrush = null,
        mainDot = null,
        benchmarkLine = null,
        gridYs = FloatArray(0),
        gridLabels = emptyList(),
        timeLabels = emptyList(),
        placeholder = placeholder
    )
    if (size.width <= 0 || size.height <= 0) return empty

    val plotLeft = inset
    val plotRight = size.width - gutterRight
    val plotTop = inset
    val plotBottom = size.height - gutterBottom
    if (plotRight <= plotLeft || plotBottom <= plotTop) return empty

    val mainValues = DoubleArray(points.size) { i ->
        points[i].totalCny?.toBigDecimal()?.toDouble() ?: Double.NaN
    }
    val mainNormalized = ChartMath.normalizeBase100(mainValues)
    var mainFinite = 0
    for (v in mainNormalized) if (v.isFinite()) mainFinite++
    if (mainFinite == 0) return empty

    val benchmarkNormalized: DoubleArray? = benchmark?.let { list ->
        val values = DoubleArray(list.size) { i ->
            list[i].totalCny?.toBigDecimal()?.toDouble() ?: Double.NaN
        }
        ChartMath.normalizeBase100(values)
    }

    var combined = mainNormalized
    if (benchmarkNormalized != null) {
        combined = DoubleArray(mainNormalized.size + benchmarkNormalized.size)
        mainNormalized.copyInto(combined, 0)
        benchmarkNormalized.copyInto(combined, mainNormalized.size)
    }
    val bounds = ChartMath.paddedBounds(ChartMath.seriesBounds(combined))

    val plotWidth = plotRight - plotLeft
    val plotHeight = plotBottom - plotTop

    val mainLine = buildSeriesPath(combined, 0, mainNormalized.size, plotLeft, plotWidth, plotTop, plotHeight, bounds)
    val mainDot = lastFiniteDot(mainNormalized, plotLeft, plotWidth, plotTop, plotHeight, bounds)

    var mainFill: Path? = null
    var fillBrush: Brush? = null
    if (mainLine != null && mainFinite >= 2) {
        mainFill = Path().apply {
            addPath(mainLine)
            lineTo(plotLeft + plotWidth, plotBottom)
            lineTo(plotLeft, plotBottom)
            close()
        }
        fillBrush = Brush.verticalGradient(
            colors = listOf(accentColor.copy(alpha = 0.12f), Color.Transparent),
            startY = plotTop,
            endY = plotBottom
        )
    }

    val benchmarkLine: Path? = if (benchmarkNormalized != null && benchmarkNormalized.size > 1) {
        buildSeriesPath(
            values = benchmarkNormalized,
            from = 0,
            to = benchmarkNormalized.size,
            plotLeft = plotLeft,
            plotWidth = plotWidth,
            plotTop = plotTop,
            plotHeight = plotHeight,
            bounds = bounds
        )
    } else null

    val gridYs = FloatArray(4)
    val gridLabels = ArrayList<TextLayoutResult>(4)
    val span = bounds.max - bounds.min
    for (i in 0 until 4) {
        val y = plotTop + plotHeight * i / 3f
        gridYs[i] = y
        val value = bounds.max - span * i / 3.0
        val percent = ChartMath.relativePercent(value, ChartMath.BASE_INDEX)
        gridLabels.add(
            textMeasurer.measure(
                text = AnnotatedString(String.format(Locale.US, "%+.1f%%", percent)),
                style = labelStyle,
                maxLines = 1,
                softWrap = false
            )
        )
    }

    val timeLabels = ArrayList<Pair<Float, TextLayoutResult>>(3)
    if (points.size > 1) {
        val indices = ChartMath.labelIndices(0f, points.size, points.size, 3)
        for (index in indices) {
            val labelText = ChartMath.dateAxisLabel(points[index].day, com.stocksim.app.core.model.KlinePeriod.DAY)
            if (labelText.isEmpty()) continue
            val layout = textMeasurer.measure(
                text = AnnotatedString(labelText),
                style = labelStyle,
                maxLines = 1,
                softWrap = false
            )
            val x = plotLeft + plotWidth * index / (points.size - 1f) - layout.size.width / 2f
            timeLabels.add(x.coerceIn(0f, size.width.toFloat() - layout.size.width) to layout)
        }
    }

    return EquityGeometry(
        mainLine = mainLine,
        mainFill = mainFill,
        fillBrush = fillBrush,
        mainDot = mainDot,
        benchmarkLine = benchmarkLine,
        gridYs = gridYs,
        gridLabels = gridLabels,
        timeLabels = timeLabels,
        placeholder = null
    )
}

/** Builds a polyline for values[from until to] on the shared bounds. */
private fun buildSeriesPath(
    values: DoubleArray,
    from: Int,
    to: Int,
    plotLeft: Float,
    plotWidth: Float,
    plotTop: Float,
    plotHeight: Float,
    bounds: PriceBounds
): Path? {
    val count = to - from
    if (count <= 0) return null
    val stepX = if (count > 1) plotWidth / (count - 1) else 0f
    val path = Path()
    var started = false
    var finite = 0
    for (i in 0 until count) {
        val v = values[from + i]
        if (!v.isFinite()) {
            started = false
            continue
        }
        finite++
        val x = if (count > 1) plotLeft + stepX * i else plotLeft + plotWidth / 2f
        val y = ChartMath.mapY(v, bounds.min, bounds.max, plotTop, plotTop + plotHeight)
        if (!started) {
            path.moveTo(x, y)
            started = true
        } else {
            path.lineTo(x, y)
        }
    }
    if (finite == 0) return null
    return path
}

private fun lastFiniteDot(
    values: DoubleArray,
    plotLeft: Float,
    plotWidth: Float,
    plotTop: Float,
    plotHeight: Float,
    bounds: PriceBounds
): Offset? {
    val count = values.size
    if (count == 0) return null
    val stepX = if (count > 1) plotWidth / (count - 1) else 0f
    for (i in count - 1 downTo 0) {
        val v = values[i]
        if (!v.isFinite()) continue
        val x = if (count > 1) plotLeft + stepX * i else plotLeft + plotWidth / 2f
        return Offset(x, ChartMath.mapY(v, bounds.min, bounds.max, plotTop, plotTop + plotHeight))
    }
    return null
}
