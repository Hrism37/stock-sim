package com.stocksim.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stocksim.app.core.model.ConditionalOrder
import com.stocksim.app.core.model.ConditionalOrderStatus
import com.stocksim.app.core.model.ConditionalOrderType
import com.stocksim.app.core.model.Quote
import com.stocksim.app.ui.components.EmptyState
import com.stocksim.app.ui.components.PriceFormat
import com.stocksim.app.ui.components.ScreenTitleRow
import com.stocksim.app.ui.components.SectionCard
import com.stocksim.app.ui.components.priceColorFor
import com.stocksim.app.ui.theme.Accent
import com.stocksim.app.ui.theme.AccentSoft
import com.stocksim.app.ui.theme.ChipShape
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.SurfaceRaised
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextSecondary
import com.stocksim.app.ui.theme.TextTertiary
import com.stocksim.app.ui.viewmodel.ConditionalOrdersUiState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DATE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private fun tnum(style: androidx.compose.ui.text.TextStyle) =
    style.copy(fontFeatureSettings = "tnum")

private fun dateTimeLabel(epochMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
    if (epochMillis <= 0L) return PriceFormat.DASH
    return DATE_TIME_FORMAT.format(Instant.ofEpochMilli(epochMillis).atZone(zoneId))
}

/**
 * 条件单列表：按「生效中优先、创建时间倒序」展示，生效中可直接取消。
 *
 * 触发价/现价用 tnum；现价按涨跌着色；状态用文字芯片，不靠颜色单独传达。
 */
@Composable
fun ConditionalOrdersScreen(
    state: ConditionalOrdersUiState,
    onCancel: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onRefresh: () -> Unit = {},
    pagePadding: Dp = 20.dp
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item(key = "conditional-title") {
            ScreenTitleRow(
                title = "条件单",
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 8.dp)
            ) {
                if (state.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.padding(end = 4.dp).height(16.dp),
                        color = Accent,
                        strokeWidth = 2.dp
                    )
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = TextPrimary)
                }
            }
        }
        item(key = "conditional-tips") {
            SectionCard(
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 4.dp),
                title = "触发规则"
            ) {
                Text(
                    text = "买入线：价格上穿时买入；止损线：价格下穿时卖出；止盈线：价格上穿时卖出。A 股、美股触发后按市价委托，港股暂不支持条件单交易。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
        if (state.orders.isEmpty()) {
            item(key = "conditional-empty") {
                EmptyState(
                    modifier = Modifier.padding(horizontal = pagePadding).padding(top = 24.dp),
                    title = "暂无数据",
                    message = "在个股详情页设置买入线、止损线或止盈线",
                    icon = Icons.Outlined.Notifications
                )
            }
        } else {
            items(state.orders, key = { order -> "conditional-${order.id}" }) { order ->
                ConditionalOrderCard(
                    order = order,
                    quote = state.quotes[order.symbol],
                    onCancel = { onCancel(order.id) },
                    modifier = Modifier.padding(horizontal = pagePadding, vertical = 4.dp)
                )
            }
        }
        item(key = "conditional-footer") {
            Text(
                text = "行情时间 ${PriceFormat.clockLabel(state.nowMillis, ZoneId.systemDefault())}",
                style = MaterialTheme.typography.labelMedium,
                color = TextTertiary,
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun ConditionalOrderCard(
    order: ConditionalOrder,
    quote: Quote?,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    SectionCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TypeChip(order.type)
            Spacer(Modifier.width(8.dp))
            Text(
                text = quote?.name ?: order.symbol.code,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            StatusChip(order.status)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("触发价", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                Text(
                    text = order.priceText(),
                    style = tnum(MaterialTheme.typography.bodyLarge),
                    color = TextPrimary
                )
            }
            Column(Modifier.weight(1f)) {
                Text("现价", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                Text(
                    text = PriceFormat.formatPriceOrDash(quote?.latestPrice?.takeIf { it > 0.0 }),
                    style = tnum(MaterialTheme.typography.bodyLarge),
                    color = if (quote == null) {
                        TextPrimary
                    } else {
                        priceColorFor(quote.changePercent, order.symbol.market)
                    }
                )
            }
            Column(Modifier.weight(1f)) {
                Text("数量", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                Text(
                    text = if (order.quantity > 0) {
                        "${PriceFormat.formatQuantityOrDash(order.quantity.toLong())} 股"
                    } else {
                        "仅提醒"
                    },
                    style = tnum(MaterialTheme.typography.bodyLarge),
                    color = TextPrimary
                )
            }
        }
        HorizontalDivider(color = Outline, modifier = Modifier.padding(vertical = 10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "${order.symbol.market.displayName} · ${order.symbol.code}",
                    style = tnum(MaterialTheme.typography.labelSmall),
                    color = TextTertiary
                )
                Text(
                    text = if (order.triggeredAt != null && order.triggeredAt > 0L) {
                        "触发于 ${dateTimeLabel(order.triggeredAt)}"
                    } else {
                        "创建于 ${dateTimeLabel(order.createdAt)}"
                    },
                    style = tnum(MaterialTheme.typography.labelSmall),
                    color = TextTertiary
                )
            }
            if (order.status == ConditionalOrderStatus.ACTIVE) {
                TextButton(onClick = onCancel) {
                    Text("取消", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun TypeChip(type: ConditionalOrderType) {
    val isEntry = type == ConditionalOrderType.BUY_ENTRY
    Surface(
        shape = ChipShape,
        color = if (isEntry) AccentSoft else SurfaceRaised,
        border = if (isEntry) null else BorderStroke(1.dp, Outline)
    ) {
        Text(
            text = type.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (isEntry) Accent else TextSecondary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun StatusChip(status: ConditionalOrderStatus) {
    val color = when (status) {
        ConditionalOrderStatus.ACTIVE -> Accent
        ConditionalOrderStatus.TRIGGERED -> TextSecondary
        ConditionalOrderStatus.CANCELLED, ConditionalOrderStatus.FAILED -> TextTertiary
    }
    Surface(color = color.copy(alpha = 0.10f), shape = ChipShape) {
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}
