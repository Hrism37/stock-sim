package com.stocksim.app.core.model

import java.time.ZoneId

/** Supported markets. All market-time logic derives its zone from here. */
enum class Market(val displayName: String, val currency: Currency, val zoneId: ZoneId) {
    ASHARE("A股", Currency.CNY, ZoneId.of("Asia/Shanghai")),
    US("美股", Currency.USD, ZoneId.of("America/New_York")),
    HK("港股", Currency.HKD, ZoneId.of("Asia/Hong_Kong"))
}

/** How up/down prices are coloured. Default follows the market (A股红涨、美股绿涨). */
enum class PriceColorMode { RED_UP, GREEN_UP, AUTO_BY_MARKET }
