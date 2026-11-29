package com.stocksim.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.stocksim.app.core.model.ConditionalOrder
import com.stocksim.app.core.model.ConditionalOrderStatus
import com.stocksim.app.core.model.ConditionalOrderType
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.ui.theme.RedUp
import com.stocksim.app.ui.theme.SurfaceRaised
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextSecondary
import com.stocksim.app.ui.theme.TextTertiary
import java.math.BigDecimal

/**
 * 价格线设置弹层：买入线 / 止损线 / 止盈线 + 触发数量。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PriceLinesSheet(
    symbol: Symbol,
    current: List<ConditionalOrder>,
    onSave: (buyEntry: String?, stopLoss: String?, takeProfit: String?, quantity: Long) -> Unit,
    onDismiss: () -> Unit
) {
    val active = current.filter { order -> order.status == ConditionalOrderStatus.ACTIVE }
    val initialBuy = active.firstOrNull { order -> order.type == ConditionalOrderType.BUY_ENTRY }
        ?.triggerPrice?.stripTrailingZeros()?.toPlainString().orEmpty()
    val initialStop = active.firstOrNull { order -> order.type == ConditionalOrderType.STOP_LOSS }
        ?.triggerPrice?.stripTrailingZeros()?.toPlainString().orEmpty()
    val initialTake = active.firstOrNull { order -> order.type == ConditionalOrderType.TAKE_PROFIT }
        ?.triggerPrice?.stripTrailingZeros()?.toPlainString().orEmpty()
    val initialQuantity = active.firstOrNull { order -> order.quantity > 0 }
        ?.quantity?.toString().orEmpty()

    var buyEntry by remember { mutableStateOf(initialBuy) }
    var stopLoss by remember { mutableStateOf(initialStop) }
    var takeProfit by remember { mutableStateOf(initialTake) }
    var quantityText by remember { mutableStateOf(initialQuantity) }

    val buyError = priceError(buyEntry)
    val stopError = priceError(stopLoss)
    val takeError = priceError(takeProfit)
    val quantityError = quantityError(quantityText)
    val allEmpty = buyEntry.isBlank() && stopLoss.isBlank() && takeProfit.isBlank()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceRaised
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
        ) {
            Text(
                text = "价格提醒线",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${symbol.market.displayName} · ${symbol.code}",
                style = MaterialTheme.typography.labelMedium,
                color = TextTertiary
            )
            Spacer(Modifier.height(12.dp))
            PriceLineField(
                label = "买入线（价格下穿时买入）",
                value = buyEntry,
                error = buyError,
                onValueChange = { buyEntry = it }
            )
            PriceLineField(
                label = "止损线（价格下穿时卖出）",
                value = stopLoss,
                error = stopError,
                onValueChange = { stopLoss = it }
            )
            PriceLineField(
                label = "止盈线（价格上穿时卖出）",
                value = takeProfit,
                error = takeError,
                onValueChange = { takeProfit = it }
            )
            OutlinedTextField(
                value = quantityText,
                onValueChange = { input ->
                    quantityText = input.filter { ch -> ch.isDigit() }
                },
                label = { Text("触发数量（股，留空仅提醒）") },
                singleLine = true,
                isError = quantityError != null,
                supportingText = quantityError?.let { message -> { Text(message, color = RedUp) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            if (allEmpty) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "请至少设置一条价格线",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("取消", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
                }
                Button(
                    onClick = {
                        val quantity = quantityText.toLongOrNull() ?: 0L
                        onSave(
                            buyEntry.trim().takeIf { it.isNotEmpty() },
                            stopLoss.trim().takeIf { it.isNotEmpty() },
                            takeProfit.trim().takeIf { it.isNotEmpty() },
                            quantity
                        )
                    },
                    enabled = !allEmpty && buyError == null && stopError == null &&
                        takeError == null && quantityError == null,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = MaterialTheme.shapes.small
                ) {
                    Text("保存", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun PriceLineField(
    label: String,
    value: String,
    error: String?,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { message -> { Text(message, color = RedUp) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth()
    )
}

private fun priceError(text: String): String? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    val value = runCatching { BigDecimal(trimmed) }.getOrNull() ?: return "价格格式不正确"
    return if (value.signum() > 0) null else "价格需大于 0"
}

private fun quantityError(text: String): String? {
    if (text.isBlank()) return null
    val quantity = text.toLongOrNull()
    return when {
        quantity == null -> "数量格式不正确"
        quantity <= 0L -> "触发数量需大于 0"
        else -> null
    }
}
