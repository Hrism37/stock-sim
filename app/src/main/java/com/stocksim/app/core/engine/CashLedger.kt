package com.stocksim.app.core.engine

import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Money

/**
 * Cash arithmetic for a single wallet. The Room layer records the auditable
 * ledger entries; this helper keeps balance maths in Money.
 */
object CashLedger {
    fun debit(balance: Money, amount: Money): Money? =
        if (amount.minorUnits > balance.minorUnits) null else balance - amount

    fun credit(balance: Money, amount: Money): Money = balance + amount

    fun walletOf(
        currency: Currency,
        cashCny: Money,
        cashUsd: Money,
        foreignCash: Map<Currency, Money> = emptyMap()
    ): Money = when (currency) {
        Currency.USD -> cashUsd
        // 历史契约：CNY 与 HKD 共用 CNY 钱包（港股只做行情，不产生 HKD 交易）。
        Currency.CNY, Currency.HKD -> cashCny
        else -> foreignCash[currency] ?: Money.ZERO
    }
}
