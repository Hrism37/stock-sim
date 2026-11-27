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

    fun walletOf(currency: Currency, cashCny: Money, cashUsd: Money): Money =
        if (currency == Currency.USD) cashUsd else cashCny
}
