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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max

/** Pre-computed geometry: all collection math happens in remember, never in draw. */
private class SparklineGeometry(
    val line: Path,
    val fill: Path?,
    val fillBrush: Brush?,
    val dot: Offset?,
    val hasLine: Boolean
)

@Composable
internal fun SparklineContent(
    closes: List<Double>,
    lineColor: Color,
    modifier: Modifier,
    fillColor: Color
) {
    val density = LocalDensity.current
    val lineWidthPx = with(density) { 1.5.dp.toPx() }
    val dotRadiusPx = with(density) { 2.5.dp.toPx() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val data = remember(closes) { closes.takeLast(30).toList() }
    val geometry = remember(size, data, lineWidthPx, fillColor) {
        buildSparklineGeometry(size, data, lineWidthPx, fillColor)
    }

    Canvas(modifier = modifier.onSizeChanged { size = it }) {
        val brush = geometry.fillBrush
        val fill = geometry.fill
        if (brush != null && fill != null) {
            drawPath(path = fill, brush = brush)
        }
        if (geometry.hasLine) {
            drawPath(
                path = geometry.line,
                color = lineColor,
                style = Stroke(width = lineWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        geometry.dot?.let { center ->
            drawCircle(color = lineColor, radius = dotRadiusPx, center = center)
        }
    }
}

private fun buildSparklineGeometry(
    size: IntSize,
    values: List<Double>,
    lineWidthPx: Float,
    fillColor: Color
): SparklineGeometry {
    val empty = SparklineGeometry(Path(), null, null, null, false)
    if (values.isEmpty() || size.width <= 0 || size.height <= 0) return empty

    val width = size.width.toFloat()
    val height = size.height.toFloat()
    val pad = lineWidthPx * 1.5f
    val top = pad
    val bottom = height - pad
    if (bottom <= top) return empty

    var minV = Double.POSITIVE_INFINITY
    var maxV = Double.NEGATIVE_INFINITY
    var finiteCount = 0
    for (v in values) {
        if (!v.isFinite()) continue
        finiteCount++
        if (v < minV) minV = v
        if (v > maxV) maxV = v
    }
    if (finiteCount == 0) return empty

    var span = maxV - minV
    if (!span.isFinite() || span <= 0.0) {
        val mid = (minV + maxV) / 2.0
        val half = max(abs(mid) * 0.01, 1e-6)
        minV = mid - half
        maxV = mid + half
        span = half * 2.0
    }

    val count = values.size
    val stepX = if (count > 1) width / (count - 1) else 0f
    val line = Path()
    var started = false
    var firstFiniteX = Float.NaN
    var lastFiniteX = Float.NaN
    var lastFiniteY = 0f
    var lastFiniteIndex = -1

    for (i in 0 until count) {
        val v = values[i]
        if (!v.isFinite()) {
            started = false
            continue
        }
        val x = if (count > 1) stepX * i else width / 2f
        val y = top + ((maxV - v) / span * (bottom - top)).toFloat()
        if (!started) {
            line.moveTo(x, y)
            started = true
            if (firstFiniteX.isNaN()) firstFiniteX = x
        } else {
            line.lineTo(x, y)
        }
        lastFiniteX = x
        lastFiniteY = y
        lastFiniteIndex = i
    }

    val dot = if (lastFiniteIndex >= 0) Offset(lastFiniteX, lastFiniteY) else null
    if (finiteCount < 2) {
        return SparklineGeometry(Path(), null, null, dot, false)
    }

    val fill = Path().apply {
        addPath(line)
        lineTo(lastFiniteX, height)
        lineTo(firstFiniteX, height)
        close()
    }
    val brush = Brush.verticalGradient(
        colors = listOf(fillColor, Color.Transparent),
        startY = top,
        endY = height
    )
    return SparklineGeometry(line = line, fill = fill, fillBrush = brush, dot = dot, hasLine = true)
}
