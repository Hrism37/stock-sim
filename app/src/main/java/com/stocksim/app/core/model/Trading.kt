package com.stocksim.app.core.model

enum class OrderSide(val label: String) { BUY("买入"), SELL("卖出") }

enum class OrderType(val label: String) { MARKET("市价"), LIMIT("限价") }

enum class OrderStatus(val label: String) {
    PENDING("待成交"),
    FILLED("已成交"),
    CANCELLED("已撤销"),
    REJECTED("已拒绝")
}

data class Order(
    val id: Long = 0L,
    val symbol: Symbol,
    val side: OrderSide,
    val quantity: Int,
    val orderType: OrderType,
    val limitPrice: Money?,
    val status: OrderStatus,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val filledPrice: Money? = null,
    val fee: Money? = null,
    val rejectReason: String? = null,
    val filledAt: Long? = null
)

data class Fill(
    val id: Long = 0L,
    val orderId: Long,
    val symbol: Symbol,
    val side: OrderSide,
    val quantity: Int,
    val price: Money,
    val fee: Money,
    val realizedPnl: Money?,
    val filledAt: Long
)

/**
 * A position. [costTotal] is the exact remaining cost basis in the symbol's
 * currency; average cost = costTotal / quantity (weighted-average method).
 * A position that was fully closed is reopened with a new [segmentId] so history
 * stays traceable.
 */
data class Position(
    val symbol: Symbol,
    val quantity: Int,
    val availableQuantity: Int,
    val costTotal: Money,
    val realizedPnl: Money,
    val openedAt: Long,
    val updatedAt: Long = openedAt,
    val segmentId: Long = 0L
) {
    val averageCost: Money get() = if (quantity <= 0) Money.ZERO else costTotal.divide(quantity)
    val marketCurrency: Currency get() = symbol.market.currency
}

data class PlaceOrderRequest(
    val symbol: Symbol,
    val side: OrderSide,
    val quantity: Int,
    val orderType: OrderType,
    val limitPrice: Money? = null
)

/** Cash + positions + realised P&L, split by wallet currency. */
data class AccountState(
    val cashCny: Money,
    val cashUsd: Money,
    /** USD 之外的各外币现金（AUD / JPY / GBP …），键为币种。 */
    val foreignCash: Map<Currency, Money> = emptyMap(),
    val positions: Map<Symbol, Position> = emptyMap(),
    val realizedPnlCny: Money = Money.ZERO,
    val realizedPnlUsd: Money = Money.ZERO,
    val realizedPnlHkd: Money = Money.ZERO
) {
    fun cashFor(currency: Currency): Money = when (currency) {
        Currency.CNY -> cashCny
        Currency.USD -> cashUsd
        Currency.HKD -> Money.ZERO
        else -> foreignCash[currency] ?: Money.ZERO
    }

    fun withCash(currency: Currency, amount: Money): AccountState = when (currency) {
        Currency.CNY -> copy(cashCny = amount)
        Currency.USD -> copy(cashUsd = amount)
        Currency.HKD -> this
        else -> copy(foreignCash = foreignCash + (currency to amount))
    }

    val cashAud: Money get() = cashFor(Currency.AUD)
    val cashJpy: Money get() = cashFor(Currency.JPY)
    val cashGbp: Money get() = cashFor(Currency.GBP)
}

/** One end-of-day equity snapshot for the asset curve. */
data class AccountSnapshot(
    val day: String,
    val takenAt: Long,
    val cashCny: Money,
    val cashUsd: Money,
    val marketValueCny: Money,
    val marketValueUsd: Money,
    /** Null when the USD/CNY rate is unavailable — the UI renders "—", never a fake 1:1 total. */
    val totalCny: Money?,
    val realizedPnlCny: Money = Money.ZERO,
    val realizedPnlUsd: Money = Money.ZERO,
    val id: Long = 0L
)
