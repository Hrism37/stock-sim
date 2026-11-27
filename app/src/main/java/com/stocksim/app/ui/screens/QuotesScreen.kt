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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.ui.components.EmptyState
import com.stocksim.app.ui.components.ErrorState
import com.stocksim.app.ui.components.PriceFormat
import com.stocksim.app.ui.components.ScreenTitleRow
import com.stocksim.app.ui.components.SourceFooter
import com.stocksim.app.ui.components.StockRow
import com.stocksim.app.ui.components.SwipeToDeleteRow
import com.stocksim.app.ui.components.priceColorFor
import com.stocksim.app.ui.theme.Accent
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.SurfaceRaised
import com.stocksim.app.ui.theme.TabularNumberStyle
import com.stocksim.app.ui.theme.TextPrimary
import com.stocksim.app.ui.theme.TextTertiary
import com.stocksim.app.ui.viewmodel.QuotesUiState

/** 行情自选页：指数条 + 自选列表（左滑删除 / 点击进详情 / 下拉刷新）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuotesScreen(
    state: QuotesUiState,
    onRefresh: () -> Unit,
    onOpenDetail: (Symbol) -> Unit,
    onRemove: (Symbol) -> Unit,
    onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier,
    pagePadding: Dp = 20.dp,
    showSearchFab: Boolean = true
) {
    Box(modifier = modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = if (showSearchFab) 96.dp else 24.dp)
            ) {
                item(key = "title") {
                    ScreenTitleRow(
                        title = "行情",
                        modifier = Modifier.padding(horizontal = pagePadding)
                    ) {
                        IconButton(onClick = onOpenSearch) {
                            Icon(Icons.Outlined.Search, contentDescription = "搜索", tint = TextPrimary)
                        }
                    }
                }
                item(key = "indices") {
                    IndexStrip(state = state, pagePadding = pagePadding, onRetry = onRefresh)
                }
                item(key = "watchlist-header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = pagePadding, end = pagePadding, top = 8.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "自选",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "${state.watchlist.size} 只",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextTertiary
                        )
                    }
                }
                val isEmptyQuotes = state.quotes.isEmpty()
                when (val result = state.quotesResult) {
                    is ProviderResult.Failure -> if (isEmptyQuotes) {
                        item(key = "failure") {
                            ErrorState(
                                modifier = Modifier.padding(horizontal = pagePadding),
                                message = "行情获取失败（重试）",
                                detail = result.reason,
                                onRetry = onRefresh
                            )
                        }
                    }
                    is ProviderResult.Empty -> if (isEmptyQuotes) {
                        item(key = "empty-result") {
                            EmptyState(
                                modifier = Modifier.padding(horizontal = pagePadding),
                                title = "暂无数据",
                                message = "暂时没有拿到自选股行情，稍后再试"
                            )
                        }
                    }
                    else -> Unit
                }
                if (state.watchlist.isEmpty()) {
                    item(key = "empty-watchlist") {
                        EmptyState(
                            modifier = Modifier.padding(horizontal = pagePadding),
                            title = "暂无自选",
                            message = "点右上角搜索，把常看的股票加进来"
                        )
                    }
                } else {
                    items(state.watchlist, key = { symbol -> symbol.key }) { symbol ->
                        val quote = state.quotes[symbol]
                        SwipeToDeleteRow(onDelete = { onRemove(symbol) }) {
                            StockRow(
                                symbol = symbol,
                                name = quote?.name ?: symbol.code,
                                priceText = PriceFormat.priceForResult(state.quotesResult, quote),
                                changePercent = quote?.changePercent,
                                sparkline = state.sparklines[symbol.key].orEmpty(),
                                onClick = { onOpenDetail(symbol) },
                                modifier = Modifier.padding(
                                    horizontal = (pagePadding - 20.dp).coerceAtLeast(0.dp)
                                )
                            )
                            HorizontalDivider(color = Outline)
                        }
                    }
                }
                item(key = "footer") {
                    SourceFooter(
                        result = state.quotesResult,
                        nowMillis = state.nowMillis,
                        modifier = Modifier.padding(horizontal = pagePadding, vertical = 12.dp)
                    )
                }
            }
        }
        if (showSearchFab) {
            FloatingActionButton(
                onClick = onOpenSearch,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = pagePadding, bottom = 20.dp),
                containerColor = Accent,
                contentColor = Color.White,
                shape = MaterialTheme.shapes.small
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "添加自选")
            }
        }
    }
}

@Composable
private fun IndexStrip(
    state: QuotesUiState,
    pagePadding: Dp,
    onRetry: () -> Unit
) {
    val indices = state.indices
    if (indices.isEmpty()) {
        if (state.indicesResult is ProviderResult.Failure) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = pagePadding, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "指数行情获取失败",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextTertiary,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onRetry) {
                    Text("重试", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        return
    }
    Column {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = pagePadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(indices, key = { quote -> quote.symbol.key }) { quote ->
                IndexChip(quote = quote)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun IndexChip(quote: Quote) {
    Surface(
        color = SurfaceRaised,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, Outline)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                quote.name,
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    PriceFormat.formatPriceOrDash(quote.latestPrice),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = TextPrimary
                )
                Spacer(Modifier.padding(start = 6.dp))
                Text(
                    PriceFormat.formatPercentOrDash(quote.changePercent),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = priceColorFor(quote.changePercent, quote.symbol.market)
                )
            }
        }
    }
}
