package com.stocksim.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.FeeConfig
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.PriceColorMode
import com.stocksim.app.core.model.ThemeMode
import com.stocksim.app.ui.components.KeyValueRow
import com.stocksim.app.ui.components.PriceFormat
import com.stocksim.app.ui.components.ScreenTitleRow
import com.stocksim.app.ui.components.SectionCard
import com.stocksim.app.ui.components.SelectablePill
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.RedUp
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextSecondary
import com.stocksim.app.ui.theme.TextTertiary
import com.stocksim.app.ui.viewmodel.SettingsUiState
import java.math.BigDecimal
import java.math.RoundingMode

private val REFRESH_INTERVALS = listOf(3, 5, 10, 30)
private val ASHARE_LOT_SIZES = listOf(100, 200, 500)
private val HK_LOT_SIZES = listOf(100, 200, 500, 1000)
private val THEME_MODES = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK)

private val COLOR_MODES = listOf(
    PriceColorMode.RED_UP,
    PriceColorMode.GREEN_UP,
    PriceColorMode.AUTO_BY_MARKET
)

/** 设置页：数据源、刷新、交易规则、涨跌配色、费率、外汇保证金与账户数据。 */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onSetAutoRefresh: (Boolean) -> Unit,
    onSetRefreshInterval: (Int) -> Unit,
    onSetPriceColorMode: (PriceColorMode) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAshareLotSize: (Int) -> Unit,
    onSetHkLotSize: (Int) -> Unit,
    onSetPriceLimit: (Boolean) -> Unit,
    onRequestReset: () -> Unit,
    onCancelReset: () -> Unit,
    onConfirmReset: () -> Unit,
    onExport: () -> Unit,
    onAdjustCash: (Currency, Money) -> Unit,
    modifier: Modifier = Modifier,
    pagePadding: Dp = 20.dp
) {
    val settings = state.settings
    val fees = settings.fees

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)
    ) {
        item(key = "settings-title") {
            ScreenTitleRow(title = "设置", modifier = Modifier.padding(horizontal = pagePadding)) {
                Spacer(Modifier.height(0.dp))
            }
        }
        item(key = "cash") {
            SectionCard(
                title = "现金管理（模拟入金 / 出金）",
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
            ) {
                CashRow(
                    label = "人民币",
                    currency = Currency.CNY,
                    balance = state.account.cashCny,
                    onAdjustCash = onAdjustCash
                )
                HorizontalDivider(color = Outline)
                CashRow(
                    label = "美元",
                    currency = Currency.USD,
                    balance = state.account.cashUsd,
                    onAdjustCash = onAdjustCash
                )
                HorizontalDivider(color = Outline)
                CashRow(
                    label = "澳元",
                    currency = Currency.AUD,
                    balance = state.account.cashAud,
                    onAdjustCash = onAdjustCash
                )
                HorizontalDivider(color = Outline)
                CashRow(
                    label = "日元",
                    currency = Currency.JPY,
                    balance = state.account.cashJpy,
                    onAdjustCash = onAdjustCash
                )
                HorizontalDivider(color = Outline)
                CashRow(
                    label = "英镑",
                    currency = Currency.GBP,
                    balance = state.account.cashGbp,
                    onAdjustCash = onAdjustCash
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "调整只改变现金余额并写入资金流水，不改持仓成本；用于模拟入金/出金。",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary
                )
            }
        }
        item(key = "appearance") {
            SectionCard(
                title = "外观",
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
            ) {
                Text("深色模式", style = MaterialTheme.typography.labelMedium, color = TextTertiary)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    THEME_MODES.forEach { mode ->
                        SelectablePill(
                            label = when (mode) {
                                ThemeMode.SYSTEM -> "跟随系统"
                                ThemeMode.LIGHT -> "浅色"
                                ThemeMode.DARK -> "深色"
                            },
                            selected = settings.themeMode == mode,
                            onClick = { onSetThemeMode(mode) }
                        )
                    }
                }
            }
        }
        item(key = "source") {
            SectionCard(
                title = "数据源与刷新",
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
            ) {
                KeyValueRow(label = "数据源", value = providerLabel(state.providerId))
                Spacer(Modifier.height(8.dp))
                SettingSwitchRow(
                    title = "自动刷新",
                    description = "打开后按设定间隔自动更新行情",
                    checked = settings.autoRefreshEnabled,
                    onCheckedChange = onSetAutoRefresh
                )
                Spacer(Modifier.height(8.dp))
                Text("刷新频率", style = MaterialTheme.typography.labelMedium, color = TextTertiary)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    REFRESH_INTERVALS.forEach { seconds ->
                        SelectablePill(
                            label = "${seconds} 秒",
                            selected = settings.refreshIntervalSeconds == seconds,
                            onClick = { onSetRefreshInterval(seconds) }
                        )
                    }
                }
            }
        }
        item(key = "rules") {
            SectionCard(
                title = "市场与交易规则",
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
            ) {
                SettingSwitchRow(
                    title = "A股涨跌幅限制",
                    description = "开启后，超出 ±10% 的委托会被拒绝",
                    checked = settings.asharePriceLimitEnabled,
                    onCheckedChange = onSetPriceLimit
                )
                Spacer(Modifier.height(8.dp))
                Text("A股每手股数", style = MaterialTheme.typography.labelMedium, color = TextTertiary)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ASHARE_LOT_SIZES.forEach { size ->
                        SelectablePill(
                            label = "$size 股",
                            selected = settings.ashareLotSize == size,
                            onClick = { onSetAshareLotSize(size) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("港股默认每手股数", style = MaterialTheme.typography.labelMedium, color = TextTertiary)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HK_LOT_SIZES.forEach { size ->
                        SelectablePill(
                            label = "$size 股",
                            selected = settings.hkDefaultLotSize == size,
                            onClick = { onSetHkLotSize(size) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "港股目前仅提供行情查看，不支持模拟下单。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary
                )
            }
        }
        item(key = "colors") {
            SectionCard(
                title = "涨跌配色",
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    COLOR_MODES.forEach { mode ->
                        SelectablePill(
                            label = colorModeLabel(mode),
                            selected = settings.priceColorMode == mode,
                            onClick = { onSetPriceColorMode(mode) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "跟随市场：A股红涨绿跌，美股绿涨红跌。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary
                )
            }
        }
        item(key = "fees") {
            SectionCard(
                title = "费率",
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
            ) {
                FeeRows(fees = fees)
                Spacer(Modifier.height(4.dp))
                Text(
                    "费率仅用于模拟撮合计算，可在此查看，暂不支持修改。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary
                )
            }
        }
        item(key = "fx-margin") {
            SectionCard(
                title = "外汇保证金",
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
            ) {
                KeyValueRow(label = "账户币种", value = "人民币（CNY）")
                KeyValueRow(label = "默认杠杆", value = "30 倍")
                KeyValueRow(label = "追保阈值", value = "100%")
                KeyValueRow(label = "强平阈值", value = "50%")
                KeyValueRow(
                    label = "每手佣金",
                    value = PriceFormat.formatMoneyOrDash(fees.fxCommissionPerLot, Currency.CNY)
                )
                KeyValueRow(label = "报价源", value = "Yahoo Finance（chart v8），失败时 ECB 兜底")
                Spacer(Modifier.height(8.dp))
                Text(
                    "点差由 FxInstruments 固定：EURUSD 1 点、GBPUSD/AUDUSD 2 点、USDJPY 1 点、USDCHF 2 点、USDHKD/USDCNY 3 点。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary
                )
            }
        }
        item(key = "account") {
            SectionCard(
                title = "账户数据",
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
            ) {
                OutlinedButton(
                    onClick = onExport,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = MaterialTheme.shapes.small
                ) {
                    Text("导出成交记录 CSV")
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = Outline)
                Spacer(Modifier.height(12.dp))
                TextButton(
                    onClick = onRequestReset,
                    enabled = !state.resetting,
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text(
                        if (state.resetting) "正在重置" else "重置模拟账户",
                        color = RedUp,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                Text(
                    "重置后持仓、委托、成交记录会被清空，资金恢复为初始值。",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary
                )
            }
        }
        item(key = "about") {
            SectionCard(
                title = "关于",
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 6.dp)
            ) {
                KeyValueRow(label = "应用", value = "模拟股票")
                KeyValueRow(label = "行情用途", value = "仅供参考，不构成投资建议")
                KeyValueRow(label = "交易性质", value = "纯本地模拟，不涉及真实资金")
            }
        }
        item(key = "settings-footer") {
            Text(
                "所有数据保存在本机，卸载应用即会清除。",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary,
                modifier = Modifier.padding(horizontal = pagePadding, vertical = 12.dp)
            )
        }
    }

    if (state.confirmReset) {
        AlertDialog(
            onDismissRequest = onCancelReset,
            title = { Text("重置模拟账户？") },
            text = {
                Text("将清空全部持仓、委托与成交记录，资金恢复为初始值。该操作不可撤销。")
            },
            confirmButton = {
                TextButton(onClick = onConfirmReset) {
                    Text("确认重置", color = RedUp)
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelReset) {
                    Text("取消", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
            Text(description, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun FeeRows(fees: FeeConfig) {
    KeyValueRow(label = "A股佣金", value = ratePercent(fees.ashareCommissionRate))
    KeyValueRow(
        label = "A股最低佣金",
        value = PriceFormat.formatMoneyOrDash(fees.ashareMinCommission, null)
    )
    KeyValueRow(label = "A股印花税（卖出）", value = ratePercent(fees.stampDutyRate))
    KeyValueRow(label = "A股过户费", value = ratePercent(fees.transferFeeRate))
    KeyValueRow(label = "美股佣金", value = ratePercent(fees.usCommissionRate))
    KeyValueRow(
        label = "美股最低佣金",
        value = PriceFormat.formatMoneyOrDash(fees.usMinCommission, null)
    )
    KeyValueRow(label = "港股佣金", value = ratePercent(fees.hkCommissionRate))
    KeyValueRow(
        label = "港股最低佣金",
        value = PriceFormat.formatMoneyOrDash(fees.hkMinCommission, null)
    )
    KeyValueRow(label = "港股印花税", value = ratePercent(fees.hkStampDutyRate))
}

private fun ratePercent(rate: BigDecimal): String {
    if (rate.signum() <= 0) return "0%"
    return rate.multiply(BigDecimal(100))
        .setScale(3, RoundingMode.HALF_UP)
        .stripTrailingZeros()
        .toPlainString() + "%"
}

private fun colorModeLabel(mode: PriceColorMode): String = when (mode) {
    PriceColorMode.RED_UP -> "红涨绿跌"
    PriceColorMode.GREEN_UP -> "绿涨红跌"
    PriceColorMode.AUTO_BY_MARKET -> "跟随市场"
}

private fun providerLabel(providerId: String): String = when (providerId.lowercase()) {
    "sina" -> "新浪财经"
    "tencent" -> "腾讯财经"
    "eastmoney" -> "东方财富"
    "mock", "simulated", "local" -> "本地模拟数据"
    else -> if (providerId.isBlank()) "未知" else providerId
}

private data class CashAdjustAction(val currency: Currency, val label: String)

@Composable
private fun CashRow(
    label: String,
    currency: Currency,
    balance: Money,
    onAdjustCash: (Currency, Money) -> Unit
) {
    var action by remember { mutableStateOf<CashAdjustAction?>(null) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(
                PriceFormat.formatMoneyOrDash(balance, currency),
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = TextSecondary
            )
        }
        OutlinedButton(onClick = { action = CashAdjustAction(currency, label) }) {
            Text("调整")
        }
    }
    action?.let { current ->
        CashAdjustDialog(
            action = current,
            onDismiss = { action = null },
            onConfirm = { delta -> action = null; onAdjustCash(current.currency, delta) }
        )
    }
}

@Composable
private fun CashAdjustDialog(
    action: CashAdjustAction,
    onDismiss: () -> Unit,
    onConfirm: (Money) -> Unit
) {
    var deposit by remember { mutableStateOf(true) }
    var amount by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("调整${action.label}现金") },
        text = {
            Column {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SelectablePill(label = "入金", selected = deposit, onClick = { deposit = true })
                    SelectablePill(label = "出金", selected = !deposit, onClick = { deposit = false })
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("金额（${action.currency.code}）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val parsed = runCatching {
                    Money.fromDecimal(amount.trim(), action.currency)
                }.getOrNull()
                if (parsed != null && parsed > Money.ZERO) {
                    onConfirm(if (deposit) parsed else parsed.unaryMinus())
                } else {
                    onDismiss()
                }
            }) { Text("确认") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
