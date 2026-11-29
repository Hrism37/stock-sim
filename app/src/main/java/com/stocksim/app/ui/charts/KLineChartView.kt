package com.stocksim.app.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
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
import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.SurfaceRaised
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextSecondary
import com.stocksim.app.ui.theme.TextTertiary
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private val DEFAULT_MA_COLORS = listOf(
    Color(0xFFF0A500),
    Color(0xFF3B82F6),
    Color(0xFF9B59B6),
    Color(0xFF10B981)
)

/** Column-oriented candle data so the draw phase only touches primitive arrays. */
private class CandleSeries(
    val open: DoubleArray,
    val high: DoubleArray,
    val low: DoubleArray,
    val close: DoubleArray,
    val volume: LongArray,
    val dates: Array<String>,
    val changePercent: DoubleArray
) {
    val size: Int get() = close.size

    companion object {
        fun from(candles: List<Candle>): CandleSeries {
            val n = candles.size
            val open = DoubleArray(n)
            val high = DoubleArray(n)
            val low = DoubleArray(n)
            val close = DoubleArray(n)
            val volume = LongArray(n)
            val dates = Array(n) { "" }
            val changePercent = DoubleArray(n)
            for (i in 0 until n) {
                val candle = candles[i]
                open[i] = candle.open
                high[i] = candle.high
                low[i] = candle.low
                close[i] = candle.close
                volume[i] = candle.volume
                dates[i] = candle.date
                changePercent[i] = candle.changePercent
            }
            return CandleSeries(open, high, low, close, volume, dates, changePercent)
        }
    }
}

private class MaLine(val period: Int, val color: Color, val values: DoubleArray)

private class CrosshairInfo(
    val index: Int,
    val layout: TextLayoutResult,
    val cardWidth: Float,
    val cardHeight: Float
)

@Composable
internal fun KLineContent(
    candles: List<Candle>,
    upColor: Color,
    downColor: Color,
    modifier: Modifier,
    period: KlinePeriod,
    maPeriods: Set<Int>,
    maColors: List<Color>,
    onRequestMoreHistory: (() -> Unit)?
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val axisStyle = remember { TextStyle(fontSize = 11.sp, color = TextTertiary) }
    val crosshairStyle = remember { TextStyle(fontSize = 11.sp, color = TextSecondary) }
    val placeholderStyle = remember { TextStyle(fontSize = 12.sp, color = TextTertiary) }

    val gutterRight = with(density) { 52.dp.toPx() }
    val gutterBottom = with(density) { 20.dp.toPx() }
    val inset = with(density) { 2.dp.toPx() }
    val volumeGap = with(density) { 6.dp.toPx() }
    val cardPad = with(density) { 8.dp.toPx() }
    val cardCorner = with(density) { 8.dp.toPx() }
    val hairline = with(density) { 1.dp.toPx() }
    val dotRadius = with(density) { 2.5.dp.toPx() }
    val borderWidth = with(density) { 1.dp.toPx() }
    val dashEffect = remember(density) {
        PathEffect.dashPathEffect(with(density) { floatArrayOf(4.dp.toPx(), 4.dp.toPx()) }, 0f)
    }
    val crosshairStroke = remember(dashEffect, density) {
        Stroke(width = with(density) { 1.dp.toPx() }, pathEffect = dashEffect)
    }

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var visibleCountState by remember { mutableStateOf(ChartMath.DEFAULT_VISIBLE_BARS) }
    var rightOffsetState by remember { mutableStateOf(0f) }
    var crosshairIndex by remember { mutableStateOf<Int?>(null) }
    var historyRequested by remember(candles.size) { mutableStateOf(false) }

    val total = candles.size
    val series = remember(candles) { CandleSeries.from(candles) }
    val maLines = remember(series, maPeriods, maColors) {
        val periods = maPeriods.filter { it > 0 }.sorted()
        periods.mapIndexed { index, periodValue ->
            MaLine(
                period = periodValue,
                color = maColors.getOrNull(index) ?: DEFAULT_MA_COLORS[index % DEFAULT_MA_COLORS.size],
                values = ChartMath.movingAverage(series.close, periodValue)
            )
        }
    }
    val visible = remember(total, visibleCountState) {
        if (total <= 0) 0
        else ChartMath.clampVisible(
            if (visibleCountState <= 0) ChartMath.DEFAULT_VISIBLE_BARS else visibleCountState,
            total
        )
    }
    val offset = remember(total, visible, rightOffsetState) {
        ChartMath.clampScrollOffset(rightOffsetState, total, visible)
    }

    val layout = remember(
        canvasSize, series, visible, offset, maLines, period,
        textMeasurer, axisStyle, gutterRight, gutterBottom, inset, volumeGap
    ) {
        buildKLineLayout(
            size = canvasSize,
            series = series,
            visible = visible,
            offset = offset,
            maLines = maLines,
            period = period,
            textMeasurer = textMeasurer,
            axisStyle = axisStyle,
            gutterRight = gutterRight,
            gutterBottom = gutterBottom,
            inset = inset,
            volumeGap = volumeGap
        )
    }
    val layoutState = rememberUpdatedState(layout)
    val callbackState = rememberUpdatedState(onRequestMoreHistory)

    val placeholder = remember(textMeasurer, placeholderStyle) {
        textMeasurer.measure(
            text = AnnotatedString("暂无K线数据"),
            style = placeholderStyle,
            maxLines = 1,
            softWrap = false
        )
    }

    val crosshair = remember(crosshairIndex, series, textMeasurer, crosshairStyle, cardPad) {
        crosshairIndex?.let { index ->
            if (index in 0 until series.size) {
                buildCrosshairInfo(index, series, textMeasurer, crosshairStyle, cardPad)
            } else null
        }
    }

    val gestureModifier = modifier
        .onSizeChanged { canvasSize = it }
        .pointerInput(total) {
            detectTransformGestures { centroid, pan, zoom, _ ->
                val current = layoutState.value
                if (current.empty || current.barWidth <= 0f) return@detectTransformGestures
                if (crosshairIndex != null) return@detectTransformGestures
                if (zoom != 1f && current.plotWidth > 0f) {
                    val anchor = ChartMath.visibleStart(current.total, current.visible, rightOffsetState) +
                        (centroid.x - current.plotLeft) / current.barWidth
                    val newVisible = ChartMath.zoomVisible(current.visible, zoom, current.total)
                    val newBarWidth = current.plotWidth / newVisible
                    val newStart = anchor -
                        (centroid.x - current.plotLeft) / newBarWidth -
                        pan.x / newBarWidth
                    val newOffset = ChartMath.maxScrollOffset(current.total, newVisible) - newStart
                    visibleCountState = newVisible
                    rightOffsetState = ChartMath.clampScrollOffset(newOffset, current.total, newVisible)
                } else {
                    rightOffsetState = ChartMath.clampScrollOffset(
                        rightOffsetState + pan.x / current.barWidth,
                        current.total,
                        current.visible
                    )
                }
                val maxOffset = ChartMath.maxScrollOffset(current.total, current.visible).toFloat()
                if (!historyRequested && maxOffset > 0f && rightOffsetState >= maxOffset - 0.01f) {
                    historyRequested = true
                    callbackState.value?.invoke()
                }
            }
        }
        .pointerInput(total, canvasSize) {
            detectDragGesturesAfterLongPress(
                onDragStart = { position ->
                    crosshairIndex = hitIndex(layoutState.value, position.x)
                },
                onDrag = { change, _ ->
                    crosshairIndex = hitIndex(layoutState.value, change.position.x)
                },
                onDragEnd = { crosshairIndex = null },
                onDragCancel = { crosshairIndex = null }
            )
        }

    Canvas(modifier = gestureModifier) {
        if (layout.empty) {
            drawText(
                textLayoutResult = placeholder,
                topLeft = Offset(
                    (size.width - placeholder.size.width) / 2f,
                    (size.height - placeholder.size.height) / 2f
                )
            )
            return@Canvas
        }
        val plotLeft = layout.plotLeft
        val plotRight = layout.plotRight
        val plotTop = layout.plotTop
        val plotBottom = layout.plotBottom
        val priceBottom = layout.pricePlotBottom

        for (i in layout.gridYs.indices) {
            drawLine(
                color = Outline,
                start = Offset(plotLeft, layout.gridYs[i]),
                end = Offset(plotRight, layout.gridYs[i]),
                strokeWidth = hairline
            )
        }
        drawLine(
            color = Outline,
            start = Offset(plotLeft, layout.volumeTop),
            end = Offset(plotRight, layout.volumeTop),
            strokeWidth = hairline
        )
        for (i in layout.gridLabels.indices) {
            if (i >= layout.gridYs.size) break
            val label = layout.gridLabels[i]
            drawText(
                textLayoutResult = label,
                color = TextTertiary,
                topLeft = Offset(plotRight + 6.dp.toPx(), layout.gridYs[i] - label.size.height / 2f)
            )
        }

        clipRect(left = plotLeft, top = plotTop, right = plotRight, bottom = priceBottom) {
            drawPath(
                path = layout.upWicks,
                color = upColor,
                style = Stroke(width = layout.wickWidth, cap = StrokeCap.Butt)
            )
            drawPath(
                path = layout.downWicks,
                color = downColor,
                style = Stroke(width = layout.wickWidth, cap = StrokeCap.Butt)
            )
            drawPath(path = layout.upBodies, color = upColor)
            drawPath(path = layout.downBodies, color = downColor)
            for (maPath in layout.maPaths) {
                drawPath(
                    path = maPath.path,
                    color = maPath.color,
                    style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }

        if (layout.hasVolume) {
            clipRect(left = plotLeft, top = layout.volumeTop, right = plotRight, bottom = plotBottom) {
                drawPath(path = layout.volumeUp, color = upColor.copy(alpha = 0.45f))
                drawPath(path = layout.volumeDown, color = downColor.copy(alpha = 0.45f))
            }
        }

        for ((x, label) in layout.timeLabels) {
            drawText(
                textLayoutResult = label,
                color = TextTertiary,
                topLeft = Offset(x, plotBottom + 4.dp.toPx())
            )
        }

        val info = crosshair
        if (info != null && crosshairIndex != null) {
            val index = info.index
            val cx = plotLeft + (index - layout.start + 0.5f) * layout.barWidth
            val close = if (index in 0 until series.size) series.close[index] else Double.NaN
            val cy = ChartMath.mapY(close, layout.priceMin, layout.priceMax, plotTop, priceBottom)
            drawLine(
                color = TextTertiary,
                start = Offset(cx, plotTop),
                end = Offset(cx, plotBottom),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dashEffect
            )
            drawLine(
                color = TextTertiary,
                start = Offset(plotLeft, cy),
                end = Offset(plotRight, cy),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dashEffect
            )
            drawCircle(color = TextPrimary, radius = dotRadius, center = Offset(cx, cy))
            val cardX = if (cx > (plotLeft + plotRight) / 2f) {
                plotLeft + cardPad
            } else {
                (plotRight - info.cardWidth - cardPad).coerceAtLeast(plotLeft)
            }
            val cardY = plotTop + cardPad
            drawRoundRect(
                color = SurfaceRaised.copy(alpha = 0.96f),
                topLeft = Offset(cardX, cardY),
                size = Size(info.cardWidth, info.cardHeight),
                cornerRadius = CornerRadius(cardCorner)
            )
            drawRoundRect(
                color = Outline,
                topLeft = Offset(cardX, cardY),
                size = Size(info.cardWidth, info.cardHeight),
                cornerRadius = CornerRadius(cardCorner),
                style = Stroke(width = borderWidth)
            )
            drawText(
                textLayoutResult = info.layout,
                topLeft = Offset(cardX + cardPad, cardY + cardPad)
            )
        }
    }
}

private class MaPath(val path: Path, val color: Color)

private class KLineLayout(
    val empty: Boolean,
    val total: Int,
    val visible: Int,
    val start: Float,
    val plotLeft: Float,
    val plotRight: Float,
    val plotTop: Float,
    val plotBottom: Float,
    val pricePlotBottom: Float,
    val hasVolume: Boolean,
    val volumeTop: Float,
    val barWidth: Float,
    val wickWidth: Float,
    val priceMin: Double,
    val priceMax: Double,
    val upBodies: Path,
    val downBodies: Path,
    val upWicks: Path,
    val downWicks: Path,
    val volumeUp: Path,
    val volumeDown: Path,
    val maPaths: List<MaPath>,
    val gridYs: FloatArray,
    val gridLabels: List<TextLayoutResult>,
    val timeLabels: List<Pair<Float, TextLayoutResult>>
) {
    val plotWidth: Float get() = plotRight - plotLeft
}

private fun emptyKLineLayout(total: Int, visible: Int): KLineLayout = KLineLayout(
    empty = true,
    total = total,
    visible = visible,
    start = 0f,
    plotLeft = 0f,
    plotRight = 0f,
    plotTop = 0f,
    plotBottom = 0f,
    pricePlotBottom = 0f,
    hasVolume = false,
    volumeTop = 0f,
    barWidth = 0f,
    wickWidth = 1f,
    priceMin = 0.0,
    priceMax = 1.0,
    upBodies = Path(),
    downBodies = Path(),
    upWicks = Path(),
    downWicks = Path(),
    volumeUp = Path(),
    volumeDown = Path(),
    maPaths = emptyList(),
    gridYs = FloatArray(0),
    gridLabels = emptyList(),
    timeLabels = emptyList()
)

private fun buildKLineLayout(
    size: IntSize,
    series: CandleSeries,
    visible: Int,
    offset: Float,
    maLines: List<MaLine>,
    period: KlinePeriod,
    textMeasurer: TextMeasurer,
    axisStyle: TextStyle,
    gutterRight: Float,
    gutterBottom: Float,
    inset: Float,
    volumeGap: Float
): KLineLayout {
    val total = series.size
    if (total == 0 || visible <= 0 || size.width <= 0 || size.height <= 0) {
        return emptyKLineLayout(total, visible)
    }
    val plotLeft = inset
    val plotRight = size.width - gutterRight
    val plotTop = inset
    val plotBottom = size.height - gutterBottom
    if (plotRight - plotLeft <= 8f || plotBottom - plotTop <= 16f) {
        return emptyKLineLayout(total, visible)
    }
    val plotWidth = plotRight - plotLeft
    val plotHeight = plotBottom - plotTop
    val start = ChartMath.visibleStart(total, visible, offset)
    val from = floor(start).toInt().coerceIn(0, total - 1)
    val to = min(total, from + visible + 1)
    val hasVolume = (from until to).any { index -> series.volume[index] > 0L }
    val volumeHeight = if (hasVolume) plotHeight * 0.22f else 0f
    val volumeTop = plotBottom - volumeHeight
    val priceBottom = volumeTop - if (hasVolume) volumeGap else 0f
    if (priceBottom - plotTop <= 8f) return emptyKLineLayout(total, visible)

    val barWidth = plotWidth / visible

    var maxVolume = 0L
    for (i in from until to) {
        val volume = series.volume[i]
        if (volume > maxVolume) maxVolume = volume
    }
    if (maxVolume <= 0L) maxVolume = 1L

    val bounds = ChartMath.visiblePriceRange(
        highs = series.high,
        lows = series.low,
        start = start,
        visible = visible,
        overlays = maLines.map { it.values }
    )
    val priceMin = if (bounds.max > bounds.min) bounds.min else 0.0
    val priceMax = if (bounds.max > bounds.min) bounds.max else 1.0

    val upBodies = Path()
    val downBodies = Path()
    val upWicks = Path()
    val downWicks = Path()
    val volumeUp = Path()
    val volumeDown = Path()
    val halfBody = max(1f, barWidth * 0.32f)
    val volumePlotHeight = plotBottom - volumeTop

    for (i in from until to) {
        val open = series.open[i]
        val high = series.high[i]
        val low = series.low[i]
        val close = series.close[i]
        if (!open.isFinite() || !high.isFinite() || !low.isFinite() || !close.isFinite()) continue
        val x = plotLeft + (i - start + 0.5f) * barWidth
        val yOpen = ChartMath.mapY(open, priceMin, priceMax, plotTop, priceBottom)
        val yClose = ChartMath.mapY(close, priceMin, priceMax, plotTop, priceBottom)
        val yHigh = ChartMath.mapY(high, priceMin, priceMax, plotTop, priceBottom)
        val yLow = ChartMath.mapY(low, priceMin, priceMax, plotTop, priceBottom)
        val isUp = close >= open
        val bodies = if (isUp) upBodies else downBodies
        val bodyTop = min(yOpen, yClose)
        val bodyHeight = max(1f, abs(yClose - yOpen))
        bodies.moveTo(x - halfBody, bodyTop)
        bodies.lineTo(x + halfBody, bodyTop)
        bodies.lineTo(x + halfBody, bodyTop + bodyHeight)
        bodies.lineTo(x - halfBody, bodyTop + bodyHeight)
        bodies.close()
        val wicks = if (isUp) upWicks else downWicks
        wicks.moveTo(x, yHigh)
        wicks.lineTo(x, yLow)

        val volumeRatio = series.volume[i].toFloat() / maxVolume.toFloat()
        val barHeight = (volumeRatio * volumePlotHeight).coerceIn(0f, volumePlotHeight)
        if (barHeight > 0f) {
            val barTop = plotBottom - barHeight
            val volumePath = if (isUp) volumeUp else volumeDown
            volumePath.moveTo(x - halfBody, barTop)
            volumePath.lineTo(x + halfBody, barTop)
            volumePath.lineTo(x + halfBody, plotBottom)
            volumePath.lineTo(x - halfBody, plotBottom)
            volumePath.close()
        }
    }

    val maPaths = ArrayList<MaPath>(maLines.size)
    for (maLine in maLines) {
        val path = Path()
        var started = false
        for (i in from until to) {
            if (i >= maLine.values.size) break
            val value = maLine.values[i]
            if (!value.isFinite()) {
                started = false
                continue
            }
            val x = plotLeft + (i - start + 0.5f) * barWidth
            val y = ChartMath.mapY(value, priceMin, priceMax, plotTop, priceBottom)
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
        }
        maPaths.add(MaPath(path, maLine.color))
    }

    val gridYs = FloatArray(4)
    val gridLabels = ArrayList<TextLayoutResult>(4)
    val span = priceMax - priceMin
    for (i in 0 until 4) {
        val y = plotTop + (priceBottom - plotTop) * i / 3f
        gridYs[i] = y
        val value = priceMax - span * i / 3.0
        gridLabels.add(
            textMeasurer.measure(
                text = AnnotatedString(ChartMath.formatPrice(value)),
                style = axisStyle,
                maxLines = 1,
                softWrap = false
            )
        )
    }

    val timeLabels = ArrayList<Pair<Float, TextLayoutResult>>(3)
    val labelIndices = ChartMath.labelIndices(start, visible, total, 3)
    for (index in labelIndices) {
        if (index !in 0 until total) continue
        val labelText = ChartMath.dateAxisLabel(series.dates[index], period)
        if (labelText.isEmpty()) continue
        val label = textMeasurer.measure(
            text = AnnotatedString(labelText),
            style = axisStyle,
            maxLines = 1,
            softWrap = false
        )
        val centerX = plotLeft + (index - start + 0.5f) * barWidth
        val maxX = (plotRight - label.size.width).coerceAtLeast(plotLeft)
        val x = (centerX - label.size.width / 2f).coerceIn(plotLeft, maxX)
        timeLabels.add(x to label)
    }

    return KLineLayout(
        empty = false,
        total = total,
        visible = visible,
        start = start,
        plotLeft = plotLeft,
        plotRight = plotRight,
        plotTop = plotTop,
        plotBottom = plotBottom,
        pricePlotBottom = priceBottom,
        hasVolume = hasVolume,
        volumeTop = volumeTop,
        barWidth = barWidth,
        wickWidth = max(1f, barWidth * 0.12f),
        priceMin = priceMin,
        priceMax = priceMax,
        upBodies = upBodies,
        downBodies = downBodies,
        upWicks = upWicks,
        downWicks = downWicks,
        volumeUp = volumeUp,
        volumeDown = volumeDown,
        maPaths = maPaths,
        gridYs = gridYs,
        gridLabels = gridLabels,
        timeLabels = timeLabels
    )
}

private fun hitIndex(layout: KLineLayout, x: Float): Int {
    if (layout.empty || layout.barWidth <= 0f) return 0
    return ChartMath.barIndexAt(x, layout.plotLeft, layout.barWidth, layout.start, layout.total)
}

private fun buildCrosshairInfo(
    index: Int,
    series: CandleSeries,
    textMeasurer: TextMeasurer,
    style: TextStyle,
    pad: Float
): CrosshairInfo {
    val text = buildString {
        append(series.dates[index])
        append('\n')
        append("开 ").append(ChartMath.formatPrice(series.open[index]))
        append("   高 ").append(ChartMath.formatPrice(series.high[index]))
        append('\n')
        append("低 ").append(ChartMath.formatPrice(series.low[index]))
        append("   收 ").append(ChartMath.formatPrice(series.close[index]))
        append('\n')
        append("涨跌 ").append(ChartMath.formatSignedPercent(series.changePercent[index]))
        append("   量 ").append(ChartMath.compactVolume(series.volume[index]))
    }
    val layout = textMeasurer.measure(
        text = AnnotatedString(text),
        style = style,
        softWrap = false
    )
    return CrosshairInfo(
        index = index,
        layout = layout,
        cardWidth = layout.size.width + pad * 2f,
        cardHeight = layout.size.height + pad * 2f
    )
}
