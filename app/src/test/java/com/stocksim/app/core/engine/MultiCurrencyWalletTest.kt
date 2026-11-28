package com.stocksim.app.core.engine

import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.Money
import com.stocksim.app.core.model.MoneyFormat
import com.stocksim.app.core.model.WalletSet
import com.stocksim.app.core.model.Cash
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MultiCurrencyWalletTest {

    @Test
    fun eightCurrenciesAreSupported() {
        assertEquals(8, Currency.entries.size)
        assertEquals(0, Currency.JPY.minorUnitScale)
        assertEquals(2, Currency.CNY.minorUnitScale)
        assertEquals("瑞士法郎", Currency.CHF.displayName)
    }

    @Test
    fun jpyMinorUnitsAreWholeYenNotHundredths() {
        // 1000 JPY 的 minorUnits 是 1000，而不是 100000
        assertEquals(1000L, Money.fromDecimal("1000", Currency.JPY).minorUnits)
        assertEquals("JP¥1,000", MoneyFormat.format(Money(1000), Currency.JPY))
        // 人民币仍是分
        assertEquals(100_000L, Money.fromDecimal("1000", Currency.CNY).minorUnits)
    }

    @Test
    fun walletSetStartsWithCnyAndUsdOnly() {
        val wallets = WalletSet.initial(Money(10_000_000), Money(1_000_000))
        assertEquals(Money(10_000_000), wallets.get(Currency.CNY))
        assertEquals(Money(1_000_000), wallets.get(Currency.USD))
        assertEquals(Money.ZERO, wallets.get(Currency.EUR))
        assertEquals(Money.ZERO, wallets.get(Currency.JPY))
        assertEquals(Money.ZERO, wallets.get(Currency.CHF))
        assertEquals(listOf(Currency.CNY, Currency.USD), wallets.nonZeroCurrencies)
    }

    @Test
    fun smallAmountsAccumulateWithoutOneCentErrorAcrossEightCurrencies() {
        var wallets = WalletSet.initial(Money.ZERO, Money.ZERO)
        repeat(1_000) {
            Currency.entries.forEach { currency -> wallets = wallets.add(currency, Money(1)) }
        }
        Currency.entries.forEach { currency ->
            assertEquals(Money(1_000), wallets.get(currency))
        }
    }

    @Test
    fun cashConvertsToCnyWithCurrencyScale() {
        // 1000 JPY × 0.0482 = 48.20 CNY（若误按分处理会变 0.482 CNY）
        assertEquals(Money(4_820), Cash(Currency.JPY, Money(1000)).toCny(java.math.BigDecimal("0.0482")))
        assertEquals(Money(710), Cash(Currency.USD, Money(100)).toCny(java.math.BigDecimal("7.10")))
    }

    @Test
    fun walletSetTotalCnyIsNullWhenForeignCashPresent() {
        val withUsd = WalletSet.initial(Money(10_000_000), Money(1_000_000))
        assertNull(withUsd.totalCny)
        assertEquals(Money(10_000_000), WalletSet.initial(Money(10_000_000), Money.ZERO).totalCny)
    }
}
