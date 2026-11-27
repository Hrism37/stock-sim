package com.stocksim.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.ui.charts.PriceSparkline
import com.stocksim.app.ui.theme.SurfaceRaised
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextSecondary
import com.stocksim.app.ui.theme.TextTertiary

/** 左滑删除包装：确认左滑后立即调用 onDelete（列表本身会移除该项）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeToDeleteRow(
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                onDelete()
            }
            false
        }
    )
    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                modifier = Modifier.fillMaxSize().background(SurfaceRaised),
                contentAlignment = Alignment.CenterEnd
            ) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = "删除自选",
                    tint = TextSecondary,
                    modifier = Modifier.padding(end = 24.dp).size(20.dp)
                )
            }
        }
    ) {
        content()
    }
}

/** 自选股行：名称/代码 + 现价/涨跌幅 + 30 点走势缩略图。 */
@Composable
fun StockRow(
    symbol: Symbol,
    name: String,
    priceText: String,
    changePercent: Double?,
    sparkline: List<Double>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rowHeight: Dp = 64.dp
) {
    val priceColor = if (changePercent == null) TextPrimary else priceColorFor(changePercent, symbol.market)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = rowHeight)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = "${symbol.code} · ${symbol.market.displayName}",
                style = MaterialTheme.typography.labelMedium,
                color = TextTertiary,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = priceText,
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                color = priceColor,
                maxLines = 1
            )
            Spacer(Modifier.height(3.dp))
            PriceChangeChip(changePercent, symbol.market)
        }
        Spacer(Modifier.width(12.dp))
        SparklineThumb(sparkline = sparkline, symbol = symbol)
    }
}

@Composable
private fun SparklineThumb(sparkline: List<Double>, symbol: Symbol) {
    Box(modifier = Modifier.width(64.dp).height(30.dp), contentAlignment = Alignment.Center) {
        if (sparkline.size >= 2) {
            val rising = sparkline.last() >= sparkline.first()
            val palette = pricePaletteForMarket(symbol.market)
            PriceSparkline(
                closes = sparkline,
                lineColor = if (rising) palette.up else palette.down,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text("—", style = MaterialTheme.typography.labelMedium, color = TextTertiary)
        }
    }
}
