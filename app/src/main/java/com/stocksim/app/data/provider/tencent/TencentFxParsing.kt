package com.stocksim.app.data.provider.tencent

import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.FxInstruments
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * 腾讯外汇行情解析（wh 前缀代码，GBK 文本，`~` 分隔）。
 *
 * 实测字段（whUSDCNY，2026-12-05）：
 * ```
 * v_whUSDCNY="310~美元人民币~USDCNY~6.6640~0~20261205025956~6.6601~6.6570~6.6724~6.6570~6.6640~6.6650~0.0039~0.06~..."
 *                0     1        2     3      4          5        6      7      8      9     10     11     12      13
 * ```
 * 下标集中放在这里，禁止散落到 provider 里。
 */
object TencentFxParsing {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // ---- 实时报价字段下标（0 基）----
    private const val IDX_MARKET = 0
    private const val IDX_NAME = 1
    private const val IDX_CODE = 2
    private const val IDX_LAST = 3
    private const val IDX_TIME = 5
    private const val IDX_PREV_CLOSE = 6
    private const val IDX_OPEN = 7
    private const val IDX_HIGH = 8
    private const val IDX_LOW = 9
    private const val IDX_CHANGE = 12
    private const val IDX_CHANGE_PERCENT = 13

    fun codeFor(pair: String): String = "wh" + pair.uppercase()

    fun parseQuotes(text: String, fetchedAt: Long): Map<String, Quote> {
        val out = LinkedHashMap<String, Quote>()
        for (line in text.split(';')) {
            val start = line.indexOf('"')
            val end = line.lastIndexOf('"')
            if (start < 0 || end <= start) continue
            val body = line.substring(start + 1, end)
            if (body.isBlank()) continue
            val f = body.split('~')
            if (f.size <= IDX_CHANGE_PERCENT) continue
            val pair = f[IDX_CODE].trim().uppercase()
            val instrument = FxInstruments.fromPairOrNull(pair) ?: continue
            val last = f[IDX_LAST].trim().toDoubleOrNull()?.takeIf { it > 0.0 } ?: continue
            val prevClose = f[IDX_PREV_CLOSE].trim().toDoubleOrNull() ?: 0.0
            val symbol = Symbol(Market.FX, pair)
            out[pair] = Quote(
                symbol = symbol,
                name = f[IDX_NAME].trim().ifBlank { instrument.displayName },
                latestPrice = last,
                prevClose = prevClose,
                open = f[IDX_OPEN].trim().toDoubleOrNull(),
                high = f[IDX_HIGH].trim().toDoubleOrNull(),
                low = f[IDX_LOW].trim().toDoubleOrNull(),
                volume = 0L,
                amount = null,
                change = f[IDX_CHANGE].trim().toDoubleOrNull() ?: 0.0,
                changePercent = f[IDX_CHANGE_PERCENT].trim().toDoubleOrNull() ?: 0.0,
                timestamp = f[IDX_TIME].trim(),
                fetchedAt = fetchedAt,
                suspended = f[IDX_MARKET].trim() != "310"
            )
        }
        return out
    }

    /** fqkline 返回：day / week / month，每行 [日期, 开, 收, 高, 低, 成交量]。 */
    fun parseCandles(text: String, pair: String, period: KlinePeriod): List<Candle> {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        val code = codeFor(pair)
        val data = (root["data"] as? JsonObject)?.get(code) as? JsonObject ?: return emptyList()
        val keys = when (period) {
            KlinePeriod.DAY -> listOf("day", "qfqday")
            KlinePeriod.WEEK -> listOf("week", "qfqweek")
            KlinePeriod.MONTH -> listOf("month", "qfqmonth")
        }
        for (key in keys) {
            val rows = data[key] as? JsonArray ?: continue
            val candles = rows.mapNotNull { row ->
                val cells = row as? JsonArray ?: return@mapNotNull null
                if (cells.size < 6) return@mapNotNull null
                fun cell(i: Int): String = cells[i].toString().trim('"')
                val open = cell(1).toDoubleOrNull() ?: return@mapNotNull null
                val close = cell(2).toDoubleOrNull() ?: return@mapNotNull null
                val high = cell(3).toDoubleOrNull() ?: return@mapNotNull null
                val low = cell(4).toDoubleOrNull() ?: return@mapNotNull null
                Candle(
                    date = cell(0),
                    open = open,
                    close = close,
                    high = high,
                    low = low,
                    volume = cell(5).toDoubleOrNull()?.toLong() ?: 0L,
                    amount = null
                )
            }
            if (candles.isNotEmpty()) return candles.sortedBy { it.date }
        }
        return emptyList()
    }
}
