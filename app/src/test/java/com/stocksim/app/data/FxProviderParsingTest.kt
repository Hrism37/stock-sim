package com.stocksim.app.data

import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.FxQuoteProvider
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.data.provider.fx.FxRateParsing
import com.stocksim.app.data.provider.fx.YahooChartParsing
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import java.math.BigDecimal

/**
 * 第 8 轮：外汇数据源解析测试。
 *
 * 全部用「录制好的响应字符串」，不打真实网络（沿用 TencentParsingTest 的做法）。
 */
class FxProviderParsingTest {

    private val yahooQuote = """
        {"chart":{"result":[{"meta":{"currency":"USD","symbol":"USDJPY=X",
        "regularMarketPrice":152.341,"chartPreviousClose":152.05,
        "regularMarketTime":1700000000}}],"error":null}}
    """.trimIndent()

    private val yahooError = """{"chart":{"result":null,"error":{"code":"Not Found","description":"No data found"}}}"""

    @Test
    fun yahooQuoteParsesMidPreviousCloseAndTimestamp() {
        val quote = YahooChartParsing.parseQuote(yahooQuote)
        assertNotNull(quote)
        quote!!
        assertEquals(152.341, quote.mid, 1e-9)
        assertEquals(152.05, quote.prevClose, 1e-9)
        assertEquals(1700000000000L, quote.timestampMillis)
        val expectedPercent = (152.341 - 152.05) / 152.05 * 100.0
        assertEquals(expectedPercent, quote.changePercent, 1e-6)
    }

    @Test
    fun yahooJpyThreeDecimalsAreNotTruncated() {
        val quote = YahooChartParsing.parseQuote(yahooQuote)!!
        // 3 位小数必须原样保留；如果被截成 152.34 这里就会失败。
        assertEquals(152341L, (quote.mid * 1000).toLong())
        assertTrue(quote.mid != 152.34)
    }

    @Test
    fun yahooErrorPayloadReturnsNull() {
        assertNull(YahooChartParsing.parseQuote(yahooError))
        assertNull(YahooChartParsing.parseQuote("""{"chart":{"result":[],"error":null}}"""))
        assertNull(YahooChartParsing.parseQuote("not json at all"))
    }

    @Test
    fun yahooDailyCandlesParse() {
        val json = """
            {"chart":{"result":[{"meta":{"symbol":"USDJPY=X"},
            "timestamp":[1700000000,1700086400],
            "indicators":{"quote":[{"open":[151.0,152.0],"high":[153.0,154.0],
            "low":[150.0,151.0],"close":[152.0,153.5],"volume":[1000,2000]}]}}],"error":null}}
        """.trimIndent()
        val candles = YahooChartParsing.parseCandles(json, KlinePeriod.DAY)
        assertEquals(2, candles.size)
        assertEquals(152.0, candles[0].close, 1e-9)
        assertEquals(153.5, candles[1].close, 1e-9)
        assertEquals(2000L, candles[1].volume)
    }

    @Test
    fun yahooWeeklyAggregatesEverySevenDailyBars() {
        val timestamps = (0 until 14).joinToString(",") { (1700000000L + it * 86400L).toString() }
        val closes = (0 until 14).joinToString(",") { (150.0 + it).toString() }
        val opens = (0 until 14).joinToString(",") { (149.0 + it).toString() }
        val highs = (0 until 14).joinToString(",") { (151.0 + it).toString() }
        val lows = (0 until 14).joinToString(",") { (148.0 + it).toString() }
        val volumes = (0 until 14).joinToString(",") { "100" }
        val json = """{"chart":{"result":[{"meta":{},"timestamp":[$timestamps],
            "indicators":{"quote":[{"open":[$opens],"high":[$highs],"low":[$lows],
            "close":[$closes],"volume":[$volumes]}]}}],"error":null}}"""
        val week = YahooChartParsing.parseCandles(json, KlinePeriod.WEEK)
        assertEquals(2, week.size)
        assertEquals(156.0, week[0].close, 1e-9) // 第 1 周收盘 = 索引 6 的 close
    }

    @Test
    fun yahooIntradaySkipsNullClose() {
        val json = """
            {"chart":{"result":[{"meta":{"symbol":"EURUSD=X"},
            "timestamp":[1700000000,1700000060,1700000120],
            "indicators":{"quote":[{"close":[1.0712,1.0715,null],
            "volume":[10,20,30]}]}}],"error":null}}
        """.trimIndent()
        val points = YahooChartParsing.parseIntraday(json)
        assertEquals(2, points.size)
        assertEquals(1.0715, points[1].price, 1e-9)
        assertEquals(30L, points[1].cumVolume)
    }

    @Test
    fun intradayTimestampUsesNewYorkTimeZone() {
        // 2023-11-14T22:13:20Z 在纽约是 17:13（EST，UTC-5）；若按 UTC 或设备时区会得到别的值。
        assertEquals("2023-11-14 17:13", YahooChartParsing.formatTimestamp(1700000000000L))
    }

    @Test
    fun frankfurterLatestParsesPerUsdRates() {
        val json = """{"amount":1.0,"base":"USD","date":"2024-01-02",
            "rates":{"CNY":7.1,"JPY":150.5,"AUD":1.5,"GBP":0.79,"EUR":0.92,"CHF":0.87,"HKD":7.8}}"""
        val rates = FxRateParsing.parseFrankfurterLatest(json)!!
        assertEquals(0, rates.perUsd.getValue(Currency.CNY).compareTo(BigDecimal("7.1")))
        assertEquals(0, rates.perUsd.getValue(Currency.JPY).compareTo(BigDecimal("150.5")))
        assertEquals("2024-01-02", rates.date)
    }

    @Test
    fun crossRateConvertsForeignToCny() {
        val perUsd = mapOf(
            Currency.CNY to BigDecimal("7.0"),
            Currency.USD to BigDecimal("1.0"),
            Currency.JPY to BigDecimal("140")
        )
        val cny = FxRateParsing.crossToCny(perUsd)
        assertEquals(0, cny.getValue(Currency.USD).compareTo(BigDecimal("7.0")))
        assertEquals(0, cny.getValue(Currency.JPY).compareTo(BigDecimal("0.05")))
    }

    @Test
    fun crossCheckToleranceFlagsOutliers() {
        assertTrue(FxRateParsing.withinTolerance(BigDecimal("6.65"), BigDecimal("6.655")))
        assertTrue(!FxRateParsing.withinTolerance(BigDecimal("6.65"), BigDecimal("6.80")))
    }

    @Test
    fun erApiRequiresSuccessResult() {
        assertNotNull(
            FxRateParsing.parseErApi(
                """{"result":"success","rates":{"CNY":7.1,"JPY":150.0,"AUD":1.5,
                   "GBP":0.79,"EUR":0.92,"CHF":0.87,"HKD":7.8}}"""
            )
        )
        assertNull(FxRateParsing.parseErApi("""{"result":"error","rates":{}}"""))
    }

    @Test
    fun fawazLowercaseKeysAreMapped() {
        val json = """{"date":"2024-01-02","usd":{"cny":7.1,"jpy":150.0,"aud":1.5,
            "gbp":0.79,"eur":0.92,"chf":0.87,"hkd":7.8}}"""
        val rates = FxRateParsing.parseFawazLatest(json)!!
        assertEquals(0, rates.perUsd.getValue(Currency.CNY).compareTo(BigDecimal("7.1")))
        assertEquals(0, rates.perUsd.getValue(Currency.EUR).compareTo(BigDecimal("0.92")))
    }

    @Test
    fun frankfurterRangeParsesEachDate() {
        val json = """{"amount":1.0,"base":"USD","start_date":"2024-01-01","end_date":"2024-01-03",
            "rates":{"2024-01-01":{"CNY":7.1},"2024-01-02":{"CNY":7.2}}}"""
        val days = FxRateParsing.parseFrankfurterRange(json)
        assertEquals(2, days.size)
        assertEquals("2024-01-01", days[0].date)
        assertEquals(0, days[1].perUsd.getValue(Currency.CNY).compareTo(BigDecimal("7.2")))
    }

    @Test
    fun fxProviderSearchUsesLocalPairTable() = runBlocking {
        val provider = FxQuoteProvider()
        suspend fun hits(keyword: String): List<String> =
            when (val result = provider.search(keyword)) {
                is ProviderResult.Success -> result.data.map { it.code }
                else -> emptyList()
            }
        assertTrue(hits("usdjpy").contains("USDJPY"))
        assertTrue(hits("USD").contains("USDJPY"))
        assertTrue(hits("日元").contains("USDJPY"))
        assertTrue(hits("不存在的标的").isEmpty())
    }

    @Test
    fun fxProviderIgnoresNonFxSymbols() = runBlocking {
        val result = FxQuoteProvider().quotes(listOf(Symbol(Market.ASHARE, "600519")))
        assertTrue(result is ProviderResult.Empty)
    }
}
