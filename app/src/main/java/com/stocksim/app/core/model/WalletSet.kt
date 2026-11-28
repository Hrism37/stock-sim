package com.stocksim.app.core.model

/**
 * 多币种钱包集合：每个币种一份 [Money]，默认缺失即 0。
 *
 * 这是 FX 模块的记账视图；股票侧 AccountState 仍保留 cashCny / cashUsd 字段以维持行为不变，
 * 通过 [AccountWallets] 扩展与它互转，不产生第二份真值。
 */
data class WalletSet(val balances: Map<Currency, Money> = emptyMap()) {

    fun get(currency: Currency): Money = balances[currency] ?: Money.ZERO

    fun cash(currency: Currency): Cash = Cash(currency, get(currency))

    fun with(currency: Currency, amount: Money): WalletSet =
        copy(balances = balances + (currency to amount))

    /** 在现有余额上加一笔（可为负）。 */
    fun add(currency: Currency, delta: Money): WalletSet = with(currency, get(currency) + delta)

    /** 非零币种，按 [Currency] 顺序输出，供 UI 展示。 */
    val nonZeroCurrencies: List<Currency>
        get() = Currency.entries.filter { get(it).isZero.not() }

    val totalCny: Money?
        get() {
            // 没有汇率上下文时不擅自折算：只有人民币钱包可以直接求和。
            val others = balances.keys.filter { it != Currency.CNY && get(it).isZero.not() }
            return if (others.isEmpty()) get(Currency.CNY) else null
        }

    companion object {
        fun initial(initialCashCny: Money, initialCashUsd: Money): WalletSet = WalletSet(
            mapOf(
                Currency.CNY to initialCashCny,
                Currency.USD to initialCashUsd,
                Currency.EUR to Money.ZERO,
                Currency.JPY to Money.ZERO,
                Currency.GBP to Money.ZERO,
                Currency.HKD to Money.ZERO,
                Currency.CHF to Money.ZERO,
                Currency.AUD to Money.ZERO
            )
        )
    }
}

/** AccountState 与 WalletSet 的互转视图（FX 模块用）。 */
fun AccountState.toWallets(): WalletSet {
    val balances = linkedMapOf(
        Currency.CNY to cashCny,
        Currency.USD to cashUsd
    )
    foreignCash.forEach { (currency, money) -> balances[currency] = money }
    return WalletSet(balances)
}

fun AccountState.walletCash(currency: Currency): Cash = Cash(currency, cashFor(currency))
