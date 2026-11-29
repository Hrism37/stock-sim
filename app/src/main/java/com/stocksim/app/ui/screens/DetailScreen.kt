package com.stocksim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.ConditionalOrder
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.PlaceOrderRequest
import com.stocksim.app.core.model.Position
import com.stocksim.app.core.model.Quote
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.ui.charts.KLineChart
import com.stocksim.app.ui.charts.PriceSparkline
import com.stocksim.app.ui.components.EmptyState
import com.stocksim.app.ui.components.ErrorState
import com.stocksim.app.ui.components.InfoGrid
import com.stocksim.app.ui.components.LoadingState
import com.stocksim.app.ui.components.OrderPanel
import com.stocksim.app.ui.components.PriceLinesSheet
import com.stocksim.app.ui.components.PriceChangeChip
import com.stocksim.app.ui.components.PriceFormat
import com.stocksim.app.ui.components.SourceFooter
import com.stocksim.app.ui.components.priceColorFor
import com.stocksim.app.ui.components.pricePaletteForMarket
import com.stocksim.app.ui.theme.Accent
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.SurfaceRaised
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextSecondary
import com.stocksim.app.ui.theme.TextTertiary
import com.stocksim.app.ui.viewmodel.DetailTab
import com.stocksim.app.ui.viewmodel.DetailUiState
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 个股详情：价格头部 + 分时 / 日K / 周K / 月K 切换 + 指标栅格 + 底部买卖栏。
 * inlineOrderPanel = true 时（宽屏）右侧常驻下单面板，不再弹底部抽屉。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    state: DetailUiState,
    account: AccountState?,
    positions: List<Position>,
    lotSize: Int,
    submitting: Boolean,
    onPlaceOrder: (PlaceOrderRequest, Quote) -> Unit,
    onSelectTab: (DetailTab) -> Unit,
    onMoreHistory: () -> Unit,
    onRefresh: () -> Unit,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    pagePadding: Dp = 20.dp,
    inlineOrderPanel: Boolean = false,
    orderPanelWidth: Dp = 400.dp,
    conditionalOrders: List<ConditionalOrder> = emptyList(),
    onSavePriceLines: (buyEntry: String?, stopLoss: String?, takeProfit: String?, quantity: Long) -> Unit = { _, _, _, _ -> },
    onOpenConditionalOrders: () -> Unit = {}
) {
    val symbol = state.symbol
    if (symbol == null) {
        EmptyState(
            modifier = modifier.fillMaxSize(),
            title = "暂无自选",
            message = "先在行情页添加自选股，再查看详情"
        )
        return
    }
    val quote = state.quote
    val palette = pricePaletteForMarket(symbol.market)
    val availableCash = account?.cashFor(symbol.market.currency)
    val position = positions.firstOrNull { item -> item.symbol == symbol }
    val availableQuantity = position?.availableQuantity ?: 0
    val chartHeight = (LocalConfiguration.current.screenHeightDp * 0.34f).dp
        .coerceAtLeast(200.dp)
        .coerceAtMost(420.dp)

    var showSheet by rememberSaveable { mutableStateOf(false) }
    var sheetSideName by rememberSaveable { mutableStateOf(OrderSide.BUY.name) }

    if (inlineOrderPanel) {
        Row(modifier = modifier.fillMaxSize()) {
            DetailContent(
                state = state,
                chartHeight = chartHeight,
                pagePadding = pagePadding,
                onRefresh = onRefresh,
                onSelectTab = onSelectTab,
                onMoreHistory = onMoreHistory,
                onBack = null,
                conditionalOrders = conditionalOrders,
                onSavePriceLines = onSavePriceLines,
                onOpenConditionalOrders = onOpenConditionalOrders,
                modifier = Modifier.weight(1f)
            )
            VerticalDivider(color = Outline)
            Surface(color = SurfaceRaised, modifier = Modifier.width(orderPanelWidth).fillMaxHeight()) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    OrderPanel(
                        symbol = symbol,
                        quote = quote,
                        lotSize = lotSize,
                        submitting = submitting,
                        onSubmit = { request -> quote?.let { onPlaceOrder(request, it) } },
                        availableCash = availableCash,
                        availableQuantity = availableQuantity
                    )
                }
            }
        }
    } else {
        Column(modifier = modifier.fillMaxSize()) {
            DetailContent(
                state = state,
                chartHeight = chartHeight,
                pagePadding = pagePadding,
                onRefresh = onRefresh,
                onSelectTab = onSelectTab,
                onMoreHistory = onMoreHistory,
                onBack = onBack,
                conditionalOrders = conditionalOrders,
                onSavePriceLines = onSavePriceLines,
                onOpenConditionalOrders = onOpenConditionalOrders,
                modifier = Modifier.weight(1f)
            )
            HorizontalDivider(color = Outline)
            if (symbol.market == Market.HK) {
                Text(
                    "港股暂不支持模拟交易",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                    modifier = Modifier.padding(horizontal = pagePadding, vertical = 14.dp)
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = pagePadding, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = {
                            sheetSideName = OrderSide.BUY.name
                            showSheet = true
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.small,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.up,
                            contentColor = Color.White
                        )
                    ) { Text("买入") }
                    Button(
                        onClick = {
                            sheetSideName = OrderSide.SELL.name
                            showSheet = true
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = MaterialTheme.shapes.small,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.down,
                            contentColor = Color.White
                        )
                    ) { Text("卖出") }
                }
            }
        }
        if (showSheet) {
            ModalBottomSheet(
                onDismissRequest = { showSheet = false },
                containerColor = SurfaceRaised
            ) {
                OrderPanel(
                    symbol = symbol,
                    quote = quote,
                    lotSize = lotSize,
                    submitting = submitting,
                    initialSide = OrderSide.valueOf(sheetSideName),
                    onSubmit = { request ->
                        showSheet = false
                        quote?.let { onPlaceOrder(request, it) }
                    },
                    availableCash = availableCash,
                    availableQuantity = availableQuantity,
                    modifier = Modifier.padding(horizontal = pagePadding, vertical = 8.dp)
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun DetailContent(
    state: DetailUiState,
    chartHeight: Dp,
    pagePadding: Dp,
    onRefresh: () -> Unit,
    onSelectTab: (DetailTab) -> Unit,
    onMoreHistory: () -> Unit,
    onBack: (() -> Unit)?,
    conditionalOrders: List<ConditionalOrder> = emptyList(),
    onSavePriceLines: (String?, String?, String?, Long) -> Unit = { _, _, _, _ -> },
    onOpenConditionalOrders: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val symbol = state.symbol ?: return
    val quote = state.quote
    val palette = pricePaletteForMarket(symbol.market)
    val priceColor = priceColorFor(quote?.changePercent, symbol.market)
    val failed = state.quoteResult is ProviderResult.Failure
    var priceLinesOpen by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = pagePadding - 4.dp, end = pagePadding - 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "返回",
                        tint = TextPrimary
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    quote?.name ?: symbol.code,
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${symbol.code} · ${symbol.market.displayName}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextTertiary
                )
            }
            IconButton(onClick = { priceLinesOpen = true }) {
                Icon(Icons.Outlined.Flag, contentDescription = "买入线/止损线/止盈线", tint = TextPrimary)
            }
            IconButton(onClick = onOpenConditionalOrders) {
                Icon(Icons.Outlined.Notifications, contentDescription = "条件单", tint = TextPrimary)
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = TextPrimary)
            }
        }

        Column(modifier = Modifier.padding(horizontal = pagePadding, vertical = 8.dp)) {
            Text(
                PriceFormat.priceForResult(state.quoteResult, quote),
                style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"),
                color = if (failed) TextPrimary else priceColor
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    PriceFormat.formatSignedPriceOrDash(quote?.change),
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = priceColor
                )
                Spacer(Modifier.padding(start = 10.dp))
                PriceChangeChip(quote?.changePercent, symbol.market)
            }
            Spacer(Modifier.height(4.dp))
            val statusText = buildString {
                append("昨收 ")
                append(PriceFormat.formatPriceOrDash(quote?.prevClose))
                if (quote?.suspended == true) {
                    append(" · 停牌")
                }
                val timestamp = PriceFormat.formatQuoteTimestamp(quote?.timestamp.orEmpty())
                if (timestamp != PriceFormat.DASH) {
                    append(" · ")
                    append(timestamp)
                }
            }
            Text(statusText, style = MaterialTheme.typography.labelMedium, color = TextTertiary)
            SourceFooter(result = state.quoteResult, nowMillis = state.nowMillis)
        }

        TabRow(
            selectedTabIndex = DetailTab.entries.indexOf(state.tab),
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = Accent,
            divider = { HorizontalDivider(color = Outline) }
        ) {
            DetailTab.entries.forEach { tab ->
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

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            if (state.tab == DetailTab.INTRADAY) {
                IntradaySection(
                    state = state,
                    lineColor = if (failed) TextTertiary else priceColor,
                    onRefresh = onRefresh
                )
            } else {
                CandleSection(
                    state = state,
                    upColor = palette.up,
                    downColor = palette.down,
                    onMoreHistory = onMoreHistory,
                    onRefresh = onRefresh
                )
            }
        }

        val metrics = listOf(
            "今开" to metric(quote?.open, failed),
            "最高" to metric(quote?.high, failed),
            "最低" to metric(quote?.low, failed),
            "昨收" to metric(quote?.prevClose, failed),
            "成交量" to if (failed) PriceFormat.DASH else volumeLabel(quote),
            "成交额" to if (failed) PriceFormat.DASH else PriceFormat.formatLargeNumberOrDash(quote?.amount),
            "换手率" to if (failed) PriceFormat.DASH else PriceFormat.formatPercentOrDash(quote?.turnoverRate),
            "市盈率" to if (failed) PriceFormat.DASH else plainNumber(quote?.pe),
            "市净率" to if (failed) PriceFormat.DASH else plainNumber(quote?.pb),
            "总市值" to if (failed) PriceFormat.DASH else marketCapLabel(quote?.marketCap)
        )
        InfoGrid(
            items = metrics,
            columns = 3,
            modifier = Modifier.padding(horizontal = pagePadding, vertical = 8.dp)
        )
        Text(
            "行情数据仅供参考，不构成投资建议。",
            style = MaterialTheme.typography.bodySmall,
            color = TextTertiary,
            modifier = Modifier.padding(horizontal = pagePadding, vertical = 12.dp)
        )
        Spacer(Modifier.height(16.dp))
        if (priceLinesOpen) {
            PriceLinesSheet(
                symbol = symbol,
                current = conditionalOrders,
                onSave = { buyEntry, stopLoss, takeProfit, quantity ->
                    onSavePriceLines(buyEntry, stopLoss, takeProfit, quantity)
                    priceLinesOpen = false
                },
                onDismiss = { priceLinesOpen = false }
            )
        }
    }
}

@Composable
private fun IntradaySection(
    state: DetailUiState,
    lineColor: Color,
    onRefresh: () -> Unit
) {
    val result = state.intradayResult
    val points = state.intraday
    when {
        result is ProviderResult.Failure && points.isEmpty() -> ErrorState(
            modifier = Modifier.fillMaxSize(),
            onRetry = onRefresh
        )
        points.size < 2 -> {
            if (result is ProviderResult.Empty) {
                EmptyState(modifier = Modifier.fillMaxSize())
            } else {
                LoadingState(modifier = Modifier.fillMaxSize())
            }
        }
        else -> Column(modifier = Modifier.fillMaxSize()) {
            PriceSparkline(
                closes = points.map { point -> point.price },
                lineColor = lineColor,
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("09:30", "11:30", "13:00", "15:00").forEach { label ->
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextTertiary
                    )
                }
            }
        }
    }
}

@Composable
private fun CandleSection(
    state: DetailUiState,
    upColor: Color,
    downColor: Color,
    onMoreHistory: () -> Unit,
    onRefresh: () -> Unit
) {
    val result = state.candleResult
    val candles = state.candles
    when {
        result is ProviderResult.Failure && candles.isEmpty() -> ErrorState(
            modifier = Modifier.fillMaxSize(),
            onRetry = onRefresh
        )
        candles.size < 2 -> {
            if (result is ProviderResult.Empty) {
                EmptyState(modifier = Modifier.fillMaxSize())
            } else {
                LoadingState(modifier = Modifier.fillMaxSize())
            }
        }
        else -> KLineChart(
            candles = candles,
            upColor = upColor,
            downColor = downColor,
            modifier = Modifier.fillMaxSize(),
            period = state.tab.period,
            maPeriods = setOf(5, 10, 20),
            maColors = listOf(Accent, TextSecondary, TextTertiary),
            onRequestMoreHistory = onMoreHistory
        )
    }
}

private fun metric(value: Double?, failed: Boolean): String {
    if (failed) return PriceFormat.DASH
    return PriceFormat.formatPriceOrDash(value)
}

private fun volumeLabel(quote: Quote?): String {
    val volume = quote?.volume ?: 0L
    if (volume <= 0L) return PriceFormat.DASH
    return PriceFormat.formatCompact(volume.toDouble()) + "股"
}

private fun plainNumber(value: Double?): String {
    if (value == null || value.isNaN() || value <= 0.0) return PriceFormat.DASH
    return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toPlainString()
}

private fun marketCapLabel(value: Double?): String {
    if (value == null || value.isNaN() || value <= 0.0) return PriceFormat.DASH
    val yuan = if (value >= 1_0000_0000.0) value else value * 1_0000_0000.0
    return PriceFormat.formatCompact(yuan) + "元"
}
