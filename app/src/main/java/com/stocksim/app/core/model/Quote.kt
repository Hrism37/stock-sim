package com.stocksim.app.core.model

/**
 * A realtime (or cached) quote. Prices stay Double because they come from market
 * data; convert with [Money.fromDouble] before any cash/position arithmetic.
 *
 * Nullable numeric fields mean "the upstream did not provide this value" and the
 * UI must render "—" for them. A quote with an invalid latest price is never
 * produced: the data layer emits ProviderResult.Failure instead.
 */
data class Quote(
    val symbol: Symbol,
    val name: String,
    val latestPrice: Double,
    val prevClose: Double,
    val open: Double? = null,
    val high: Double? = null,
    val low: Double? = null,
    val volume: Long = 0L,
    val amount: Double? = null,
    val turnoverRate: Double? = null,
    val pe: Double? = null,
    val pb: Double? = null,
    val marketCap: Double? = null,
    val floatMarketCap: Double? = null,
    val change: Double = 0.0,
    val changePercent: Double = 0.0,
    val currency: Currency = symbol.market.currency,
    val timestamp: String = "",
    val suspended: Boolean = false,
    val fetchedAt: Long = 0L
) {
    val isUp: Boolean get() = change > 0
    val isDown: Boolean get() = change < 0
}
