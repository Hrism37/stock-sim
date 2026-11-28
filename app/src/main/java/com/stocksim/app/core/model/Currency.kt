package com.stocksim.app.core.model

/**
 * Currencies the simulated account can hold.
 *
 * [minorUnitScale] 是「1 个货币单位 = 多少最小单位」的小数位数：JPY 没有「分」，
 * scale = 0；其余法币 scale = 2。金额换算与展示必须走这个字段，禁止在各处写死 2。
 */
enum class Currency(
    val code: String,
    val symbol: String,
    val displayName: String,
    val minorUnitScale: Int
) {
    CNY("CNY", "¥", "人民币", 2),
    USD("USD", "$", "美元", 2),
    EUR("EUR", "€", "欧元", 2),
    JPY("JPY", "JP¥", "日元", 0),
    GBP("GBP", "£", "英镑", 2),
    HKD("HKD", "HK$", "港币", 2),
    CHF("CHF", "CHF", "瑞士法郎", 2),
    AUD("AUD", "A$", "澳元", 2);

    /** 兼容旧调用点（历史字段名）。新代码用 [minorUnitScale]。 */
    val scale: Int get() = minorUnitScale

    companion object {
        fun fromCode(code: String): Currency? = entries.firstOrNull { it.code.equals(code, ignoreCase = true) }
    }
}
