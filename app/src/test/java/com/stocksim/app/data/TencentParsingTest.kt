package com.stocksim.app.data

import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.FallbackQuoteProvider
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.data.provider.QuoteProvider
import com.stocksim.app.data.provider.tencent.TencentQuoteParsing
import com.stocksim.app.data.remote.GbkBody
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.nio.charset.Charset

/**
 * 全部用录制字符串，不打网络；覆盖 GBK 解码、三市场行情下标、K线/分时/搜索/汇率解析、
 * 以及“空价必须失败、绝不 0 填充”的红线。
 */
class TencentParsingTest {

    private val fetchedAt = 1_764_241_234_000L

    // ------------------------------------------------------------ 实时行情

    @Test
    fun ashareQuote_parsesChineseNameAndFields() {
        val text = ashareSample()
        val result = TencentQuoteParsing.parseQuotes(
            text, listOf(Symbol(Market.ASHARE, "600519")), fetchedAt
        )
        val success = result as ProviderResult.Success
        assertEquals(1, success.data.size)
        val quote = success.data.first()
        assertEquals("贵州茅台", quote.name)
        assertEquals(1472.36, quote.latestPrice, 1e-6)
        assertEquals(1469.00, quote.prevClose, 1e-6)
        assertEquals(3_980_800L, quote.volume) // 39808 手 × 100
        assertEquals(5_843_215_000.0, quote.amount!!, 1.0)
        assertEquals(0.23, quote.changePercent, 1e-6)
        assertEquals(1488.00, quote.high!!, 1e-6)
        assertEquals(1460.00, quote.low!!, 1e-6)
        assertEquals(8.9, quote.pb!!, 1e-6)
        assertEquals("2026-11-27 16:14:54", quote.timestamp)
        assertEquals(Currency.CNY, quote.currency)
        assertEquals(fetchedAt, quote.fetchedAt)
    }

    @Test
    fun gbkDecoding_keepsChineseNamesIntact() {
        val text = ashareSample()
        val bytes = text.toByteArray(Charset.forName("GBK"))
        val decoded = GbkBody.decode(bytes)
        assertTrue(decoded.contains("贵州茅台"))
        assertTrue(!decoded.contains("\uFFFD"))
        val result = TencentQuoteParsing.parseQuotes(
            decoded, listOf(Symbol(Market.ASHARE, "600519")), fetchedAt
        )
        assertEquals("贵州茅台", (result as ProviderResult.Success).data.first().name)
    }

    @Test
    fun usQuote_usesDateTimestampAndOffsets() {
        val text = usSample()
        val result = TencentQuoteParsing.parseQuotes(
            text, listOf(Symbol(Market.US, "AAPL")), fetchedAt
        )
        val quote = (result as ProviderResult.Success).data.first()
        assertEquals("苹果", quote.name)
        assertEquals(272.92, quote.latestPrice, 1e-6)
        assertEquals(12_850_000L, quote.volume)
        assertEquals(-0.71, quote.change, 1e-6)
        assertEquals(-0.26, quote.changePercent, 1e-6)
        assertEquals(273.400, quote.high!!, 1e-6)
        assertEquals(268.160, quote.low!!, 1e-6)
        assertEquals("2026-11-25 16:00:02", quote.timestamp)
        assertEquals(Currency.USD, quote.currency)
    }

    @Test
    fun hkQuote_parsesSlashTimestamp() {
        val text = hkSample()
        val result = TencentQuoteParsing.parseQuotes(
            text, listOf(Symbol(Market.HK, "00700")), fetchedAt
        )
        val quote = (result as ProviderResult.Success).data.first()
        assertEquals("腾讯控股", quote.name)
        assertEquals(617.5, quote.latestPrice, 1e-6)
        assertEquals(-0.24, quote.changePercent, 1e-6)
        assertEquals(12_500_000L, quote.volume)
        assertEquals("2026-11-27 16:08:07", quote.timestamp)
        assertEquals(Currency.HKD, quote.currency)
    }

    @Test
    fun emptyLatestPrice_isFailure_notZeroFilled() {
        val fields = MutableList(50) { "" }
        fields[0] = "1"
        fields[1] = "停牌股"
        fields[2] = "600000"
        fields[3] = "" // 最新价空
        fields[4] = "10.00"
        val text = "v_sh600000=\"" + fields.joinToString("~") + "\";"
        val result = TencentQuoteParsing.parseQuotes(
            text, listOf(Symbol(Market.ASHARE, "600000")), fetchedAt
        )
        assertTrue("空价必须 Failure，实际 $result", result is ProviderResult.Failure)
    }

    @Test
    fun unknownSymbolsAreFailure() {
        val result = TencentQuoteParsing.parseQuotes(
            "v_xxNOPE=\"1~x~\";", listOf(Symbol(Market.ASHARE, "600519")), fetchedAt
        )
        assertTrue(result is ProviderResult.Failure)
    }

    // ----------------------------------------------------------------- K线

    @Test
    fun kline_parsesAtLeastHundredCandles() {
        val rows = (1..120).joinToString(",") { index ->
            val day = "2026-" + ((index % 12) + 1).toString().padStart(2, '0') + "-" +
                ((index % 28) + 1).toString().padStart(2, '0')
            "[\"$day\",\"100.0\",\"101.0\",\"102.0\",\"99.0\",\"1000\"]"
        }
        val json = "{\"code\":0,\"data\":{\"sh600519\":{\"qfqday\":[$rows]}}}"
        val result = TencentQuoteParsing.parseKline(json, KlinePeriod.DAY, fetchedAt)
        val candles = (result as ProviderResult.Success).data
        assertEquals(120, candles.size)
        assertEquals(Candle("2026-02-02", 100.0, 101.0, 102.0, 99.0, 1000L), candles.first())
    }

    @Test
    fun usKline_usesPlainDayKey() {
        val json = "{\"code\":0,\"data\":{\"usAAPL.OQ\":{\"day\":[" +
            "[\"2026-11-25\",\"272.0\",\"272.92\",\"273.4\",\"268.16\",\"12850000\"]]}}}"
        val result = TencentQuoteParsing.parseKline(json, KlinePeriod.DAY, fetchedAt)
        val candles = (result as ProviderResult.Success).data
        assertEquals(1, candles.size)
        assertEquals(272.92, candles.first().close, 1e-6)
    }

    @Test
    fun klineWithErrorCode_isFailure() {
        val result = TencentQuoteParsing.parseKline("{\"code\":-1,\"data\":[]}", KlinePeriod.DAY, fetchedAt)
        assertTrue(result is ProviderResult.Failure)
    }

    // ---------------------------------------------------------------- 分时

    @Test
    fun intraday_parsesAtLeastHundredPoints() {
        val rows = (0 until 120).joinToString(",") { index ->
            "\"" + (930 + index) + " ${100 + index}.0 ${index + 1} ${(index + 1) * 100}.0\""
        }
        val json = "{\"data\":{\"sh600519\":{\"data\":{\"data\":[$rows]}}}}"
        val result = TencentQuoteParsing.parseIntraday(json, fetchedAt)
        val points = (result as ProviderResult.Success).data
        assertEquals(120, points.size)
        assertEquals(MinutePoint("09:30", 100.0, 1L, 100.0), points.first())
    }

    @Test
    fun minuteLine_parsesTimeAndCumulatives() {
        val point = TencentQuoteParsing.parseMinuteLine("0930 1469.99 491 72176509.00")
        assertNotNull(point)
        assertEquals("09:30", point!!.time)
        assertEquals(1469.99, point.price, 1e-6)
        assertEquals(491L, point.cumVolume)
        assertEquals(72176509.00, point.cumAmount, 1e-6)
    }

    // ---------------------------------------------------------------- 搜索

    @Test
    fun search_decodesUnicodeEscapesAndFiltersFunds() {
        val raw = """v_hint="sh~600519~\u8d35\u5dde\u8305\u53f0~gzmt~GP-A^sz~159915~\u521b\u4e1a\u677fETF~cybetf~JJ-ETF^sz~000001~\u5e73\u5b89\u94f6\u884c~payh~GP-A^sh~000001~\u4e0a\u8bc1\u6307\u6570~szzs~ZS""""
        val result = TencentQuoteParsing.parseSearch(raw, fetchedAt)
        val symbols = (result as ProviderResult.Success).data
        assertEquals(3, symbols.size)
        assertEquals(Symbol(Market.ASHARE, "600519"), symbols[0])
        assertEquals(Symbol(Market.ASHARE, "000001"), symbols[1])
        assertEquals(Symbol(Market.ASHARE, "sh000001"), symbols[2])
        assertTrue(symbols.none { it.code == "159915" }) // 基金被过滤
    }

    @Test
    fun searchNoHit_isEmpty() {
        val result = TencentQuoteParsing.parseSearch("v_hint=\"N\"", fetchedAt)
        assertTrue(result is ProviderResult.Empty)
    }

    // ----------------------------------------------------------------- 汇率

    @Test
    fun tencentFx_readsIndexThree() {
        val text = "v_whUSDCNY=\"1~美元人民币~USDCNY~6.6541~6.6540~6.6550~...\";"
        assertEquals(BigDecimal("6.6541"), TencentQuoteParsing.parseTencentFx(text))
    }

    @Test
    fun erApi_computesCrossRateForHkd() {
        val json = "{\"result\":\"success\",\"rates\":{\"CNY\":6.9,\"HKD\":7.8}}"
        val usd = TencentQuoteParsing.parseErApiRate(json, Currency.USD)
        assertEquals(BigDecimal("6.900000"), usd)
        val hkd = TencentQuoteParsing.parseErApiRate(json, Currency.HKD)
        assertEquals(0, BigDecimal("0.884615").compareTo(hkd))
        assertNull(TencentQuoteParsing.parseErApiRate("{\"result\":\"error\"}", Currency.USD))
    }

    // ------------------------------------------------- FallbackQuoteProvider

    @Test
    fun fallback_returnsStaleFromCacheWhenPrimaryFails() = runBlocking {
        val symbol = Symbol(Market.ASHARE, "600519")
        val cachedQuote = quote(symbol, fetchedNow = 1_000L)
        val provider = FallbackQuoteProvider(
            primary = FakeProvider(ProviderResult.Failure("网络断开")),
            cachedQuotes = { symbols -> mapOf(symbol to cachedQuote).filterKeys { it in symbols } },
            now = { 61_000L }
        )
        val result = provider.quotes(listOf(symbol))
        val stale = result as ProviderResult.Stale
        assertEquals(60_000L, stale.ageMillis)
        assertEquals("网络断开", stale.reason)
        assertEquals(cachedQuote, stale.data.first())
    }

    @Test
    fun fallback_passesPrimarySuccessThrough() = runBlocking {
        val symbol = Symbol(Market.ASHARE, "600519")
        val fresh = quote(symbol, fetchedNow = 50_000L)
        val provider = FallbackQuoteProvider(
            primary = FakeProvider(ProviderResult.Success(listOf(fresh), "fake", 50_000L)),
            cachedQuotes = { emptyMap() },
            now = { 60_000L }
        )
        val result = provider.quotes(listOf(symbol))
        assertTrue(result is ProviderResult.Success)
    }

    @Test
    fun fallback_returnsFailureWhenCacheEmpty() = runBlocking {
        val symbol = Symbol(Market.ASHARE, "600519")
        val provider = FallbackQuoteProvider(
            primary = FakeProvider(ProviderResult.Failure("网络断开")),
            cachedQuotes = { emptyMap() },
            now = { 60_000L }
        )
        assertTrue(provider.quotes(listOf(symbol)) is ProviderResult.Failure)
    }

    // --------------------------------------------------------------- 样本

    private fun ashareSample(): String {
        val fields = MutableList(50) { "" }
        fields[0] = "1"
        fields[1] = "贵州茅台"
        fields[2] = "600519"
        fields[3] = "1472.36"
        fields[4] = "1469.00"
        fields[5] = "1469.99"
        fields[6] = "39808"
        fields[30] = "20261127161454"
        fields[31] = "3.36"
        fields[32] = "0.23"
        fields[33] = "1488.00"
        fields[34] = "1460.00"
        fields[36] = "39808"
        fields[37] = "584321.5"
        fields[38] = "0.31"
        fields[39] = "22.5"
        fields[41] = "5843215000"
        fields[43] = "1849.2"
        fields[44] = "18495.0"
        fields[45] = "8.9"
        return "v_sh600519=\"" + fields.joinToString("~") + "\";"
    }

    private fun usSample(): String {
        val fields = MutableList(30) { "" }
        fields[0] = "200"
        fields[1] = "苹果"
        fields[2] = "AAPL"
        fields[3] = "272.92"
        fields[4] = "273.63"
        fields[5] = "272.00"
        fields[6] = "12850000"
        fields[20] = "2026-11-25 16:00:02"
        fields[21] = "-0.71"
        fields[22] = "-0.26"
        fields[23] = "273.400"
        fields[24] = "268.160"
        fields[25] = "USD"
        return "v_usAAPL=\"" + fields.joinToString("~") + "\";"
    }

    private fun hkSample(): String {
        val fields = MutableList(30) { "" }
        fields[0] = "100"
        fields[1] = "腾讯控股"
        fields[2] = "00700"
        fields[3] = "617.500"
        fields[4] = "619.000"
        fields[5] = "618.000"
        fields[6] = "12500000"
        fields[20] = "2026/11/27 16:08:07"
        fields[21] = "-1.500"
        fields[22] = "-0.24"
        fields[23] = "621.000"
        fields[24] = "613.500"
        fields[25] = "HKD"
        return "v_hk00700=\"" + fields.joinToString("~") + "\";"
    }

    private fun quote(symbol: Symbol, fetchedNow: Long): Quote = Quote(
        symbol = symbol,
        name = "贵州茅台",
        latestPrice = 1472.36,
        prevClose = 1469.00,
        fetchedAt = fetchedNow
    )

    private class FakeProvider(private val result: ProviderResult<List<Quote>>) : QuoteProvider {
        override val id: String = "fake"
        override suspend fun quotes(symbols: List<Symbol>): ProviderResult<List<Quote>> = result
        override suspend fun kline(
            symbol: Symbol,
            period: KlinePeriod,
            count: Int
        ): ProviderResult<List<Candle>> = ProviderResult.Failure("fake")
        override suspend fun intraday(symbol: Symbol): ProviderResult<List<MinutePoint>> =
            ProviderResult.Failure("fake")
        override suspend fun search(keyword: String): ProviderResult<List<Symbol>> =
            ProviderResult.Failure("fake")
        override suspend fun fxRate(target: Currency): ProviderResult<BigDecimal> =
            ProviderResult.Failure("fake")
    }
}
