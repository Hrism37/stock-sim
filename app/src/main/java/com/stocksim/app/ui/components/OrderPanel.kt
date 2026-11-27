package com.stocksim.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.MoneyFormat
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.OrderType
import com.stocksim.app.core.model.PlaceOrderRequest
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.ui.theme.Accent
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.SurfaceRaised
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextSecondary
import com.stocksim.app.ui.theme.TextTertiary

private val PRICE_PATTERN = Regex("^\\d+(\\.\\d{1,3})?$")

/**
 * 模拟下单面板：市价 / 限价，数量步进按 lotSize 校验。
 * 港股只展示行情，这里直接给不可交易提示，不出现任何买入/卖出入口。
 */
@Composable
fun OrderPanel(
    symbol: Symbol,
    quote: Quote?,
    lotSize: Int,
    submitting: Boolean,
    onSubmit: (PlaceOrderRequest) -> Unit,
    modifier: Modifier = Modifier,
    initialSide: OrderSide = OrderSide.BUY,
    availableCash: Money? = null,
    availableQuantity: Int = 0
) {
    if (symbol.market == Market.HK) {
        Column(modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp)) {
            Text("港股暂不支持模拟交易", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(8.dp))
            Text(
                "港股目前仅提供行情查看，模拟下单只支持 A股 与 美股。",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary
            )
        }
        return
    }

    var sideName by rememberSaveable(symbol.key, initialSide.name) { mutableStateOf(initialSide.name) }
    var typeName by rememberSaveable(symbol.key) { mutableStateOf(OrderType.LIMIT.name) }
    var quantityText by rememberSaveable(symbol.key) { mutableStateOf(lotSize.toString()) }
    var priceText by rememberSaveable(symbol.key) { mutableStateOf("") }

    val side = OrderSide.valueOf(sideName)
    val orderType = OrderType.valueOf(typeName)
    val palette = pricePaletteForMarket(symbol.market)
    val currency = symbol.market.currency

    val quantity = quantityText.toIntOrNull()
    val quantityValid = quantity != null && quantity > 0 && quantity % lotSize == 0
    val priceValid = orderType == OrderType.MARKET || PRICE_PATTERN.matches(priceText.trim())
    val currentPrice = quote?.latestPrice ?: 0.0
    val effectivePrice = if (orderType == OrderType.MARKET) {
        currentPrice
    } else {
        priceText.trim().toDoubleOrNull() ?: 0.0
    }
    val estimated: Money? = if (quantityValid && quantity != null && effectivePrice > 0.0) {
        Money.fromDouble(effectivePrice).times(quantity)
    } else {
        null
    }
    val canSubmit = quote != null && quantityValid && priceValid && !submitting

    val errorText = when {
        quantity == null -> null
        quantity <= 0 -> "请输入有效数量"
        quantity % lotSize != 0 -> "数量需为 $lotSize 股的整数倍"
        orderType == OrderType.LIMIT && priceText.isNotBlank() && !priceValid -> "请输入有效价格"
        else -> null
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text("模拟下单", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            SideButton(
                label = "买入",
                selected = side == OrderSide.BUY,
                color = palette.up,
                modifier = Modifier.weight(1f)
            ) { sideName = OrderSide.BUY.name }
            SideButton(
                label = "卖出",
                selected = side == OrderSide.SELL,
                color = palette.down,
                modifier = Modifier.weight(1f)
            ) { sideName = OrderSide.SELL.name }
        }
        Spacer(Modifier.height(12.dp))
        KeyValueRow(
            label = "现价",
            value = PriceFormat.formatPriceOrDash(quote?.latestPrice),
            valueColor = priceColorFor(quote?.changePercent, symbol.market)
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectablePill(
                label = OrderType.MARKET.label,
                selected = orderType == OrderType.MARKET,
                onClick = { typeName = OrderType.MARKET.name }
            )
            SelectablePill(
                label = OrderType.LIMIT.label,
                selected = orderType == OrderType.LIMIT,
                onClick = { typeName = OrderType.LIMIT.name }
            )
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = quantityText,
            onValueChange = { input -> quantityText = input.filter { it.isDigit() }.take(8) },
            label = { Text("数量") },
            suffix = { Text("股") },
            singleLine = true,
            isError = errorText != null,
            supportingText = errorText?.let { message -> { Text(message) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = MaterialTheme.shapes.extraSmall,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Accent,
                unfocusedBorderColor = Outline
            ),
            modifier = Modifier.fillMaxWidth()
        )
        if (orderType == OrderType.LIMIT) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = priceText,
                onValueChange = { input ->
                    priceText = input.filter { ch -> ch.isDigit() || ch == '.' }.take(12)
                },
                label = { Text("限价") },
                suffix = { Text(currency.code) },
                singleLine = true,
                placeholder = { Text(PriceFormat.formatPriceOrDash(quote?.latestPrice)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = MaterialTheme.shapes.extraSmall,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = Outline
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(10.dp))
        KeyValueRow(
            label = "可用资金",
            value = PriceFormat.formatMoneyOrDash(availableCash, currency)
        )
        KeyValueRow(label = "可卖数量", value = "$availableQuantity 股")
        KeyValueRow(
            label = "预估金额",
            value = PriceFormat.formatMoneyOrDash(estimated, currency)
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                if (canSubmit && quantity != null) {
                    onSubmit(
                        PlaceOrderRequest(
                            symbol = symbol,
                            side = side,
                            quantity = quantity,
                            orderType = orderType,
                            limitPrice = if (orderType == OrderType.LIMIT) {
                                Money.fromDecimal(priceText.trim(), currency)
                            } else {
                                null
                            }
                        )
                    )
                }
            },
            enabled = canSubmit,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.small,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (side == OrderSide.BUY) palette.up else palette.down,
                contentColor = Color.White
            )
        ) {
            Text(if (submitting) "提交中" else "提交${side.label}委托")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "模拟交易，不涉及真实资金；成交价与费用按本地撮合规则计算。",
            style = MaterialTheme.typography.bodySmall,
            color = TextTertiary
        )
    }
}

@Composable
private fun SideButton(
    label: String,
    selected: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.heightIn(min = 48.dp),
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        color = if (selected) color else SurfaceRaised,
        border = BorderStroke(1.dp, if (selected) color else Outline)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                style = MaterialTheme.typography.titleMedium,
                color = if (selected) Color.White else TextSecondary
            )
        }
    }
}
