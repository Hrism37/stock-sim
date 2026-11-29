package com.stocksim.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stocksim.app.core.engine.FxMarginEngine
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FxInstrument
import com.stocksim.app.core.model.FxInstruments
import com.stocksim.app.core.model.FxPosition
import com.stocksim.app.core.model.FxPrice
import com.stocksim.app.core.model.FxRates
import com.stocksim.app.core.model.FxSide
import com.stocksim.app.core.model.Market
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.ui.charts.KLineChart
import com.stocksim.app.ui.components.EmptyState
import com.stocksim.app.ui.components.ErrorState
import com.stocksim.app.ui.components.InfoGrid
import com.stocksim.app.ui.components.KeyValueRow
import com.stocksim.app.ui.components.LoadingState
import com.stocksim.app.ui.components.PriceChangeChip
import com.stocksim.app.ui.components.PriceFormat
import com.stocksim.app.ui.components.SelectablePill
import com.stocksim.app.ui.components.SectionCard
import com.stocksim.app.ui.components.SourceFooter
import com.stocksim.app.ui.components.pricePaletteForMarket
import com.stocksim.app.ui.theme.Accent
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.SurfaceRaised
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextSecondary
import com.stocksim.app.ui.theme.TextTertiary
import com.stocksim.app.ui.viewmodel.FxDetailUiState
import com.stocksim.app.ui.viewmodel.FxPeriod
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.coroutines.delay

private fun tnum(style: androidx.compose.ui.text.TextStyle) =
    style.copy(fontFeatureSettings = "tnum")

private fun fxPriceText(value: Double?, scale: Int): String {
    if (value == null || value <= 0.0) return PriceFormat.DASH
    return FxPrice.fromBigDecimal(BigDecimal.valueOf(value), scale).toDisplayString()
}

private fun lotsToMicroLots(lotsText: String): Long? {
    val value = lotsText.trim().toBigDecimalOrNull() ?: return null
    if (value.signum() <= 0) return null
    val scaled = value.multiply(BigDecimal.valueOf(FxMarginEngine.MICRO_LOTS_PER_LOT))
    if (scaled.stripTrailingZeros().scale() > 0) return null
    val microLots = scaled.toLong()
    if (microLots < FxMarginEngine.MIN_MICRO_LOTS) return null
    if (microLots % FxMarginEngine.STEP_MICRO_LOTS != 0L) return null
    return microLots
}

private fun stepLots(current: String, delta: BigDecimal): String {
    val base = current.trim().toBigDecimalOrNull() ?: BigDecimal("0.10")
    val next = base.add(delta).max(BigDecimal("0.01"))
    return next.setScale(2, RoundingMode.HALF_UP).toPlainString()
}

/**
 * 外汇详情页：报价、K 线、指标栅格、开仓面板、本币对持仓。
 *
 * 手数用文本 + BigDecimal 换算 microLots；缺少行情或汇率时下单按钮禁用并提示，不猜 1:1。
 */
@Composable
fun FxDetailScreen(
    state: FxDetailUiState,
    onBack: () -> Unit,
    onPeriodChange: (FxPeriod) -> Unit,
    onLeverageChange: (Int) -> Unit,
    onOpen: (FxSide, String) -> Unit,
    onClose: (Long) -> Unit,
    modifier: Modifier = Modifier,
    inlineOrderPanel: Boolean = false,
    orderPanelWidth: Dp = 360.dp,
    pagePadding: Dp = 20.dp,
    fxRates: FxRates? = null,
    onRefresh: () -> Unit = {}
) {
    val instrument = state.pair?.let { pair -> FxInstruments.fromPairOrNull(pair) }
    var lotsText by rememberSaveable(state.pair) { mutableStateOf("0.10") }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回", tint = TextPrimary)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = instrument?.displayName ?: "外汇详情",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary
                )
                if (instrument != null) {
                    Text(
                        text = instrument.pair,
                        style = tnum(MaterialTheme.typography.labelMedium),
                        color = TextTertiary
                    )
                }
            }
            if (state.loading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Accent, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Outlined.Refresh, contentDescription = "刷新", tint = TextPrimary)
            }
        }

        if (instrument == null) {
            EmptyState(
                modifier = Modifier.fillMaxWidth(),
                title = "选择货币对",
                message = "从行情列表选择要查看的货币对",
                icon = Icons.Outlined.Public
            )
            return@Column
        }

        val palette = pricePaletteForMarket(Market.FX)
        val quote = state.quote
        val mid = quote?.takeIf { it.latestPrice > 0.0 }?.let { valid ->
            FxPrice.fromBigDecimal(BigDecimal.valueOf(valid.latestPrice), instrument.priceScale)
        }
        val bid = mid?.let { FxMarginEngine.bidPrice(it, instrument) }
        val ask = mid?.let { FxMarginEngine.askPrice(it, instrument) }
        val pairPositions = state.positions.filter { position -> position.instrument.pair == instrument.pair }

        Row(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item(key = "fx-detail-quote") {
                    Column(Modifier.padding(horizontal = pagePadding, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = fxPriceText(quote?.latestPrice, instrument.priceScale),
                                style = tnum(MaterialTheme.typography.headlineMedium).copy(fontSize = 32.sp),
                                color = TextPrimary,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            PriceChangeChip(changePercent = quote?.changePercent, market = Market.FX)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row {
                            Text(
                                text = "买价 ${ask?.toDisplayString() ?: PriceFormat.DASH}",
                                style = tnum(MaterialTheme.typography.bodySmall),
                                color = TextSecondary
                            )
                            Spacer(Modifier.width(16.dp))
                            Text(
                                text = "卖价 ${bid?.toDisplayString() ?: PriceFormat.DASH}",
                                style = tnum(MaterialTheme.typography.bodySmall),
                                color = TextSecondary
                            )
                        }
                        if (state.quoteResult is ProviderResult.Failure) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "行情获取失败（重试）",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextTertiary
                            )
                        }
                    }
                }
                item(key = "fx-detail-period") {
                    Row(
                        modifier = Modifier.padding(horizontal = pagePadding, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FxPeriod.entries.forEach { period ->
                            SelectablePill(
                                label = period.label,
                                selected = state.period == period,
                                onClick = { onPeriodChange(period) }
                            )
                        }
                    }
                }
                item(key = "fx-detail-chart") {
                    val candleFailure = state.candleResult as? ProviderResult.Failure
                    when {
                        state.candles.isNotEmpty() -> KLineChart(
                            candles = state.candles,
                            upColor = palette.up,
                            downColor = palette.down,
                            modifier = Modifier.fillMaxWidth().height(240.dp).padding(horizontal = pagePadding),
                            period = state.period.period,
                            maPeriods = setOf(5, 10, 20),
                            maColors = listOf(MA_5_COLOR, MA_10_COLOR, MA_20_COLOR)
                        )
                        candleFailure != null -> ErrorState(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = pagePadding),
                            message = "K 线获取失败（重试）",
                            detail = candleFailure.reason,
                            onRetry = onRefresh
                        )
                        state.loading -> LoadingState(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = pagePadding)
                        )
                        else -> EmptyState(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = pagePadding),
                            title = "暂无数据",
                            message = "该周期暂无 K 线数据"
                        )
                    }
                }
                item(key = "fx-detail-mas") {
                    Row(
                        modifier = Modifier.padding(horizontal = pagePadding, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MaLegend("MA5", MA_5_COLOR)
                        MaLegend("MA10", MA_10_COLOR)
                        MaLegend("MA20", MA_20_COLOR)
                    }
                }
                item(key = "fx-detail-metrics") {
                    SectionCard(
                        modifier = Modifier.padding(horizontal = pagePadding, vertical = 8.dp),
                        title = "指标"
                    ) {
                        InfoGrid(
                            items = listOf(
                                "今开" to fxPriceText(quote?.open, instrument.priceScale),
                                "最高" to fxPriceText(quote?.high, instrument.priceScale),
                                "最低" to fxPriceText(quote?.low, instrument.priceScale),
                                "昨收" to fxPriceText(quote?.prevClose, instrument.priceScale),
                                "点差" to "${instrument.spreadPips} 点",
                                "52 周高低" to PriceFormat.DASH
                            ),
                            columns = 3
                        )
                    }
                }
                if (!inlineOrderPanel) {
                    item(key = "fx-detail-order-panel") {
                        FxOrderPanel(
                            instrument = instrument,
                            state = state,
                            fxRates = fxRates,
                            mid = mid,
                            bid = bid,
                            ask = ask,
                            lotsText = lotsText,
                            onLotsChange = { lotsText = it },
                            onLeverageChange = onLeverageChange,
                            onOpen = { side -> onOpen(side, lotsText) },
                            modifier = Modifier.padding(horizontal = pagePadding, vertical = 8.dp)
                        )
                    }
                }
                if (pairPositions.isNotEmpty()) {
                    item(key = "fx-detail-positions-header") {
                        Text(
                            text = "本币对持仓",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            modifier = Modifier.padding(start = pagePadding, end = pagePadding, top = 8.dp, bottom = 4.dp)
                        )
                    }
                    items(pairPositions, key = { position -> "fx-detail-position-${position.id}" }) { position ->
                        FxPositionRow(
                            position = position,
                            onClose = { onClose(position.id) },
                            modifier = Modifier.padding(horizontal = pagePadding, vertical = 4.dp)
                        )
                    }
                }
                item(key = "fx-detail-footer") {
                    SourceFooter(
                        result = state.quoteResult,
                        modifier = Modifier.padding(horizontal = pagePadding)
                    )
                }
            }
            if (inlineOrderPanel) {
                VerticalDivider(color = Outline)
                Column(
                    modifier = Modifier.width(orderPanelWidth).fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    FxOrderPanel(
                        instrument = instrument,
                        state = state,
                        fxRates = fxRates,
                        mid = mid,
                        bid = bid,
                        ask = ask,
                        lotsText = lotsText,
                        onLotsChange = { lotsText = it },
                        onLeverageChange = onLeverageChange,
                        onOpen = { side -> onOpen(side, lotsText) }
                    )
                    Spacer(Modifier.height(8.dp))
                    if (pairPositions.isNotEmpty()) {
                        SectionCard(title = "本币对持仓") {
                            pairPositions.forEachIndexed { index, position ->
                                if (index > 0) HorizontalDivider(color = Outline, modifier = Modifier.padding(vertical = 8.dp))
                                FxPositionRow(position = position, onClose = { onClose(position.id) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MaLegend(label: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun FxPositionRow(
    position: FxPosition,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "${if (position.side.isBuy) "多" else "空"} · ${position.lotsText} 手",
                style = tnum(MaterialTheme.typography.bodyMedium),
                color = TextPrimary
            )
            Text(
                text = "开仓 ${position.openPrice.toDisplayString()} · 保证金 ${PriceFormat.formatMoneyOrDash(position.margin, Currency.CNY)}",
                style = tnum(MaterialTheme.typography.labelSmall),
                color = TextTertiary
            )
        }
        TextButton(onClick = onClose) {
            Text("平仓", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
        }
    }
}

@Composable
private fun FxOrderPanel(
    instrument: FxInstrument,
    state: FxDetailUiState,
    fxRates: FxRates?,
    mid: FxPrice?,
    bid: FxPrice?,
    ask: FxPrice?,
    lotsText: String,
    onLotsChange: (String) -> Unit,
    onLeverageChange: (Int) -> Unit,
    onOpen: (FxSide) -> Unit,
    modifier: Modifier = Modifier
) {
    val microLots = lotsToMicroLots(lotsText)
    val quoteToAccount = fxRates?.rateFor(instrument.quote)
    val hasRate = instrument.quote == Currency.CNY || quoteToAccount != null
    val canTrade = mid != null && microLots != null && hasRate
    val margin = if (mid != null && microLots != null) {
        FxMarginEngine.requiredMargin(microLots, mid, state.leverage, quoteToAccount)
    } else {
        null
    }
    val spreadCost = if (mid != null && microLots != null) {
        FxMarginEngine.spreadCost(instrument, microLots, quoteToAccount)
    } else {
        null
    }
    val pipValue = if (microLots != null) {
        FxMarginEngine.pipValue(instrument, microLots, quoteToAccount)
    } else {
        null
    }

    SectionCard(modifier = modifier, title = "开仓") {
        Text(
            text = "手数（1 手 = 100,000 合约单位，最小 0.01 手）",
            style = MaterialTheme.typography.labelSmall,
            color = TextTertiary
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton(
                label = "−",
                enabled = true,
                onStep = { onLotsChange(stepLots(lotsText, BigDecimal("-0.01"))) }
            )
            Text(
                text = "$lotsText 手",
                style = tnum(MaterialTheme.typography.titleLarge),
                color = TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
            StepButton(
                label = "+",
                enabled = true,
                onStep = { onLotsChange(stepLots(lotsText, BigDecimal("0.01"))) }
            )
        }
        Spacer(Modifier.height(12.dp))
        Text("杠杆", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FxMarginEngine.LEVERAGES.forEach { leverage ->
                SelectablePill(
                    label = "${leverage}×",
                    selected = state.leverage == leverage,
                    onClick = { onLeverageChange(leverage) }
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = Outline)
        Spacer(Modifier.height(10.dp))
        KeyValueRow("预估保证金", PriceFormat.formatMoneyOrDash(margin, Currency.CNY))
        KeyValueRow("点差成本", PriceFormat.formatMoneyOrDash(spreadCost, Currency.CNY))
        KeyValueRow("每点价值", PriceFormat.formatMoneyOrDash(pipValue, Currency.CNY))
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = { onOpen(FxSide.SELL) },
                enabled = canTrade,
                modifier = Modifier.weight(1f).height(56.dp),
                shape = MaterialTheme.shapes.small
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("卖出", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    Text(
                        text = bid?.toDisplayString() ?: PriceFormat.DASH,
                        style = tnum(MaterialTheme.typography.labelSmall),
                        color = TextSecondary
                    )
                }
            }
            Button(
                onClick = { onOpen(FxSide.BUY) },
                enabled = canTrade,
                modifier = Modifier.weight(1f).height(56.dp),
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(containerColor = Accent)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("买入", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = ask?.toDisplayString() ?: PriceFormat.DASH,
                        style = tnum(MaterialTheme.typography.labelSmall)
                    )
                }
            }
        }
        if (!hasRate) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "缺少 ${instrument.quote.code}→CNY 汇率，暂时无法开仓",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary
            )
        } else if (mid == null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "暂无行情，暂时无法开仓",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary
            )
        } else if (microLots == null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "手数格式不正确，需为 0.01 手的整数倍",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary
            )
        }
    }
}

@Composable
private fun StepButton(
    label: String,
    enabled: Boolean,
    onStep: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    LaunchedEffect(pressed) {
        if (pressed) {
            var wait = 300L
            while (true) {
                delay(wait)
                onStep()
                wait = 60L
            }
        }
    }
    Surface(
        onClick = { onStep() },
        enabled = enabled,
        modifier = modifier.size(48.dp),
        shape = MaterialTheme.shapes.small,
        color = SurfaceRaised,
        border = BorderStroke(1.dp, Outline),
        interactionSource = interaction
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleLarge,
                color = if (enabled) TextPrimary else TextTertiary
            )
        }
    }
}

private val MA_5_COLOR = androidx.compose.ui.graphics.Color(0xFF5E5CE6)
private val MA_10_COLOR = androidx.compose.ui.graphics.Color(0xFFFF9F0A)
private val MA_20_COLOR = androidx.compose.ui.graphics.Color(0xFF30B0C7)
