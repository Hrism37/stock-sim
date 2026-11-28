package com.stocksim.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.stocksim.app.core.model.AccountSnapshot
import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Fill
import com.stocksim.app.core.model.FxTrade
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.Order
import com.stocksim.app.core.model.OrderSide
import com.stocksim.app.core.model.OrderStatus
import com.stocksim.app.core.model.OrderType
import com.stocksim.app.core.model.Position
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import java.math.BigDecimal

/** 实时行情缓存，主键是 Symbol.key，写入时带 fetchedAt 供 UI 显示“离线数据”。 */
@Entity(tableName = "quote_cache")
data class QuoteCacheEntity(
    @PrimaryKey val symbolKey: String,
    val market: String,
    val code: String,
    val name: String,
    val latestPrice: Double,
    val prevClose: Double,
    val open: Double?,
    val high: Double?,
    val low: Double?,
    val volume: Long,
    val amount: Double?,
    val turnoverRate: Double?,
    val pe: Double?,
    val pb: Double?,
    val marketCap: Double?,
    val floatMarketCap: Double?,
    val change: Double,
    val changePercent: Double,
    val currency: String,
    val timestamp: String,
    val suspended: Boolean,
    val fetchedAt: Long
)

/** K线缓存，主键 (symbol, period, date)，用于断网时回落日/周/月K。 */
@Entity(
    tableName = "kline_cache",
    primaryKeys = ["symbolKey", "period", "date"],
    indices = [Index(value = ["symbolKey", "period"])]
)
data class KlineCacheEntity(
    val symbolKey: String,
    val market: String,
    val code: String,
    val period: String,
    val date: String,
    val open: Double,
    val close: Double,
    val high: Double,
    val low: Double,
    val volume: Long,
    val amount: Double?,
    val fetchedAt: Long
)

/** 自选列表，顺序由 sortOrder 决定（空表时仓库植入默认自选）。 */
@Entity(tableName = "watchlist")
data class WatchlistEntity(
    @PrimaryKey val symbolKey: String,
    val market: String,
    val code: String,
    val sortOrder: Int,
    val addedAt: Long
)

/** 委托单；Money 一律存 minorUnits（分），市场/方向/类型/状态存枚举 name。 */
@Entity(tableName = "orders")
data class OrderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val market: String,
    val code: String,
    val side: String,
    val quantity: Int,
    val orderType: String,
    val limitPriceMinor: Long?,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long,
    val filledPriceMinor: Long?,
    val feeMinor: Long?,
    val rejectReason: String?,
    val filledAt: Long?
)

/** 成交记录，realizedPnlMinor 仅卖出时有值（已扣费的成本差）。 */
@Entity(tableName = "fills")
data class FillEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val orderId: Long,
    val market: String,
    val code: String,
    val side: String,
    val quantity: Int,
    val priceMinor: Long,
    val feeMinor: Long,
    val realizedPnlMinor: Long?,
    val filledAt: Long
)

/** 持仓，segmentId 标记一次连续持仓段（清仓后再买要换新段）。 */
@Entity(tableName = "positions")
data class PositionEntity(
    @PrimaryKey val symbolKey: String,
    val market: String,
    val code: String,
    val quantity: Int,
    val availableQuantity: Int,
    val costTotalMinor: Long,
    val realizedPnlMinor: Long,
    val openedAt: Long,
    val updatedAt: Long,
    val segmentId: Long
)

/** 现金钱包（人民币/美元两个币种），港股不设钱包（港股不支持模拟交易）。 */
@Entity(tableName = "wallets")
data class WalletEntity(
    @PrimaryKey val currency: String,
    val cashMinor: Long
)

/** 资金流水，只用来自查与导出，账户状态以 wallets + positions 为准。 */
@Entity(tableName = "cash_ledger")
data class CashLedgerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val at: Long,
    val currency: String,
    val kind: String,
    val amountMinor: Long,
    val balanceAfterMinor: Long,
    val refOrderId: Long?
)

/** 每日资产快照，一天一条（day 唯一），供资产曲线使用。 */
@Entity(tableName = "snapshots", indices = [Index(value = ["day"], unique = true)])
data class SnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val day: String,
    val takenAt: Long,
    val cashCnyMinor: Long,
    val cashUsdMinor: Long,
    val marketValueCnyMinor: Long,
    val marketValueUsdMinor: Long,
    val totalCnyMinor: Long?,
    val realizedPnlCnyMinor: Long,
    val realizedPnlUsdMinor: Long
)

// ---------------------------------------------------------------- mappers

private fun marketOf(raw: String): Market = Market.valueOf(raw)

fun QuoteCacheEntity.toModel(): Quote = Quote(
    symbol = Symbol(marketOf(market), code),
    name = name,
    latestPrice = latestPrice,
    prevClose = prevClose,
    open = open,
    high = high,
    low = low,
    volume = volume,
    amount = amount,
    turnoverRate = turnoverRate,
    pe = pe,
    pb = pb,
    marketCap = marketCap,
    floatMarketCap = floatMarketCap,
    change = change,
    changePercent = changePercent,
    currency = Currency.valueOf(currency),
    timestamp = timestamp,
    suspended = suspended,
    fetchedAt = fetchedAt
)

fun Quote.toCacheEntity(): QuoteCacheEntity = QuoteCacheEntity(
    symbolKey = symbol.key,
    market = symbol.market.name,
    code = symbol.code,
    name = name,
    latestPrice = latestPrice,
    prevClose = prevClose,
    open = open,
    high = high,
    low = low,
    volume = volume,
    amount = amount,
    turnoverRate = turnoverRate,
    pe = pe,
    pb = pb,
    marketCap = marketCap,
    floatMarketCap = floatMarketCap,
    change = change,
    changePercent = changePercent,
    currency = currency.name,
    timestamp = timestamp,
    suspended = suspended,
    fetchedAt = fetchedAt
)

fun KlineCacheEntity.toCandle(): Candle = Candle(
    date = date,
    open = open,
    close = close,
    high = high,
    low = low,
    volume = volume,
    amount = amount
)

fun Candle.toCacheEntity(
    symbol: Symbol,
    period: KlinePeriod,
    fetchedAt: Long
): KlineCacheEntity = KlineCacheEntity(
    symbolKey = symbol.key,
    market = symbol.market.name,
    code = symbol.code,
    period = period.name,
    date = date,
    open = open,
    close = close,
    high = high,
    low = low,
    volume = volume,
    amount = amount,
    fetchedAt = fetchedAt
)

fun WatchlistEntity.toSymbol(): Symbol = Symbol(marketOf(market), code)

fun OrderEntity.toModel(): Order = Order(
    id = id,
    symbol = Symbol(marketOf(market), code),
    side = OrderSide.valueOf(side),
    quantity = quantity,
    orderType = OrderType.valueOf(orderType),
    limitPrice = limitPriceMinor?.let { Money(it) },
    status = OrderStatus.valueOf(status),
    createdAt = createdAt,
    updatedAt = updatedAt,
    filledPrice = filledPriceMinor?.let { Money(it) },
    fee = feeMinor?.let { Money(it) },
    rejectReason = rejectReason,
    filledAt = filledAt
)

fun Order.toEntity(): OrderEntity = OrderEntity(
    id = id,
    market = symbol.market.name,
    code = symbol.code,
    side = side.name,
    quantity = quantity,
    orderType = orderType.name,
    limitPriceMinor = limitPrice?.minorUnits,
    status = status.name,
    createdAt = createdAt,
    updatedAt = updatedAt,
    filledPriceMinor = filledPrice?.minorUnits,
    feeMinor = fee?.minorUnits,
    rejectReason = rejectReason,
    filledAt = filledAt
)

fun FillEntity.toModel(): Fill = Fill(
    id = id,
    orderId = orderId,
    symbol = Symbol(marketOf(market), code),
    side = OrderSide.valueOf(side),
    quantity = quantity,
    price = Money(priceMinor),
    fee = Money(feeMinor),
    realizedPnl = realizedPnlMinor?.let { Money(it) },
    filledAt = filledAt
)

fun Fill.toEntity(): FillEntity = FillEntity(
    id = id,
    orderId = orderId,
    market = symbol.market.name,
    code = symbol.code,
    side = side.name,
    quantity = quantity,
    priceMinor = price.minorUnits,
    feeMinor = fee.minorUnits,
    realizedPnlMinor = realizedPnl?.minorUnits,
    filledAt = filledAt
)

fun PositionEntity.toModel(): Position = Position(
    symbol = Symbol(marketOf(market), code),
    quantity = quantity,
    availableQuantity = availableQuantity,
    costTotal = Money(costTotalMinor),
    realizedPnl = Money(realizedPnlMinor),
    openedAt = openedAt,
    updatedAt = updatedAt,
    segmentId = segmentId
)

fun Position.toEntity(): PositionEntity = PositionEntity(
    symbolKey = symbol.key,
    market = symbol.market.name,
    code = symbol.code,
    quantity = quantity,
    availableQuantity = availableQuantity,
    costTotalMinor = costTotal.minorUnits,
    realizedPnlMinor = realizedPnl.minorUnits,
    openedAt = openedAt,
    updatedAt = updatedAt,
    segmentId = segmentId
)

fun WalletEntity.toCurrency(): Currency = Currency.valueOf(currency)

fun SnapshotEntity.toModel(): AccountSnapshot = AccountSnapshot(
    day = day,
    takenAt = takenAt,
    cashCny = Money(cashCnyMinor),
    cashUsd = Money(cashUsdMinor),
    marketValueCny = Money(marketValueCnyMinor),
    marketValueUsd = Money(marketValueUsdMinor),
    totalCny = totalCnyMinor?.let { Money(it) },
    realizedPnlCny = Money(realizedPnlCnyMinor),
    realizedPnlUsd = Money(realizedPnlUsdMinor),
    id = id
)

fun AccountSnapshot.toEntity(): SnapshotEntity = SnapshotEntity(
    id = id,
    day = day,
    takenAt = takenAt,
    cashCnyMinor = cashCny.minorUnits,
    cashUsdMinor = cashUsd.minorUnits,
    marketValueCnyMinor = marketValueCny.minorUnits,
    marketValueUsdMinor = marketValueUsd.minorUnits,
    totalCnyMinor = totalCny?.minorUnits,
    realizedPnlCnyMinor = realizedPnlCny.minorUnits,
    realizedPnlUsdMinor = realizedPnlUsd.minorUnits
)

/** 模拟外汇成交（USD/CNY、AUD/CNY），只追加不修改。 */
@Entity(tableName = "fx_trades")
data class FxTradeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val at: Long,
    val currency: String,
    val buy: Boolean,
    val foreignMinor: Long,
    val cnyMinor: Long,
    val rate: String
)

fun FxTradeEntity.toModel(): FxTrade = FxTrade(
    id = id,
    at = at,
    currency = Currency.fromCode(currency) ?: Currency.USD,
    buy = buy,
    foreignAmount = Money(foreignMinor),
    cnyAmount = Money(cnyMinor),
    rate = runCatching { BigDecimal(rate) }.getOrDefault(BigDecimal.ONE)
)

fun FxTrade.toEntity(): FxTradeEntity = FxTradeEntity(
    id = id,
    at = at,
    currency = currency.name,
    buy = buy,
    foreignMinor = foreignAmount.minorUnits,
    cnyMinor = cnyAmount.minorUnits,
    rate = rate.stripTrailingZeros().toPlainString()
)

/* ---------------- 外汇行情缓存（第 8 轮） ---------------- */

/** 外汇对最新报价缓存。pair 如 "USDJPY"；mid 为中间价，bid/ask 由点差派生后落库。 */
@Entity(tableName = "fx_quotes")
data class FxQuoteEntity(
    @PrimaryKey val pair: String,
    val base: String,
    val quote: String,
    val displayName: String,
    val mid: Double,
    val prevClose: Double,
    val bid: Double,
    val ask: Double,
    val changePercent: Double,
    val timestampMillis: Long,
    val fetchedAt: Long
)

/** 外汇 K 线缓存：每个 (pair, period, date) 一行，重复写入用 REPLACE。 */
@Entity(
    tableName = "fx_klines",
    indices = [Index(value = ["pair", "period", "date"], unique = true)]
)
data class FxKlineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val pair: String,
    val period: String,
    val date: String,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Long,
    val fetchedAt: Long
)

/* ---------------- 价格触发线（买入线 / 止损线 / 止盈线） ---------------- */

@Entity(tableName = "conditional_orders")
data class ConditionalOrderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val symbolKey: String,
    val market: String,
    val code: String,
    val type: String,
    /** 触发价以十进制定点字符串保存：外汇 5 位、日元对 3 位小数不能被 Double 抹平。 */
    val triggerPrice: String,
    val quantity: Int,
    val status: String,
    val note: String?,
    val createdAt: Long,
    val triggeredAt: Long?
)
