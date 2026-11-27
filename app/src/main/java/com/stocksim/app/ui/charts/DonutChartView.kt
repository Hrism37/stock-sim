package com.stocksim.app.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.MoneyFormat
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextTertiary
import java.util.Locale
import kotlin.math.hypot

private class DonutGeometry(
    val arcs: List<DonutArc>,
    val colors: List<Color>,
    val totalLabel: TextLayoutResult?,
    val subLabel: TextLayoutResult,
    val placeholder: TextLayoutResult,
    val isEmpty: Boolean,
    val strokeWidth: Float,
    val outerRadius: Float
)

@Composable
internal fun DonutContent(
    slices: List<DonutSlice>,
    modifier: Modifier,
    selectedIndex: Int,
    onSliceSelected: (Int) -> Unit
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val totalStyle = remember { TextStyle(fontSize = 15.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold) }
    val captionStyle = remember { TextStyle(fontSize = 11.sp, color = TextTertiary) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val callback = rememberUpdatedState(onSliceSelected)

    val geometry = remember(size, slices, selectedIndex, textMeasurer) {
        buildDonutGeometry(
            size = size,
            slices = slices,
            selectedIndex = selectedIndex,
            textMeasurer = textMeasurer,
            totalStyle = totalStyle,
            captionStyle = captionStyle
        )
    }

    Canvas(
        modifier = modifier
            .onSizeChanged { size = it }
            .pointerInput(geometry) {
                detectTapGestures { offset ->
                    if (geometry.isEmpty) return@detectTapGestures
                    val cx = this.size.width / 2f
                    val cy = this.size.height / 2f
                    val dx = offset.x - cx
                    val dy = offset.y - cy
                    val distance = hypot(dx, dy)
                    val inner = geometry.outerRadius - geometry.strokeWidth
                    if (distance < inner * 0.5f || distance > geometry.outerRadius * 1.15f) {
                        return@detectTapGestures
                    }
                    val angle = ChartMath.angleAt(dx, dy)
                    val index = ChartMath.donutIndexAt(angle, geometry.arcs)
                    if (index >= 0 && index < slices.size) callback.value(index)
                }
            }
    ) {
        val centerX = this.size.width / 2f
        val centerY = this.size.height / 2f
        val outer = geometry.outerRadius
        val inner = outer - geometry.strokeWidth
        val diameter = outer + inner

        if (geometry.isEmpty) {
            drawCircle(
                color = Outline,
                radius = (outer + inner) / 2f,
                center = Offset(centerX, centerY),
                style = Stroke(width = geometry.strokeWidth)
            )
        } else {
            val gap = if (geometry.arcs.count { it.sweepAngle > 0f } > 1) 1.2f else 0f
            for (i in geometry.arcs.indices) {
                val arc = geometry.arcs[i]
                if (arc.sweepAngle <= 0f) continue
                val baseColor = geometry.colors.getOrNull(i) ?: continue
                val isSelected = i == selectedIndex
                val dimmed = selectedIndex in geometry.arcs.indices && !isSelected
                val width = if (isSelected) geometry.strokeWidth * 1.3f else geometry.strokeWidth
                val start = arc.startAngle + gap / 2f
                val sweep = (arc.sweepAngle - gap).coerceAtLeast(0.5f)
                drawArc(
                    color = if (dimmed) baseColor.copy(alpha = baseColor.alpha * 0.45f) else baseColor,
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(centerX - diameter / 2f, centerY - diameter / 2f),
                    size = Size(diameter, diameter),
                    style = Stroke(width = width)
                )
            }
        }

        val total = geometry.totalLabel
        if (total != null) {
            val totalY = centerY - total.size.height - 2.dp.toPx()
            drawText(
                textLayoutResult = total,
                topLeft = Offset(centerX - total.size.width / 2f, totalY)
            )
        }
        val sub = geometry.subLabel
        val subY = if (total != null) centerY + 2.dp.toPx() else centerY - sub.size.height / 2f
        drawText(
            textLayoutResult = sub,
            topLeft = Offset(centerX - sub.size.width / 2f, subY)
        )
    }
}

private fun buildDonutGeometry(
    size: IntSize,
    slices: List<DonutSlice>,
    selectedIndex: Int,
    textMeasurer: TextMeasurer,
    totalStyle: TextStyle,
    captionStyle: TextStyle
): DonutGeometry {
    val weights = DoubleArray(slices.size) { i -> slices[i].value.toBigDecimal().toDouble() }
    val arcs = ChartMath.donutArcs(weights)
    val isEmpty = arcs.isEmpty() || slices.isEmpty()

    val totalMoney: Money = slices.fold(Money.ZERO) { acc, slice -> acc + slice.value }
    val totalLabel: TextLayoutResult? = if (isEmpty) null else textMeasurer.measure(
        text = AnnotatedString(MoneyFormat.format(totalMoney, Currency.CNY)),
        style = totalStyle,
        maxLines = 1,
        softWrap = false
    )
    val subtitle = if (selectedIndex in slices.indices) {
        val slice = slices[selectedIndex]
        "${slice.label} ${String.format(Locale.US, "%.1f%%", slice.percent)}"
    } else {
        "合计"
    }
    val subLabel = textMeasurer.measure(
        text = AnnotatedString(if (isEmpty) "暂无持仓" else subtitle),
        style = captionStyle,
        maxLines = 1,
        softWrap = false
    )
    val placeholder = textMeasurer.measure(
        text = AnnotatedString("暂无持仓"),
        style = captionStyle,
        maxLines = 1,
        softWrap = false
    )

    val side = minOf(size.width, size.height).toFloat()
    val strokeWidth = side * 0.16f
    val outerRadius = (side / 2f) * 0.86f
    return DonutGeometry(
        arcs = arcs,
        colors = slices.map { it.color },
        totalLabel = totalLabel,
        subLabel = subLabel,
        placeholder = placeholder,
        isEmpty = isEmpty,
        strokeWidth = strokeWidth,
        outerRadius = outerRadius
    )
}
