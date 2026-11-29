package com.stocksim.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.stocksim.app.core.model.FxInstruments
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.ui.components.EmptyState
import com.stocksim.app.ui.components.ErrorState
import com.stocksim.app.ui.components.LoadingState
import com.stocksim.app.ui.components.SectionCard
import com.stocksim.app.ui.theme.Accent
import com.stocksim.app.ui.theme.AccentSoft
import com.stocksim.app.ui.theme.ChipShape
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextSecondary
import com.stocksim.app.ui.theme.TextTertiary
import com.stocksim.app.ui.viewmodel.SearchUiState

/**
 * 搜索页：输入代码/名称防抖搜索，结果可一键加入自选。
 * 关键词为空时展示固定的「外汇保证金」分组（7 个货币对，直接进外汇详情）。
 */
@Composable
fun SearchScreen(
    state: SearchUiState,
    watchlistKeys: Set<String>,
    onKeywordChange: (String) -> Unit,
    onAdd: (Symbol) -> Unit,
    onBack: () -> Unit,
    onOpenFxPair: (String) -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        SearchBar(
            keyword = state.keyword,
            onKeywordChange = onKeywordChange,
            onBack = onBack
        )
        HorizontalDivider(color = Outline)
        when {
            state.keyword.isBlank() -> SearchIdleContent(onOpenFxPair = onOpenFxPair)
            state.searching && state.result == null -> LoadingState(
                modifier = Modifier.fillMaxSize(),
                message = "正在搜索"
            )
            state.result == null -> LoadingState(
                modifier = Modifier.fillMaxSize(),
                message = "正在搜索"
            )
            else -> when (val result = state.result) {
                is ProviderResult.Failure -> ErrorState(
                    modifier = Modifier.fillMaxSize(),
                    message = "搜索失败（重试）",
                    detail = result.reason,
                    onRetry = { onKeywordChange(state.keyword) }
                )
                is ProviderResult.Empty -> EmptyState(
                    modifier = Modifier.fillMaxSize(),
                    title = "暂无数据",
                    message = "没有找到与“${state.keyword}”匹配的股票，换个代码或名称试试"
                )
                is ProviderResult.Stale -> SearchResultList(
                    symbols = result.data,
                    watchlistKeys = watchlistKeys,
                    keyword = state.keyword,
                    onAdd = onAdd
                )
                is ProviderResult.Success -> SearchResultList(
                    symbols = result.data,
                    watchlistKeys = watchlistKeys,
                    keyword = state.keyword,
                    onAdd = onAdd
                )
                null -> LoadingState(
                    modifier = Modifier.fillMaxSize(),
                    message = "正在搜索"
                )
            }
        }
    }
}

/** 空关键词页：搜索提示 + 外汇保证金固定分组。 */
@Composable
private fun SearchIdleContent(onOpenFxPair: (String) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item(key = "search-hint") {
            EmptyState(
                title = "搜索自选",
                message = "输入股票代码或名称，例如 600519、AAPL、00700",
                icon = Icons.Outlined.Search
            )
        }
        item(key = "fx-group") {
            SectionCard(
                title = "外汇保证金 · ${FxInstruments.ALL.size} 个货币对",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            ) {
                FxInstruments.ALL.forEach { instrument ->
                    FxPairRow(
                        pair = instrument.pair,
                        displayName = instrument.displayName,
                        spreadPips = instrument.spreadPips,
                        onClick = { onOpenFxPair(instrument.pair) }
                    )
                }
            }
        }
        item(key = "fx-group-hint") {
            Text(
                "外汇为保证金交易，点差已包含在买卖报价中；港股仅支持行情。",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun FxPairRow(
    pair: String,
    displayName: String,
    spreadPips: Int,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                pair,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = TextPrimary
            )
            Text(
                displayName,
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary
            )
        }
        Text(
            "点差 $spreadPips 点",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = TextSecondary
        )
        Spacer(modifier = Modifier.width(8.dp))
        MarketTag(Market.FX)
    }
}

@Composable
private fun SearchBar(
    keyword: String,
    onKeywordChange: (String) -> Unit,
    onBack: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.Outlined.ArrowBack, contentDescription = "返回", tint = TextPrimary)
        }
        OutlinedTextField(
            value = keyword,
            onValueChange = onKeywordChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            placeholder = {
                Text(
                    "搜索代码或名称",
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextTertiary
                )
            },
            leadingIcon = {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = TextTertiary)
            },
            trailingIcon = {
                if (keyword.isNotEmpty()) {
                    IconButton(onClick = { onKeywordChange("") }) {
                        Icon(Icons.Outlined.Close, contentDescription = "清空", tint = TextTertiary)
                    }
                }
            },
            shape = MaterialTheme.shapes.extraSmall,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Accent,
                unfocusedBorderColor = Outline,
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                cursorColor = Accent
            )
        )
    }
}

@Composable
private fun SearchResultList(
    symbols: List<Symbol>,
    watchlistKeys: Set<String>,
    keyword: String,
    onAdd: (Symbol) -> Unit
) {
    if (symbols.isEmpty()) {
        EmptyState(
            modifier = Modifier.fillMaxSize(),
            title = "暂无数据",
            message = "没有找到与“$keyword”匹配的股票，换个代码或名称试试"
        )
        return
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            "搜索结果 ${symbols.size} 只",
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(items = symbols, key = { symbol -> "search-${symbol.key}" }) { symbol ->
                SearchResultRow(
                    symbol = symbol,
                    added = watchlistKeys.contains(symbol.key),
                    onAdd = { onAdd(symbol) }
                )
                HorizontalDivider(
                    color = Outline,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }
        }
    }
}

@Composable
private fun SearchResultRow(
    symbol: Symbol,
    added: Boolean,
    onAdd: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clickable(enabled = !added, onClick = onAdd)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                symbol.code,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = TextPrimary
            )
            Text(
                marketHint(symbol.market),
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary
            )
        }
        MarketTag(symbol.market)
        Spacer(modifier = Modifier.width(12.dp))
        if (added) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = TextTertiary
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    "自选中",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextTertiary
                )
            }
        } else {
            IconButton(onClick = onAdd) {
                Icon(Icons.Outlined.Add, contentDescription = "添加到自选", tint = Accent)
            }
        }
    }
}

@Composable
private fun MarketTag(market: Market) {
    Box(
        modifier = Modifier
            .background(color = AccentSoft, shape = ChipShape)
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            market.displayName,
            style = MaterialTheme.typography.labelSmall,
            color = Accent
        )
    }
}

private fun marketHint(market: Market): String = when (market) {
    Market.ASHARE -> "A股 · 模拟交易"
    Market.US -> "美股 · 模拟交易"
    Market.HK -> "港股 · 仅行情"
    Market.FX -> "外汇 · 保证金"
}
