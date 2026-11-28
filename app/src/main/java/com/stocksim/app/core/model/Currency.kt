package com.stocksim.app.core.model

/** Currencies the simulated account can hold. Each wallet keeps its own cash. */
enum class Currency(val code: String, val symbol: String, val scale: Int) {
    CNY("CNY", "¥", 2),
    USD("USD", "$", 2),
    HKD("HKD", "HK$", 2),
    AUD("AUD", "A$", 2),
    JPY("JPY", "JP¥", 2),
    GBP("GBP", "£", 2);

    companion object {
        fun fromCode(code: String): Currency? = entries.firstOrNull { it.code.equals(code, ignoreCase = true) }
    }
}
