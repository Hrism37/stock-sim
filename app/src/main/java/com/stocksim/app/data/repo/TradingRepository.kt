package com.stocksim.app.data.repo

import com.stocksim.app.core.engine.OrderResult
import com.stocksim.app.core.model.AccountSnapshot
import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Fill
import com.stocksim.app.core.model.FxPosition
import com.stocksim.app.core.model.FxPrice
import com.stocksim.app.core.model.FxRates
import com.stocksim.app.core.model.FxSide
import com.stocksim.app.core.model.FxTrade
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Order
import com.stocksim.app.core.model.PlaceOrderRequest
import com.stocksim.app.core.model.Position
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal

/**
 * 外汇保证金交易的结果。UI 只认这两种，文案直接展示 [Failure.message] / [Success.message]。
 *
 * [Success.realizedPnl] 为平仓已实现盈亏（开仓为 null）；
 * [Success.stoppedOut] 标记这笔记账来自强制平仓，UI 需要弹「已强平」提示。
 */
sealed interface FxTradeOutcome {
    /** 供 UI 与仓库层直接取文案，无需 when 分支。 */
    val message: String

    data class Success(
        override val message: String,
        val realizedPnl: Money?,
        val stoppedOut: Boolean = false
    ) : FxTradeOutcome

    data class Failure(override val message: String) : FxTradeOutcome
}

interface TradingRepository {
    fun observePositions(): Flow<List<Position>>

    fun observeOrders(): Flow<List<Order>>

    fun observeFills(): Flow<List<Fill>>

    fun observeAccount(): Flow<AccountState>

    suspend fun accountState(): AccountState

    suspend fun placeOrder(request: PlaceOrderRequest, quote: Quote): OrderResult

    suspend fun evaluatePendingOrders(quotes: Map<Symbol, Quote>): List<OrderResult>

    /**
     * 用历史行情结算挂单：每笔订单回看委托之后的分时/日线，判断是否在某个时点
     * 触及了限价（或开盘价），触及才成交，未触及继续挂单。
     */
    suspend fun evaluatePendingOrdersWithHistory(
        quotes: Map<Symbol, Quote>,
        history: suspend (Symbol, Order) -> PendingOrderHistory
    ): List<OrderResult>

    suspend fun cancelOrder(orderId: Long): Boolean

    /** Resets cash/positions/orders but keeps the historical export available. */
    suspend fun resetAccount()

    fun observeSnapshots(): Flow<List<AccountSnapshot>>

    suspend fun recordSnapshot(snapshot: AccountSnapshot)

    /** 手动调整现金余额（模拟入金/出金），返回给用户看的提示文案。 */
    suspend fun adjustCash(currency: Currency, delta: Money): String

    /** 用人民币买入或卖出外币（T+0、无杠杆），返回提示文案。 */
    suspend fun tradeFx(
        currency: Currency,
        buy: Boolean,
        foreignAmount: Money,
        rates: FxRates
    ): String

    fun observeFxTrades(): Flow<List<FxTrade>>

    /**
     * 按中间价开一笔外汇保证金持仓。
     *
     * [quoteToAccount] 是「报价币种 → CNY」的汇率，缺失时拒绝下单，绝不 1:1 折算。
     */
    suspend fun openFxPosition(
        pair: String,
        side: FxSide,
        microLots: Long,
        leverage: Int,
        midPrice: FxPrice,
        quoteToAccount: BigDecimal?
    ): FxTradeOutcome

    /** 按中间价平掉一笔持仓；缺汇率时拒绝，不做 1:1 折算。 */
    suspend fun closeFxPosition(
        id: Long,
        midPrice: FxPrice,
        quoteToAccount: BigDecimal?
    ): FxTradeOutcome

    fun observeFxPositions(): Flow<List<FxPosition>>

    /**
     * 保证金水平跌破强平线时逐笔平仓，返回每笔的记账结果。
     * [quotes] 键为 pair（如 "EURUSD"），[quoteToAccount] 为各币种→CNY 汇率。
     */
    suspend fun evaluateFxStopOut(
        quotes: Map<String, FxPrice>,
        quoteToAccount: Map<Currency, BigDecimal?>
    ): List<FxTradeOutcome>

    /** Exports the account history as CSV text (written via SAF by the UI). */
    suspend fun exportCsv(): String
}

/** 挂单结算所需的历史行情：当日分时 + 委托日之后的日线。 */
data class PendingOrderHistory(
    val intraday: List<MinutePoint> = emptyList(),
    val daily: List<Candle> = emptyList(),
    val fromDate: String? = null
)
