package com.stocksim.app.data.repo

import androidx.room.withTransaction
import com.stocksim.app.core.engine.FxTradingEngine
import com.stocksim.app.core.engine.OrderResult
import com.stocksim.app.core.engine.PaperTradingEngine
import com.stocksim.app.core.engine.PendingOrderSettler
import com.stocksim.app.core.engine.RejectReason
import com.stocksim.app.core.model.AccountSnapshot
import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.Cash
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Fill
import com.stocksim.app.core.model.FxInstruments
import com.stocksim.app.core.model.FxPosition
import com.stocksim.app.core.model.FxPrice
import com.stocksim.app.core.model.FxRates
import com.stocksim.app.core.model.FxSide
import com.stocksim.app.core.model.FxTrade
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.Order
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.OrderStatus
import com.stocksim.app.core.model.PlaceOrderRequest
import com.stocksim.app.core.model.Position
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.core.rules.FxRules
import com.stocksim.app.core.rules.MarketRules
import com.stocksim.app.data.local.AppDatabase
import com.stocksim.app.data.local.CashLedgerEntity
import com.stocksim.app.data.local.FillEntity
import com.stocksim.app.data.local.FxPositionEntity
import com.stocksim.app.data.local.FxTradeEntity
import com.stocksim.app.data.local.OrderEntity
import com.stocksim.app.data.local.PositionEntity
import com.stocksim.app.data.local.SnapshotEntity
import com.stocksim.app.data.local.WalletEntity
import com.stocksim.app.data.local.toEntity
import com.stocksim.app.data.local.toModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.math.BigDecimal

/**
 * 交易仓库：把纯函数 [PaperTradingEngine] 的结果原子地落到 Room。
 *
 * - 港股只支持行情，[placeOrder] 直接拒绝（不伪造 HKD 钱包）。
 * - 成交/挂单/资金流水都在同一个 `withTransaction` 里写，进程被杀不会出现半笔成交。
 * - 外汇保证金（第 9 轮）：保证金与盈亏只结算进 CNY 钱包，写入
 *   `fx_positions` + `cash_ledger`（FX_OPEN / FX_CLOSE）与同一事务，缺汇率一律拒绝。
 *   点差只体现在引擎给的 ask/bid 成交价里，这里不再重复扣。
 */
class TradingRepositoryImpl(
    private val database: AppDatabase,
    private val engine: PaperTradingEngine,
    private val settings: SettingsRepository,
    private val rules: Map<Market, MarketRules>,
    private val now: () -> Long = System::currentTimeMillis
) : TradingRepository {

    override fun observePositions(): Flow<List<Position>> =
        database.positionDao().observeAll().map { rows -> rows.map { it.toModel() } }

    override fun observeOrders(): Flow<List<Order>> =
        database.orderDao().observeAll().map { rows -> rows.map { it.toModel() } }

    override fun observeFills(): Flow<List<Fill>> =
        database.fillDao().observeAll().map { rows -> rows.map { it.toModel() } }

    override fun observeAccount(): Flow<AccountState> = combine(
        database.walletDao().observeAll(),
        database.positionDao().observeAll(),
        database.fillDao().observeAll()
    ) { wallets, positions, fills -> buildAccount(wallets, positions, fills) }

    override suspend fun accountState(): AccountState {
        ensureWallets()
        return buildAccount(
            database.walletDao().getAll(),
            database.positionDao().getAll(),
            database.fillDao().getAll()
        )
    }

    override suspend fun placeOrder(request: PlaceOrderRequest, quote: Quote): OrderResult {
        if (request.symbol.market == Market.HK) {
            return OrderResult.Rejected(RejectReason.MARKET_CLOSED, "港股暂不支持模拟交易")
        }
        ensureWallets()
        val account = buildAccount(
            database.walletDao().getAll(),
            database.positionDao().getAll(),
            database.fillDao().getAll()
        )
        val pending = database.orderDao().pending().map { it.toModel() }
        val result = engine.placeOrder(
            symbol = request.symbol,
            side = request.side,
            quantity = request.quantity,
            orderType = request.orderType,
            limitPrice = request.limitPrice,
            quoteAt = quote,
            account = account,
            pendingOrders = pending
        )
        return when (result) {
            is OrderResult.Filled -> persistFilled(result, existingOrderId = null)
            is OrderResult.Pending -> {
                val id = database.orderDao().insert(result.order.toEntity().copy(id = 0L))
                OrderResult.Pending(result.order.copy(id = id))
            }
            is OrderResult.Rejected -> result
        }
    }

    override suspend fun evaluatePendingOrders(quotes: Map<Symbol, Quote>): List<OrderResult> {
        ensureWallets()
        val pendingEntities = database.orderDao().pending()
        if (pendingEntities.isEmpty()) return emptyList()
        val pending = pendingEntities.map { it.toModel() }
        val account = buildAccount(
            database.walletDao().getAll(),
            database.positionDao().getAll(),
            database.fillDao().getAll()
        )
        val results = engine.evaluatePendingOrders(pending, quotes, account)
        val filledIds = results.filterIsInstance<OrderResult.Filled>().map { it.order.id }.toSet()
        results.forEach { result ->
            if (result is OrderResult.Filled) {
                persistFilled(result, existingOrderId = result.order.id)
            }
        }
        // 引擎的 Rejected 不带订单号：凡是“触发但未成交”的挂单都按拒绝落库，
        // 否则它会永远停在 PENDING 上反复重试。
        val rejectMessages = results.filterIsInstance<OrderResult.Rejected>().map { it.message }
        val stamp = now()
        var messageIndex = 0
        for (entity in pendingEntities) {
            if (entity.id in filledIds) continue
            val order = pending.firstOrNull { it.id == entity.id } ?: continue
            val quote = quotes[order.symbol] ?: continue
            val marketRules = rules[order.symbol.market] ?: continue
            if (!marketRules.sessionAt(stamp).acceptsOrders) continue
            if (marketRules.isSuspended(quote)) continue
            val limit = order.limitPrice ?: continue
            val marketPrice = Money.fromDouble(quote.latestPrice)
            if (marketPrice <= Money.ZERO) continue
            val triggered = when (order.side) {
                OrderSide.BUY -> marketPrice <= limit
                OrderSide.SELL -> marketPrice >= limit
            }
            if (!triggered) continue
            val message = rejectMessages.getOrNull(messageIndex)
                ?: "委托未能成交（资金或持仓不足）"
            messageIndex += 1
            database.orderDao().update(
                entity.copy(
                    status = OrderStatus.REJECTED.name,
                    rejectReason = message,
                    updatedAt = stamp
                )
            )
        }
        return results
    }

    override suspend fun evaluatePendingOrdersWithHistory(
        quotes: Map<Symbol, Quote>,
        history: suspend (Symbol, Order) -> PendingOrderHistory
    ): List<OrderResult> {
        ensureWallets()
        val entities = database.orderDao().pending()
        if (entities.isEmpty()) return emptyList()
        val stamp = now()
        val results = mutableListOf<OrderResult>()
        for (entity in entities) {
            val order = entity.toModel()
            val rules = rules[order.symbol.market] ?: continue
            // 只在开市后结算；闭市期间继续挂着等下一次开盘。
            if (!rules.sessionAt(stamp).acceptsOrders) continue
            val quote = quotes[order.symbol] ?: continue
            if (rules.isSuspended(quote)) continue
            val snapshot = runCatching { history(order.symbol, order) }.getOrNull() ?: continue
            val decision = PendingOrderSettler.decide(
                order = order,
                intraday = snapshot.intraday,
                daily = snapshot.daily,
                fromDate = snapshot.fromDate
            ) ?: continue
            val account = buildAccount(
                database.walletDao().getAll(),
                database.positionDao().getAll(),
                database.fillDao().getAll()
            )
            when (val result = engine.fillPendingAt(order, decision.price, account)) {
                is OrderResult.Filled -> {
                    persistFilled(result, existingOrderId = order.id)
                    results += result
                }
                is OrderResult.Rejected -> {
                    database.orderDao().update(
                        entity.copy(
                            status = OrderStatus.REJECTED.name,
                            rejectReason = result.message,
                            updatedAt = stamp
                        )
                    )
                    results += result
                }
                is OrderResult.Pending -> Unit
            }
        }
        return results
    }

    override suspend fun cancelOrder(orderId: Long): Boolean {
        val entity = database.orderDao().byId(orderId) ?: return false
        if (entity.status != OrderStatus.PENDING.name) return false
        database.orderDao().update(
            entity.copy(status = OrderStatus.CANCELLED.name, updatedAt = now())
        )
        return true
    }

    override suspend fun resetAccount() {
        val current = settings.settings.value
        database.withTransaction {
            database.orderDao().clear()
            database.fillDao().clear()
            database.positionDao().clear()
            database.cashLedgerDao().clear()
            database.walletDao().clear()
            database.walletDao().upsert(
                WalletEntity(Currency.CNY.name, current.initialCashCny.minorUnits)
            )
            database.walletDao().upsert(
                WalletEntity(Currency.USD.name, current.initialCashUsd.minorUnits)
            )
            listOf(Currency.AUD, Currency.JPY, Currency.GBP).forEach {
                database.walletDao().upsert(WalletEntity(it.name, 0L))
            }
            database.fxTradeDao().clear()
            database.fxPositionDao().clear()
            val stamp = now()
            database.cashLedgerDao().insert(
                CashLedgerEntity(
                    at = stamp,
                    currency = Currency.CNY.name,
                    kind = "RESET",
                    amountMinor = current.initialCashCny.minorUnits,
                    balanceAfterMinor = current.initialCashCny.minorUnits,
                    refOrderId = null
                )
            )
            database.cashLedgerDao().insert(
                CashLedgerEntity(
                    at = stamp,
                    currency = Currency.USD.name,
                    kind = "RESET",
                    amountMinor = current.initialCashUsd.minorUnits,
                    balanceAfterMinor = current.initialCashUsd.minorUnits,
                    refOrderId = null
                )
            )
        }
    }

    override fun observeSnapshots(): Flow<List<AccountSnapshot>> =
        database.snapshotDao().observeAll().map { rows -> rows.map { it.toModel() } }

    override suspend fun recordSnapshot(snapshot: AccountSnapshot) {
        database.snapshotDao().insert(snapshot.toEntity().copy(id = 0L))
    }

    override suspend fun adjustCash(currency: Currency, delta: Money): String {
        if (currency == Currency.HKD) return "港元钱包暂不可调整（港股只做行情）"
        if (delta.isZero) return "调整金额必须大于 0"
        ensureWallets()
        val dao = database.walletDao()
        val before = Money(dao.byCurrency(currency.name)?.cashMinor ?: 0L)
        val after = before + delta
        if (after < Money.ZERO) {
            return "${currency.code} 余额不足：当前 ${before.toDecimalString()}，" +
                "无法取出 ${delta.unaryMinus().toDecimalString()}"
        }
        database.withTransaction {
            dao.upsert(WalletEntity(currency.name, after.minorUnits))
            database.cashLedgerDao().insert(
                CashLedgerEntity(
                    at = now(),
                    currency = currency.name,
                    kind = "CASH_ADJUST",
                    amountMinor = delta.minorUnits,
                    balanceAfterMinor = after.minorUnits,
                    refOrderId = null
                )
            )
        }
        return if (delta.isPositive) {
            "已入金 ${delta.toDecimalString()}（${currency.code}）"
        } else {
            "已出金 ${delta.unaryMinus().toDecimalString()}（${currency.code}）"
        }
    }

    override suspend fun tradeFx(
        currency: Currency,
        buy: Boolean,
        foreignAmount: Money,
        rates: FxRates
    ): String {
        if (currency !in FxRates.FX_CURRENCIES) {
            return "只支持美元、澳元、日元、英镑与人民币之间的兑换"
        }
        if (foreignAmount <= Money.ZERO) return "兑换数量必须大于 0"
        val rate = rates.rateFor(currency)
            ?: return "暂无 ${currency.code}/CNY 汇率，请稍后再试（不做 1:1 折算）"
        // 按币种小数位折算（JPY scale=0，不能直接 timesRate 按分处理）
        val cnyAmount = Cash(currency, foreignAmount).toCny(rate)
        if (cnyAmount <= Money.ZERO) return "汇率异常，已取消兑换"
        ensureWallets()
        return try {
            var message = "兑换失败"
            database.withTransaction {
                val walletDao = database.walletDao()
                val cny = Money(walletDao.byCurrency(Currency.CNY.name)?.cashMinor ?: 0L)
                val foreign = Money(walletDao.byCurrency(currency.name)?.cashMinor ?: 0L)
                val stamp = now()
                if (buy) {
                    if (cny < cnyAmount) {
                        throw IllegalStateException(
                            "人民币余额不足：需要 ${cnyAmount.toDecimalString()}，" +
                                "当前 ${cny.toDecimalString()}"
                        )
                    }
                    val cnyAfter = cny - cnyAmount
                    val foreignAfter = foreign + foreignAmount
                    walletDao.upsert(WalletEntity(Currency.CNY.name, cnyAfter.minorUnits))
                    walletDao.upsert(WalletEntity(currency.name, foreignAfter.minorUnits))
                    database.cashLedgerDao().insert(
                        CashLedgerEntity(
                            at = stamp, currency = Currency.CNY.name, kind = "FX_BUY",
                            amountMinor = -cnyAmount.minorUnits,
                            balanceAfterMinor = cnyAfter.minorUnits, refOrderId = null
                        )
                    )
                    database.cashLedgerDao().insert(
                        CashLedgerEntity(
                            at = stamp, currency = currency.name, kind = "FX_BUY",
                            amountMinor = foreignAmount.minorUnits,
                            balanceAfterMinor = foreignAfter.minorUnits, refOrderId = null
                        )
                    )
                    database.fxTradeDao().insert(
                        FxTrade(
                            id = 0L, at = stamp, currency = currency, buy = true,
                            foreignAmount = foreignAmount, cnyAmount = cnyAmount, rate = rate
                        ).toEntity().copy(id = 0L)
                    )
                    message = "已用 ${cnyAmount.toDecimalString()} 买入 " +
                        "${foreignAmount.toDecimalString()} ${currency.code}"
                } else {
                    if (foreign < foreignAmount) {
                        throw IllegalStateException(
                            "${currency.code} 余额不足：需要 ${foreignAmount.toDecimalString()}，" +
                                "当前 ${foreign.toDecimalString()}"
                        )
                    }
                    val foreignAfter = foreign - foreignAmount
                    val cnyAfter = cny + cnyAmount
                    walletDao.upsert(WalletEntity(currency.name, foreignAfter.minorUnits))
                    walletDao.upsert(WalletEntity(Currency.CNY.name, cnyAfter.minorUnits))
                    database.cashLedgerDao().insert(
                        CashLedgerEntity(
                            at = stamp, currency = currency.name, kind = "FX_SELL",
                            amountMinor = -foreignAmount.minorUnits,
                            balanceAfterMinor = foreignAfter.minorUnits, refOrderId = null
                        )
                    )
                    database.cashLedgerDao().insert(
                        CashLedgerEntity(
                            at = stamp, currency = Currency.CNY.name, kind = "FX_SELL",
                            amountMinor = cnyAmount.minorUnits,
                            balanceAfterMinor = cnyAfter.minorUnits, refOrderId = null
                        )
                    )
                    database.fxTradeDao().insert(
                        FxTrade(
                            id = 0L, at = stamp, currency = currency, buy = false,
                            foreignAmount = foreignAmount, cnyAmount = cnyAmount, rate = rate
                        ).toEntity().copy(id = 0L)
                    )
                    message = "已卖出 ${foreignAmount.toDecimalString()} ${currency.code}，" +
                        "换得 ${cnyAmount.toDecimalString()}"
                }
            }
            message
        } catch (error: IllegalStateException) {
            error.message ?: "兑换失败"
        } catch (error: Exception) {
            "兑换失败：${error.message ?: "未知错误"}"
        }
    }

    override fun observeFxTrades(): Flow<List<FxTrade>> =
        database.fxTradeDao().observeAll().map { rows -> rows.map { it.toModel() } }

    override fun observeFxPositions(): Flow<List<FxPosition>> =
        database.fxPositionDao().observeAll().map { rows -> rows.mapNotNull { it.toModel() } }

    override suspend fun openFxPosition(
        pair: String,
        side: FxSide,
        microLots: Long,
        leverage: Int,
        midPrice: FxPrice,
        quoteToAccount: BigDecimal?
    ): FxTradeOutcome {
        val instrument = FxInstruments.fromPairOrNull(pair)
            ?: return FxTradeOutcome.Failure("不支持的货币对：$pair")
        val stamp = now()
        val fxRules = rules[Market.FX]
        val session = fxRules?.sessionAt(stamp)
        if (session != null && !session.acceptsOrders) {
            val hint = (fxRules as? FxRules)?.sessionHint(stamp) ?: "外汇市场休市"
            return FxTradeOutcome.Failure(hint)
        }
        ensureWallets()
        val account = currentAccount()
        val request = FxTradingEngine.FxOpenRequest(
            instrument = instrument,
            side = side,
            microLots = microLots,
            midPrice = midPrice,
            leverage = leverage,
            quoteToAccount = quoteToAccount,
            commissionPerLot = settings.settings.value.fees.fxCommissionPerLot,
            now = stamp,
            id = nextFxPositionId(stamp)
        )
        return when (val result = FxTradingEngine.open(account, request)) {
            is FxTradingEngine.FxOrderResult.Opened -> {
                persistFxCashChange(
                    before = account.cashCny,
                    after = result.account.cashCny,
                    at = stamp,
                    kind = "FX_OPEN",
                    positionId = result.position.id
                ) {
                    database.fxPositionDao().insertAll(listOf(result.position.toEntity()))
                }
                FxTradeOutcome.Success(result.message, realizedPnl = null)
            }

            is FxTradingEngine.FxOrderResult.Rejected ->
                FxTradeOutcome.Failure(result.message)

            // open() 不会返回 Closed；保留分支让 when 穷尽，不静默吞掉。
            is FxTradingEngine.FxOrderResult.Closed ->
                FxTradeOutcome.Failure("内部状态异常：开仓返回了平仓结果")
        }
    }

    override suspend fun closeFxPosition(
        id: Long,
        midPrice: FxPrice,
        quoteToAccount: BigDecimal?
    ): FxTradeOutcome {
        ensureWallets()
        val position = database.fxPositionDao().getAll()
            .firstOrNull { it.id == id }
            ?.toModel()
            ?: return FxTradeOutcome.Failure("持仓不存在或已平仓")
        val account = currentAccount()
        val stamp = now()
        val result = FxTradingEngine.close(
            account = account,
            position = position,
            exitPrice = midPrice,
            quoteToAccount = quoteToAccount,
            now = stamp,
            commissionPerLot = settings.settings.value.fees.fxCommissionPerLot
        )
        return when (result) {
            is FxTradingEngine.FxOrderResult.Closed -> {
                persistFxCashChange(
                    before = account.cashCny,
                    after = result.account.cashCny,
                    at = stamp,
                    kind = "FX_CLOSE",
                    positionId = id
                ) {
                    database.fxPositionDao().deleteById(id)
                }
                FxTradeOutcome.Success(result.message, realizedPnl = result.realizedPnl)
            }

            is FxTradingEngine.FxOrderResult.Rejected ->
                FxTradeOutcome.Failure(result.message)

            is FxTradingEngine.FxOrderResult.Opened ->
                FxTradeOutcome.Failure("内部状态异常：平仓返回了开仓结果")
        }
    }

    override suspend fun evaluateFxStopOut(
        quotes: Map<String, FxPrice>,
        quoteToAccount: Map<Currency, BigDecimal?>
    ): List<FxTradeOutcome> {
        ensureWallets()
        val positions = database.fxPositionDao().getAll().mapNotNull { it.toModel() }
        if (positions.isEmpty()) return emptyList()
        val account = currentAccount()
        val stamp = now()
        val liquidated = FxTradingEngine.stopOutPositions(
            positions = positions,
            quotes = quotes,
            account = account,
            quoteToAccount = quoteToAccount,
            now = stamp
        )
        if (liquidated.isEmpty()) return emptyList()
        return database.withTransaction {
            var previousCash = account.cashCny
            liquidated.map { result ->
                val after = result.account.cashCny
                database.walletDao().upsert(
                    WalletEntity(Currency.CNY.name, after.minorUnits)
                )
                database.cashLedgerDao().insert(
                    CashLedgerEntity(
                        at = stamp,
                        currency = Currency.CNY.name,
                        kind = "FX_CLOSE",
                        amountMinor = after.minorUnits - previousCash.minorUnits,
                        balanceAfterMinor = after.minorUnits,
                        refOrderId = result.position.id
                    )
                )
                database.fxPositionDao().deleteById(result.position.id)
                previousCash = after
                FxTradeOutcome.Success(
                    message = result.message,
                    realizedPnl = result.realizedPnl,
                    stoppedOut = true
                )
            }
        }
    }

    override suspend fun exportCsv(): String {
        val builder = StringBuilder()
        builder.appendLine("type,id,symbol,side,quantity,price,fee,realized_pnl,status,time,detail")
        for (fill in database.fillDao().getAll()) {
            builder.appendLine(
                listOf(
                    "fill", fill.id, "${fill.market}:${fill.code}", fill.side, fill.quantity,
                    Money(fill.priceMinor).toDecimalString(),
                    Money(fill.feeMinor).toDecimalString(),
                    fill.realizedPnlMinor?.let { Money(it).toDecimalString() }.orEmpty(),
                    "FILLED", fill.filledAt, ""
                ).joinToString(",") { cell(it) }
            )
        }
        for (order in database.orderDao().getAll()) {
            builder.appendLine(
                listOf(
                    "order", order.id, "${order.market}:${order.code}", order.side, order.quantity,
                    order.filledPriceMinor?.let { Money(it).toDecimalString() }
                        ?: order.limitPriceMinor?.let { Money(it).toDecimalString() }.orEmpty(),
                    order.feeMinor?.let { Money(it).toDecimalString() }.orEmpty(),
                    "", order.status, order.createdAt, order.rejectReason.orEmpty()
                ).joinToString(",") { cell(it) }
            )
        }
        for (snapshot in database.snapshotDao().getAll()) {
            builder.appendLine(
                listOf(
                    "snapshot", snapshot.id, snapshot.day, "", "", "",
                    "", "", "SNAPSHOT", snapshot.takenAt,
                    "cashCny=${Money(snapshot.cashCnyMinor).toDecimalString()};" +
                        "cashUsd=${Money(snapshot.cashUsdMinor).toDecimalString()};" +
                        "totalCny=${snapshot.totalCnyMinor?.let { Money(it).toDecimalString() } ?: "-"}"
                ).joinToString(",") { cell(it) }
            )
        }
        for (position in database.fxPositionDao().getAll()) {
            val model = position.toModel() ?: continue
            builder.appendLine(
                listOf(
                    "fx_position", model.id, model.instrument.pair, model.side.name,
                    model.lotsText, model.openPrice.toDisplayString(), "",
                    model.realizedPnl.toDecimalString(), "OPEN",
                    model.openedAt,
                    "leverage=${model.leverage};margin=${model.margin.toDecimalString()};" +
                        "account=${model.accountCurrency.code}"
                ).joinToString(",") { cell(it) }
            )
        }
        return builder.toString()
    }

    // ------------------------------------------------------------- internals

    private fun buildAccount(
        wallets: List<WalletEntity>,
        positions: List<PositionEntity>,
        fills: List<FillEntity>
    ): AccountState {
        val defaults = settings.settings.value
        val cashCny = wallets.firstOrNull { it.currency == Currency.CNY.name }
            ?.let { Money(it.cashMinor) } ?: defaults.initialCashCny
        val cashUsd = wallets.firstOrNull { it.currency == Currency.USD.name }
            ?.let { Money(it.cashMinor) } ?: defaults.initialCashUsd
        val foreignCash = FxRates.FX_CURRENCIES.filter { it != Currency.USD }
            .mapNotNull { currency ->
                wallets.firstOrNull { it.currency == currency.name }
                    ?.let { currency to Money(it.cashMinor) }
            }.toMap()
        val realizedCnyMinor = fills.filter {
            it.side == OrderSide.SELL.name &&
                it.market == Market.ASHARE.name &&
                it.realizedPnlMinor != null
        }.sumOf { it.realizedPnlMinor ?: 0L }
        val realizedUsdMinor = fills.filter {
            it.side == OrderSide.SELL.name &&
                it.market == Market.US.name &&
                it.realizedPnlMinor != null
        }.sumOf { it.realizedPnlMinor ?: 0L }
        return AccountState(
            cashCny = cashCny,
            cashUsd = cashUsd,
            foreignCash = foreignCash,
            positions = positions.associate { it.toModel().symbol to it.toModel() },
            realizedPnlCny = Money(realizedCnyMinor),
            realizedPnlUsd = Money(realizedUsdMinor),
            realizedPnlHkd = Money.ZERO
        )
    }

    private suspend fun currentAccount(): AccountState = buildAccount(
        database.walletDao().getAll(),
        database.positionDao().getAll(),
        database.fillDao().getAll()
    )

    private suspend fun ensureWallets() {
        val dao = database.walletDao()
        val existing = dao.getAll().map { it.currency }.toSet()
        val defaults = settings.settings.value
        val initial = linkedMapOf(
            Currency.CNY to defaults.initialCashCny,
            Currency.USD to defaults.initialCashUsd,
            Currency.AUD to Money.ZERO,
            Currency.JPY to Money.ZERO,
            Currency.GBP to Money.ZERO
        )
        initial.forEach { (currency, amount) ->
            if (currency.name !in existing) {
                dao.upsert(WalletEntity(currency.name, amount.minorUnits))
            }
        }
    }

    /**
     * 外汇开/平仓的原子落账：CNY 钱包余额 + FX_OPEN/FX_CLOSE 流水 + 持仓增删，
     * 三者同一事务，避免“钱扣了仓没建”.
     */
    private suspend fun persistFxCashChange(
        before: Money,
        after: Money,
        at: Long,
        kind: String,
        positionId: Long,
        mutatePositions: suspend () -> Unit
    ) {
        database.withTransaction {
            database.walletDao().upsert(WalletEntity(Currency.CNY.name, after.minorUnits))
            database.cashLedgerDao().insert(
                CashLedgerEntity(
                    at = at,
                    currency = Currency.CNY.name,
                    kind = kind,
                    amountMinor = after.minorUnits - before.minorUnits,
                    balanceAfterMinor = after.minorUnits,
                    refOrderId = positionId
                )
            )
            mutatePositions()
        }
    }

    /** 主键用毫秒时间戳；同一毫秒内重复开仓时顺延，绝不覆盖已有持仓。 */
    private suspend fun nextFxPositionId(stamp: Long): Long {
        val used = database.fxPositionDao().getAll().mapTo(mutableSetOf()) { it.id }
        var candidate = if (stamp > 0L) stamp else System.currentTimeMillis()
        while (candidate in used) candidate += 1L
        return candidate
    }

    private suspend fun persistFilled(
        result: OrderResult.Filled,
        existingOrderId: Long?
    ): OrderResult.Filled {
        var storedOrder = result.order
        var storedFill = result.fill
        database.withTransaction {
            val orderId = if (existingOrderId != null) {
                database.orderDao().update(result.order.toEntity().copy(id = existingOrderId))
                existingOrderId
            } else {
                database.orderDao().insert(result.order.toEntity().copy(id = 0L))
            }
            storedOrder = result.order.copy(id = orderId)
            val fillId = database.fillDao().insert(
                result.fill.toEntity().copy(id = 0L, orderId = orderId)
            )
            storedFill = result.fill.copy(id = fillId, orderId = orderId)
            persistAccount(result.account)
            val currency = result.order.symbol.market.currency
            val grossMinor = result.fill.price.minorUnits * result.fill.quantity
            database.cashLedgerDao().insert(
                CashLedgerEntity(
                    at = result.fill.filledAt,
                    currency = currency.name,
                    kind = "TRADE_${result.order.side.name}",
                    amountMinor = grossMinor,
                    balanceAfterMinor = result.account.cashFor(currency).minorUnits,
                    refOrderId = orderId
                )
            )
        }
        return OrderResult.Filled(storedOrder, storedFill, result.account)
    }

    private suspend fun persistAccount(account: AccountState) {
        val walletDao = database.walletDao()
        walletDao.upsert(WalletEntity(Currency.CNY.name, account.cashCny.minorUnits))
        walletDao.upsert(WalletEntity(Currency.USD.name, account.cashUsd.minorUnits))
        FxRates.FX_CURRENCIES.filter { it != Currency.USD }.forEach { currency ->
            walletDao.upsert(
                WalletEntity(currency.name, account.cashFor(currency).minorUnits)
            )
        }
        val positionDao = database.positionDao()
        val kept = account.positions.keys.map { it.key }.toSet()
        account.positions.values.forEach { positionDao.upsert(it.toEntity()) }
        positionDao.getAll().map { it.symbolKey }.filter { it !in kept }.forEach {
            positionDao.delete(it)
        }
    }

    private fun cell(value: Any?): String {
        val text = value?.toString().orEmpty()
        return if (text.contains(',') || text.contains('"') || text.contains('\n')) {
            "\"" + text.replace("\"", "\"\"") + "\""
        } else {
            text
        }
    }
}
