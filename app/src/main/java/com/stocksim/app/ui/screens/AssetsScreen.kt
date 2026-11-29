package com.stocksim.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stocksim.app.core.engine.EquityRange
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Fill
import com.stocksim.app.core.model.FxRates
import com.stocksim.app.core.model.FxTrade
import com.stocksim.app.core.model.Money
import com.stocksim.app.ui.charts.DonutChart
import com.stocksim.app.ui.charts.DonutSlice
import com.stocksim.app.ui.charts.EquityLineChart
import com.stocksim.app.ui.components.EmptyState
import com.stocksim.app.ui.components.InfoGrid
import com.stocksim.app.ui.components.KeyValueRow
import com.stocksim.app.ui.components.PriceFormat
import com.stocksim.app.ui.components.ScreenTitleRow
import com.stocksim.app.ui.components.SectionCard
import com.stocksim.app.ui.components.SelectablePill
import com.stocksim.app.ui.components.priceColorFor
import com.stocksim.app.ui.theme.Accent
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.SurfaceRaised
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextSecondary
import com.stocksim.app.ui.theme.TextTertiary
import com.stocksim.app.ui.viewmodel.AllocationItem
import com.stocksim.app.ui.viewmodel.PortfolioUiState
import java.math.BigDecimal
import java.math.RoundingMode

private val DONUT_COLORS = listOf(
    Accent,
    Color(0xFF5E5CE6),
    Color(0xFF30B0C7),
    Color(0xFFFF9F0A),
    Color(0xFFFF375F),
    Color(0xFF34C759)
)

/** 币种明细展示顺序：8 个账户币种。 */
private val CURRENCY_DETAILS = listOf(
    Currency.CNY,
    Currency.USD,
    Currency.EUR,
    Currency.JPY,
    Currency.GBP,
    Currency.HKD,
    Currency.CHF,
    Currency.AUD
)

/**
 * 资产页：总资产 + 资产构成 + 净值曲线 + 区间统计 + 持仓占比 + 币种明细 + 外汇 + 最近成交。宽屏两列。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssetsScreen(
    state: PortfolioUiState,
    onSelectRange: (EquityRange) -> Unit,
    onRefresh: () -> Unit,
    onFxTrade: (Currency, Boolean, String) -> Unit,
    modifier: Modifier = Modifier,
    pagePadding: Dp = 20.dp,
    twoColumn: Boolean = false,
    fxUsedMargin: Money = Money.ZERO,
    fxFloatingPnl: Money = Money.ZERO,
    fxRealizedPnl: Money = Money.ZERO
) {
    PullToRefreshBox(
        isRefreshing = state.loading,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize()
    ) {
        if (twoColumn) {
            Row(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)
                ) {
                    overviewItems(
                        state = state,
                        pagePadding = pagePadding,
                        onSelectRange = onSelectRange,
                        onRefresh = onRefresh,
                        fxUsedMargin = fxUsedMargin,
                        fxFloatingPnl = fxFloatingPnl,
                        fxRealizedPnl = fxRealizedPnl
                    )
                }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)
                ) {
                    sideItems(state = state, pagePadding = pagePadding, onFxTrade = onFxTrade)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)
            ) {
                overviewItems(
                    state = state,
                    pagePadding = pagePadding,
                    onSelectRange = onSelectRange,
                    onRefresh = onRefresh,
                    fxUsedMargin = fxUsedMargin,
                    fxFloatingPnl = fxFloatingPnl,
                    fxRealizedPnl = fxRealizedPnl
                )
                sideItems(state = state, pagePadding = pagePadding, onFxTrade = onFxTrade)
            }
        }
    }
}

private fun LazyListScope.overviewItems(
    state: PortfolioUiState,
    pagePadding: Dp,
    onSelectRange: (EquityRange) -> Unit,
    onRefresh: () -> Unit,
    fxUsedMargin: Money,
    fxFloatingPnl: Money,
    fxRealizedPnl: Money
) {
    item(key = "assets-title") {
        ScreenTitleRow(
            title = "资产",
            modifier = Modifier.padding(horizontal = pagePadding)
        ) {
            IconButton(onClick = onRefresh) {
                Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = TextPrimary)
            }
        }
    }
    item(key = "total-asset") { TotalAssetCard(state = state, pagePadding = pagePadding) }
    item(key = "asset-composition") {
        AssetCompositionCard(
            state = state,
            fxUsedMargin = fxUsedMargin,
            fxFloatingPnl = fxFloatingPnl,
            fxRealizedPnl = fxRealizedPnl,
            pagePadding = pagePadding
        )
    }
    item(key = "equity-curve") {
        EquityCard(state = state, pagePadding = pagePadding, onSelectRange = onSelectRange)
    }
    item(key = "range-stats") { StatsCard(state = state, pagePadding = pagePadding) }
}

private fun LazyListScope.sideItems(
    state: PortfolioUiState,
    pagePadding: Dp,
    onFxTrade: (Currency, Boolean, String) -> Unit
) {
    item(key = "allocation") { AllocationCard(state = state, pagePadding = pagePadding) }
    item(key = "currency-detail") { CurrencyDetailCard(state = state, pagePadding = pagePadding) }
    item(key = "fx") { FxCard(state = state, pagePadding = pagePadding, onFxTrade = onFxTrade) }
    item(key = "recent-fills") { RecentFillsCard(state = state, pagePadding = pagePadding) }
}

/** 资产构成：证券市值 + 外汇保证金占用 + 外汇浮动/已实现盈亏 + 现金。 */
@Composable
private fun AssetCompositionCard(
    state: PortfolioUiState,
    fxUsedMargin: Money,
    fxFloatingPnl: Money,
    fxRealizedPnl: Money,
    pagePadding: Dp
) {
    val summary = state.summary
    SectionCard(
        title = "资产构成",
        modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
    ) {
        KeyValueRow(
            label = "证券市值",
            value = PriceFormat.formatMoneyOrDash(summary?.marketValueCny, Currency.CNY)
        )
        KeyValueRow(
            label = "外汇保证金占用",
            value = PriceFormat.formatMoneyOrDash(fxUsedMargin, Currency.CNY)
        )
        KeyValueRow(
            label = "外汇浮动盈亏",
            value = PriceFormat.formatSignedMoneyOrDash(fxFloatingPnl, Currency.CNY)
        )
        KeyValueRow(
            label = "外汇已实现盈亏",
            value = PriceFormat.formatSignedMoneyOrDash(fxRealizedPnl, Currency.CNY)
        )
        KeyValueRow(
            label = "现金余额（人民币）",
            value = PriceFormat.formatMoneyOrDash(summary?.cashCny, Currency.CNY)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "外汇相关金额按人民币折算，缺少汇率时显示 —，不做 1:1 假折算。",
            style = MaterialTheme.typography.labelSmall,
            color = TextTertiary
        )
    }
}

private data class FxAction(val currency: Currency, val buy: Boolean)

private fun fxCurrencyLabel(currency: Currency): String = when (currency) {
    Currency.USD -> "美元"
    Currency.AUD -> "澳元"
    Currency.JPY -> "日元"
    Currency.GBP -> "英镑"
    else -> currency.code
}

/** 币种中文名：8 个账户币种全覆盖。 */
private fun currencyName(currency: Currency): String = when (currency) {
    Currency.CNY -> "人民币"
    Currency.USD -> "美元"
    Currency.EUR -> "欧元"
    Currency.JPY -> "日元"
    Currency.GBP -> "英镑"
    Currency.HKD -> "港币"
    Currency.CHF -> "瑞士法郎"
    Currency.AUD -> "澳元"
}

/** 币种余额 + 折合人民币（缺汇率时只显示原币种并标注折合 —）。 */
private fun currencyBalanceText(amount: Money?, currency: Currency, rates: FxRates?): String {
    val native = PriceFormat.formatMoneyOrDash(amount, currency)
    if (currency == Currency.CNY) return native
    val rate = rates?.rateFor(currency)
    if (amount == null || rate == null) return "$native · 折合 —"
    val cny = amount.toBigDecimal().multiply(rate).setScale(2, RoundingMode.HALF_UP)
    return "$native · 折合 ¥${cny.toPlainString()}"
}

/** 币种明细：默认折叠，展开后显示 8 个币种的现金余额与折合人民币。 */
@Composable
private fun CurrencyDetailCard(state: PortfolioUiState, pagePadding: Dp) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val account = state.account
    val rates = state.fxRates
    SectionCard(
        title = "币种明细",
        modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
    ) {
        val shown = if (expanded) CURRENCY_DETAILS else CURRENCY_DETAILS.take(3)
        shown.forEach { currency ->
            KeyValueRow(
                label = currencyName(currency),
                value = currencyBalanceText(account?.cashFor(currency), currency, rates)
            )
        }
        if (!expanded) {
            Text(
                "另有 ${CURRENCY_DETAILS.size - shown.size} 个币种已折叠",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary
            )
        }
        TextButton(onClick = { expanded = !expanded }) {
            Text(
                if (expanded) "收起" else "展开全部 ${CURRENCY_DETAILS.size} 种币种",
                style = MaterialTheme.typography.labelLarge,
                color = TextSecondary
            )
        }
        if (rates == null) {
            Text(
                "汇率获取失败，折合人民币金额显示 —",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary
            )
        }
    }
}

/** 外汇卡片：7 个币种实时汇率 + 钱包余额 + T+0 兑换。 */
@Composable
private fun FxCard(
    state: PortfolioUiState,
    pagePadding: Dp,
    onFxTrade: (Currency, Boolean, String) -> Unit
) {
    var dialog by remember { mutableStateOf<FxAction?>(null) }
    val rates = state.fxRates
    val account = state.account
    SectionCard(
        title = "外汇（T+0）",
        modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
    ) {
        FxRates.FX_CURRENCIES.forEach { currency ->
            KeyValueRow(
                label = "${fxCurrencyLabel(currency)}/人民币",
                value = rates?.rateText(currency) ?: "—"
            )
        }
        Spacer(Modifier.height(8.dp))
        FxRates.FX_CURRENCIES.forEach { currency ->
            KeyValueRow(
                label = "${fxCurrencyLabel(currency)}现金",
                value = PriceFormat.formatMoneyOrDash(
                    account?.cashFor(currency) ?: Money.ZERO,
                    currency
                )
            )
        }
        Spacer(Modifier.height(12.dp))
        FxRates.FX_CURRENCIES.forEach { currency ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { dialog = FxAction(currency, true) }) {
                    Text("买${fxCurrencyLabel(currency)}")
                }
                OutlinedButton(onClick = { dialog = FxAction(currency, false) }) {
                    Text("卖${fxCurrencyLabel(currency)}")
                }
            }
        }
        if (rates == null) {
            Spacer(Modifier.height(8.dp))
            Text(
                "汇率获取失败，兑换已停用（不做 1:1 折算）",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary
            )
        }
        val trades = state.fxTrades.take(3)
        if (trades.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text("最近兑换", style = MaterialTheme.typography.labelMedium, color = TextTertiary)
            trades.forEach { trade -> FxTradeRow(trade = trade) }
        }
    }
    dialog?.let { action ->
        FxTradeDialog(
            action = action,
            onDismiss = { dialog = null },
            onConfirm = { amountText ->
                dialog = null
                onFxTrade(action.currency, action.buy, amountText)
            }
        )
    }
}

@Composable
private fun FxTradeRow(trade: FxTrade) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "${if (trade.buy) "买入" else "卖出"} ${trade.foreignAmount.toDecimalString()} ${trade.currency.code}",
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary
            )
            Text(
                "汇率 ${trade.rate.stripTrailingZeros().toPlainString()}",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary
            )
        }
        Text(
            PriceFormat.formatMoneyOrDash(trade.cnyAmount, Currency.CNY),
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = TextSecondary
        )
    }
}

@Composable
private fun FxTradeDialog(
    action: FxAction,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var amount by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (action.buy) "买入 ${action.currency.code}" else "卖出 ${action.currency.code}") },
        text = {
            Column {
                Text(
                    "以实时汇率用人民币${if (action.buy) "买入" else "卖出"} ${action.currency.code}，T+0，无杠杆。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("数量（${action.currency.code}）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(amount) }) { Text("确认") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun TotalAssetCard(state: PortfolioUiState, pagePadding: Dp) {
    val summary = state.summary
    val returnPercent = summary?.totalReturnPercent
    Surface(
        color = SurfaceRaised,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, Outline),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = pagePadding, vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text("总资产", style = MaterialTheme.typography.labelMedium, color = TextTertiary)
            Spacer(Modifier.height(4.dp))
            Text(
                PriceFormat.formatMoneyOrDash(summary?.totalCny, Currency.CNY),
                style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"),
                color = TextPrimary
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("累计收益", style = MaterialTheme.typography.labelMedium, color = TextTertiary)
                Spacer(Modifier.padding(start = 8.dp))
                Text(
                    PriceFormat.formatPercentOrDash(returnPercent),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color = percentColor(returnPercent)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row {
                Text(
                    "现金 ${PriceFormat.formatMoneyOrDash(summary?.cashCny, Currency.CNY)}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = TextSecondary
                )
                Spacer(Modifier.padding(start = 16.dp))
                Text(
                    "美元 ${PriceFormat.formatMoneyOrDash(summary?.cashUsd, Currency.USD)}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = TextSecondary
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "持仓市值 ${PriceFormat.formatMoneyOrDash(summary?.marketValueCny, Currency.CNY)}",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = TextTertiary
            )
            Spacer(Modifier.height(10.dp))
            KeyValueRow(
                label = "浮动盈亏",
                value = PriceFormat.formatSignedMoneyOrDash(summary?.unrealizedPnlCny, Currency.CNY)
            )
            KeyValueRow(
                label = "已实现盈亏",
                value = PriceFormat.formatSignedMoneyOrDash(summary?.realizedPnlCny, Currency.CNY)
            )
            if (summary?.fxUsdCny != null) {
                Text(
                    "参考汇率 1 美元 = ${summary.fxUsdCny.toPlainString()} 人民币",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary
                )
            }
        }
    }
}

@Composable
private fun EquityCard(
    state: PortfolioUiState,
    pagePadding: Dp,
    onSelectRange: (EquityRange) -> Unit
) {
    SectionCard(
        title = "净值曲线",
        modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EquityRange.entries.forEach { range ->
                SelectablePill(
                    label = range.label,
                    selected = range == state.range,
                    onClick = { onSelectRange(range) }
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        if (state.curve.points.size < 2) {
            EmptyState(
                title = "暂无净值数据",
                message = "账户产生交易后会按日记录净值"
            )
        } else {
            EquityLineChart(
                points = state.curve.points,
                accentColor = Accent,
                modifier = Modifier.fillMaxWidth().height(200.dp)
            )
        }
    }
}

@Composable
private fun StatsCard(state: PortfolioUiState, pagePadding: Dp) {
    val stats = state.stats
    val averageHold = state.averageHoldDays
    SectionCard(
        title = "区间统计",
        modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
    ) {
        InfoGrid(
            items = listOf(
                "区间收益" to PriceFormat.formatPercentOrDash(stats?.cumulativeReturnPercent),
                "最大回撤" to PriceFormat.formatPercentOrDash(stats?.maxDrawdownPercent),
                "胜率" to PriceFormat.formatPercentOrDash(state.winRatePercent),
                "交易次数" to "${state.tradeCount}",
                "平均持有" to if (averageHold == null) {
                    PriceFormat.DASH
                } else {
                    BigDecimal.valueOf(averageHold).setScale(1, RoundingMode.HALF_UP).toPlainString() + " 天"
                },
                "年化收益" to PriceFormat.formatPercentOrDash(stats?.annualizedPercent),
                "样本天数" to (stats?.sampleDays?.let { days -> "$days 天" } ?: PriceFormat.DASH),
                "浮动盈亏" to PriceFormat.formatSignedMoneyOrDash(state.summary?.unrealizedPnlCny, Currency.CNY)
            ),
            columns = 2
        )
        if (stats?.insufficientSample == true) {
            Spacer(Modifier.height(8.dp))
            Text(
                "样本天数不足，回撤与年化收益仅供参考。",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary
            )
        }
    }
}

@Composable
private fun AllocationCard(state: PortfolioUiState, pagePadding: Dp) {
    SectionCard(
        title = "持仓占比",
        modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
    ) {
        if (state.allocation.isEmpty()) {
            EmptyState(title = "暂无持仓", message = "买入股票后这里会显示持仓占比")
            return@SectionCard
        }
        var selectedIndex by rememberSaveable { mutableIntStateOf(-1) }
        val sorted = state.allocation.sortedByDescending { item -> item.percent }
        val display: List<AllocationItem> = if (sorted.size > 6) {
            val head = sorted.take(5)
            val restValue = sorted.drop(5).fold(Money.ZERO) { acc, item ->
                acc.plus(item.value)
            }
            val restPercent = sorted.drop(5).sumOf { item -> item.percent }
            head + AllocationItem("其他", restValue, restPercent)
        } else {
            sorted
        }
        val slices = display.mapIndexed { index, item ->
            DonutSlice(
                label = item.label,
                value = item.value,
                percent = item.percent,
                color = DONUT_COLORS[index % DONUT_COLORS.size]
            )
        }
        DonutChart(
            slices = slices,
            selectedIndex = selectedIndex,
            onSliceSelected = { index -> selectedIndex = index },
            modifier = Modifier.fillMaxWidth().height(200.dp)
        )
        Spacer(Modifier.height(8.dp))
        slices.forEachIndexed { index, slice ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = slice.color,
                    shape = CircleShape,
                    modifier = Modifier.size(8.dp)
                ) {}
                Spacer(Modifier.padding(start = 8.dp))
                Text(
                    slice.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (index == selectedIndex) TextPrimary else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    PriceFormat.formatPercentOrDash(slice.percent),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = TextTertiary
                )
            }
        }
    }
}

@Composable
private fun RecentFillsCard(state: PortfolioUiState, pagePadding: Dp) {
    SectionCard(
        title = "最近成交",
        modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
    ) {
        if (state.recentFills.isEmpty()) {
            EmptyState(title = "暂无成交", message = "成交记录会显示在这里")
            return@SectionCard
        }
        state.recentFills.forEachIndexed { index, fill ->
            RecentFillRow(fill = fill)
            if (index != state.recentFills.lastIndex) {
                HorizontalDivider(color = Outline)
            }
        }
    }
}

@Composable
private fun RecentFillRow(fill: Fill) {
    val currency = fill.symbol.market.currency
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                fill.symbol.code,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary
            )
            Text(
                "${fill.side.label} ${fill.quantity} 股 @ ${PriceFormat.formatMoneyOrDash(fill.price, currency)}",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = TextTertiary
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                PriceFormat.formatMoneyOrDash(fill.price.times(fill.quantity), currency),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = TextPrimary
            )
            if (fill.realizedPnl != null) {
                Text(
                    PriceFormat.formatSignedMoneyOrDash(fill.realizedPnl, currency),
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
private fun percentColor(percent: BigDecimal?): Color {
    if (percent == null) return TextTertiary
    val value = percent.toDouble()
    if (value == 0.0) return TextPrimary
    return priceColorFor(value, null)
}
