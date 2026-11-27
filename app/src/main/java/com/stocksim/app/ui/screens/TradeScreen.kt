package com.stocksim.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Fill
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.Order
import com.stocksim.app.core.model.OrderStatus
import com.stocksim.app.core.model.Position
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.ui.components.EmptyState
import com.stocksim.app.ui.components.KeyValueRow
import com.stocksim.app.ui.components.PriceFormat
import com.stocksim.app.ui.components.ScreenTitleRow
import com.stocksim.app.ui.components.SourceFooter
import com.stocksim.app.ui.components.priceColorFor
import com.stocksim.app.ui.theme.Accent
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.RedUp
import com.stocksim.app.ui.theme.TabularNumberStyle
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextSecondary
import com.stocksim.app.ui.theme.TextTertiary
import com.stocksim.app.ui.viewmodel.TradeTab
import com.stocksim.app.ui.viewmodel.TradeUiState
import java.time.ZoneId

/** 交易页：持仓 / 委托 / 成交 / 盈亏 四个页签。 */
@Composable
fun TradeScreen(
    state: TradeUiState,
    onSelectTab: (TradeTab) -> Unit,
    onCancelOrder: (Long) -> Unit,
    onOpenDetail: (Symbol) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    pagePadding: Dp = 20.dp
) {
    Column(modifier = modifier.fillMaxSize()) {
        ScreenTitleRow(
            title = "交易",
            modifier = Modifier.padding(horizontal = pagePadding)
        ) {
            IconButton(onClick = onRefresh) {
                Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = TextPrimary)
            }
        }
        TabRow(
            selectedTabIndex = TradeTab.entries.indexOf(state.tab),
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = Accent,
            divider = { HorizontalDivider(color = Outline) }
        ) {
            TradeTab.entries.forEach { tab ->
                Tab(
                    selected = tab == state.tab,
                    onClick = { onSelectTab(tab) },
                    text = {
                        Text(
                            tab.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (tab == state.tab) Accent else TextSecondary
                        )
                    }
                )
            }
        }
        when (state.tab) {
            TradeTab.POSITIONS -> PositionsTab(
                state = state,
                pagePadding = pagePadding,
                onOpenDetail = onOpenDetail
            )
            TradeTab.ORDERS -> OrdersTab(
                state = state,
                pagePadding = pagePadding,
                onCancelOrder = onCancelOrder
            )
            TradeTab.FILLS -> FillsTab(state = state, pagePadding = pagePadding)
            TradeTab.REALIZED -> RealizedTab(state = state, pagePadding = pagePadding)
        }
    }
}

@Composable
private fun PositionsTab(
    state: TradeUiState,
    pagePadding: Dp,
    onOpenDetail: (Symbol) -> Unit
) {
    if (state.positions.isEmpty()) {
        EmptyState(
            modifier = Modifier.fillMaxSize(),
            title = "暂无持仓",
            message = "在行情页或详情页买入后，持仓会显示在这里"
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        items(state.positions, key = { position -> position.symbol.key }) { position ->
            val quote = state.quotes[position.symbol]
            PositionRow(
                position = position,
                quote = quote,
                priceText = PriceFormat.priceForResult(state.quotesResult, quote),
                failed = state.quotesResult is com.stocksim.app.data.provider.ProviderResult.Failure,
                pagePadding = pagePadding,
                onOpenDetail = onOpenDetail
            )
            HorizontalDivider(color = Outline)
        }
        item(key = "positions-footer") {
            SourceFooter(
                result = state.quotesResult,
                nowMillis = state.nowMillis,
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 12.dp)
            )
        }
    }
}

@Composable
private fun PositionRow(
    position: Position,
    quote: Quote?,
    priceText: String,
    failed: Boolean,
    pagePadding: Dp,
    onOpenDetail: (Symbol) -> Unit
) {
    val currency = position.marketCurrency
    val marketValue = if (failed) null else marketValue(position, quote)
    val unrealized = if (marketValue == null) null else marketValue.minus(position.costTotal)
    val pnlColor = if (unrealized == null || unrealized.isZero) {
        TextPrimary
    } else if (unrealized.isPositive) {
        priceColorFor(1.0, position.symbol.market)
    } else {
        priceColorFor(-1.0, position.symbol.market)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenDetail(position.symbol) }
            .padding(horizontal = pagePadding, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    quote?.name ?: position.symbol.code,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${position.symbol.code} · ${position.symbol.market.displayName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    priceText,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color = priceColorFor(quote?.changePercent, position.symbol.market)
                )
                Text(
                    PriceFormat.formatSignedPercentage(unrealized, position.costTotal),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = pnlColor
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row {
            Text(
                "持仓 ${position.quantity} · 可用 ${position.availableQuantity}",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = TextTertiary,
                modifier = Modifier.weight(1f)
            )
            Text(
                "市值 ${PriceFormat.formatMoneyOrDash(marketValue, currency)}",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = TextTertiary
            )
        }
        Spacer(Modifier.height(2.dp))
        Row {
            Text(
                "成本 ${PriceFormat.formatMoneyOrDash(position.costTotal, currency)}",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = TextTertiary,
                modifier = Modifier.weight(1f)
            )
            Text(
                "浮动盈亏 ${PriceFormat.formatSignedMoneyOrDash(unrealized, currency)}",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = pnlColor
            )
        }
    }
}

@Composable
private fun OrdersTab(
    state: TradeUiState,
    pagePadding: Dp,
    onCancelOrder: (Long) -> Unit
) {
    if (state.orders.isEmpty()) {
        EmptyState(
            modifier = Modifier.fillMaxSize(),
            title = "暂无委托",
            message = "提交的买卖委托会显示在这里"
        )
        return
    }
    val orders = state.orders.sortedByDescending { order -> order.createdAt }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        items(orders, key = { order -> order.id }) { order ->
            OrderRow(order = order, pagePadding = pagePadding, onCancelOrder = onCancelOrder)
            HorizontalDivider(color = Outline)
        }
    }
}

@Composable
private fun OrderRow(
    order: Order,
    pagePadding: Dp,
    onCancelOrder: (Long) -> Unit
) {
    val currency = order.symbol.market.currency
    val statusColor = when (order.status) {
        OrderStatus.PENDING -> Accent
        OrderStatus.FILLED -> TextSecondary
        OrderStatus.REJECTED -> RedUp
        OrderStatus.CANCELLED -> TextTertiary
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = pagePadding, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${order.symbol.code} · ${order.symbol.market.displayName}",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(order.status.label, style = MaterialTheme.typography.labelLarge, color = statusColor)
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildString {
                    append(order.side.label)
                    append(" ")
                    append(order.quantity)
                    append(" 股 · ")
                    append(order.orderType.label)
                    if (order.limitPrice != null) {
                        append(" ")
                        append(PriceFormat.formatMoneyOrDash(order.limitPrice, currency))
                    }
                },
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = TextTertiary,
                modifier = Modifier.weight(1f)
            )
            Text(
                PriceFormat.clockLabel(order.createdAt, ZoneId.systemDefault()),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = TextTertiary
            )
        }
        if (order.status == OrderStatus.PENDING) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { onCancelOrder(order.id) }) {
                    Text("撤单", style = MaterialTheme.typography.labelLarge)
                }
            }
        } else if (order.status == OrderStatus.FILLED && order.filledPrice != null) {
            Text(
                "成交价 ${PriceFormat.formatMoneyOrDash(order.filledPrice, currency)}",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = TextTertiary
            )
        } else if (order.status == OrderStatus.REJECTED && order.rejectReason != null) {
            Text(
                order.rejectReason,
                style = MaterialTheme.typography.labelSmall,
                color = RedUp
            )
        }
    }
}

@Composable
private fun FillsTab(state: TradeUiState, pagePadding: Dp) {
    if (state.fills.isEmpty()) {
        EmptyState(
            modifier = Modifier.fillMaxSize(),
            title = "暂无成交",
            message = "成交记录会显示在这里"
        )
        return
    }
    val fills = state.fills.sortedByDescending { fill -> fill.filledAt }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        items(fills, key = { fill -> fill.id }) { fill ->
            FillRow(fill = fill, pagePadding = pagePadding)
            HorizontalDivider(color = Outline)
        }
    }
}

@Composable
private fun FillRow(fill: Fill, pagePadding: Dp) {
    val currency = fill.symbol.market.currency
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = pagePadding, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                fill.symbol.code,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(
                fill.side.label,
                style = MaterialTheme.typography.labelLarge,
                color = priceColorFor(
                    if (fill.side == com.stocksim.app.core.model.OrderSide.BUY) 1.0 else -1.0,
                    fill.symbol.market
                )
            )
        }
        Spacer(Modifier.height(4.dp))
        Row {
            Text(
                "${fill.quantity} 股 @ ${PriceFormat.formatMoneyOrDash(fill.price, currency)}",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = TextTertiary,
                modifier = Modifier.weight(1f)
            )
            Text(
                PriceFormat.clockLabel(fill.filledAt, ZoneId.systemDefault()),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = TextTertiary
            )
        }
        Row {
            Text(
                "手续费 ${PriceFormat.formatMoneyOrDash(fill.fee, currency)}",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = TextTertiary,
                modifier = Modifier.weight(1f)
            )
            if (fill.realizedPnl != null) {
                Text(
                    "已实现 ${PriceFormat.formatSignedMoneyOrDash(fill.realizedPnl, currency)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (fill.realizedPnl.isPositive) {
                        priceColorFor(1.0, fill.symbol.market)
                    } else {
                        TextTertiary
                    }
                )
            }
        }
    }
}

@Composable
private fun RealizedTab(state: TradeUiState, pagePadding: Dp) {
    val account = state.account
    val realizedFills = state.fills.filter { fill -> fill.realizedPnl != null }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = pagePadding, vertical = 12.dp)
    ) {
        KeyValueRow(
            label = "已实现盈亏（人民币）",
            value = PriceFormat.formatSignedMoneyOrDash(account?.realizedPnlCny, Currency.CNY)
        )
        KeyValueRow(
            label = "已实现盈亏（美元）",
            value = PriceFormat.formatSignedMoneyOrDash(account?.realizedPnlUsd, Currency.USD)
        )
        KeyValueRow(
            label = "已实现盈亏（港币）",
            value = PriceFormat.formatSignedMoneyOrDash(account?.realizedPnlHkd, Currency.HKD)
        )
        KeyValueRow(label = "平仓成交笔数", value = "${realizedFills.size} 笔")
        KeyValueRow(label = "成交总额笔数", value = "${state.fills.size} 笔")
        Spacer(Modifier.height(8.dp))
        Text(
            "已实现盈亏按卖出成交逐笔统计，已扣除手续费；不包含浮动盈亏。",
            style = MaterialTheme.typography.bodySmall,
            color = TextTertiary
        )
    }
}

private fun marketValue(position: Position, quote: Quote?): Money? {
    val price = quote?.latestPrice ?: return null
    if (price <= 0.0 || position.quantity <= 0) return null
    return Money.fromDouble(price).times(position.quantity)
}
