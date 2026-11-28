package com.stocksim.app.core.engine

import com.stocksim.app.core.model.AccountState
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Fill
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.Order
import com.stocksim.app.core.model.Symbol
import java.math.BigDecimal

enum class RejectReason {
    MARKET_CLOSED,
    SUSPENDED,
    PRICE_LIMIT_UP,
    PRICE_LIMIT_DOWN,
    INVALID_LOT,
    INSUFFICIENT_CASH,
    INSUFFICIENT_POSITION,
    NO_QUOTE,
    INVALID_ORDER
}

sealed interface OrderResult {
    /** A market order filled immediately, or a limit order triggered by a refresh. */
    data class Filled(val order: Order, val fill: Fill, val account: AccountState) : OrderResult

    /** A limit order that is now resting and waiting for its trigger price. */
    data class Pending(val order: Order) : OrderResult

    /** Rejected with a user-displayable Chinese reason. */
    data class Rejected(val reason: RejectReason, val message: String) : OrderResult
}

data class PortfolioSummary(
    val cashCny: Money,
    val cashUsd: Money,
    val marketValueCny: Money,
    val marketValueUsd: Money,
    val costCny: Money,
    val costUsd: Money,
    val unrealizedPnlCny: Money,
    val unrealizedPnlUsd: Money,
    val realizedPnlCny: Money,
    val realizedPnlUsd: Money,
    /** Null when the USD/CNY rate is unavailable; the UI renders "—" for the total. */
    val totalCny: Money?,
    val totalReturnPercent: BigDecimal?,
    val fxUsdCny: BigDecimal?,
    /** USD 之外的外币现金。 */
    val foreignCash: Map<Currency, Money> = emptyMap(),
    /** 外币兑人民币汇率；任一有敞口的币种缺汇率时 totalCny 为 null。 */
    val fxRates: Map<Currency, BigDecimal?> = emptyMap()
)

enum class EquityRange(val label: String, val days: Int?) {
    WEEK("1周", 7),
    MONTH("1月", 30),
    QUARTER("3月", 90),
    ALL("全部", null)
}

data class EquityPoint(val day: String, val totalCny: Money?)

data class EquityCurve(val points: List<EquityPoint>)

data class EquityStats(
    val cumulativeReturnPercent: BigDecimal?,
    val maxDrawdownPercent: BigDecimal?,
    /** Only meaningful with at least 30 natural days of samples. */
    val annualizedPercent: BigDecimal?,
    val sampleDays: Int,
    val insufficientSample: Boolean
)

/** Placeholder for future dividend / split handling; intentionally not implemented. */
interface CorporateActionHandler {
    fun onCorporateAction(symbol: Symbol, effectiveDay: String)
}
