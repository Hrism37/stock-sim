package com.stocksim.app.ui.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CurrencyExchange
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.stocksim.app.StockSimApplication
import com.stocksim.app.core.model.ConditionalOrder
import com.stocksim.app.core.model.FxSide
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.PlaceOrderRequest
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.ui.components.LoadingState
import com.stocksim.app.ui.screens.AssetsScreen
import com.stocksim.app.ui.screens.ConditionalOrdersScreen
import com.stocksim.app.ui.screens.DetailScreen
import com.stocksim.app.ui.screens.FxDetailScreen
import com.stocksim.app.ui.screens.FxQuotesScreen
import com.stocksim.app.ui.screens.QuotesScreen
import com.stocksim.app.ui.screens.SearchScreen
import com.stocksim.app.ui.screens.SettingsScreen
import com.stocksim.app.ui.screens.TradeScreen
import com.stocksim.app.ui.theme.Accent
import com.stocksim.app.ui.theme.AccentSoft
import com.stocksim.app.ui.theme.Outline
import com.stocksim.app.ui.theme.SurfaceRaised
import com.stocksim.app.ui.theme.TextTertiary
import com.stocksim.app.ui.viewmodel.AppViewModelFactory
import com.stocksim.app.ui.viewmodel.DetailTab
import com.stocksim.app.ui.viewmodel.DetailUiState
import com.stocksim.app.ui.viewmodel.ConditionalOrderViewModel
import com.stocksim.app.ui.viewmodel.DetailViewModel
import com.stocksim.app.ui.viewmodel.FxPeriod
import com.stocksim.app.ui.viewmodel.FxViewModel
import com.stocksim.app.ui.viewmodel.PortfolioViewModel
import com.stocksim.app.ui.viewmodel.QuotesViewModel
import com.stocksim.app.ui.viewmodel.SettingsViewModel
import com.stocksim.app.ui.viewmodel.TradeUiState
import com.stocksim.app.ui.viewmodel.TradeViewModel

private const val ROUTE_QUOTES = "quotes"
private const val ROUTE_DETAIL = "detail"
private const val ROUTE_TRADE = "trade"
private const val ROUTE_ASSETS = "assets"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_SEARCH = "search"
private const val ROUTE_FX = "fx"
private const val ROUTE_FX_DETAIL = "fx_detail"
private const val ROUTE_CONDITIONAL = "conditional"

private data class PrimaryDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private fun primaryDestinations(): List<PrimaryDestination> = listOf(
    PrimaryDestination(ROUTE_QUOTES, "行情", Icons.Outlined.ShowChart),
    PrimaryDestination(ROUTE_FX, "外汇", Icons.Outlined.CurrencyExchange),
    PrimaryDestination(ROUTE_DETAIL, "详情", Icons.Outlined.BarChart),
    PrimaryDestination(ROUTE_TRADE, "交易", Icons.Outlined.SwapHoriz),
    PrimaryDestination(ROUTE_ASSETS, "资产", Icons.Outlined.PieChart),
    PrimaryDestination(ROUTE_SETTINGS, "设置", Icons.Outlined.Settings)
)

/**
 * 应用壳：底部导航（紧凑 / 中等）或 NavigationRail（宽屏）+ 主从分栏。
 * 断点只改变布局，ViewModel 在组合顶层创建，旋转 / 分屏不会重建。
 */
@OptIn(ExperimentalMaterial3WindowSizeClassApi::class, ExperimentalMaterial3Api::class)
@Composable
fun StockSimApp() {
    val context = LocalContext.current
    val application = context.applicationContext as? StockSimApplication
    val container = remember(application) { runCatching { application?.container }.getOrNull() }
    if (container == null) {
        LoadingState(modifier = Modifier.fillMaxSize())
        return
    }

    val factory = remember(container) { AppViewModelFactory.create(container) }
    val quotesViewModel: QuotesViewModel = viewModel(factory = factory)
    val detailViewModel: DetailViewModel = viewModel(factory = factory)
    val tradeViewModel: TradeViewModel = viewModel(factory = factory)
    val portfolioViewModel: PortfolioViewModel = viewModel(factory = factory)
    val settingsViewModel: SettingsViewModel = viewModel(factory = factory)
    val fxViewModel: FxViewModel = viewModel(factory = factory)
    val conditionalOrderViewModel: ConditionalOrderViewModel = viewModel(factory = factory)

    val quotesState by quotesViewModel.uiState.collectAsStateWithLifecycle()
    val detailState by detailViewModel.uiState.collectAsStateWithLifecycle()
    val tradeState by tradeViewModel.uiState.collectAsStateWithLifecycle()
    val portfolioState by portfolioViewModel.uiState.collectAsStateWithLifecycle()
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val fxState by fxViewModel.uiState.collectAsStateWithLifecycle()
    val fxDetailState by fxViewModel.detailUiState.collectAsStateWithLifecycle()
    val conditionalState by conditionalOrderViewModel.uiState.collectAsStateWithLifecycle()
    val exportCsv by settingsViewModel.exportCsv.collectAsStateWithLifecycle()

    val configuration = LocalConfiguration.current
    val activity = remember(context) { context.findActivity() }
    val widthSizeClass: WindowWidthSizeClass = if (activity != null) {
        calculateWindowSizeClass(activity).widthSizeClass
    } else {
        when {
            configuration.screenWidthDp < 600 -> WindowWidthSizeClass.Compact
            configuration.screenWidthDp < 840 -> WindowWidthSizeClass.Medium
            else -> WindowWidthSizeClass.Expanded
        }
    }
    val isExpanded = widthSizeClass == WindowWidthSizeClass.Expanded
    val isMedium = widthSizeClass == WindowWidthSizeClass.Medium
    val pagePadding = if (isExpanded) 32.dp else 20.dp
    val screenWidth = configuration.screenWidthDp
    val inlineOrderPanel = isExpanded
    val orderPanelWidth = if (screenWidth >= 1200) 400.dp else 360.dp
    val listPaneWidth = if (screenWidth >= 1100) 360.dp else 280.dp
    val maxContentWidth = 720.dp

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedSymbolKey by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(quotesState.watchlist) {
        if (selectedSymbolKey == null && quotesState.watchlist.isNotEmpty()) {
            selectedSymbolKey = quotesState.watchlist.first().key
        }
    }
    LaunchedEffect(selectedSymbolKey) {
        symbolFromKey(selectedSymbolKey)?.let { symbol -> detailViewModel.select(symbol) }
    }
    LaunchedEffect(currentRoute) {
        quotesViewModel.setActive(currentRoute == ROUTE_QUOTES)
        detailViewModel.setActive(currentRoute == ROUTE_DETAIL)
        fxViewModel.setActive(currentRoute == ROUTE_FX || currentRoute == ROUTE_FX_DETAIL)
        portfolioViewModel.setActive(currentRoute == ROUTE_ASSETS)
        if (currentRoute == ROUTE_TRADE) {
            tradeViewModel.refreshQuotes()
        }
    }
    LaunchedEffect(tradeState.message) {
        val message = tradeState.message
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            tradeViewModel.consumeMessage()
        }
    }
    LaunchedEffect(portfolioState.message) {
        val message = portfolioState.message
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            portfolioViewModel.consumeMessage()
        }
    }
    LaunchedEffect(settingsState.message) {
        val message = settingsState.message
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            settingsViewModel.consumeMessage()
        }
    }
    LaunchedEffect(fxState.message) {
        val message = fxState.message
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            fxViewModel.consumeMessage()
        }
    }
    LaunchedEffect(conditionalState.message) {
        val message = conditionalState.message
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            conditionalOrderViewModel.consumeMessage()
        }
    }
    LaunchedEffect(exportCsv) {
        val csv = exportCsv
        if (csv != null) {
            shareCsv(context, csv)
            settingsViewModel.consumeExport()
            snackbarHostState.showSnackbar("成交记录已导出")
        }
    }

    val openDetail: (Symbol) -> Unit = { symbol ->
        selectedSymbolKey = symbol.key
        if (currentRoute != ROUTE_DETAIL) {
            navController.navigate(ROUTE_DETAIL) { launchSingleTop = true }
        }
    }
    val openSearch: () -> Unit = { navController.navigate(ROUTE_SEARCH) }
    val onPlaceOrder: (PlaceOrderRequest, Quote) -> Unit = { request, quote ->
        tradeViewModel.placeOrder(request, quote)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (!isExpanded && currentRoute != ROUTE_SEARCH) {
                NavigationBar(containerColor = SurfaceRaised, tonalElevation = 0.dp) {
                    primaryDestinations().forEach { destination ->
                        NavigationBarItem(
                            selected = currentRoute == destination.route,
                            onClick = { navController.navigateTab(destination.route) },
                            icon = {
                                Icon(destination.icon, contentDescription = destination.label)
                            },
                            label = { Text(destination.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Accent,
                                selectedTextColor = Accent,
                                indicatorColor = AccentSoft,
                                unselectedIconColor = TextTertiary,
                                unselectedTextColor = TextTertiary
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (isExpanded) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.background) {
                    Spacer(Modifier.height(12.dp))
                    primaryDestinations().forEach { destination ->
                        NavigationRailItem(
                            selected = currentRoute == destination.route,
                            onClick = { navController.navigateTab(destination.route) },
                            icon = {
                                Icon(destination.icon, contentDescription = destination.label)
                            },
                            label = { Text(destination.label) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = Accent,
                                selectedTextColor = Accent,
                                indicatorColor = AccentSoft,
                                unselectedIconColor = TextTertiary,
                                unselectedTextColor = TextTertiary
                            )
                        )
                    }
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                NavHost(
                    navController = navController,
                    startDestination = ROUTE_QUOTES,
                    modifier = Modifier.fillMaxSize()
                ) {
                    composable(ROUTE_QUOTES) {
                        // 宽屏：点“行情”只显示列表（单栏）；点“详情”才展开主从双栏。
                        QuotesScreen(
                            state = quotesState,
                            onRefresh = { quotesViewModel.refresh() },
                            onOpenDetail = openDetail,
                            onRemove = { symbol -> quotesViewModel.removeFromWatchlist(symbol) },
                            onOpenSearch = openSearch,
                            pagePadding = pagePadding,
                            showSearchFab = true
                        )
                    }
                    composable(ROUTE_DETAIL) {
                        if (isExpanded || isMedium) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                QuotesScreen(
                                    state = quotesState,
                                    onRefresh = { quotesViewModel.refresh() },
                                    onOpenDetail = openDetail,
                                    onRemove = { symbol -> quotesViewModel.removeFromWatchlist(symbol) },
                                    onOpenSearch = openSearch,
                                    pagePadding = if (isExpanded) pagePadding else 12.dp,
                                    showSearchFab = false,
                                    modifier = if (isExpanded) {
                                        Modifier.width(listPaneWidth)
                                    } else {
                                        Modifier.weight(0.4f)
                                    }
                                )
                                VerticalDivider(color = Outline)
                                DetailRoute(
                                    state = detailState,
                                    tradeState = tradeState,
                                    pagePadding = pagePadding,
                                    inlineOrderPanel = isExpanded,
                                    orderPanelWidth = orderPanelWidth,
                                    onPlaceOrder = onPlaceOrder,
                                    onSelectTab = { tab -> detailViewModel.setTab(tab) },
                                    onMoreHistory = { detailViewModel.loadMoreHistory() },
                                    onRefresh = { detailViewModel.refresh() },
                                    onBack = if (isMedium) {
                                        { navController.popBackStack() }
                                    } else {
                                        null
                                    },
                                    conditionalOrders = conditionalState.orders,
                                    onSavePriceLines = { buy, sl, tp, qty ->
                                        detailState.symbol?.let { symbol ->
                                            conditionalOrderViewModel.saveLines(symbol, buy, sl, tp, qty)
                                        }
                                    },
                                    onOpenConditionalOrders = {
                                        navController.navigate(ROUTE_CONDITIONAL) { launchSingleTop = true }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        } else {
                            DetailRoute(
                                state = detailState,
                                tradeState = tradeState,
                                pagePadding = pagePadding,
                                inlineOrderPanel = false,
                                orderPanelWidth = orderPanelWidth,
                                onPlaceOrder = onPlaceOrder,
                                onSelectTab = { tab -> detailViewModel.setTab(tab) },
                                onMoreHistory = { detailViewModel.loadMoreHistory() },
                                onRefresh = { detailViewModel.refresh() },
                                onBack = { navController.popBackStack() },
                                conditionalOrders = conditionalState.orders,
                                onSavePriceLines = { buy, sl, tp, qty ->
                                    detailState.symbol?.let { symbol ->
                                        conditionalOrderViewModel.saveLines(symbol, buy, sl, tp, qty)
                                    }
                                },
                                onOpenConditionalOrders = {
                                    navController.navigate(ROUTE_CONDITIONAL) { launchSingleTop = true }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    composable(ROUTE_TRADE) {
                        CenteredContent(maxWidth = maxContentWidth) {
                            TradeScreen(
                                state = tradeState,
                                onSelectTab = { tab -> tradeViewModel.setTab(tab) },
                                onCancelOrder = { orderId -> tradeViewModel.cancelOrder(orderId) },
                                onOpenDetail = openDetail,
                                onRefresh = { tradeViewModel.refreshQuotes() },
                                pagePadding = pagePadding,
                                fxPositions = fxState.positions,
                                fxTrades = portfolioState.fxTrades,
                                fxQuotes = fxState.quotes,
                                fxRates = fxState.fxRates,
                                fxEquity = fxState.equity,
                                fxUsedMargin = fxState.usedMargin,
                                onCloseFxPosition = { id -> fxViewModel.closePosition(id) }
                            )
                        }
                    }
                    composable(ROUTE_ASSETS) {
                        CenteredContent(maxWidth = if (isExpanded) 1200.dp else maxContentWidth) {
                            AssetsScreen(
                                state = portfolioState,
                                onSelectRange = { range -> portfolioViewModel.setRange(range) },
                                onRefresh = { portfolioViewModel.refresh() },
                                onFxTrade = { currency, buy, amountText ->
                                    portfolioViewModel.tradeFx(currency, buy, amountText)
                                },
                                pagePadding = pagePadding,
                                twoColumn = isExpanded,
                                fxUsedMargin = fxState.usedMargin,
                                fxFloatingPnl = fxState.totalFloatingPnl,
                                fxRealizedPnl = portfolioState.account?.realizedPnlCny ?: Money.ZERO
                            )
                        }
                    }
                    composable(ROUTE_SETTINGS) {
                        CenteredContent(maxWidth = maxContentWidth) {
                            SettingsScreen(
                                state = settingsState,
                                onSetAutoRefresh = { enabled -> settingsViewModel.setAutoRefresh(enabled) },
                                onSetRefreshInterval = { seconds -> settingsViewModel.setRefreshInterval(seconds) },
                                onSetPriceColorMode = { mode -> settingsViewModel.setPriceColorMode(mode) },
                                onSetThemeMode = { mode -> settingsViewModel.setThemeMode(mode) },
                                onSetAshareLotSize = { size -> settingsViewModel.setAshareLotSize(size) },
                                onSetHkLotSize = { size -> settingsViewModel.setHkLotSize(size) },
                                onSetPriceLimit = { enabled -> settingsViewModel.setPriceLimitEnabled(enabled) },
                                onRequestReset = { settingsViewModel.requestReset() },
                                onCancelReset = { settingsViewModel.cancelReset() },
                                onConfirmReset = { settingsViewModel.resetAccount() },
                                onExport = { settingsViewModel.prepareExport() },
                                onAdjustCash = { currency, delta ->
                                    settingsViewModel.adjustCash(currency, delta)
                                },
                                pagePadding = pagePadding
                            )
                        }
                    }
                    composable(ROUTE_FX) {
                        val onSelectPair: (String) -> Unit = { pair ->
                            fxViewModel.selectPair(pair)
                            navController.navigate(ROUTE_FX_DETAIL) { launchSingleTop = true }
                        }
                        if (isExpanded) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                FxQuotesScreen(
                                    state = fxState,
                                    onRefresh = { fxViewModel.refresh() },
                                    onSelectPair = onSelectPair,
                                    onOpenPosition = { pair, side ->
                                        fxViewModel.openPosition(pair, side, "0.10", fxDetailState.leverage)
                                    },
                                    onClosePosition = { id -> fxViewModel.closePosition(id) },
                                    pagePadding = pagePadding,
                                    twoColumn = true,
                                    modifier = Modifier.weight(0.45f)
                                )
                                VerticalDivider(color = Outline)
                                FxDetailScreen(
                                    state = fxDetailState,
                                    onBack = { navController.popBackStack() },
                                    onPeriodChange = { period: FxPeriod -> fxViewModel.setPeriod(period) },
                                    onLeverageChange = { leverage -> fxViewModel.setLeverage(leverage) },
                                    onOpen = { side: FxSide, lots -> fxViewModel.open(side, lots) },
                                    onClose = { id -> fxViewModel.closePosition(id) },
                                    pagePadding = pagePadding,
                                    inlineOrderPanel = true,
                                    orderPanelWidth = orderPanelWidth,
                                    fxRates = fxState.fxRates,
                                    modifier = Modifier.weight(0.55f)
                                )
                            }
                        } else {
                            FxQuotesScreen(
                                state = fxState,
                                onRefresh = { fxViewModel.refresh() },
                                onSelectPair = onSelectPair,
                                onOpenPosition = { pair, side ->
                                    fxViewModel.openPosition(pair, side, "0.10", fxDetailState.leverage)
                                },
                                onClosePosition = { id -> fxViewModel.closePosition(id) },
                                pagePadding = pagePadding,
                                twoColumn = false,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    composable(ROUTE_FX_DETAIL) {
                        FxDetailScreen(
                            state = fxDetailState,
                            onBack = { navController.popBackStack() },
                            onPeriodChange = { period: FxPeriod -> fxViewModel.setPeriod(period) },
                            onLeverageChange = { leverage -> fxViewModel.setLeverage(leverage) },
                            onOpen = { side: FxSide, lots -> fxViewModel.open(side, lots) },
                            onClose = { id -> fxViewModel.closePosition(id) },
                            pagePadding = pagePadding,
                            inlineOrderPanel = inlineOrderPanel,
                            orderPanelWidth = orderPanelWidth,
                            fxRates = fxState.fxRates,
                            onRefresh = { fxViewModel.refresh() },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    composable(ROUTE_CONDITIONAL) {
                        CenteredContent(maxWidth = maxContentWidth) {
                            ConditionalOrdersScreen(
                                state = conditionalState,
                                onCancel = { id -> conditionalOrderViewModel.cancel(id) },
                                onRefresh = { conditionalOrderViewModel.refresh() },
                                pagePadding = pagePadding
                            )
                        }
                    }
                    composable(ROUTE_SEARCH) {
                        SearchScreen(
                            state = quotesState.search,
                            watchlistKeys = quotesState.watchlist.map { symbol -> symbol.key }.toSet(),
                            onKeywordChange = { keyword -> quotesViewModel.updateSearchKeyword(keyword) },
                            onAdd = { symbol -> quotesViewModel.addToWatchlist(symbol) },
                            onBack = { navController.popBackStack() },
                            onOpenFxPair = { pair ->
                                fxViewModel.selectPair(pair)
                                navController.navigate(ROUTE_FX_DETAIL) { launchSingleTop = true }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRoute(
    state: DetailUiState,
    tradeState: TradeUiState,
    pagePadding: androidx.compose.ui.unit.Dp,
    inlineOrderPanel: Boolean,
    orderPanelWidth: androidx.compose.ui.unit.Dp,
    onPlaceOrder: (PlaceOrderRequest, Quote) -> Unit,
    onSelectTab: (DetailTab) -> Unit,
    onMoreHistory: () -> Unit,
    onRefresh: () -> Unit,
    onBack: (() -> Unit)?,
    conditionalOrders: List<ConditionalOrder> = emptyList(),
    onSavePriceLines: (String?, String?, String?, Long) -> Unit = { _, _, _, _ -> },
    onOpenConditionalOrders: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    DetailScreen(
        state = state,
        account = tradeState.account,
        positions = tradeState.positions,
        lotSize = state.symbol?.let { symbol -> tradeState.lotSizeFor(symbol) } ?: 100,
        submitting = tradeState.placing,
        onPlaceOrder = onPlaceOrder,
        onSelectTab = onSelectTab,
        onMoreHistory = onMoreHistory,
        onRefresh = onRefresh,
        onBack = onBack,
        modifier = modifier,
        pagePadding = pagePadding,
        inlineOrderPanel = inlineOrderPanel,
        orderPanelWidth = orderPanelWidth,
        conditionalOrders = conditionalOrders,
        onSavePriceLines = onSavePriceLines,
        onOpenConditionalOrders = onOpenConditionalOrders
    )
}

@Composable
private fun CenteredContent(
    maxWidth: androidx.compose.ui.unit.Dp,
    content: @Composable () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(modifier = Modifier.width(maxWidth).fillMaxHeight()) {
            content()
        }
    }
}

private fun NavHostController.navigateTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun symbolFromKey(key: String?): Symbol? {
    if (key == null) return null
    val parts = key.split(":")
    if (parts.size != 2) return null
    val market = when (parts[0]) {
        "ashare" -> Market.ASHARE
        "us" -> Market.US
        "hk" -> Market.HK
        else -> return null
    }
    return Symbol(market = market, code = parts[1])
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun shareCsv(context: Context, csv: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "模拟股票-成交记录")
            putExtra(Intent.EXTRA_TEXT, csv)
        }
        context.startActivity(Intent.createChooser(intent, "导出成交记录"))
    }
}
