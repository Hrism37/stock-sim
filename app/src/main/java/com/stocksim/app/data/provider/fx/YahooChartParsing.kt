package com.stocksim.app.data.provider.fx

import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.FxInstruments
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Symbol
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Yahoo Finance chart v8 解析（外汇）。
 *
 * 字段路径（全部集中在这里，勿散落）：
 * ```
 * chart.error                                   -> 非空即失败
 * chart.result[0].meta.regularMarketPrice       -> 最新中间价 mid
 * chart.result[0].meta.chartPreviousClose       -> 上一收盘（算涨跌幅）
 * chart.result[0].meta.regularMarketTime        -> epoch 秒
 * chart.result[0].meta.currency                 -> 报价币种（JPY/USD/...）
 * chart.result[0].timestamp[]                   -> epoch 秒
 * chart.result[0].indicators.quote[0].{open,high,low,close,volume}[]
 * ```
 * 实测坑：最后一根未收盘 bar 的 close 可能是 null → 必须跳过，绝不渲染 0。
 */
object YahooChartParsing {

    private val json = Json { ignoreUnknownKeys = true }
    private val ZONE = ZoneId.of("America/New_York")
    private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZONE)
    private val MINUTE_FORMAT = DateTimeFormatter.ofPattern("HH:mm").withZone(ZONE)

    data class ChartQuote(
        val mid: Double,
        val prevClose: Double,
        val timestampMillis: Long,
        val changePercent: Double
    )

    fun parseQuote(text: String): ChartQuote? {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val chart = root["chart"] as? JsonObject ?: return null
        if (chart["error"] !is JsonNull) return null
        val result = (chart["result"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val meta = result["meta"] as? JsonObject ?: return null
        val mid = meta.double("regularMarketPrice") ?: return null
        if (!mid.isFinite() || mid <= 0.0) return null
        val prevClose = meta.double("chartPreviousClose") ?: mid
        val seconds = meta.long("regularMarketTime")
            ?: (result["timestamp"] as? JsonArray)?.lastOrNull()?.asLong()
            ?: return null
        val changePercent = if (prevClose > 0.0) (mid - prevClose) / prevClose * 100.0 else 0.0
        return ChartQuote(mid, prevClose, seconds * 1000L, changePercent)
    }

    /** 日/周/月线蜡烛；周/月由调用方本地聚合，这里只解析日线。 */
    fun parseCandles(text: String, period: KlinePeriod): List<Candle> {
        val raw = parseSeries(text) ?: return emptyList()
        return when (period) {
            KlinePeriod.DAY -> raw
            KlinePeriod.WEEK -> aggregate(raw, 7)
            KlinePeriod.MONTH -> aggregate(raw, 21)
        }
    }

    /** 分时：1m/5m 的 close 序列，累计成交量用 volume 累加。 */
    fun parseIntraday(text: String, limit: Int = 480): List<MinutePoint> {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        val result = root.result() ?: return emptyList()
        val timestamps = (result["timestamp"] as? JsonArray)?.mapNotNull { it.asLong() } ?: return emptyList()
        val quote = (result["indicators"] as? JsonObject)
            ?.let { it["quote"] as? JsonArray }
            ?.firstOrNull() as? JsonObject ?: return emptyList()
        val closes = (quote["close"] as? JsonArray) ?: return emptyList()
        val volumes = (quote["volume"] as? JsonArray)
        val points = ArrayList<MinutePoint>(timestamps.size)
        var cumVolume = 0L
        for (index in timestamps.indices) {
            val close = (closes.getOrNull(index) as? JsonPrimitive)?.doubleOrNull ?: continue
            if (!close.isFinite() || close <= 0.0) continue
            val volume = (volumes?.getOrNull(index) as? JsonPrimitive)?.longOrNull ?: 0L
            cumVolume += volume
            points += MinutePoint(
                time = MINUTE_FORMAT.format(Instant.ofEpochSecond(timestamps[index])),
                price = close,
                cumVolume = cumVolume,
                cumAmount = 0.0
            )
        }
        return if (points.size > limit) points.takeLast(limit) else points
    }

    private fun parseSeries(text: String): List<Candle>? {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val result = root.result() ?: return null
        val timestamps = (result["timestamp"] as? JsonArray) ?: return null
        val quote = (result["indicators"] as? JsonObject)
            ?.let { it["quote"] as? JsonArray }
            ?.firstOrNull() as? JsonObject ?: return null
        val opens = quote["open"] as? JsonArray ?: return null
        val highs = quote["high"] as? JsonArray ?: return null
        val lows = quote["low"] as? JsonArray ?: return null
        val closes = quote["close"] as? JsonArray ?: return null
        val volumes = quote["volume"] as? JsonArray
        val candles = ArrayList<Candle>(timestamps.size)
        for (index in timestamps.indices) {
            val ts = timestamps[index].asLong() ?: continue
            val open = opens.optDouble(index) ?: continue
            val high = highs.optDouble(index) ?: continue
            val low = lows.optDouble(index) ?: continue
            val close = closes.optDouble(index) ?: continue
            if (listOf(open, high, low, close).any { !it.isFinite() || it <= 0.0 }) continue
            val volume = (volumes?.getOrNull(index) as? JsonPrimitive)?.longOrNull ?: 0L
            candles += Candle(
                date = DATE_FORMAT.format(Instant.ofEpochSecond(ts)),
                open = open,
                close = close,
                high = high,
                low = low,
                volume = volume
            )
        }
        return candles
    }

    /** 周/月聚合：按固定根数滚动合并，保证不丢数据、不造数据。 */
    private fun aggregate(days: List<Candle>, size: Int): List<Candle> {
        if (size <= 1 || days.size <= size) return days
        val out = ArrayList<Candle>(days.size / size + 1)
        var index = 0
        while (index < days.size) {
            val chunk = days.subList(index, minOf(index + size, days.size))
            out += Candle(
                date = chunk.last().date,
                open = chunk.first().open,
                close = chunk.last().close,
                high = chunk.maxOf { it.high },
                low = chunk.minOf { it.low },
                volume = chunk.sumOf { it.volume }
            )
            index += size
        }
        return out
    }

    private fun JsonObject.result(): JsonObject? {
        val chart = this["chart"] as? JsonObject ?: return null
        if (chart["error"] !is JsonNull) return null
        return (chart["result"] as? JsonArray)?.firstOrNull() as? JsonObject
    }

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonElement.asLong(): Long? = (this as? JsonPrimitive)?.longOrNull

    private fun JsonArray.optDouble(index: Int): Double? =
        (getOrNull(index) as? JsonPrimitive)?.doubleOrNull

    /** 货币对符号 → Yahoo 代码（统一大写下划线？实测为 `USDJPY=X` 形态）。 */
    fun yahooCode(symbol: Symbol): String = symbol.code.trim().uppercase() + "=X"

    fun instrumentPair(symbol: Symbol): String? = FxInstruments.fromPairOrNull(symbol.code)?.pair

    /** 供测试与 UI 展示的时间戳格式（交易所时区，非设备时区）。 */
    fun formatTimestamp(epochMillis: Long): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZONE).format(Instant.ofEpochMilli(epochMillis))
}
