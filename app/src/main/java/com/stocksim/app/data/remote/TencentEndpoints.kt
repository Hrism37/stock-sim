package com.stocksim.app.data.remote

import com.stocksim.app.core.model.KlinePeriod
import java.net.URLEncoder

/**
 * Tencent market-data endpoints. These are the only upstreams verified to work
 * (see docs/SPEC.md 附录 A: sina/yahoo/eastmoney/netease are 403/000), so they
 * are the single primary source; every failure path must surface as
 * ProviderResult.Failure instead of inventing a value.
 *
 * Everything is https: the manifest keeps usesCleartextTraffic=false and
 * https://qt.gtimg.cn was verified to answer 200 with GBK bodies.
 */
object TencentEndpoints {

    const val REALTIME = "https://qt.gtimg.cn/q="
    const val KLINE = "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get?param="
    const val MINUTE = "https://web.ifzq.gtimg.cn/appstock/app/minute/query?code="
    const val SEARCH = "https://smartbox.gtimg.cn/s3/?v=2&q="
    const val SEARCH_SUFFIX = "&t=all"
    const val FX_ER_API = "https://open.er-api.com/v6/latest/USD"

    /** 批量实时行情：一次请求拿多个标的（A股/美股/港股可混排）。 */
    fun realtime(codes: List<String>): String = REALTIME + codes.joinToString(",")

    /**
     * K线：param=sh600519,day,,,320,qfq。
     * 美股必须带交易所后缀（usAAPL.OQ），A股/港股不带。
     */
    fun kline(code: String, period: KlinePeriod, count: Int): String {
        val upstreamPeriod = when (period) {
            KlinePeriod.DAY -> "day"
            KlinePeriod.WEEK -> "week"
            KlinePeriod.MONTH -> "month"
        }
        return KLINE + code + "," + upstreamPeriod + ",,," + count.coerceIn(1, 800) + ",qfq"
    }

    fun minute(code: String): String = MINUTE + code

    fun search(keyword: String): String =
        SEARCH + URLEncoder.encode(keyword, "UTF-8") + SEARCH_SUFFIX

    /** 汇率走实时行情接口，例如 whUSDCNY。 */
    fun fx(pairCode: String): String = REALTIME + pairCode
}

/**
 * A股实时行情字段下标。
 *
 * 响应形如 `v_sh600519="1~贵州茅台~600519~1472.36~1469.00~..."`，按 `~` 切分后
 * 的下标语义（SPEC 附录 A 实测）。**美股/港股布局不同，禁止复用本表。**
 */
object AshareQuoteFields {
    const val MARKET = 0
    const val NAME = 1
    const val CODE = 2
    const val LAST = 3
    const val PREV_CLOSE = 4
    const val OPEN = 5
    /** 成交量（手）；1 手 = 100 股，入库前会换算成股。 */
    const val VOLUME_LOTS = 6
    /** 时间戳，形如 20261127161454。 */
    const val TIME = 30
    const val CHANGE = 31
    const val CHANGE_PERCENT = 32
    const val HIGH = 33
    const val LOW = 34
    /** 成交量（手）的第二个位置，优先用这个。 */
    const val VOLUME_LOTS_2 = 36
    /** 成交额（万元）。 */
    const val AMOUNT_WAN = 37
    const val TURNOVER_RATE = 38
    const val PE_TTM = 39
    /** 成交额（元），优先用这个。 */
    const val AMOUNT_YUAN = 41
    /** 流通市值（亿）。 */
    const val FLOAT_MARKET_CAP_YI = 43
    /** 总市值（亿）。 */
    const val MARKET_CAP_YI = 44
    const val PB = 45
}

/**
 * 美股实时行情（`v_usAAPL="200~苹果~AAPL~..."`）。
 *
 * 与 A 股相同的只有表头（名称/代码/最新价/昨收/今开/成交量）；时间戳是
 * "2026-11-25 16:00:02" 格式，且后面多出一个显式币种字段 "USD"。
 * 因此涨跌额/涨跌幅/最高/最低用「时间戳下标 + 偏移」解析，不写死绝对下标。
 */
object UsQuoteFields {
    const val NAME = 1
    const val CODE = 2
    const val LAST = 3
    const val PREV_CLOSE = 4
    const val OPEN = 5
    /** 成交量（股）。 */
    const val VOLUME_SHARES = 6
    /** 时间戳在这个下标之后出现，避免误把价格/量当成日期。 */
    const val TIME_SEARCH_FROM = 20
    const val CHANGE_OFFSET = 1
    const val CHANGE_PERCENT_OFFSET = 2
    const val HIGH_OFFSET = 3
    const val LOW_OFFSET = 4
    /** 时间戳后出现的显式币种字段。 */
    const val CURRENCY = "USD"
}

/**
 * 港股实时行情（`v_hk00700="100~腾讯控股~00700~..."`）。
 * 时间戳形如 "2026/11/27 16:08:07"（斜杠），其余相对偏移与美股一致。
 */
object HkQuoteFields {
    const val NAME = 1
    const val CODE = 2
    const val LAST = 3
    const val PREV_CLOSE = 4
    const val OPEN = 5
    /** 成交量（股）。 */
    const val VOLUME_SHARES = 6
    const val TIME_SEARCH_FROM = 20
    const val CHANGE_OFFSET = 1
    const val CHANGE_PERCENT_OFFSET = 2
    const val HIGH_OFFSET = 3
    const val LOW_OFFSET = 4
    const val CURRENCY = "HKD"
}

/**
 * 汇率行情（whUSDCNY / whHKDCNY）的字段下标。下标 3 是最新价，
 * 实测 whUSDCNY 为 6.6541。
 */
object FxQuoteFields {
    const val LAST = 3
}
