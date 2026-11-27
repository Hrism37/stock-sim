package com.stocksim.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stocksim.app.core.model.Market
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.ui.theme.Accent
import com.stocksim.app.ui.theme.ChipShape
import com.stocksim.app.ui.theme.LocalPriceColorMode
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.PricePalette
import com.stocksim.app.ui.theme.Surface as SurfaceToken
import com.stocksim.app.ui.theme.SurfaceRaised
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextSecondary
import com.stocksim.app.ui.theme.TextTertiary
import com.stocksim.app.ui.theme.pricePaletteFor
import java.time.ZoneId

/** 通用空态：上游正常但确实没有数据。 */
@Composable
fun EmptyState(
    modifier: Modifier = Modifier,
    title: String = "暂无数据",
    message: String? = null,
    icon: ImageVector = Icons.Outlined.Inbox
) {
    Box(modifier = modifier.fillMaxWidth().heightIn(min = 160.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
            Icon(icon, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.bodyMedium, color = TextSecondary, textAlign = TextAlign.Center)
            if (message != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/** 通用错误态：取数失败（不是“没有数据”），提供重试。 */
@Composable
fun ErrorState(
    modifier: Modifier = Modifier,
    message: String = "行情获取失败（重试）",
    detail: String? = null,
    onRetry: (() -> Unit)? = null
) {
    Box(modifier = modifier.fillMaxWidth().heightIn(min = 160.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
            Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(12.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, textAlign = TextAlign.Center)
            if (detail != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onRetry != null) {
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onRetry) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("重试", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier, message: String = "正在加载") {
    Box(modifier = modifier.fillMaxWidth().heightIn(min = 120.dp), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Accent, strokeWidth = 2.dp)
            Spacer(Modifier.size(10.dp))
            Text(message, style = MaterialTheme.typography.bodySmall, color = TextTertiary)
        }
    }
}

/** 卡片容器：白底、20dp 圆角、1dp 描边、无阴影。 */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = SurfaceRaised,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, Outline)
    ) {
        Column(Modifier.padding(contentPadding)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Spacer(Modifier.height(12.dp))
            }
            content()
        }
    }
}

/** 当前市场对应的涨跌配色。 */
@Composable
fun pricePaletteForMarket(market: Market?): PricePalette =
    pricePaletteFor(LocalPriceColorMode.current, market)

/** 涨跌色：只用于价格和涨跌幅，不用于卡片底色。 */
@Composable
fun priceColorFor(changePercent: Double?, market: Market?): Color {
    val palette = pricePaletteForMarket(market)
    return when {
        changePercent == null || changePercent == 0.0 -> palette.flat
        changePercent > 0.0 -> palette.up
        else -> palette.down
    }
}

/** 涨跌幅芯片：背景为涨跌色 10% 透明度，文字用涨跌色。 */
@Composable
fun PriceChangeChip(changePercent: Double?, market: Market?, modifier: Modifier = Modifier) {
    val palette = pricePaletteForMarket(market)
    val color = when {
        changePercent == null || changePercent == 0.0 -> palette.flat
        changePercent > 0.0 -> palette.up
        else -> palette.down
    }
    Surface(modifier = modifier, color = color.copy(alpha = 0.10f), shape = ChipShape) {
        Text(
            text = PriceFormat.formatPercentOrDash(changePercent),
            color = color,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/** 指标栅格：标签 12sp + 值 15sp tnum；缺失值由调用方传 "—"。 */
@Composable
fun InfoGrid(items: List<Pair<String, String>>, columns: Int = 3, modifier: Modifier = Modifier) {
    val safeColumns = columns.coerceAtLeast(1)
    Column(modifier = modifier.fillMaxWidth()) {
        items.chunked(safeColumns).forEach { rowItems ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                rowItems.forEach { (label, value) ->
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = TextTertiary, maxLines = 1)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            value,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                repeat(safeColumns - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun KeyValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = TextPrimary
) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 36.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            modifier = Modifier.weight(1f)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            color = valueColor
        )
    }
}

/** 页头：行情/交易/资产/设置的标题行。 */
@Composable
fun ScreenTitleRow(
    title: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium,
            color = TextPrimary,
            modifier = Modifier.weight(1f)
        )
        actions()
    }
}

/** 胶囊选择器（区间/频率等）。 */
@Composable
fun SelectablePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.heightIn(min = 40.dp),
        onClick = onClick,
        shape = ChipShape,
        color = if (selected) Accent else SurfaceRaised,
        border = BorderStroke(1.dp, if (selected) Accent else Outline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) Color.White else TextSecondary
            )
        }
    }
}

/** 数据来源脚注：成功时间 / 离线数据 / 暂无数据 / 获取失败。 */
@Composable
fun SourceFooter(
    result: ProviderResult<*>?,
    modifier: Modifier = Modifier,
    nowMillis: Long = System.currentTimeMillis()
) {
    Text(
        text = PriceFormat.sourceLabel(result, nowMillis, ZoneId.systemDefault()),
        style = MaterialTheme.typography.labelMedium,
        color = TextTertiary,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 8.dp)
    )
}
