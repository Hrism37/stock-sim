package com.stocksim.app.core.model

import java.time.ZoneId

/** Supported markets. All market-time logic derives its zone from here. */
enum class Market(val displayName: String, val currency: Currency, val zoneId: ZoneId) {
    ASHARE("A股", Currency.CNY, ZoneId.of("Asia/Shanghai")),
    US("美股", Currency.USD, ZoneId.of("America/New_York")),
    HK("港股", Currency.HKD, ZoneId.of("Asia/Hong_Kong")),
    /** 外汇保证金市场：账户币种按 CNY 记账，时段按纽约时区（G-4）。 */
    FX("外汇", Currency.CNY, ZoneId.of("America/New_York"))
}

/** How up/down prices are coloured. Default follows the market (A股红涨、美股绿涨). */
enum class PriceColorMode { RED_UP, GREEN_UP, AUTO_BY_MARKET }
