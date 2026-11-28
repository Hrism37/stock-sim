package com.stocksim.app.data.repo

import com.stocksim.app.core.engine.OrderResult
import com.stocksim.app.core.model.AccountSnapshot
import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Fill
import com.stocksim.app.core.model.FxRates
import com.stocksim.app.core.model.FxTrade
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.Order
import com.stocksim.app.core.model.PlaceOrderRequest
import com.stocksim.app.core.model.Position
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import kotlinx.coroutines.flow.Flow

interface TradingRepository {
    fun observePositions(): Flow<List<Position>>

    fun observeOrders(): Flow<List<Order>>

    fun observeFills(): Flow<List<Fill>>

    fun observeAccount(): Flow<AccountState>

    suspend fun accountState(): AccountState

    suspend fun placeOrder(request: PlaceOrderRequest, quote: Quote): OrderResult

    suspend fun evaluatePendingOrders(quotes: Map<Symbol, Quote>): List<OrderResult>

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

    /** Exports the account history as CSV text (written via SAF by the UI). */
    suspend fun exportCsv(): String
}
