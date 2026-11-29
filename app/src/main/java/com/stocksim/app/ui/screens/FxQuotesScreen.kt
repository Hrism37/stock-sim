package com.stocksim.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stocksim.app.core.engine.FxMarginEngine
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FxPosition
import com.stocksim.app.core.model.FxPrice
import com.stocksim.app.core.model.FxSide
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.ui.components.EmptyState
import com.stocksim.app.ui.components.ErrorState
import com.stocksim.app.ui.components.PriceChangeChip
import com.stocksim.app.ui.components.PriceFormat
import com.stocksim.app.ui.components.ScreenTitleRow
import com.stocksim.app.ui.components.SectionCard
import com.stocksim.app.ui.components.SourceFooter
import com.stocksim.app.ui.components.pricePaletteForMarket
import com.stocksim.app.ui.theme.Accent
import com.stocksim.app.ui.theme.AccentSoft
import com.stocksim.app.ui.theme.ChipShape
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.SurfaceRaised
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextSecondary
import com.stocksim.app.ui.theme.TextTertiary
import com.stocksim.app.ui.viewmodel.FxPairUi
import com.stocksim.app.ui.viewmodel.FxUiState
import java.math.BigDecimal
import java.util.Locale
import kotlin.math.abs

private val WarningColor = Color(0xFFFF9F0A)

private fun tnum(style: androidx.compose.ui.text.TextStyle) =
    style.copy(fontFeatureSettings = "tnum")

private fun moneyText(money: Money?, currency: Currency? = Currency.CNY): String =
    PriceFormat.formatMoneyOrDash(money, currency)

@Composable
private fun pnlColor(money: Money?): Color {
    if (money == null || money.isZero) return TextPrimary
    val palette = pricePaletteForMarket(Market.FX)
    return if (money.isPositive) palette.up else palette.down
}

/**
 * 外汇行情页：账户权益条 + 货币对网格 + 持仓列表。
 *
 * 缺行情/汇率时所有金额都渲染 "—"，不显示 0；整体取数失败时给 ErrorState。
 */
@Composable
fun FxQuotesScreen(
    state: FxUiState,
    onRefresh: () -> Unit,
    onSelectPair: (String) -> Unit,
    onOpenPosition: (String, FxSide) -> Unit,
    onClosePosition: (Long) -> Unit,
    modifier: Modifier = Modifier,
    pagePadding: Dp = 20.dp,
    twoColumn: Boolean = false
) {
    val failure = state.quotesResult as? ProviderResult.Failure
    val hardFailure = failure != null && state.quotes.isEmpty()

    if (hardFailure) {
        Column(modifier = modifier.fillMaxSize()) {
            ScreenTitleRow(
                title = "外汇",
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 8.dp)
            ) {
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = TextPrimary)
                }
            }
            ErrorState(
                modifier = Modifier.fillMaxWidth().padding(horizontal = pagePadding),
                message = "行情获取失败（重试）",
                detail = failure?.reason,
                onRetry = onRefresh
            )
            SourceFooter(
                result = state.quotesResult,
                modifier = Modifier.padding(horizontal = pagePadding)
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item(key = "fx-title") {
            ScreenTitleRow(
                title = "外汇",
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 8.dp)
            ) {
                if (state.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = Accent,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = TextPrimary)
                }
            }
        }
        if (failure != null) {
            item(key = "fx-cache-warning") {
                Text(
                    text = "行情获取失败，当前为最近一次缓存数据",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                    modifier = Modifier.padding(horizontal = pagePadding, vertical = 4.dp)
                )
            }
        }
        item(key = "fx-equity") {
            EquitySummaryCard(
                state = state,
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 8.dp)
            )
        }
        item(key = "fx-pairs-header") {
            Text(
                text = "货币对",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                modifier = Modifier.padding(start = pagePadding, end = pagePadding, top = 12.dp, bottom = 8.dp)
            )
        }
        item(key = "fx-pairs") {
            val columns = if (twoColumn) 3 else 2
            Column(Modifier.padding(horizontal = pagePadding)) {
                state.pairs.chunked(columns).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        row.forEach { pair ->
                            FxPairCard(
                                pair = pair,
                                modifier = Modifier.weight(1f),
                                onSelect = { onSelectPair(pair.instrument.pair) },
                                onOpen = { side -> onOpenPosition(pair.instrument.pair, side) }
                            )
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        item(key = "fx-positions-header") {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .padding(start = pagePadding, end = pagePadding, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("我的外汇持仓", style = MaterialTheme.typography.titleMedium, color = TextPrimary, modifier = Modifier.weight(1f))
                if (state.positions.isNotEmpty()) {
                    Text(
                        text = "共 ${state.positions.size} 笔",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary
                    )
                }
            }
        }
        if (state.positions.isEmpty()) {
            item(key = "fx-positions-empty") {
                EmptyState(
                    modifier = Modifier.padding(horizontal = pagePadding),
                    title = "暂无外汇持仓",
                    message = "在上方选择货币对，设置手数与杠杆后开仓",
                    icon = Icons.Outlined.AccountBalanceWallet
                )
            }
        } else {
            items(state.positions, key = { position -> "fx-position-${position.id}" }) { position ->
                FxPositionCard(
                    position = position,
                    state = state,
                    onClose = { onClosePosition(position.id) },
                    modifier = Modifier.padding(horizontal = pagePadding, vertical = 4.dp)
                )
            }
        }
        item(key = "fx-footer") {
            SourceFooter(
                result = state.quotesResult,
                modifier = Modifier.padding(horizontal = pagePadding)
            )
        }
    }
}

@Composable
private fun EquitySummaryCard(state: FxUiState, modifier: Modifier = Modifier) {
    val cash = state.account?.cashFor(Currency.CNY)
    val equity = state.equity
    val floating = if (equity != null && cash != null) equity.minus(cash) else null
    SectionCard(modifier = modifier, title = "账户权益") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = moneyText(equity),
                style = tnum(MaterialTheme.typography.displayLarge).copy(fontSize = 32.sp),
                color = TextPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            MarginLevelChip(state.marginLevel)
        }
        Spacer(Modifier.height(10.dp))
        MarginWaterBar(state.marginLevel)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "保证金水平低于 ${FxMarginEngine.MARGIN_CALL_LEVEL}% 触发追保，低于 ${FxMarginEngine.STOP_OUT_LEVEL}% 强制平仓",
            style = MaterialTheme.typography.labelSmall,
            color = TextTertiary
        )
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = Outline)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth()) {
            MetricCell("可用现金", moneyText(cash), Modifier.weight(1f))
            MetricCell("已用保证金", moneyText(state.usedMargin), Modifier.weight(1f))
            MetricCell(
                label = "浮动盈亏",
                value = PriceFormat.formatSignedMoneyOrDash(floating, Currency.CNY),
                modifier = Modifier.weight(1f),
                color = pnlColor(floating)
            )
        }
    }
}

@Composable
private fun MarginLevelChip(level: Int?) {
    val color = when {
        level == null -> TextTertiary
        level >= FxMarginEngine.MARGIN_CALL_LEVEL -> Accent
        level >= FxMarginEngine.STOP_OUT_LEVEL -> WarningColor
        else -> pricePaletteForMarket(Market.FX).down
    }
    Surface(color = color.copy(alpha = 0.10f), shape = ChipShape) {
        Text(
            text = if (level == null) "保证金水平 —" else "保证金水平 $level%",
            style = tnum(MaterialTheme.typography.labelMedium),
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MarginWaterBar(level: Int?) {
    val fraction = ((level ?: 0).toFloat() / FxMarginEngine.MARGIN_CALL_LEVEL.toFloat()).coerceIn(0f, 1f)
    val color = when {
        level == null -> TextTertiary
        level >= FxMarginEngine.MARGIN_CALL_LEVEL -> Accent
        level >= FxMarginEngine.STOP_OUT_LEVEL -> WarningColor
        else -> pricePaletteForMarket(Market.FX).down
    }
    Box(
        Modifier.fillMaxWidth().height(4.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Outline)
    ) {
        if (fraction > 0f) {
            Box(
                Modifier.fillMaxWidth(fraction).fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(color)
            )
        }
    }
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    color: Color = TextPrimary
) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
        Spacer(Modifier.height(2.dp))
        Text(value, style = tnum(MaterialTheme.typography.bodyMedium), color = color, maxLines = 1)
    }
}

@Composable
private fun FxPairCard(
    pair: FxPairUi,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
    onOpen: (FxSide) -> Unit
) {
    val instrument = pair.instrument
    val quote = pair.quote
    val mid = quote?.takeIf { it.latestPrice > 0.0 }?.let { valid ->
        FxPrice.fromBigDecimal(BigDecimal.valueOf(valid.latestPrice), instrument.priceScale)
    }
    val bid = mid?.let { FxMarginEngine.bidPrice(it, instrument) }
    val ask = mid?.let { FxMarginEngine.askPrice(it, instrument) }

    SectionCard(
        modifier = modifier.clickable(onClick = onSelect),
        contentPadding = PaddingValues(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(instrument.pair, style = tnum(MaterialTheme.typography.titleMedium), color = TextPrimary)
                Text(
                    text = instrument.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            PriceChangeChip(changePercent = quote?.changePercent, market = Market.FX)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            PairPrice("买价", ask, Modifier.weight(1f))
            PairPrice("卖价", bid, Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "点差 ${instrument.spreadPips} 点",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary,
                modifier = Modifier.weight(1f)
            )
            if (pair.positions > 0) {
                Text(
                    text = "持仓 ${pair.positions} 笔",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = { onOpen(FxSide.BUY) },
                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                shape = MaterialTheme.shapes.small,
                color = AccentSoft
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("做多", style = MaterialTheme.typography.labelLarge, color = Accent)
                }
            }
            OutlinedButton(
                onClick = { onOpen(FxSide.SELL) },
                modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                shape = MaterialTheme.shapes.small
            ) {
                Text("做空", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
            }
        }
    }
}

@Composable
private fun PairPrice(label: String, price: FxPrice?, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
        Spacer(Modifier.height(2.dp))
        Text(
            text = price?.toDisplayString() ?: PriceFormat.DASH,
            style = tnum(MaterialTheme.typography.bodyMedium),
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FxPositionCard(
    position: FxPosition,
    state: FxUiState,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val instrument = position.instrument
    val quote = state.quotes[Symbol(Market.FX, instrument.pair)]
    val mid = quote?.takeIf { it.latestPrice > 0.0 }?.let { valid ->
        FxPrice.fromBigDecimal(BigDecimal.valueOf(valid.latestPrice), instrument.priceScale)
    }
    val bid = mid?.let { FxMarginEngine.bidPrice(it, instrument) }
    val ask = mid?.let { FxMarginEngine.askPrice(it, instrument) }
    val rate = state.fxRates?.rateFor(instrument.quote)
    val closePrice = if (position.side.isBuy) bid else ask
    val pnl = if (bid != null && ask != null) {
        FxMarginEngine.floatingPnl(position, bid, ask, rate)
    } else {
        null
    }
    val otherMargin = Money((state.usedMargin.minorUnits - position.margin.minorUnits).coerceAtLeast(0L))
    val equity = state.equity
    val stopOut = if (mid != null && equity != null) {
        FxMarginEngine.stopOutPrice(position, equity, otherMargin, rate)
    } else {
        null
    }
    val distanceText = if (mid != null && stopOut != null) {
        val pips = abs(mid.raw - stopOut.raw) / 10.0
        String.format(Locale.US, "%.1f 点", pips)
    } else {
        PriceFormat.DASH
    }

    SectionCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SideChip(position.side)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "${instrument.displayName} · ${position.lotsText} 手",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "开仓 ${position.openPrice.toDisplayString()} · ${position.leverage} 倍杠杆",
                    style = tnum(MaterialTheme.typography.bodySmall),
                    color = TextSecondary
                )
            }
            TextButton(onClick = onClose) {
                Text("平仓", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
            }
        }
        HorizontalDivider(color = Outline, modifier = Modifier.padding(vertical = 10.dp))
        Row(Modifier.fillMaxWidth()) {
            MetricCell(
                label = "现价（平仓价）",
                value = closePrice?.toDisplayString() ?: PriceFormat.DASH,
                modifier = Modifier.weight(1f)
            )
            MetricCell(
                label = "保证金",
                value = moneyText(position.margin),
                modifier = Modifier.weight(1f)
            )
            MetricCell(
                label = "浮动盈亏",
                value = PriceFormat.formatSignedMoneyOrDash(pnl, Currency.CNY),
                modifier = Modifier.weight(1f),
                color = pnlColor(pnl)
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            MetricCell(
                label = "强平价",
                value = stopOut?.toDisplayString() ?: PriceFormat.DASH,
                modifier = Modifier.weight(1f)
            )
            MetricCell(label = "距强平", value = distanceText, modifier = Modifier.weight(1f))
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun SideChip(side: FxSide) {
    if (side.isBuy) {
        Surface(color = AccentSoft, shape = ChipShape) {
            Text(
                "多",
                style = MaterialTheme.typography.labelMedium,
                color = Accent,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    } else {
        Surface(color = SurfaceRaised, shape = ChipShape, border = androidx.compose.foundation.BorderStroke(1.dp, Outline)) {
            Text(
                "空",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}
