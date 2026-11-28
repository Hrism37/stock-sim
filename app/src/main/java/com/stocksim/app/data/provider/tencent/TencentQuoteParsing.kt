package com.stocksim.app.data.provider.tencent

import com.stocksim.app.core.model.Candle
import com.stocksim.app.core.model.Currency
import com.stocksim.app.core.model.KlinePeriod
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.MinutePoint
import com.stocksim.app.core.model.Quote
import com.stocksim.app.core.model.Symbol
import com.stocksim.app.data.provider.ProviderResult
import com.stocksim.app.data.remote.AshareQuoteFields
import com.stocksim.app.data.remote.FxQuoteFields
import com.stocksim.app.data.remote.HkQuoteFields
import com.stocksim.app.data.remote.UsQuoteFields
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Pure parsers for every Tencent feed. Free of OkHttp/Android so the recorded
 * samples in TencentParsingTest run on the JVM.
 *
 * 红线：非法/空最新价一律产 Failure，绝不 0 填充；非必需指标保持 null，让 UI 渲染 "—"。
 */
object TencentQuoteParsing {

    const val PROVIDER_ID = "tencent"

    private val ASSIGNMENT = Regex("v_([A-Za-z0-9_.]+)=\"([^\"]*)\"")
    private val HINT = Regex("v_hint=\"([^\"]*)\"")
    private val DATE_TIME = Regex("""\d{4}[-/]\d{2}[-/]\d{2}\s+\d{2}:\d{2}:\d{2}""")
    private val COMPACT_DATE_TIME = Regex("""\d{14}""")
    private val WHITESPACE = Regex("""\s+""")

    sealed interface ParseResult {
        data class Ok(val quote: Quote) : ParseResult
        data class Err(val reason: String) : ParseResult
    }

    // ---------------------------------------------------------------- quotes

    /**
     * Parses a batch answer like
     * `v_sh600519="1~贵州茅台~...";` `v_usAAPL="200~苹果~...";`.
     *
     * Symbols the upstream cannot price are dropped from a partial success — the
     * returned map simply has no entry for them, and the UI renders "—". Only
     * when nothing at all is parseable do we return Failure.
     */
    fun parseQuotes(
        text: String,
        symbols: List<Symbol>,
        fetchedAt: Long
    ): ProviderResult<List<Quote>> {
        if (symbols.isEmpty()) return ProviderResult.Empty("没有需要查询的标的")
        val byProviderCode = HashMap<String, Symbol>(symbols.size)
        symbols.forEach { byProviderCode[it.tencentRealtimeCode().lowercase()] = it }

        val parsed = LinkedHashMap<Symbol, Quote>()
        val failures = ArrayList<String>(2)
        ASSIGNMENT.findAll(text).forEach { match ->
            val key = match.groupValues[1].lowercase()
            val symbol = byProviderCode[key] ?: return@forEach
            val fields = match.groupValues[2].split('~')
            when (val result = parseQuote(symbol, fields, fetchedAt)) {
                is ParseResult.Ok -> parsed[symbol] = result.quote
                is ParseResult.Err -> failures += result.reason
            }
        }
        return when {
            parsed.isNotEmpty() -> ProviderResult.Success(
                symbols.mapNotNull { parsed[it] },
                PROVIDER_ID,
                fetchedAt
            )
            failures.isNotEmpty() -> ProviderResult.Failure(failures.first())
            else -> ProviderResult.Failure("行情响应中没有可识别的标的")
        }
    }

    fun parseQuote(symbol: Symbol, fields: List<String>, fetchedAt: Long): ParseResult =
        when (symbol.market) {
            Market.ASHARE -> parseAshareQuote(symbol, fields, fetchedAt)
            Market.US -> parseUsQuote(symbol, fields, fetchedAt)
            Market.HK -> parseHkQuote(symbol, fields, fetchedAt)
            // 腾讯源不提供外汇行情，外汇走 FxQuoteProvider（第 8 轮）
            Market.FX -> ParseResult.Err("腾讯源不提供外汇行情")
        }

    /** A股：下标固定，见 [AshareQuoteFields]；成交量单位为手，转成股。 */
    private fun parseAshareQuote(
        symbol: Symbol,
        f: List<String>,
        fetchedAt: Long
    ): ParseResult {
        if (f.size <= AshareQuoteFields.PB) {
            return ParseResult.Err("A股行情字段不足（${symbol.code}）")
        }
        val name = f[AshareQuoteFields.NAME].trim().ifBlank { symbol.code }
        val latest = f.number(AshareQuoteFields.LAST)
        if (latest == null || latest <= 0.0) {
            return ParseResult.Err("$name（${symbol.code}）最新价缺失，行情无效")
        }
        val prevClose = f.number(AshareQuoteFields.PREV_CLOSE) ?: 0.0
        val change = f.number(AshareQuoteFields.CHANGE) ?: (latest - prevClose)
        val changePercent = f.number(AshareQuoteFields.CHANGE_PERCENT)
            ?: if (prevClose > 0.0) (latest - prevClose) / prevClose * 100.0 else 0.0
        val volumeLots = f.number(AshareQuoteFields.VOLUME_LOTS_2)
            ?: f.number(AshareQuoteFields.VOLUME_LOTS)
        val amount = f.positive(AshareQuoteFields.AMOUNT_YUAN)
            ?: f.positive(AshareQuoteFields.AMOUNT_WAN)?.times(10_000.0)
        val timeIndex = AshareQuoteFields.TIME
            .takeIf { index -> f.getOrNull(index)?.let { isTimestamp(it) } == true }
            ?: findTimeIndex(f, 20)
        return ParseResult.Ok(
            Quote(
                symbol = symbol,
                name = name,
                latestPrice = latest,
                prevClose = prevClose,
                open = f.positive(AshareQuoteFields.OPEN),
                high = f.positive(AshareQuoteFields.HIGH),
                low = f.positive(AshareQuoteFields.LOW),
                volume = volumeLots?.times(100.0)?.toLong() ?: 0L,
                amount = amount,
                turnoverRate = f.positive(AshareQuoteFields.TURNOVER_RATE),
                pe = f.number(AshareQuoteFields.PE_TTM),
                pb = f.positive(AshareQuoteFields.PB),
                marketCap = f.positive(AshareQuoteFields.MARKET_CAP_YI)?.times(100_000_000.0),
                floatMarketCap = f.positive(AshareQuoteFields.FLOAT_MARKET_CAP_YI)
                    ?.times(100_000_000.0),
                change = change,
                changePercent = changePercent,
                timestamp = normalizeTimestamp(timeIndex?.let { f[it] }.orEmpty()),
                suspended = false,
                fetchedAt = fetchedAt
            )
        )
    }

    /** 美股：时间戳形如 "2026-11-25 16:00:02"，涨跌/高低按时间戳下标偏移解析。 */
    private fun parseUsQuote(
        symbol: Symbol,
        f: List<String>,
        fetchedAt: Long
    ): ParseResult {
        if (f.size < UsQuoteFields.TIME_SEARCH_FROM) {
            return ParseResult.Err("美股行情字段不足（${symbol.code}）")
        }
        val name = f.getOrNull(UsQuoteFields.NAME)?.trim()?.ifBlank { symbol.code } ?: symbol.code
        val latest = f.number(UsQuoteFields.LAST)
        if (latest == null || latest <= 0.0) {
            return ParseResult.Err("$name（${symbol.code}）最新价缺失，行情无效")
        }
        val timeIndex = findTimeIndex(f, UsQuoteFields.TIME_SEARCH_FROM)
            ?: return ParseResult.Err("$name（${symbol.code}）缺少行情时间戳，行情无效")
        val prevClose = f.number(UsQuoteFields.PREV_CLOSE) ?: 0.0
        val change = f.number(timeIndex + UsQuoteFields.CHANGE_OFFSET) ?: (latest - prevClose)
        val changePercent = f.number(timeIndex + UsQuoteFields.CHANGE_PERCENT_OFFSET)
            ?: if (prevClose > 0.0) (latest - prevClose) / prevClose * 100.0 else 0.0
        return ParseResult.Ok(
            Quote(
                symbol = symbol,
                name = name,
                latestPrice = latest,
                prevClose = prevClose,
                open = f.positive(UsQuoteFields.OPEN),
                high = f.positive(timeIndex + UsQuoteFields.HIGH_OFFSET),
                low = f.positive(timeIndex + UsQuoteFields.LOW_OFFSET),
                volume = f.number(UsQuoteFields.VOLUME_SHARES)?.toLong() ?: 0L,
                amount = null,
                change = change,
                changePercent = changePercent,
                timestamp = normalizeTimestamp(f[timeIndex]),
                suspended = false,
                fetchedAt = fetchedAt
            )
        )
    }

    /** 港股：时间戳形如 "2026/11/27 16:08:07"（斜杠），偏移同美股。 */
    private fun parseHkQuote(
        symbol: Symbol,
        f: List<String>,
        fetchedAt: Long
    ): ParseResult {
        if (f.size < HkQuoteFields.TIME_SEARCH_FROM) {
            return ParseResult.Err("港股行情字段不足（${symbol.code}）")
        }
        val name = f.getOrNull(HkQuoteFields.NAME)?.trim()?.ifBlank { symbol.code } ?: symbol.code
        val latest = f.number(HkQuoteFields.LAST)
        if (latest == null || latest <= 0.0) {
            return ParseResult.Err("$name（${symbol.code}）最新价缺失，行情无效")
        }
        val timeIndex = findTimeIndex(f, HkQuoteFields.TIME_SEARCH_FROM)
            ?: return ParseResult.Err("$name（${symbol.code}）缺少行情时间戳，行情无效")
        val prevClose = f.number(HkQuoteFields.PREV_CLOSE) ?: 0.0
        val change = f.number(timeIndex + HkQuoteFields.CHANGE_OFFSET) ?: (latest - prevClose)
        val changePercent = f.number(timeIndex + HkQuoteFields.CHANGE_PERCENT_OFFSET)
            ?: if (prevClose > 0.0) (latest - prevClose) / prevClose * 100.0 else 0.0
        return ParseResult.Ok(
            Quote(
                symbol = symbol,
                name = name,
                latestPrice = latest,
                prevClose = prevClose,
                open = f.positive(HkQuoteFields.OPEN),
                high = f.positive(timeIndex + HkQuoteFields.HIGH_OFFSET),
                low = f.positive(timeIndex + HkQuoteFields.LOW_OFFSET),
                volume = f.number(HkQuoteFields.VOLUME_SHARES)?.toLong() ?: 0L,
                amount = null,
                change = change,
                changePercent = changePercent,
                timestamp = normalizeTimestamp(f[timeIndex]),
                suspended = false,
                fetchedAt = fetchedAt
            )
        )
    }

    // ----------------------------------------------------------------- kline

    /**
     * K线 JSON：`{"code":0,"data":{"sh600519":{"qfqday":[[date,open,close,high,low,volume],...]}}}`。
     * A股/港股用 qfqday/qfqweek/qfqmonth，美股实测是 day/week/month（无 qfq 前缀），
     * 所以按候选 key 依次尝试，取到第一个非空数组。
     */
    fun parseKline(
        text: String,
        period: KlinePeriod,
        fetchedAt: Long
    ): ProviderResult<List<Candle>> {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: return ProviderResult.Failure("K线响应不是合法 JSON")
        val code = root["code"]?.asString()
        if (code != null && code != "0") {
            return ProviderResult.Failure("K线接口返回错误码 $code")
        }
        val data = root["data"]?.asObject()
            ?: return ProviderResult.Failure("K线响应缺少 data")
        if (data.isEmpty()) return ProviderResult.Failure("K线响应没有标的节点")

        val periodKey = when (period) {
            KlinePeriod.DAY -> "day"
            KlinePeriod.WEEK -> "week"
            KlinePeriod.MONTH -> "month"
        }
        val candidates = listOf("qfq$periodKey", periodKey)
        for (node in data.values) {
            val obj = node.asObject() ?: continue
            for (key in candidates) {
                val array = runCatching { obj[key] }.getOrNull()?.asArray() ?: continue
                val candles = array.mapNotNull { parseCandleRow(it) }
                if (candles.isNotEmpty()) {
                    return ProviderResult.Success(candles, PROVIDER_ID, fetchedAt)
                }
            }
        }
        return ProviderResult.Failure("K线数据缺失（期望 key: ${candidates.joinToString()}）")
    }

    private fun parseCandleRow(element: JsonElement): Candle? {
        val row = element.asArray() ?: return null
        if (row.size < 6) return null
        val date = row[0].asString()?.trim().orEmpty()
        if (date.isEmpty()) return null
        val open = row[1].asDouble() ?: return null
        val close = row[2].asDouble() ?: return null
        val high = row[3].asDouble() ?: return null
        val low = row[4].asDouble() ?: return null
        if (open <= 0.0 || close <= 0.0 || high <= 0.0 || low <= 0.0) return null
        if (high < low) return null
        return Candle(
            date = date,
            open = open,
            close = close,
            high = high,
            low = low,
            volume = row[5].asDouble()?.toLong() ?: 0L,
            amount = row.getOrNull(6)?.asDouble()
        )
    }

    // -------------------------------------------------------------- intraday

    /** 分时：`data.<code>.data.data` 是 ["0930 1469.99 491 72176509.00", ...]。 */
    fun parseIntraday(
        text: String,
        fetchedAt: Long
    ): ProviderResult<List<MinutePoint>> {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: return ProviderResult.Failure("分时响应不是合法 JSON")
        val data = root["data"]?.asObject()
            ?: return ProviderResult.Failure("分时响应缺少 data")
        for (node in data.values) {
            val body = node.asObject()?.get("data")?.asObject() ?: continue
            val rows = body["data"]?.asArray() ?: continue
            val points = rows.mapNotNull { row -> row.asString()?.let(::parseMinuteLine) }
            if (points.isNotEmpty()) {
                return ProviderResult.Success(points, PROVIDER_ID, fetchedAt)
            }
        }
        return ProviderResult.Failure("分时数据缺失")
    }

    fun parseMinuteLine(line: String): MinutePoint? {
        val parts = line.trim().split(WHITESPACE).filter { it.isNotEmpty() }
        if (parts.size < 2) return null
        val price = parts[1].toDoubleOrNull() ?: return null
        if (price <= 0.0) return null
        return MinutePoint(
            time = normalizeMinuteTime(parts[0]),
            price = price,
            cumVolume = parts.getOrNull(2)?.toDoubleOrNull()?.toLong() ?: 0L,
            cumAmount = parts.getOrNull(3)?.toDoubleOrNull() ?: 0.0
        )
    }

    // ---------------------------------------------------------------- search

    /**
     * 搜索：`v_hint="sh~600519~贵州茅台~gzmt~GP-A^..."`，中文是 \uXXXX 转义；
     * 只保留股票(GP-*)与指数(ZS)，过滤掉场内基金(JJ)/债券(ZQ)等。
     */
    fun parseSearch(text: String, fetchedAt: Long): ProviderResult<List<Symbol>> {
        val decoded = decodeUnicodeEscapes(text)
        val hint = HINT.find(decoded)?.groupValues?.get(1)
            ?: return ProviderResult.Failure("搜索响应缺少 v_hint")
        if (hint.isBlank() || hint.trim() == "N") {
            return ProviderResult.Empty("未找到相关标的")
        }
        val results = LinkedHashSet<Symbol>()
        hint.split('^').forEach { entry ->
            val parts = entry.split('~')
            if (parts.size < 5) return@forEach
            val type = parts[4].trim().uppercase()
            val supported = type.startsWith("GP") || type.startsWith("ZS")
            if (!supported) return@forEach
            val symbol = if (type.startsWith("ZS")) {
                // 指数需要带市场前缀（sh000001），否则会被当作个股代码并与 sz000001 去重冲突。
                val market = when (parts[0].trim().lowercase()) {
                    "sh" -> Market.ASHARE
                    "sz" -> Market.ASHARE
                    "hk" -> Market.HK
                    "us" -> Market.US
                    else -> return@forEach
                }
                Symbol(market, parts[0].trim().lowercase() + parts[1].trim())
            } else {
                symbolFromProviderHint(parts[0], parts[1]) ?: return@forEach
            }
            results += symbol
        }
        return if (results.isEmpty()) {
            ProviderResult.Empty("未找到相关标的")
        } else {
            ProviderResult.Success(results.take(20).toList(), PROVIDER_ID, fetchedAt)
        }
    }

    /** 把 `\u8d35\u5dde` 转成中文；smartbox 的 hint 用这个转义中文。 */
    fun decodeUnicodeEscapes(text: String): String {
        if (!text.contains("\\u")) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 5 < text.length && text[i + 1] == 'u') {
                val code = text.substring(i + 2, i + 6).toIntOrNull(16)
                if (code != null) {
                    out.append(code.toChar())
                    i += 6
                    continue
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    // -------------------------------------------------------------------- fx

    /** 腾讯汇率行情（whUSDCNY）：下标 3 是最新价，例如 6.6541。 */
    fun parseTencentFx(text: String): BigDecimal? {
        val fields = ASSIGNMENT.find(text)?.groupValues?.get(2)?.split('~') ?: return null
        val raw = fields.getOrNull(FxQuoteFields.LAST)?.trim()
            ?.takeIf { it.isNotEmpty() && it != "-" } ?: return null
        return raw.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
    }

    /**
     * open.er-api.com 备份源：USD 为基准，返回 1 target 值多少 CNY。
     * HKD 用 CNY/HKD 交叉汇率，保留 6 位；任何缺失都返回 null，绝不 1:1。
     */
    fun parseErApiRate(text: String, target: Currency): BigDecimal? {
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: return null
        if (!root["result"]?.asString().equals("success", ignoreCase = true)) return null
        val rates = root["rates"]?.asObject() ?: return null
        val cnyPerUsd = rates["CNY"]?.asDouble()?.toBigDecimal()?.takeIf { it.signum() > 0 }
            ?: return null
        return when (target) {
            Currency.CNY -> BigDecimal.ONE
            Currency.USD -> cnyPerUsd.setScale(6, RoundingMode.HALF_UP)
            else -> {
                // 交叉汇率：CNY/USD ÷ 目标币/USD = 1 目标币兑多少 CNY。
                val perUsd = rates[target.code]?.asDouble()?.toBigDecimal()
                    ?.takeIf { it.signum() > 0 } ?: return null
                cnyPerUsd.divide(perUsd, 6, RoundingMode.HALF_UP)
            }
        }
    }

    // --------------------------------------------------------------- helpers

    private fun List<String>.number(index: Int): Double? {
        val raw = getOrNull(index)?.trim() ?: return null
        if (raw.isEmpty() || raw == "-" || raw == "--") return null
        return raw.toDoubleOrNull()
    }

    private fun List<String>.positive(index: Int): Double? {
        val value = number(index) ?: return null
        return if (value > 0.0) value else null
    }

    private fun isTimestamp(raw: String): Boolean {
        val value = raw.trim()
        return DATE_TIME.matches(value) || COMPACT_DATE_TIME.matches(value)
    }

    private fun findTimeIndex(fields: List<String>, from: Int): Int? {
        for (i in from until fields.size) {
            if (isTimestamp(fields[i])) return i
        }
        return null
    }

    /** 统一时间戳展示：14 位变 "yyyy-MM-dd HH:mm:ss"，斜杠日期换成短横线。 */
    fun normalizeTimestamp(raw: String): String {
        val value = raw.trim()
        if (value.isEmpty()) return ""
        if (COMPACT_DATE_TIME.matches(value) && value.length == 14) {
            return value.substring(0, 4) + "-" + value.substring(4, 6) + "-" +
                value.substring(6, 8) + " " + value.substring(8, 10) + ":" +
                value.substring(10, 12) + ":" + value.substring(12, 14)
        }
        return value.replace('/', '-')
    }

    private fun normalizeMinuteTime(raw: String): String {
        val value = raw.trim()
        if (value.length in 2..4 && value.all { it.isDigit() }) {
            val padded = value.padStart(4, '0')
            return padded.substring(0, 2) + ":" + padded.substring(2, 4)
        }
        return value
    }

    private fun JsonElement.asObject(): JsonObject? = this as? JsonObject
    private fun JsonElement.asArray(): kotlinx.serialization.json.JsonArray? =
        this as? kotlinx.serialization.json.JsonArray
    private fun JsonElement.asString(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement.asDouble(): Double? = asString()?.toDoubleOrNull()
}
